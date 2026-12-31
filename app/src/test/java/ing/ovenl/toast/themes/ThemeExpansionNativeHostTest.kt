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
import ing.ovenl.toast.model.LayerSpec
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.model.ThemeSnapshot
import ing.ovenl.toast.text.ComposeSignFitter
import ing.ovenl.toast.text.FitRequest
import ing.ovenl.toast.text.FitResult
import ing.ovenl.toast.text.FontResolver
import ing.ovenl.toast.text.VerifiedLayout
import ing.ovenl.toast.text.effectAllowancePx
import ing.ovenl.toast.text.paintSignText
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Real API-36 Android/Compose Canvas pixels on the native host, not device screenshots. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeExpansionNativeHostTest {
    private data class FrameSize(val name: String, val width: Int, val height: Int) {
        val bounds: Rect get() = Rect(0f, 0f, width.toFloat(), height.toFloat())
    }

    private val frameSizes = listOf(FrameSize("landscape", 480, 270), FrameSize("portrait", 270, 480))
    private val times = listOf(0L, 5_000_000_000L)
    private val reportDir = File("build/reports/native-host/catalog-expansion")

    private fun expanded(): List<ThemePreset> {
        return ExpandedThemeCatalog.presets.also { assertEquals(20, it.size) }
    }

    private fun render(theme: ThemeSnapshot, size: FrameSize, time: Long,
                       viewport: Rect = size.bounds, layout: VerifiedLayout? = null): Bitmap {
        val bitmap = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr,
            Canvas(bitmap.asImageBitmap()), Size(size.width.toFloat(), size.height.toFloat())) {
            if (layout == null) ThemeRenderer.draw(this, theme, viewport, time)
            else assertEquals(ThemeRenderResult.Rendered,
                drawVerifiedSign(SignSnapshot(layout.originalText, theme), layout, time))
        }
        return bitmap
    }

    private fun pixels(bitmap: Bitmap): IntArray = IntArray(bitmap.width * bitmap.height).also {
        bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
    }

    private fun frame(theme: ThemeSnapshot, size: FrameSize, time: Long): IntArray {
        val bitmap = render(theme, size, time)
        return try { pixels(bitmap) } finally { bitmap.recycle() }
    }

    private fun save(bitmap: Bitmap, name: String) {
        val file = File(reportDir, name)
        file.parentFile!!.mkdirs()
        file.outputStream().use { assertTrue("PNG encoder failed: $name", bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
    }

    private val postcards = ThemeCatalog.presets.filter { it.family == ThemeFamily.Postcards }

    @Test fun postcards_show_distinct_artwork_and_keep_the_complete_sign_in_both_orientations() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val fitter = ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context), Density(1f),
            LayoutDirection.Ltr, cacheSize = 0), FontResolver(context))
        assertEquals(9, postcards.size)
        var revision = 0L
        for (preset in postcards) for (size in frameSizes) {
            val theme = preset.snapshot
            val file = "postcards/${preset.id}-${size.name}"
            val background = render(theme, size, 0)
            val start = try { save(background, "$file-0.png"); pixels(background) } finally { background.recycle() }
            assertTrue(file, start.all { it ushr 24 == 255 })
            val sky = frame(theme.copy(layers = theme.layers.dropLast(1)), size, 0)
            assertTrue("$file missing scene", start.indices.count { start[it] != sky[it] } > start.size / 100)
            assertArrayEquals(file, start, frame(theme, size, 0))

            val sign = SignSnapshot("00427", theme)
            val safe = size.bounds.deflate(24f)
            val fit = fitter.fit(FitRequest(sign, SafeViewport(safe, safe, 0), ++revision, 1f, 1f, "en-US"))
            assertTrue("$file: $fit", fit is FitResult.Fits)
            val layout = (fit as FitResult.Fits).layout
            assertTrue(layout.matches(sign))
            assertTrue(safe.encloses(layout.inkBoundsPx))
            assertEquals(sign.message.length, layout.textLayout.getLineEnd(layout.textLayout.lineCount - 1, false))
            val rendered = render(theme, size, 0, layout = layout)
            try {
                assertTrue("$file missing text", pixels(rendered).any { it == theme.textColor.toInt() })
                save(rendered, "$file-text.png")
            } finally { rendered.recycle() }
        }
    }


    @Test fun postcards_animate_the_scene_itself_and_freeze_when_disabled() {
        val second = 1_000_000_000L
        assertEquals(5, postcards.count { it.snapshot.motion.enabled })
        for (preset in postcards) for (size in frameSizes) {
            val theme = preset.snapshot
            val file = "postcards/${preset.id}-${size.name}"
            if (!theme.motion.enabled) {
                assertArrayEquals(file, frame(theme, size, 0), frame(theme, size, second))
                continue
            }
            val later = render(theme, size, second)
            try { save(later, "$file-1.png") } finally { later.recycle() }
            // Exclude the sky gradient so its drift alone cannot pass the visibility check.
            val scene = theme.copy(layers = theme.layers.filterNot { it is LayerSpec.Gradient })
            val start = frame(scene, size, 0)
            val end = frame(scene, size, second)
            val visible = start.indices.count { i ->
                (0..2).any { c ->
                    val a = (start[i] ushr (8 * c)) and 255
                    val b = (end[i] ushr (8 * c)) and 255
                    kotlin.math.abs(a - b) >= 8
                }
            }
            assertTrue("$file only $visible visibly changed pixels", visible > start.size / 1000)
            assertArrayEquals(file, end, frame(scene, size, second))
            for (motion in listOf(theme.motion.copy(enabled = false), theme.motion.copy(intensity = 0f))) {
                val frozen = theme.copy(motion = motion)
                assertArrayEquals(file, frame(frozen, size, 0), frame(frozen, size, Long.MAX_VALUE))
            }
        }
    }

    @Test fun additions_cover_the_original_canvas_families() {
        val additions = expanded()
        val expectedFamilies = ThemeCatalog.presets.take(31).map { it.family }.toSet()
        assertEquals(expectedFamilies, additions.map { it.family }.toSet())
        for (family in expectedFamilies) assertTrue("$family additions", additions.count { it.family == family } in 2..3)
        assertEquals(20, additions.map { it.id }.distinct().size)
        for (preset in additions) assertTrue("${preset.id} needs the Canvas render path",
            preset.snapshot.rendererId in listOf("layered", "radial"))
    }

    @Test fun every_addition_draws_opaque_detailed_native_frames_in_both_orientations() {
        val csv = StringBuilder("theme,orientation,timeNanos,distinctColors,opaquePixels,pixelCount\n")
        for (preset in expanded()) for (size in frameSizes) for (time in times) {
            val bitmap = render(preset.snapshot, size, time)
            try {
                val colors = pixels(bitmap)
                assertTrue("${preset.id}/${size.name}/$time has transparent pixels", colors.all { it ushr 24 == 255 })
                assertTrue("${preset.id}/${size.name}/$time is an entirely flat background", colors.any { it != colors[0] })
                save(bitmap, "background/${preset.id}-${size.name}-t${time / 1_000_000_000}.png")
                csv.append("${preset.id},${size.name},$time,${colors.toSet().size},${colors.count { it ushr 24 == 255 }},${colors.size}\n")
            } finally { bitmap.recycle() }
        }
        File(reportDir, "background-pixels.csv").writeText(csv.toString())
    }

    @Test fun expanded_native_rendering_is_deterministic_and_motion_has_visible_effect() {
        for (preset in expanded()) for (size in frameSizes) {
            val theme = preset.snapshot
            val start = frame(theme, size, 0)
            val later = frame(theme, size, times.last())
            assertArrayEquals("${preset.id}/${size.name} same seed and initial time", start, frame(theme, size, 0))
            assertArrayEquals("${preset.id}/${size.name} same seed and later time", later, frame(theme, size, times.last()))
            if (theme.motion.enabled) assertFalse("${preset.id}/${size.name} animation is ineffective", start.contentEquals(later))
            else assertArrayEquals("${preset.id}/${size.name} static background moves", start, later)
            val disabled = theme.copy(motion = theme.motion.copy(enabled = false))
            assertArrayEquals("${preset.id}/${size.name} disabled motion moves", frame(disabled, size, 0), frame(disabled, size, times.last()))
            val zeroIntensity = theme.copy(motion = theme.motion.copy(intensity = 0f))
            assertArrayEquals("${preset.id}/${size.name} zero-intensity motion moves", frame(zeroIntensity, size, 0), frame(zeroIntensity, size, times.last()))
        }
    }

    @Test fun scattered_motifs_use_seed_for_repeatable_placement() {
        val motifs = expanded().filter { preset ->
            preset.snapshot.layers.any { it is LayerSpec.Motifs && it.kind != "cobweb" }
        }
        assertTrue("Expansion needs scattered-object themes to exercise seed semantics", motifs.isNotEmpty())
        for (preset in motifs) for (size in frameSizes) {
            val theme = preset.snapshot
            val changed = theme.copy(seed = theme.seed + 9_973L)
            assertFalse("${preset.id}/${size.name} ignores its motif seed", frame(theme, size, 0).contentEquals(frame(changed, size, 0)))
            assertArrayEquals("${preset.id}/${size.name} changed seed is not repeatable", frame(changed, size, 0), frame(changed, size, 0))
            assertTrue("${preset.id} is no longer recognized after placement variation", ThemeCatalog.matches(preset, changed))
        }
    }

    @Test fun additions_fill_only_the_requested_opaque_viewport() {
        for (preset in expanded()) for (size in frameSizes) for (time in times) {
            val inset = Rect(17f, 19f, size.width - 23f, size.height - 29f)
            val bitmap = render(preset.snapshot, size, time, viewport = inset)
            try {
                val colors = pixels(bitmap)
                for (y in 0 until size.height) for (x in 0 until size.width) {
                    val inside = x >= inset.left && x < inset.right && y >= inset.top && y < inset.bottom
                    val alpha = colors[y * size.width + x] ushr 24
                    if (inside && alpha != 255) fail("${preset.id}/${size.name}/$time leaves viewport transparent at $x,$y")
                    if (!inside && alpha != 0) fail("${preset.id}/${size.name}/$time paints beyond viewport at $x,$y")
                }
            } finally { bitmap.recycle() }
        }
    }

    @Test fun all_canvas_themes_preserve_verified_synthetic_text_and_export_review_frames() {
        val additions = expanded()
        val canvasPresets = ThemeCatalog.presets.take(31) + additions
        assertEquals(51, canvasPresets.size)
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val fitter = ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context), Density(1f),
            LayoutDirection.Ltr, cacheSize = 0), FontResolver(context))
        val manifest = StringBuilder("id\tname\tfamily\tcohort\tmotionEnabled\torientation\ttimeSeconds\tfile\n")
        var revision = 0L
        for ((index, preset) in canvasPresets.withIndex()) for (size in frameSizes) {
            val sign = SignSnapshot("00427", preset.snapshot)
            val safe = size.bounds.deflate(24f)
            val result = fitter.fit(FitRequest(sign,
                SafeViewport(safe.deflate(effectAllowancePx(sign.theme.layout, 1f)), safe, 0),
                ++revision, 1f, 1f, "en-US"))
            assertTrue("${preset.id}/${size.name} did not fit: $result", result is FitResult.Fits)
            val layout = (result as FitResult.Fits).layout
            assertEquals(sign.message, layout.originalText)
            assertTrue(layout.matches(sign))
            assertTrue("${preset.id}/${size.name} ink leaves the safe rectangle", safe.encloses(layout.inkBoundsPx))
            assertFalse(layout.textLayout.didOverflowWidth)
            assertFalse(layout.textLayout.didOverflowHeight)
            assertEquals(sign.message.length, layout.textLayout.getLineEnd(layout.textLayout.lineCount - 1, visibleEnd = false))
            val originalOrigin = layout.originPx
            val originalInk = layout.inkBoundsPx
            val mask = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            val glyphIndices = try {
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr,
                    Canvas(mask.asImageBitmap()), Size(size.width.toFloat(), size.height.toFloat())) {
                    paintSignText(layout.textLayout, layout.originPx, layout.effects, Color.White, Color.White, Color.White)
                }
                pixels(mask).let { p -> p.indices.filter { p[it] ushr 24 == 255 } }
            } finally { mask.recycle() }
            assertTrue("${preset.id}/${size.name} has no opaque text pixels", glyphIndices.isNotEmpty())
            for (time in times) {
                val bitmap = render(preset.snapshot, size, time, layout = layout)
                try {
                    val colors = pixels(bitmap)
                    for (pixel in glyphIndices) for (shift in listOf(0, 8, 16)) {
                        val expected = (preset.snapshot.textColor.toInt() ushr shift) and 255
                        val actual = (colors[pixel] ushr shift) and 255
                        assertTrue("${preset.id}/${size.name}/$time foreground changed at $pixel/$shift: $expected vs $actual",
                            kotlin.math.abs(expected - actual) <= 1)
                    }
                    val name = "text/${preset.id}-${size.name}-t${time / 1_000_000_000}.png"
                    save(bitmap, name)
                    manifest.append("${preset.id}\t${preset.name}\t${preset.family}\t${if (index < 31) "base" else "new"}\t${preset.snapshot.motion.enabled}\t${size.name}\t${time / 1_000_000_000}\t$name\n")
                } finally { bitmap.recycle() }
            }
            assertEquals(originalOrigin, layout.originPx)
            assertEquals(originalInk, layout.inkBoundsPx)
        }
        File(reportDir, "frames.tsv").writeText(manifest.toString())
    }
}
