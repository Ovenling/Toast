package ing.ovenl.toast.text

import org.junit.Assert.*
import org.junit.Test

class CandidateSearchTest {
    @Test fun largest_candidate_uses_quarter_sp_grid_without_exceeding_ceiling() {
        val tried = mutableListOf<Float>()
        val result = CandidateSearch.largest(24.49f, { size -> tried.add(size); if(size <= 20.3f) size else null }, { _, value -> value })
        assertEquals(20.25f, result?.first)
        assertTrue(tried.all { it >= 8f && it <= 24.49f && it * 4 == (it * 4).toInt().toFloat() })
    }
    @Test fun preferred_ceiling_above_default_is_not_silently_capped() {
        val result=CandidateSearch.largest(700f,{ it },{ _,value -> value })
        assertEquals(700f,result?.first)
    }
    @Test fun final_verification_steps_down_after_boundary_failure() {
        val verified = mutableListOf<Float>()
        val result = CandidateSearch.largest(10f, { it }, { size, value -> verified.add(size); if(size <= 9.5f) value else null })
        assertEquals(9.5f, result?.first)
        assertEquals(listOf(10f, 9.75f, 9.5f), verified)
    }
    @Test fun eight_sp_floor_is_inclusive() {
        assertEquals(8f, CandidateSearch.largest(8f, { it }, { _, value -> value })?.first)
        assertNull(CandidateSearch.largest(7.99f, { it }, { _, value -> value }))
        assertNull(CandidateSearch.largest(512f, { _: Float -> null as Float? }, { _, value -> value }))
        assertNull(CandidateSearch.largest(Float.NaN, { it }, { _, value -> value }))
    }
    @Test fun non_monotone_valid_islands_do_not_hide_the_largest_fit() {
        val measured=mutableListOf<Float>()
        val result=CandidateSearch.largest(32f, { size ->
            measured.add(size)
            size.takeIf { it<=12f || it in 20f..22f }
        }, { _,value -> value })
        println("non_monotone_measurements=${measured.size}; selectedSp=${result?.first}; ceilingSp=32")
        assertEquals(22f,result?.first)
        assertEquals(41,measured.size)
    }
    @Test fun exhaustive_default_interval_has_a_known_measurement_count() {
        var measurements=0
        val result=CandidateSearch.largest(512f, { _: Float -> measurements++; null as Float? }, { _,value -> value })
        println("exhausted_default_ceiling_measurements=$measurements; ceilingSp=512; floorSp=8")
        assertNull(result)
        assertEquals(2017,measurements)
    }
    @Test fun newer_revision_wins() {
        val publisher = RevisionPublisher<String>()
        publisher.begin(7) { true }
        publisher.begin(8) { true }
        assertTrue(publisher.publish(8, "eight"))
        assertFalse(publisher.publish(7, "seven"))
        assertFalse(publisher.publish(7, null))
        assertEquals("eight", publisher.visible)
    }
    @Test fun refit_hides_invalid_old_layout_but_retains_a_valid_one() {
        val publisher = RevisionPublisher<String>()
        publisher.begin(1) { true }; publisher.publish(1, "complete")
        publisher.begin(2) { true }
        assertEquals("complete", publisher.visible)
        publisher.begin(3) { false }
        assertNull(publisher.visible)
        assertFalse(publisher.publish(2, "stale"))
    }
}
