package ing.ovenl.toast.text

import org.junit.Assert.*
import org.junit.Test

/** Minimum-window admission needs a proof at readable size, not its largest layout. */
class MinimumAdmissionSearchTest {
    @Test fun readable_minimum_proof_avoids_exhaustive_maximization() {
        val measured=mutableListOf<Float>()
        val verified=mutableListOf<Float>()
        val fit=CandidateSearch.supporting(512f,{ size -> measured+=size; size.takeIf { it<=40f } },
            { size,value -> verified+=size; value })
        assertEquals(24f,fit?.first)
        assertEquals(listOf(24f),measured)
        assertEquals(listOf(24f),verified)
    }
    @Test fun small_custom_ceiling_is_respected_without_claiming_readable_size() {
        val measured=mutableListOf<Float>()
        val fit=CandidateSearch.supporting(20.49f,{ size -> measured+=size; size },{ _,value -> value })
        assertEquals(20.25f,fit?.first)
        assertEquals(listOf(20.25f),measured)
    }
    @Test fun failed_probe_returns_a_verified_fit_without_claiming_global_maximum() {
        val fit=CandidateSearch.supporting(32f,{ size -> size.takeIf { it<=12f || it in 28f..30f } },{ _,value -> value })
        assertNotNull(fit)
        assertTrue(fit!!.first<=12f || fit.first in 28f..30f)
    }
    @Test fun failed_ink_probe_falls_back_to_the_exact_largest_verified_fit() {
        val fit=CandidateSearch.supporting(32f,{ it },{ size,value -> value.takeIf { size==29.5f } })
        assertEquals(29.5f,fit?.first)
    }
    @Test fun below_minimum_and_non_finite_ceiling_never_measure() {
        for(ceiling in listOf(7.99f,Float.NaN,Float.POSITIVE_INFINITY)) {
            var measured=false
            assertNull(CandidateSearch.supporting(ceiling,{ measured=true; it },{ _,value -> value }))
            assertFalse(measured)
        }
    }
    @Test fun smaller_than_warning_threshold_uses_bounded_binary_work() {
        var measurements=0
        val fit=CandidateSearch.supporting(512f,{ size -> measurements++; size.takeIf { it<=16f } },{ _,value -> value })
        assertEquals(16f,fit?.first)
        assertTrue("A small-type message must not restart 2,000 measurements: $measurements",measurements<=14)
    }

}
