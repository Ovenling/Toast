package ing.ovenl.toast.display

import ing.ovenl.toast.model.Destination
import org.junit.Assert.*
import org.junit.Test

class WindowPolicyTest {
    @Test fun only_active_display_keeps_screen_on() {
        for (destination in Destination.entries) for (resumed in listOf(false,true))
            for (interactive in listOf(false,true)) for (session in listOf(false,true)) {
                val policy=windowPolicy(destination,resumed,interactive,session)
                val expected=destination==Destination.Display && resumed && interactive && session
                assertEquals("$destination resumed=$resumed interactive=$interactive session=$session",expected,policy.active)
                assertEquals(if(expected) 1f else null,policy.brightness)
            }
    }
    @Test fun ordinary_ui_restores_full_user() {
        assertEquals(WindowOrientation.Locked,windowPolicy(Destination.Display,true,true,true).orientation)
        for(destination in Destination.entries.filter { it!=Destination.Display }) {
            val policy=windowPolicy(destination,true,true,true)
            assertEquals(WindowOrientation.FullUser,policy.orientation)
            assertFalse(policy.active)
        }
        assertEquals(WindowOrientation.FullUser,windowPolicy(Destination.Display,true,true,false).orientation)
    }
    @Test fun inactive_session_retains_display_orientation_until_exit() {
        for(resumed in listOf(false,true)) for(interactive in listOf(false,true))
            assertEquals(WindowOrientation.Locked,windowPolicy(Destination.Display,resumed,interactive,true).orientation)
    }
    @Test fun fullscreen_preparation_holds_the_window_without_enabling_display_power_overrides() {
        for(resumed in listOf(false,true)) for(interactive in listOf(false,true)) {
            val policy=windowPolicy(Destination.Editor,resumed,interactive,false,preparing=true)
            assertEquals(WindowOrientation.Locked,policy.orientation)
            assertTrue(policy.edgeToEdge)
            assertFalse(policy.active)
            assertNull(policy.brightness)
        }
        assertEquals(WindowOrientation.FullUser,windowPolicy(Destination.Editor,true,true,false,preparing=false).orientation)
    }
    @Test fun configuration_disposal_does_not_bounce_a_live_display_to_full_user() {
        assertNull(orientationAfterDisposal(true,true))
        assertEquals(WindowOrientation.FullUser,orientationAfterDisposal(false,true))
        assertEquals(WindowOrientation.FullUser,orientationAfterDisposal(true,false))
        assertEquals(WindowOrientation.FullUser,orientationAfterDisposal(false,false))
    }
    @Test fun control_timeout_respects_accessibility() {
        assertEquals(3000L,controlsTimeoutMillis(false,false,0))
        assertEquals(12000L,controlsTimeoutMillis(false,false,12000))
        assertNull(controlsTimeoutMillis(true,false,0))
        assertNull(controlsTimeoutMillis(false,true,0))
    }
}
