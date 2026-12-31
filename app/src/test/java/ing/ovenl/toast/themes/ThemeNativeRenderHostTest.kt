package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.display.encloses
import ing.ovenl.toast.display.drawVerifiedSign
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Actual API-36 native Android/Compose Canvas host fixtures, NOT device screenshots. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeNativeRenderHostTest {
    private val bounds = Rect(0f, 0f, 480f, 300f)
    private fun render(theme: ThemeSnapshot, time: Long = 0, layout: VerifiedLayout? = null): Bitmap {
        val bitmap = Bitmap.createBitmap(480, 300, Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(480f, 300f)) {
            if (layout == null) ThemeRenderer.draw(this, theme, bounds, time)
            else assertEquals(ThemeRenderResult.Rendered, drawVerifiedSign(SignSnapshot(layout.originalText,theme),layout,time))
        }
        return bitmap
    }
    private fun pixels(bitmap: Bitmap): IntArray = IntArray(480 * 300).also { bitmap.getPixels(it, 0, 480, 0, 0, 480, 300) }
    private fun fingerprint(theme: ThemeSnapshot, time: Long = 0): List<Int> = render(theme, time).let { try { pixels(it).toList() } finally { it.recycle() } }
    private fun baseAmbientCycleSeconds(theme: ThemeSnapshot): Double = when(theme.presetId) {
        "haunted-mist" -> 11.25
        "aurora-drift" -> 7.5
        "gradient-flow" -> 6.0
        else -> error("Expected an ambient test preset")
    }
    @Test fun long_running_ambient_backgrounds_have_no_global_phase_reset_jump() {
        val csv=StringBuilder("theme,boundarySeconds,meanAbsoluteChannelDeltaIn2ms\n")
        for(id in listOf("haunted-mist","aurora-drift","gradient-flow")) {
            val theme=ThemeCatalog.presets.single { it.id == id }.snapshot
            val phaseBoundary=(baseAmbientCycleSeconds(theme)/(theme.motion.speed*theme.motion.intensity)*1_000_000_000).toLong()
            val longSessionBoundary=phaseBoundary*1000
            for(boundary in listOf(phaseBoundary,longSessionBoundary)) {
                val a=fingerprint(theme,boundary-1_000_000)
                val b=fingerprint(theme,boundary+1_000_000)
                var total=0L
                for(i in a.indices) for(shift in listOf(0,8,16)) total+=kotlin.math.abs(((a[i] ushr shift) and 255)-((b[i] ushr shift) and 255))
                val mean=total.toDouble()/(a.size*3)
                assertTrue("Global long-running jump: ${theme.presetId} at $boundary: $mean",mean<.5)
                csv.append("${theme.presetId},${boundary/1_000_000_000.0},$mean\n")
            }
        }
        File("build/reports/native-host/task-7/long-motion-continuity.csv").apply { parentFile!!.mkdirs() }.writeText(csv.toString())
    }
    @Test fun native_frames_are_continuous_at_actual_intensity_scaled_boundary_and_zero_is_stationary() {
        val csv=StringBuilder("theme,speed,intensity,boundarySeconds,meanAbsoluteChannelDeltaIn2ms\n")
        for(id in listOf("haunted-mist","aurora-drift","gradient-flow")) for(intensity in listOf(.25f,.7f,1f)) {
            val original=ThemeCatalog.presets.single { it.id == id }.snapshot
            val theme=original.copy(motion=original.motion.copy(intensity=intensity))
            val speed=MotionNormalization.normalizeSpeed(theme.motion.speed)
            val boundary=(baseAmbientCycleSeconds(theme)/(speed*intensity.coerceIn(0f,1f))*1_000_000_000).toLong()
            val a=fingerprint(theme,boundary-1_000_000); val b=fingerprint(theme,boundary+1_000_000)
            var total=0L
            for(i in a.indices) for(shift in listOf(0,8,16)) total+=kotlin.math.abs(((a[i] ushr shift) and 255)-((b[i] ushr shift) and 255))
            val mean=total.toDouble()/(a.size*3)
            assertTrue("Actual phase boundary ${theme.presetId}/$intensity: $mean",mean<.5)
            csv.append("${theme.presetId},$speed,$intensity,${boundary/1_000_000_000.0},$mean\n")
            val stationary=theme.copy(motion=theme.motion.copy(intensity=0f))
            assertEquals(fingerprint(stationary,0),fingerprint(stationary,99_000_000_000))
        }
        File("build/reports/native-host/task-10/intensity-continuity.csv").apply { parentFile!!.mkdirs() }.writeText(csv.toString())
    }
    @Test fun foreground_border_uses_verified_measurement_density_even_in_a_changed_draw_scope() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val sign = SignSnapshot("00427",ThemeCatalog.presets.take(31)[2].snapshot)
        val fitter = ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr),FontResolver(context))
        val safe = Rect(24f,24f,456f,276f)
        val layout = (fitter.fit(FitRequest(sign,SafeViewport(safe.deflate(2f),safe,0),1,1f,1f,"en-US")) as FitResult.Fits).layout
        fun draw(density: Float): IntArray {
            val bitmap = Bitmap.createBitmap(480,300,Bitmap.Config.ARGB_8888)
            return try {
                CanvasDrawScope().draw(Density(density),LayoutDirection.Ltr,Canvas(bitmap.asImageBitmap()),Size(480f,300f)) {
                    drawVerifiedSign(sign,layout,0)
                }
                pixels(bitmap)
            } finally { bitmap.recycle() }
        }
        assertArrayEquals(draw(1f),draw(3f))
    }
    @Test fun known_gradient_smoke_uses_real_native_graphics() {
        val theme = ThemeCatalog.presets.take(31)[4].snapshot
        val bitmap = render(theme)
        try {
            assertNotEquals(bitmap.getPixel(10, 10), bitmap.getPixel(450, 280))
            assertNotEquals(theme.palette.first().toInt(), bitmap.getPixel(240, 150))
            save(bitmap, "smoke-gradient.png")
        } finally { bitmap.recycle() }
    }
    @Test fun same_seed_and_time_are_deterministic() {
        val mosaic = ThemeCatalog.presets.take(31)[11].snapshot
        assertEquals(fingerprint(mosaic), fingerprint(mosaic))
        assertNotEquals(fingerprint(mosaic), fingerprint(mosaic.copy(seed = 901)))
        for (preset in ThemeCatalog.presets.take(31)) {
            assertEquals(preset.name, fingerprint(preset.snapshot, 12_000_000_000), fingerprint(preset.snapshot, 12_000_000_000))
            if (preset.snapshot.motion.enabled) assertNotEquals(preset.name, fingerprint(preset.snapshot, 0), fingerprint(preset.snapshot, 12_000_000_000))
            else assertEquals(preset.name, fingerprint(preset.snapshot, 0), fingerprint(preset.snapshot, 12_000_000_000))
        }
    }
    @Test fun every_rendered_layer_control_changes_its_production_output() {
        val base = ThemeSnapshot()
        fun changed(layer: LayerSpec, changed: LayerSpec, seed: Long = 11) {
            assertNotEquals("Layer parameter has no rendered effect: $changed", fingerprint(base.copy(seed = seed, layers = base.layers + layer)), fingerprint(base.copy(seed = seed, layers = base.layers + changed)))
        }
        val solid = LayerSpec.Solid(0xFFAA8844,.6f)
        changed(solid,solid.copy(color=0xFF8844CC)); changed(solid,solid.copy(opacity=.2f))
        val gradient = LayerSpec.Gradient(listOf(GradientStop(0f, 0xFF404070), GradientStop(1f, 0xFFAADDFF)), 30f, .4f, .4f, 1f)
        changed(gradient, gradient.copy(angleDegrees = 100f)); changed(gradient, gradient.copy(centerX = .1f)); changed(gradient, gradient.copy(centerY = .9f)); changed(gradient, gradient.copy(scale = .3f))
        changed(gradient, gradient.copy(stops = listOf(GradientStop(.3f, 0xFF404070), GradientStop(.7f, 0xFFAADDFF))))
        changed(gradient, gradient.copy(stops = listOf(GradientStop(0f, 0xFFAA3030), GradientStop(1f, 0xFF408040))))
        for (kind in ThemeControls.patternKinds) {
            val layer = LayerSpec.Pattern(kind, listOf(0xFF669999, 0xFF994466), .5f, 1f, 0f, .4f)
            changed(layer, layer.copy(colors = listOf(0xFF4466FF))); changed(layer, layer.copy(density = .9f)); changed(layer, layer.copy(scale = .4f)); changed(layer, layer.copy(angleDegrees = 33f)); changed(layer, layer.copy(softness = .9f))
        }
        for (kind in ThemeControls.motifKinds) {
            val layer = LayerSpec.Motifs(kind, 0xFF66AACC, .15f, 14, .5f, .5f, .8f)
            changed(layer, layer.copy(color = 0xFFEE5577)); changed(layer, layer.copy(size = .3f)); changed(layer, layer.copy(count = 3)); changed(layer, layer.copy(x = .1f)); changed(layer, layer.copy(y = .9f)); changed(layer, layer.copy(opacity = .2f))
        }
        val moving = ThemeCatalog.presets.single { it.id == "floating-bubbles" }.snapshot
        val t = 12_000_000_000L
        for (motion in listOf(moving.motion.copy(speed = 1.7f), moving.motion.copy(density = .1f), moving.motion.copy(intensity = .9f), moving.motion.copy(directionDegrees = 80f)))
            assertNotEquals(fingerprint(moving, t), fingerprint(moving.copy(motion = motion), t))
    }
    @Test fun all_base_synthetic_fixtures_keep_original_complete_foreground_geometry() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val measurer = TextMeasurer(createFontFamilyResolver(context), Density(1f), LayoutDirection.Ltr, cacheSize = 0)
        val fitter = ComposeSignFitter(measurer, FontResolver(context))
        val textRect = Rect(24f, 24f, 456f, 276f)
        val cases = linkedMapOf("number" to "00427", "multiline" to "Ada Lovelace\nArrivals", "rtl-digits" to "مرحبا 00427", "edge-spaces" to "  00427 \n\n Ada  ", "limit-240" to "A".repeat(240), "limit-12-lines" to (1..12).joinToString("\n") { "00427" })
        val csv = StringBuilder("theme,seed,fixture,timeNanos,result,fontSp,complete,stationary\n")
        var revision = 0L
        for (preset in ThemeCatalog.presets.take(31)) for ((label, text) in cases) {
            val sign = SignSnapshot(text, preset.snapshot)
            val result = fitter.fit(FitRequest(sign, SafeViewport(textRect.deflate(effectAllowancePx(sign.theme.layout,1f)), textRect, 0), ++revision, 1f, 1f, "en-US"))
            assertTrue("${preset.name} / $label: $result", result is FitResult.Fits)
            val layout = (result as FitResult.Fits).layout
            assertTrue(textRect.encloses(layout.inkBoundsPx)); assertTrue(layout.matches(sign)); assertEquals(text, layout.originalText)
            assertEquals(layout.textLayout.layoutInput.text.length, layout.textLayout.getLineEnd(layout.textLayout.lineCount - 1, visibleEnd = false))
            assertFalse(layout.textLayout.didOverflowWidth); assertFalse(layout.textLayout.didOverflowHeight)
            val originalLayout = layout.textLayout; val originalOrigin = layout.originPx; val originalInk = layout.inkBoundsPx
            val glyphMask = Bitmap.createBitmap(480, 300, Bitmap.Config.ARGB_8888)
            val hasForegroundInk = try {
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(glyphMask.asImageBitmap()), Size(480f, 300f)) {
                    paintSignText(originalLayout, originalOrigin, layout.effects, Color(sign.theme.textColor.toInt()),
                        Color(sign.theme.decoration.outlineColor.toInt()), Color(sign.theme.decoration.shadowColor.toInt()))
                }
                pixels(glyphMask).any { it ushr 24 != 0 }
            } finally { glyphMask.recycle() }
            assertTrue("No foreground ink: ${preset.name}/$label", hasForegroundInk)
            val times = if (preset.snapshot.motion.enabled) listOf(0L, 1_000_000_000L, 3_000_000_000L, 5_000_000_000L, 12_000_000_000L)
                else listOf(0L, 12_000_000_000L)
            for (time in times) {
                val bitmap = render(preset.snapshot, time, layout)
                try {
                    val drawn = pixels(bitmap)
                    // Native antialias coverage depends on paint color: an opaque white-mask
                    // pixel can be only alpha=253 for the same black glyph. Paint the unchanged
                    // foreground independently over this frame's background instead of assuming
                    // nominal RGB from a white mask. Exact full-frame equality covers glyph edges,
                    // gaps, border and effects, and cannot hide a one-pixel translation.
                    val reference = render(preset.snapshot, time)
                    try {
                        CanvasDrawScope().draw(layout.density, layout.layoutDirection, Canvas(reference.asImageBitmap()), Size(480f, 300f)) {
                            ThemeRenderer.drawBorder(this, sign.theme, layout.safeRectPx, layout.density.density)
                            paintSignText(originalLayout, originalOrigin, layout.effects, Color(sign.theme.textColor.toInt()),
                                Color(sign.theme.decoration.outlineColor.toInt()), Color(sign.theme.decoration.shadowColor.toInt()))
                        }
                        assertArrayEquals("Foreground changed: ${preset.name}/$label/$time", pixels(reference), drawn)
                    } finally { reference.recycle() }
                    if (label == "number" || (label == "rtl-digits" && preset.snapshot.seed == 31L)) save(bitmap, "${preset.snapshot.seed.toString().padStart(2, '0')}-${preset.id}-$label-t$time.png")
                    csv.append("${preset.id},${preset.snapshot.seed},$label,$time,fit,${layout.fontSizeSp},true,true\n")
                } finally { bitmap.recycle() }
            }
            assertSame(originalLayout, layout.textLayout); assertEquals(originalOrigin, layout.originPx); assertEquals(originalInk, layout.inkBoundsPx)
        }
        File("build/reports/native-host/task-7/geometry.csv").apply { parentFile!!.mkdirs() }.writeText(csv.toString())
        val catalog = "id,name,family,seed,renderer,motionEnabled,editableDescriptors\n" + ThemeCatalog.presets.take(31).joinToString("\n") {
            "${it.id},${it.name},${it.family},${it.snapshot.seed},${it.snapshot.rendererId},${it.snapshot.motion.enabled},${ThemeControls.descriptors(it.snapshot).size}"
        } + "\n"
        File("build/reports/native-host/task-7/catalog.csv").writeText(catalog)
    }
    private fun save(bitmap: Bitmap, name: String) {
        val file = File("build/reports/native-host/task-7/$name"); file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
