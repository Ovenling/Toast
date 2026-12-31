package ing.ovenl.toast.text

import org.junit.Assert.*
import org.junit.Test

class WrappingPolicyTest {
    @Test fun normal_pass_does_not_admit_emergency_letter_breaks() {
        val normal=setOf(0,5)
        val emergency=setOf(1,2,3,4)
        assertEquals(normal,WrappingPolicy.allowedEnds(normal,emergency,WrappingPass.Normal))
        assertEquals(normal+emergency,WrappingPolicy.allowedEnds(normal,emergency,WrappingPass.Emergency))
    }
    @Test fun a_smaller_normal_fit_wins_before_any_larger_emergency_fit() {
        var normalMeasurements=0
        var emergencyMeasurements=0
        val result=WrappingPolicy.firstAdmissible(
            normal={ CandidateSearch.largest(32f,{ size -> normalMeasurements++; size.takeIf { it<=12f } },{ _,value -> value }) },
            emergency={ CandidateSearch.largest(32f,{ size -> emergencyMeasurements++; size.takeIf { it<=22f } },{ _,value -> value }) },
        )
        println("normal_first_measurements=$normalMeasurements; emergency_measurements=$emergencyMeasurements")
        assertEquals(12f,result?.first)
        assertEquals(81,normalMeasurements)
        assertEquals(0,emergencyMeasurements)
    }
    @Test fun emergency_is_only_attempted_after_the_entire_normal_interval_fails() {
        val calls=mutableListOf<String>()
        val result=WrappingPolicy.firstAdmissible(
            normal={ CandidateSearch.largest(9f,{ size -> calls.add("normal:$size"); null as Float? },{ _,value -> value }) },
            emergency={ calls.add("emergency"); 9f to 9f },
        )
        assertEquals(listOf("normal:9.0","normal:8.75","normal:8.5","normal:8.25","normal:8.0","emergency"),calls)
        assertEquals(9f,result?.first)
    }
}
