package ing.ovenl.toast.themes

import androidx.compose.ui.geometry.Offset
import ing.ovenl.toast.model.MotionSpec
import ing.ovenl.toast.themes.renderers.LoopingPatternRenderer
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class LoopingPatternGeometryTest {
    private val motion = MotionSpec(true, .5f, 1f, .5f, 0f)
    @Test fun translation_is_linear_forward_and_repeats_the_complete_palette_period() {
        for (period in 1..5) {
            val cycle = period * 8_000_000_000L
            for (rotation in listOf(0f, 45f, 90f, 315f)) {
                val aligned = motion.copy(directionDegrees = rotation)
                assertEquals(Offset.Zero, LoopingPatternRenderer.translationCells(aligned, cycle, rotation, period))
                assertEquals(Offset(.5f, 0f), LoopingPatternRenderer.translationCells(aligned, 4_000_000_000L, rotation, period))
                assertEquals(Offset.Zero, LoopingPatternRenderer.translationCells(aligned, cycle * 100_000L, rotation, period))
            }
        }
    }
    @Test fun both_sides_of_wrap_differ_only_by_elapsed_distance() {
        val before = LoopingPatternRenderer.translationCells(motion, 15_999_000_000L, 0f, 2)
        val after = LoopingPatternRenderer.translationCells(motion, 16_001_000_000L, 0f, 2)
        assertEquals(.00025f, (after.x - before.x + 2f) % 2f, .0000002f)
        for (direction in listOf(-360f, -180f, -90f, 0f, 37f, 359f, 720f)) {
            val first = LoopingPatternRenderer.translationCells(motion.copy(directionDegrees = direction), Long.MAX_VALUE - 1_000_000L, 17f, 5)
            val later = LoopingPatternRenderer.translationCells(motion.copy(directionDegrees = direction), Long.MAX_VALUE, 17f, 5)
            assertTrue(first.x.isFinite() && first.y.isFinite() && later.x.isFinite() && later.y.isFinite())
            fun circularDelta(a: Float, b: Float): Float = minOf(abs(a - b), 5f - abs(a - b))
            assertTrue("Long-running X precision was lost", circularDelta(first.x, later.x) < .00014f)
            assertTrue("Long-running Y precision was lost", circularDelta(first.y, later.y) < .00014f)
            assertTrue("A millisecond of long-running motion vanished", circularDelta(first.x, later.x) + circularDelta(first.y, later.y) > .0001f)
        }
    }
    @Test fun speed_intensity_pause_and_reverse_have_the_existing_control_semantics() {
        assertEquals(Offset.Zero, LoopingPatternRenderer.translationCells(motion.copy(enabled = false), Long.MAX_VALUE, 0f, 2))
        assertEquals(Offset.Zero, LoopingPatternRenderer.translationCells(motion.copy(intensity = 0f), Long.MAX_VALUE, 0f, 2))
        assertEquals(Offset.Zero, LoopingPatternRenderer.translationCells(motion, -1L, 0f, 2))
        assertEquals(Offset(1.5f, 0f), LoopingPatternRenderer.translationCells(motion.copy(directionDegrees = -180f), 4_000_000_000L, 0f, 2))
        for (speed in listOf(0f, .1f, .5f, 2f, 99f)) {
            val actual = LoopingPatternRenderer.translationCells(motion.copy(speed = speed, intensity = 1f), 1_000_000_000L, 0f, 2)
            assertEquals(.5f * speed.coerceIn(.1f, 2f), actual.x, .000001f)
        }
    }
}
