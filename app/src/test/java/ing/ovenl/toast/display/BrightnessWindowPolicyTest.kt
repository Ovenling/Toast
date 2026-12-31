package ing.ovenl.toast.display

import ing.ovenl.toast.model.Destination
import org.junit.Assert.*
import org.junit.Test

class BrightnessWindowPolicyTest {
    @Test fun brightness_boost_requires_the_setting_and_an_active_fullscreen_session() {
        for(destination in Destination.entries) for(resumed in listOf(false,true))
            for(interactive in listOf(false,true)) for(session in listOf(false,true))
                for(increase in listOf(false,true)) {
                    val policy=windowPolicy(destination,resumed,interactive,session,increaseScreenBrightness=increase)
                    val active=destination==Destination.Display && resumed && interactive && session
                    assertEquals(active,policy.active)
                    assertEquals("$destination resumed=$resumed interactive=$interactive session=$session increase=$increase",
                        if(active && increase) 1f else null,policy.brightness)
                }
    }

    @Test fun disabling_brightness_does_not_change_awake_orientation_edge_to_edge_or_immersive_policy() {
        val enabled=windowPolicy(Destination.Display,true,true,true,increaseScreenBrightness=true)
        val disabled=windowPolicy(Destination.Display,true,true,true,increaseScreenBrightness=false)
        assertEquals(enabled.copy(brightness=null),disabled)
        assertTrue(disabled.active)
        assertEquals(WindowOrientation.Locked,disabled.orientation)
        assertTrue(disabled.edgeToEdge)
        assertTrue(disabled.immersive)
    }

    @Test fun preflight_never_activates_brightness_boost() {
        for(increase in listOf(false,true)) {
            assertNull(windowPolicy(Destination.Editor,true,true,false,preparing=true,increaseScreenBrightness=increase).brightness)
        }
    }
}
