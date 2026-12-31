package ing.ovenl.toast.text

import org.junit.Assert.*
import org.junit.Test

class RasterProbePlanTest {
    @Test fun overscan_grows_with_tall_combining_clusters() {
        val ordinary=RasterProbePlan.create(200,120,8f,0f,1)!!
        val stacked=RasterProbePlan.create(200,120,8f,0f,4)!!
        assertTrue(stacked.guard>=4*4*8)
        assertTrue(stacked.guard>ordinary.guard)
    }
    @Test fun unprovable_extreme_ink_is_rejected_instead_of_truncating_the_probe() {
        assertNull(RasterProbePlan.create(200,120,8f,0f,64))
    }
    @Test fun invalid_probe_geometry_is_rejected() {
        assertNull(RasterProbePlan.create(200,120,Float.NaN,0f,1))
        assertNull(RasterProbePlan.create(-1,120,8f,0f,1))
        assertNull(RasterProbePlan.create(200,120,8f,-1f,1))
    }
    @Test fun shadow_and_outline_allowance_are_included_in_guard() {
        val result=RasterProbePlan.create(200,120,40f,13f,1)!!
        assertEquals(177,result.guard)
        assertEquals(554,result.width)
        assertEquals(474,result.height)
    }
}
