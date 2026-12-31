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
import ing.ovenl.toast.display.drawVerifiedSign
import ing.ovenl.toast.display.encloses
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.*

/** Actual Android/Compose native-host pixels, not screenshots from an attached Android device. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LoopingThemeNativeHostTest {
    private val ids = listOf("horizontal-drift", "vertical-drift", "diagonal-drift", "checker-glide", "crosshatch-drift", "dot-matrix")
    private val sizes = listOf("landscape" to Size(800f, 480f), "portrait" to Size(480f, 800f))
    private val output = File("build/reports/native-host/periodic-themes")
    private fun additions() = ids.map { id -> assertNotNull("Missing periodic preset $id", ThemeCatalog.presets.find { it.id == id }); ThemeCatalog.presets.first { it.id == id } }
    private fun all() = ThemeCatalog.presets.filter { it.id in listOf("checker-cab", "candy-cane") } + additions()
    private fun render(theme: ThemeSnapshot, size: Size, time: Long, layout: VerifiedLayout? = null, viewport: Rect = Rect(0f, 0f, size.width, size.height)): Bitmap {
        val bitmap = Bitmap.createBitmap(size.width.toInt(), size.height.toInt(), Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), size) {
            if (layout == null) ThemeRenderer.draw(this, theme, viewport, time)
            else assertEquals(ThemeRenderResult.Rendered, drawVerifiedSign(SignSnapshot(layout.originalText, theme), layout, time))
        }
        return bitmap
    }
    private fun pixels(bitmap: Bitmap) = IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
    private fun frame(theme: ThemeSnapshot, size: Size, time: Long): IntArray = render(theme, size, time).let { try { pixels(it) } finally { it.recycle() } }
    private fun save(bitmap: Bitmap, name: String) { File(output, name).apply { parentFile!!.mkdirs() }.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) } }
    private fun luminance(color: Int): Double {
        fun channel(shift: Int): Double { val v = ((color ushr shift) and 255) / 255.0; return if (v <= .04045) v / 12.92 else ((v + .055) / 1.055).pow(2.4) }
        return .2126 * channel(16) + .7152 * channel(8) + .0722 * channel(0)
    }
    private fun contrast(a: Int, b: Int): Double { val x = luminance(a); val y = luminance(b); return (max(x, y) + .05) / (min(x, y) + .05) }

    @Test fun default_backgrounds_keep_high_text_contrast_everywhere_without_backing_plates() {
        val report = StringBuilder("id,orientation,timeNanos,minimumContrast,distinctColors\n")
        for (preset in all()) for ((orientation, size) in sizes) for (time in listOf(0L, 5_000_000_000L, 15_999_000_000L, 16_001_000_000L)) {
            val p = frame(preset.snapshot, size, time)
            assertTrue(preset.id, p.all { it ushr 24 == 255 })
            val colors = p.toSet()
            assertTrue("${preset.id} must retain patterned artwork", colors.size > 1)
            val minimum = colors.minOf { contrast(preset.snapshot.textColor.toInt(), it) }
            assertTrue("${preset.id}/$orientation/$time minimum contrast $minimum", minimum >= 7.0)
            report.append("${preset.id},$orientation,$time,$minimum,${colors.size}\n")
        }
        output.mkdirs(); File(output, "contrast.csv").writeText(report.toString())
    }

    @Test fun every_periodic_preset_is_pixel_exact_after_one_cycle_and_continuous_across_wrap() {
        val report = StringBuilder("id,orientation,changedAtFiveSeconds,wrapPixelEquivalentDelta\n")
        for (preset in additions()) for ((orientation, size) in sizes) {
            val theme = preset.snapshot
            val start = frame(theme, size, 0)
            assertArrayEquals("${preset.id}/$orientation exact full cycle", start, frame(theme, size, 16_000_000_000L))
            assertArrayEquals("${preset.id}/$orientation exact 10,000 cycles", start, frame(theme, size, 160_000_000_000_000L))
            val later = frame(theme, size, 5_000_000_000L)
            val visible = start.indices.count { i -> (0..2).any { c -> abs(((start[i] ushr (c * 8)) and 255) - ((later[i] ushr (c * 8)) and 255)) >= 8 } }
            assertTrue("${preset.id}/$orientation must visibly translate", visible > start.size / 100)
            val before = frame(theme, size, 15_999_000_000L)
            val after = frame(theme, size, 16_001_000_000L)
            val difference = before.indices.sumOf { i -> (0..2).maxOf { c -> abs(((before[i] ushr (c * 8)) and 255) - ((after[i] ushr (c * 8)) and 255)) }.toDouble() / 255 }
            assertTrue("${preset.id}/$orientation wrap pops: $difference full-pixel equivalents", difference < start.size * .0008)
            report.append("${preset.id},$orientation,$visible,$difference\n")
            for (frozen in listOf(theme.copy(motion = theme.motion.copy(enabled = false)), theme.copy(motion = theme.motion.copy(intensity = 0f))))
                assertArrayEquals("${preset.id} frozen motion changes", frame(frozen, size, 0), frame(frozen, size, Long.MAX_VALUE))
        }
        output.mkdirs(); File(output, "wrap-pixels.csv").writeText(report.toString())
    }

    @Test fun tiled_checker_fills_rotated_offset_viewports_even_at_budget_and_scale_extremes() {
        val size = Size(360f, 640f)
        val inset = Rect(19f, 27f, 337f, 611f)
        for (angle in listOf(0f, 37f, 90f, 315f)) for (scale in listOf(.25f, 1f, 4f)) for (time in listOf(0L, 15_999_000_000L, 16_001_000_000L, Long.MAX_VALUE)) {
            val theme = ThemeSnapshot(layers = listOf(LayerSpec.Solid(0xFF000000, 1f), LayerSpec.Pattern("loop-checker", listOf(0xFFFFFFFF, 0xFFE0E0E0), 1f, scale, angle, 0f)), motion = MotionSpec(true, .5f, 1f, .5f, 37f))
            val bitmap = render(theme, size, time, viewport = inset)
            try {
                val p = pixels(bitmap)
                for (y in 0 until bitmap.height) for (x in 0 until bitmap.width) {
                    val inside = x >= inset.left && x < inset.right && y >= inset.top && y < inset.bottom
                    val color = p[y * bitmap.width + x]
                    if (inside) { assertEquals("Opaque checker at $x,$y", 255, color ushr 24); assertTrue("Checker leaves black field gap at $angle/$scale/$time/$x,$y", (color and 255) >= 200) }
                    else assertEquals("Outside requested viewport", 0, color ushr 24)
                }
            } finally { bitmap.recycle() }
        }
    }

    @Test fun long_multiline_text_remains_complete_verified_and_unchanged_at_multiple_phases() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val fitter = ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context), Density(1f), LayoutDirection.Ltr, cacheSize = 0), FontResolver(context))
        val message = "WELCOME BACK\nPlatform 04 · 19:45\nYour whole message stays here."
        val manifest = StringBuilder("id\tname\torientation\ttimeNanos\tfile\n")
        var revision = 0L
        for (preset in all()) for ((orientation, size) in sizes) {
            val sign = SignSnapshot(message, preset.snapshot)
            val safe = Rect(0f, 0f, size.width, size.height).deflate(24f)
            val result = fitter.fit(FitRequest(sign, SafeViewport(safe.deflate(effectAllowancePx(sign.theme.layout, 1f)), safe, 0), ++revision, 1f, 1f, "en-US"))
            assertTrue("${preset.id}/$orientation: $result", result is FitResult.Fits)
            val layout = (result as FitResult.Fits).layout
            assertEquals(message, layout.originalText)
            assertTrue(layout.matches(sign)); assertTrue(safe.encloses(layout.inkBoundsPx))
            assertFalse(layout.textLayout.didOverflowHeight); assertFalse(layout.textLayout.didOverflowWidth)
            assertEquals(message.length, layout.textLayout.getLineEnd(layout.textLayout.lineCount - 1, visibleEnd = false))
            for (line in 0 until layout.textLayout.lineCount) assertFalse(layout.textLayout.isLineEllipsized(line))
            val origin = layout.originPx; val ink = layout.inkBoundsPx
            val mask = Bitmap.createBitmap(size.width.toInt(), size.height.toInt(), Bitmap.Config.ARGB_8888)
            val glyphs = try {
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(mask.asImageBitmap()), size) { paintSignText(layout.textLayout, layout.originPx, layout.effects, Color.White, Color.White, Color.White) }
                pixels(mask).let { p -> p.indices.filter { p[it] ushr 24 == 255 } }
            } finally { mask.recycle() }
            assertTrue(glyphs.isNotEmpty())
            for (time in listOf(0L, 5_000_000_000L, 15_999_000_000L, 16_001_000_000L)) {
                val bitmap = render(sign.theme, size, time, layout)
                try {
                    val p = pixels(bitmap)
                    for (index in glyphs) for (shift in listOf(0, 8, 16)) assertTrue("${preset.id}/$orientation/$time foreground moved or changed", abs(((p[index] ushr shift) and 255) - ((sign.theme.textColor.toInt() ushr shift) and 255)) <= 1)
                    val name = "text/${preset.id}-$orientation-t$time.png"; save(bitmap, name)
                    manifest.append("${preset.id}\t${preset.name}\t$orientation\t$time\t$name\n")
                } finally { bitmap.recycle() }
            }
            assertEquals(origin, layout.originPx); assertEquals(ink, layout.inkBoundsPx)
        }
        File(output, "frames.tsv").writeText(manifest.toString())
    }
    @Test fun editable_periodic_controls_remain_effective_and_extreme_values_are_bounded() {
        val size = Size(360f, 240f)
        val colors = listOf(0xFF859EB3L, 0xFF72B6A3L, 0xFFC49C91L, 0xFFB2A7CEL, 0xFFCAA76EL)
        for (kind in listOf("loop-lines", "loop-checker", "loop-grid", "loop-dots")) {
            val layer = LayerSpec.Pattern(kind, colors, .6f, 1f, 0f, .2f)
            val original = ThemeSnapshot(seed = 37, layers = listOf(LayerSpec.Solid(0xFF0D1720, 1f), layer), motion = MotionSpec(true, .5f, 1f, .5f, 90f))
            fun changed(pattern: LayerSpec.Pattern) = original.copy(layers = listOf(original.layers.first(), pattern))
            val baseline = frame(original, size, 5_000_000_000L)
            for ((name, variant) in mapOf("density" to layer.copy(density = .1f), "scale" to layer.copy(scale = .25f), "angle" to layer.copy(angleDegrees = 31f), "softness" to layer.copy(softness = .9f)))
                assertFalse("$kind ignores $name", baseline.contentEquals(frame(changed(variant), size, 5_000_000_000L)))
            for (index in colors.indices) {
                val palette = colors.toMutableList().apply { this[index] = 0xFFFF22AAL }
                assertFalse("$kind ignores palette slot $index", baseline.contentEquals(frame(changed(layer.copy(colors = palette)), size, 5_000_000_000L)))
            }
            assertFalse("$kind ignores seed", baseline.contentEquals(frame(original.copy(seed = 913), size, 5_000_000_000L)))
            for (speed in listOf(0f, 2f)) for (density in listOf(0f, 1f)) for (scale in listOf(.25f, 4f)) {
                val extreme = changed(layer.copy(scale = scale, density = density, angleDegrees = 359f)).copy(motion = MotionSpec(true, speed, density, 1f, -137f))
                val pixels = frame(extreme, size, Long.MAX_VALUE)
                assertTrue("$kind extreme leaves transparent pixels", pixels.all { it ushr 24 == 255 })
                assertArrayEquals("$kind extreme is nondeterministic", pixels, frame(extreme, size, Long.MAX_VALUE))
                if (density == 0f) assertTrue("Motion density zero must omit the entire field", pixels.all { it == 0xFF0D1720.toInt() })
            }
        }
    }

}
