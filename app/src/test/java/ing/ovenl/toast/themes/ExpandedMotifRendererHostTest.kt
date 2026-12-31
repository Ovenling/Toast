package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import ing.ovenl.toast.model.LayerSpec
import ing.ovenl.toast.model.MotionSpec
import ing.ovenl.toast.themes.renderers.MotifRenderer
import ing.ovenl.toast.themes.renderers.RenderBudget
import ing.ovenl.toast.themes.renderers.SeededGeometry
import kotlin.math.abs
import kotlin.math.max
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Native production Canvas pixels: original vectors, their controls, and complete-shape wrapping. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExpandedMotifRendererHostTest {
    private val kinds = listOf("compass", "bat", "potion", "candle", "holly", "gift", "balloon", "pennant")
    private val side = 480
    private val seed = 91237L
    private val frozen = MotionSpec(false, 1f, 1f, 1f, 90f)

    private fun layer(kind: String, radius: Float = 48f): LayerSpec.Motifs {
        val point = SeededGeometry.point(seed, 0)
        val randomScale = .7f + SeededGeometry.unit(seed, 0, 2) * .6f
        return LayerSpec.Motifs(kind, 0xFF799FCE, radius * 2f / (side * randomScale), 1,
            1f - point.x, 1f - point.y, 1f)
    }

    private fun render(layer: LayerSpec.Motifs, motion: MotionSpec = frozen, seconds: Double = 0.0, drawSeed: Long = seed): IntArray {
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        return try {
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(side.toFloat(), side.toFloat())) {
                MotifRenderer.draw(this, layer, Rect(0f, 0f, side.toFloat(), side.toFloat()), drawSeed,
                    motion, (seconds * 1_000_000_000).toLong(), RenderBudget())
            }
            IntArray(side * side).also { bitmap.getPixels(it, 0, side, 0, 0, side, side) }
        } finally { bitmap.recycle() }
    }

    private fun bounds(pixels: IntArray): Rect {
        val ink = pixels.indices.filter { pixels[it] ushr 24 != 0 }
        assertTrue("The production motif must paint visible pixels", ink.isNotEmpty())
        return Rect(ink.minOf { it % side }.toFloat(), ink.minOf { it / side }.toFloat(),
            ink.maxOf { it % side } + 1f, ink.maxOf { it / side } + 1f)
    }

    @Test fun all_eight_original_vectors_are_nonflat_and_have_distinct_native_silhouettes() {
        val silhouettes = mutableSetOf<List<Boolean>>()
        for (kind in kinds) {
            val pixels = render(layer(kind))
            assertTrue("$kind needs a substantial vector silhouette", pixels.count { it ushr 24 > 0 } > 600)
            assertTrue("$kind needs internal colour detail rather than a flat icon",
                pixels.filter { it ushr 24 == 255 }.toSet().size >= 3)
            assertTrue("$kind must have its own silhouette", silhouettes.add(pixels.map { it ushr 24 > 127 }))
        }
    }

    @Test fun distinctive_wings_flame_leafpair_and_strings_are_present_in_the_native_bounds() {
        val shapes = kinds.associateWith { bounds(render(layer(it))) }
        assertTrue("Bat wings are wide and scalloped", shapes.getValue("bat").width > shapes.getValue("bat").height * 1.8f)
        assertTrue("The candle includes a tall flame", shapes.getValue("candle").height > shapes.getValue("candle").width * 2.2f)
        assertTrue("Holly spreads into a pair of leaves", shapes.getValue("holly").width > shapes.getValue("holly").height * 1.2f)
        assertTrue("The balloon includes its long curved string", shapes.getValue("balloon").bottom > side / 2f + 48f * 1.5f)
        assertTrue("A pennant hangs from a string span", shapes.getValue("pennant").width > 48f * 2.2f)
        assertTrue("The potion has a raised neck and stopper", shapes.getValue("potion").top < side / 2f - 48f)
        assertTrue("The gift has a bow above the box", shapes.getValue("gift").top < side / 2f - 48f * .9f)
        assertEquals("Compass remains round", shapes.getValue("compass").width, shapes.getValue("compass").height, 3f)
    }

    @Test fun all_scales_are_centered_at_the_translated_origin_and_fit_the_declared_painted_extent() {
        for (kind in kinds) {
            val small = bounds(render(layer(kind, 24f)))
            for (radius in listOf(24f, 48f, 96f)) {
                val actual = bounds(render(layer(kind, radius)))
                val extent = MotifRenderer.outerExtentPx(kind, radius)
                assertTrue("$kind radius=$radius left escaped extent", actual.left >= side / 2f - extent)
                assertTrue("$kind radius=$radius top escaped extent", actual.top >= side / 2f - extent)
                assertTrue("$kind radius=$radius right escaped extent", actual.right <= side / 2f + extent)
                assertTrue("$kind radius=$radius bottom escaped extent", actual.bottom <= side / 2f + extent)
                val scale = radius / 24f
                // Each raster's left/right (or top/bottom) AA edge is rounded to a pixel.
                // Scaling the small raster's two edge pixels amplifies that uncertainty;
                // the large raster adds its own two pixels. Geometry extents above stay exact.
                val rasterTolerance = 2f * scale + 2f
                assertEquals("$kind width scales continuously", small.width * scale, actual.width, rasterTolerance)
                assertEquals("$kind height scales continuously", small.height * scale, actual.height, rasterTolerance)
            }
        }
    }

    @Test fun expanded_extents_cover_outlying_wings_flames_bows_and_strings_even_at_tiny_sizes() {
        val minimumRadius = mapOf("compass" to 1f, "bat" to 1.25f, "potion" to 1.1f,
            "candle" to 1.5f, "holly" to 1.1f, "gift" to 1.05f, "balloon" to 1.65f, "pennant" to 1.25f)
        for ((kind, multiple) in minimumRadius) for (radius in listOf(.0001f, .1f, 1f, 48f, 156f)) {
            val halfStroke = max(.7f, radius * .07f) / 2f
            assertTrue("$kind radius=$radius needs complete-shape stroke/AA padding",
                MotifRenderer.outerExtentPx(kind, radius) >= radius * multiple + halfStroke + 1f)
        }
    }

    @Test fun layer_colour_alpha_opacity_count_position_seed_and_motion_reach_every_new_vector() {
        for (kind in kinds) {
            val base = layer(kind)
            val pixels = render(base)
            val nativeBounds = bounds(pixels)
            assertFalse("$kind colour must be editable", pixels.contentEquals(render(base.copy(color = 0xFFDE9275))))
            assertTrue("$kind zero opacity must include all secondary details", render(base.copy(opacity = 0f)).all { it == 0 })
            assertTrue("$kind transparent colour must include all secondary details", render(base.copy(color = 0x00799FCE)).all { it == 0 })
            val originalAlpha = pixels.sumOf { (it ushr 24).toLong() }
            val dimAlpha = render(base.copy(opacity = .25f)).sumOf { (it ushr 24).toLong() }
            assertTrue("$kind shading cannot become independently opaque", dimAlpha < originalAlpha * .6)
            assertTrue("$kind count zero must be empty", render(base.copy(count = 0)).all { it == 0 })
            assertFalse("$kind count affects the production field", pixels.contentEquals(render(base.copy(count = 2))))
            assertFalse("$kind seed affects the production field", pixels.contentEquals(render(base, drawSeed = seed + 1)))
            val shifted = bounds(render(base.copy(x = base.x + .04f, y = base.y + .03f)))
            assertEquals("$kind x", nativeBounds.left + side * .04f, shifted.left, 1.1f)
            assertEquals("$kind y", nativeBounds.top + side * .03f, shifted.top, 1.1f)
            assertArrayEquals("$kind frozen time remains deterministic", pixels, render(base, seconds = 5.0))
            assertFalse("$kind animated motion must advance", pixels.contentEquals(render(base, frozen.copy(enabled = true), 1.0)))
        }
    }

    @Test fun every_new_shape_crosses_center_and_full_exit_boundaries_without_teleporting_visible_ink() {
        for (kind in kinds) for (radius in listOf(24f, 96f)) for (direction in listOf(0f, 90f, 180f, 270f)) {
            val moving = frozen.copy(enabled = true, directionDegrees = direction)
            val base = layer(kind, radius)
            val extent = MotifRenderer.outerExtentPx(kind, radius)
            for (distance in listOf(.5, .5 + extent / side)) {
                val seconds = distance / .1 // The production generic motif travel rate.
                val before = render(base, moving, seconds - .00005)
                val after = render(base, moving, seconds + .00005)
                val changedAlpha = before.indices.sumOf { abs((before[it] ushr 24) - (after[it] ushr 24)).toDouble() / 255 }
                assertTrue("$kind radius=$radius direction=$direction boundary=$distance visibly teleported $changedAlpha pixels", changedAlpha < 18)
            }
        }
    }
}
