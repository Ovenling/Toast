package ing.ovenl.toast.themes

import ing.ovenl.toast.model.MotionSpec
import ing.ovenl.toast.themes.renderers.*
import org.junit.Assert.*
import org.junit.Test

class ThemeGeometryTest {
    @Test fun long_running_phase_and_ambient_translation_do_not_jump_at_wrap_boundaries() {
        val motion = MotionSpec(true,.5f,.6f,.5f,0f)
        val phaseBoundary = (9.0/(.5*.5)*1_000_000_000).toLong()
        val a=MotionRenderer.phase(motion,phaseBoundary-1_000_000)
        val b=MotionRenderer.phase(motion,phaseBoundary+1_000_000)
        assertTrue(kotlin.math.abs(kotlin.math.sin(a)-kotlin.math.sin(b)) + kotlin.math.abs(kotlin.math.cos(a)-kotlin.math.cos(b)) < .002f)
        val travelBoundary=(9.0/(.5*.5)*1000*1_000_000_000).toLong()
        val before=MotionRenderer.ambientTravel(motion,travelBoundary-1_000_000)
        val after=MotionRenderer.ambientTravel(motion,travelBoundary+1_000_000)
        assertTrue((after-before).getDistance() < .001f)
    }
    @Test fun actual_intensity_scaled_phase_wrap_is_continuous_and_zero_intensity_is_stationary() {
        for(speed in listOf(.1f,.37f,2f)) for(intensity in listOf(.25f,.7f,1f)) {
            val motion=MotionSpec(true,speed,.6f,intensity,33f)
            val normalized=ing.ovenl.toast.model.MotionNormalization.normalizeSpeed(speed).toDouble()
            val boundary=(9.0/(normalized*intensity.coerceIn(0f,1f))*1_000_000_000).toLong()
            val before=MotionRenderer.phase(motion,boundary-1_000_000)
            val after=MotionRenderer.phase(motion,boundary+1_000_000)
            assertTrue(before>6.2f); assertTrue(after<.002f)
            assertTrue(kotlin.math.abs(kotlin.math.sin(before)-kotlin.math.sin(after)) + kotlin.math.abs(kotlin.math.cos(before)-kotlin.math.cos(after)) < .005f)
            assertTrue((MotionRenderer.ambientTravel(motion,boundary-1_000_000)-MotionRenderer.ambientTravel(motion,boundary+1_000_000)).getDistance()<.001f)
        }
        val stationary=MotionSpec(true,.37f,.6f,0f,33f)
        for(time in listOf(0L,1_000_000_000L,Long.MAX_VALUE)) {
            assertEquals(0f,MotionRenderer.phase(stationary,time),0f)
            assertEquals(androidx.compose.ui.geometry.Offset.Zero,MotionRenderer.ambientTravel(stationary,time))
            assertEquals(androidx.compose.ui.geometry.Offset.Zero,MotionRenderer.travel(stationary,time))
        }
    }
    @Test fun frame_budgets_cap_multiple_layers_before_work_is_created() {
        val budget = RenderBudget()
        assertEquals(50, budget.motifs(50, true))
        assertEquals(14, budget.motifs(Int.MAX_VALUE, true))
        assertEquals(16, budget.pattern(Int.MAX_VALUE, true))
        assertEquals(0, budget.pattern(1, true)); assertEquals(0, budget.motifs(1, false))
        assertEquals(128, RenderBudget().pattern(Int.MAX_VALUE, false))
    }
    @Test fun bounded_positions_are_deterministic_and_motion_never_exceeds_declared_speed() {
        for (seed in listOf(Long.MIN_VALUE, 1L, 32L, Long.MAX_VALUE)) for (index in 0..79) {
            val point = SeededGeometry.point(seed, index)
            assertEquals(point, SeededGeometry.point(seed, index)); assertTrue(point.x in 0f..1f); assertTrue(point.y in 0f..1f)
            assertTrue(MotionRenderer.wrap(point.x - .9f) in 0f..1f)
        }
        val atBound = MotionRenderer.travel(MotionSpec(true, 2f, 1f, 1f, 0f), 1_000_000_000)
        assertEquals(atBound, MotionRenderer.travel(MotionSpec(true, 900f, 1f, 5f, 0f), 1_000_000_000))
        assertEquals(.20f, atBound.x, .00001f)
    }
    @Test fun padded_particle_period_retains_continuous_reverse_and_diagonal_steps_in_long_sessions() {
        val padding=androidx.compose.ui.geometry.Offset(.17f,.31f)
        val period=androidx.compose.ui.geometry.Offset(1f+2f*padding.x,1f+2f*padding.y)
        for(angle in listOf(45f,135f,225f,315f)) for(index in listOf(0,6)) {
            val motion=MotionSpec(true,1f,1f,1f,angle)
            for(time in listOf(1_000_000_000L,100_000_000_000_000L,4_000_000_000_000_000_000L)) {
                val before=MotionRenderer.travel(motion,time,index,"snow",period)
                val after=MotionRenderer.travel(motion,time+1_000_000L,index,"snow",period)
                for((a,b,margin) in listOf(Triple(before.x,after.x,padding.x),Triple(before.y,after.y,padding.y))) {
                    val start=MotionRenderer.wrap(.42f+a,margin)
                    val end=MotionRenderer.wrap(.42f+b,margin)
                    val delta=kotlin.math.abs(end-start)
                    val wrappedDelta=minOf(delta,1f+2f*margin-delta)
                    assertTrue("angle=$angle time=$time index=$index step=$wrappedDelta",wrappedDelta<.001f)
                    assertTrue(end>=-margin && end<1f+margin)
                }
            }
        }
    }

}
