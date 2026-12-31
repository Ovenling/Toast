package ing.ovenl.toast.text

import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class BinaryCandidateSearchTest {
    private data class Measured(val size: Float, val serial: Int)

    @Test fun ordinary_fit_has_logarithmic_measurements_and_one_verification() {
        var measurements = 0
        var verifications = 0
        val result = CandidateSearch.nearLargest(512f, { size ->
            measurements++
            size.takeIf { it <= 48f }
        }, { _, value -> verifications++; value })

        println("binary_default_measurements=$measurements; verifications=$verifications; selectedSp=${result?.first}")
        assertEquals(48f, result?.first)
        assertTrue("Expected at most 13 measurements, got $measurements", measurements <= 13)
        assertEquals(1, verifications)
    }

    @Test fun fitting_ceiling_returns_after_one_measurement() {
        val tried = mutableListOf<Float>()
        val result = CandidateSearch.candidate(24.49f) { size -> tried.add(size); size }
        assertEquals(24.25f, result?.first)
        assertEquals(listOf(24.25f), tried)
    }

    @Test fun ceilings_above_default_are_preserved() {
        assertEquals(700f, CandidateSearch.candidate(700f) { it }?.first)
    }

    @Test fun binary_search_uses_quarter_sp_grid_inside_the_requested_interval() {
        val tried = mutableListOf<Float>()
        val result = CandidateSearch.candidate(24.49f) { size ->
            tried.add(size)
            size.takeIf { it <= 20.3f }
        }
        assertEquals(20.25f, result?.first)
        assertTrue(tried.all { it >= 8f && it <= 24.49f && it * 4 == (it * 4).toInt().toFloat() })
    }

    @Test fun eight_sp_floor_is_inclusive_without_duplicate_probe() {
        val tried = mutableListOf<Float>()
        assertEquals(8f, CandidateSearch.candidate(8.24f) { tried.add(it); it }?.first)
        assertEquals(listOf(8f), tried)
        tried.clear()
        assertNull(CandidateSearch.candidate<Float>(8f) { tried.add(it); null })
        assertEquals(listOf(8f), tried)
    }

    @Test fun invalid_ceilings_do_not_measure_or_verify() {
        val invalid = listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -1f, 0f, 7.99f)
        invalid.forEach { ceiling ->
            assertNull(CandidateSearch.candidate<Float>(ceiling) { fail("Measured invalid ceiling $ceiling"); null })
            assertNull(CandidateSearch.nearLargest<Float>(ceiling,
                { fail("Measured invalid ceiling $ceiling"); null },
                { _, _ -> fail("Verified invalid ceiling $ceiling"); null }))
        }
    }

    @Test fun unsuccessful_proposal_does_not_exhaust_the_default_range() {
        var measurements = 0
        assertNull(CandidateSearch.candidate<Float>(512f) { measurements++; null })
        assertTrue("Expected at most 13 measurements, got $measurements", measurements <= 13)
    }

    @Test fun huge_finite_ceiling_cannot_overflow_binary_bounds() {
        val tried = mutableListOf<Float>()
        val result = CandidateSearch.candidate(Float.MAX_VALUE) { size ->
            tried.add(size)
            size.takeIf { it <= 16f }
        }
        assertEquals(16f, result?.first)
        assertTrue(tried.size <= 32)
        assertTrue(tried.all { it.isFinite() && it >= 8f && it <= Float.MAX_VALUE })
    }

    @Test fun highest_integer_grid_ceiling_has_a_bounded_direct_probe() {
        var measurements = 0
        val result = CandidateSearch.candidate(Float.MAX_VALUE) { measurements++; it }
        assertEquals((Int.MAX_VALUE - 1) / 4f, result?.first)
        assertEquals(1, measurements)
    }

    @Test fun measured_object_passes_unchanged_to_verification_without_remeasurement() {
        var serial = 0
        val measured = mutableMapOf<Float, Measured>()
        val measurements = mutableMapOf<Float, Int>()
        var verified: Measured? = null
        val result = CandidateSearch.nearLargest(512f, { size ->
            measurements[size] = (measurements[size] ?: 0) + 1
            Measured(size, ++serial).takeIf { size <= 48f }?.also { measured[size] = it }
        }, { size, value ->
            assertSame(measured[size], value)
            verified = value
            value
        })
        assertNotNull(verified)
        assertSame(verified, result?.second)
        assertEquals(1, measurements[result!!.first])
    }

    @Test fun nonmonotone_proposal_is_verified_even_when_it_misses_a_larger_island() {
        val verified = mutableListOf<Float>()
        val result = CandidateSearch.nearLargest(32f, { size ->
            size.takeIf { it <= 12f || it in 20f..22f }
        }, { size, value -> verified.add(size); value.takeIf { size <= 12f || size in 20f..22f } })

        assertNotNull(result)
        assertTrue(result!!.first <= 12f || result.first in 20f..22f)
        assertEquals(listOf(result.first), verified)
    }

    @Test fun failed_proposal_verification_falls_back_to_largest_verified_fit() {
        val verified = mutableListOf<Float>()
        val result = CandidateSearch.nearLargest(24f, { size -> size.takeIf { it <= 20f } },
            { size, value -> verified.add(size); value.takeIf { size <= 19.5f } })

        assertEquals(20f, verified.first())
        assertEquals(19.5f, result?.first)
    }

    @Test fun missing_binary_proposal_falls_back_to_an_isolated_admissible_island() {
        val result = CandidateSearch.nearLargest(32f,
            { size -> size.takeIf { it in 20f..22f } },
            { _, value -> value })
        assertEquals(22f, result?.first)
    }

    @Test fun fallback_can_report_that_no_verified_fit_exists() {
        val result = CandidateSearch.nearLargest(10f, { it }, { _, _ -> null })
        assertNull(result)
    }

    @Test fun measurement_cancellation_propagates_unchanged() {
        val cancelled = CancellationException("measurement cancelled")
        try {
            CandidateSearch.candidate<Float>(512f) { throw cancelled }
            fail("Cancellation must propagate")
        } catch (failure: CancellationException) {
            assertSame(cancelled, failure)
        }
    }

    @Test fun verification_cancellation_propagates_without_starting_fallback() {
        var measurements = 0
        val cancelled = CancellationException("verification cancelled")
        try {
            CandidateSearch.nearLargest(512f, { measurements++; it }, { _, _ -> throw cancelled })
            fail("Cancellation must propagate")
        } catch (failure: CancellationException) {
            assertSame(cancelled, failure)
        }
        assertEquals(1, measurements)
    }
}
