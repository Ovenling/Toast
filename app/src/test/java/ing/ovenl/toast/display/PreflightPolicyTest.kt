package ing.ovenl.toast.display

import ing.ovenl.toast.model.Destination
import org.junit.Assert.*
import org.junit.Test

class PreflightPolicyTest {
    @Test fun preparation_locks_final_canvas_without_screen_on() {
        val policy=windowPolicy(Destination.Editor,true,true,false,preparing=true)
        assertEquals(WindowOrientation.Locked,policy.orientation)
        assertFalse(policy.active); assertNull(policy.brightness)
        assertTrue(policy.edgeToEdge); assertTrue(policy.immersive)
    }
    @Test fun background_or_lock_stops_preparation_immersion() {
        for((resumed,interactive) in listOf(false to true,true to false,false to false)) {
            val policy=windowPolicy(Destination.Editor,resumed,interactive,false,preparing=true)
            assertEquals(WindowOrientation.Locked,policy.orientation)
            assertFalse(policy.active); assertFalse(policy.immersive)
        }
    }
    @Test fun leaving_preparation_restores_ordinary_window() {
        val policy=windowPolicy(Destination.Editor,true,true,false,preparing=false)
        assertEquals(WindowOrientation.FullUser,policy.orientation)
        assertFalse(policy.active); assertFalse(policy.edgeToEdge); assertFalse(policy.immersive)
    }
}
