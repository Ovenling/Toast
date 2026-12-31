package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import ing.ovenl.toast.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs
import java.io.File

/** Production Canvas pixels for the additive catalogue geometry; no mocked drawing calls. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExpandedPatternRendererHostTest {
    private val kinds = listOf("grid", "weave", "brackets", "truchet", "circuits", "rosettes", "runway", "rain")
    private val background = 0xFF071520L
    private val width = 360
    private val height = 240
    private val bounds = Rect(0f, 0f, width.toFloat(), height.toFloat())
    private fun pattern(kind: String) = LayerSpec.Pattern(kind, listOf(0xFFB7CFD6L, 0xFF679DACL, 0xFFCCA365L), .65f, 1f, 0f, .3f)
    private fun theme(kind: String, motion: MotionSpec = MotionSpec()) = ThemeSnapshot(seed = 53,
        layers = listOf(LayerSpec.Solid(background, 1f), pattern(kind)), motion = motion)
    private fun render(theme: ThemeSnapshot, seconds: Double = 0.0, viewport: Rect = bounds, canvasWidth: Int = width, canvasHeight: Int = height): IntArray {
        val bitmap = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
        return try {
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(canvasWidth.toFloat(), canvasHeight.toFloat())) {
                ThemeRenderer.draw(this, theme, viewport, (seconds * 1_000_000_000).toLong())
            }
            IntArray(canvasWidth * canvasHeight).also { bitmap.getPixels(it, 0, canvasWidth, 0, 0, canvasWidth, canvasHeight) }
        } finally { bitmap.recycle() }
    }
    private fun difference(a: IntArray, b: IntArray): Double {
        var total = 0L
        for (i in a.indices) for (shift in listOf(0, 8, 16)) total += abs(((a[i] ushr shift) and 255) - ((b[i] ushr shift) and 255))
        return total.toDouble() / (a.size * 3)
    }
    private fun changedLayer(theme: ThemeSnapshot, layer: LayerSpec.Pattern) = theme.copy(layers = listOf(theme.layers.first(), layer))

    @Test fun eight_new_kinds_paint_deterministic_distinct_geometry_above_an_opaque_base() {
        val results = kinds.associateWith { kind ->
            val original = theme(kind)
            val pixels = render(original)
            assertTrue("$kind must produce visible geometry", pixels.count { it != background.toInt() } > width * height / 100)
            assertTrue("$kind keeps its opaque base", pixels.all { it ushr 24 == 255 })
            assertArrayEquals("$kind is deterministic", pixels, render(original))
            assertTrue("$kind responds to the seed", difference(pixels, render(original.copy(seed = 981))) > .01)
            val image = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
            try {
                File("build/reports/native-host/expanded-patterns/$kind.png").apply { parentFile!!.mkdirs() }
                    .outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally { image.recycle() }
            pixels
        }
        for (a in kinds.indices) for (b in a + 1 until kinds.size)
            assertTrue("${kinds[a]} and ${kinds[b]} need different geometry", difference(results.getValue(kinds[a]), results.getValue(kinds[b])) > .1)
    }

    @Test fun every_exposed_pattern_control_changes_actual_geometry_or_paint() {
        for (kind in kinds) {
            val original = theme(kind)
            val layer = pattern(kind)
            val pixels = render(original)
            val variants = mapOf("density" to layer.copy(density = .15f), "scale" to layer.copy(scale = .4f),
                "angle" to layer.copy(angleDegrees = 31f), "softness" to layer.copy(softness = .9f),
                "colors" to layer.copy(colors = listOf(0xFFE569ADL)))
            for ((control, changed) in variants)
                assertTrue("$kind $control has no visible effect", difference(pixels, render(changedLayer(original, changed))) > .01)
        }
    }

    @Test fun every_admitted_palette_slot_changes_visible_pixels_for_every_new_kind() {
        val colors = listOf(0xFF92B8C6L, 0xFFB4B98CL, 0xFFBD91A8L, 0xFF6AA49CL, 0xFFB99568L)
        val inert = mutableListOf<String>()
        for (kind in kinds) {
            val layer = pattern(kind).copy(colors = colors)
            val original = changedLayer(theme(kind), layer)
            val pixels = render(original)
            for (slot in colors.indices) {
                val changed = colors.toMutableList().apply { this[slot] = 0xFFED376AL }
                if (difference(pixels, render(changedLayer(original, layer.copy(colors = changed)))) <= .001)
                    inert += "$kind palette slot ${slot + 1}"
            }
        }
        assertTrue("Admitted color controls must affect visible geometry: $inert", inert.isEmpty())
    }

    @Test fun motion_controls_freeze_scale_time_and_change_direction_density_and_intensity() {
        for (kind in kinds) {
            val original = theme(kind, MotionSpec(true, .5f, .8f, .7f, 37f))
            val pixels = render(original, 2.0)
            assertTrue("$kind moves", difference(render(original), pixels) > .05)
            assertArrayEquals("$kind speed is proportional", pixels, render(original.copy(motion = original.motion.copy(speed = 1f)), 1.0))
            for (motion in listOf(original.motion.copy(enabled = false), original.motion.copy(intensity = 0f))) {
                val frozen = original.copy(motion = motion)
                assertArrayEquals("$kind stationary", render(frozen), render(frozen, 91.0))
            }
            for ((control, motion) in mapOf("density" to original.motion.copy(density = .2f),
                "direction" to original.motion.copy(directionDegrees = 127f), "intensity" to original.motion.copy(intensity = .3f)))
                assertTrue("$kind motion $control has no effect", difference(pixels, render(original.copy(motion = motion), 2.0)) > .01)
            assertTrue("$kind zero particle density leaves just the base",
                render(original.copy(motion = original.motion.copy(density = 0f)), 2.0).all { it == background.toInt() })
        }
    }

    @Test fun off_origin_rotated_viewports_keep_geometry_local_and_never_paint_outside_the_clip() {
        val dx = 29; val dy = 17
        val canvasWidth = width + dx * 2; val canvasHeight = height + dy * 2
        val viewport = Rect(dx.toFloat(), dy.toFloat(), (dx + width).toFloat(), (dy + height).toFloat())
        for (kind in kinds) {
            val original = changedLayer(theme(kind), pattern(kind).copy(angleDegrees = 37f))
            val local = render(original)
            val shifted = render(original, viewport = viewport, canvasWidth = canvasWidth, canvasHeight = canvasHeight)
            val cropped = IntArray(width * height) { i -> shifted[(i / width + dy) * canvasWidth + i % width + dx] }
            assertTrue("$kind must translate with its viewport", difference(local, cropped) < .08)
            for (y in 0 until canvasHeight) for (x in 0 until canvasWidth)
                if (x !in dx until dx + width || y !in dy until dy + height)
                    assertEquals("$kind leaked at $x,$y", 0, shifted[y * canvasWidth + x])
        }
    }

    @Test fun whole_fields_are_continuous_at_early_and_long_running_cycle_boundaries() {
        for (kind in kinds) {
            val original = theme(kind, MotionSpec(true, .5f, 1f, .7f, 73f))
            val period = 9.0 / (.5f.toDouble() * .7f.toDouble())
            for (cycle in listOf(1, 1000, 100000)) {
                val boundary = period * cycle
                val delta = difference(render(original, boundary - .001), render(original, boundary + .001))
                assertTrue("$kind teleports at cycle $cycle: $delta", delta < .5)
            }
            assertTrue("$kind completes a continuous cycle", difference(render(original), render(original, period)) < .03)
        }
    }

    @Test fun dense_moving_layers_share_the_existing_whole_frame_budget() {
        for (kind in kinds) {
            val layer = pattern(kind).copy(density = 1f, scale = .1f)
            val original = changedLayer(theme(kind, MotionSpec(true, .5f, 1f, .7f, 20f)), layer)
            val repeated = original.copy(layers = listOf(original.layers.first()) + List(7) { layer })
            assertArrayEquals("$kind must exhaust the 80-unit moving budget once", render(original, 2.0), render(repeated, 2.0))
        }
    }
}
