package ing.ovenl.toast.settings

import android.view.WindowManager.LayoutParams.*
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.ToastApplication
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
class PrivacyWindowHostTest {
    private var previous:String?=null
    @Before fun context() { previous=System.setProperty("robolectric.createActivityContexts","true") }
    @After fun restore() { previous?.let { System.setProperty("robolectric.createActivityContexts",it) } ?: System.clearProperty("robolectric.createActivityContexts") }
    @Test fun capture_is_allowed_before_content_or_preference_hydration() {
        val activity=Robolectric.buildActivity(MainActivity::class.java).create()
        try { assertEquals(0,activity.get().window.attributes.flags and FLAG_SECURE) }
        finally { activity.destroy() }
    }
    @Test fun settings_changes_do_not_secure_any_activity_or_recreation() {
        val a=Robolectric.buildActivity(MainActivity::class.java).setup()
        val b=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            await { a.get().settings.state.value.ready && b.get().settings.state.value.ready }
            a.get().settings.update { it.copy(increaseScreenBrightness=false) }
            await { a.get().window.attributes.flags and FLAG_SECURE == 0 && b.get().window.attributes.flags and FLAG_SECURE == 0 }
            a.get().navigation.openSettings(); a.recreate()
            assertEquals(ing.ovenl.toast.model.Destination.Settings,a.get().navigation.destination)
            await { a.get().window.attributes.flags and FLAG_SECURE == 0 }
            b.get().settings.update { it.copy(increaseScreenBrightness=true) }
            await { a.get().settings.state.value.preferences.increaseScreenBrightness && b.get().settings.state.value.preferences.increaseScreenBrightness }
            assertEquals(0,a.get().window.attributes.flags and FLAG_SECURE)
            assertEquals(0,b.get().window.attributes.flags and FLAG_SECURE)
            assertEquals(0,a.get().window.attributes.flags and FLAG_KEEP_SCREEN_ON)
        } finally { a.pause().stop().destroy(); b.pause().stop().destroy() }
    }
    @Test fun display_brightness_is_window_only_and_restored_on_every_exit_path() {
        val controller=Robolectric.buildActivity(android.app.Activity::class.java).setup()
        val activity=controller.get()
        activity.window.attributes=activity.window.attributes.apply { screenBrightness=.27f }
        val display=ing.ovenl.toast.display.DisplayWindowController(activity)
        try {
            allowWindowCapture(activity.window)
            display.update(ing.ovenl.toast.model.Destination.Display,true,true,true)
            assertEquals(1f,activity.window.attributes.screenBrightness)
            assertTrue(activity.window.attributes.flags and FLAG_KEEP_SCREEN_ON != 0)
            assertEquals(0,activity.window.attributes.flags and FLAG_SECURE)
            for((resumed,interactive) in listOf(false to true,true to false)) {
                display.update(ing.ovenl.toast.model.Destination.Display,resumed,interactive,true)
                assertEquals(.27f,activity.window.attributes.screenBrightness)
                assertEquals(0,activity.window.attributes.flags and FLAG_KEEP_SCREEN_ON)
            }
            for(route in ing.ovenl.toast.model.Destination.entries.filter { it!=ing.ovenl.toast.model.Destination.Display }) {
                display.update(route,true,true,false)
                assertEquals(.27f,activity.window.attributes.screenBrightness)
                assertEquals(0,activity.window.attributes.flags and FLAG_KEEP_SCREEN_ON)
                assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER,activity.requestedOrientation)
            }
            allowWindowCapture(activity.window); assertEquals(0,activity.window.attributes.flags and FLAG_SECURE)
        } finally { display.close(); controller.pause().stop().destroy() }
    }
    private fun await(condition:()->Boolean) {
        val until=System.nanoTime()+5_000_000_000L
        while(!condition() && System.nanoTime()<until) { org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle(); Thread.sleep(10) }
        assertTrue("Expected preference/window state within five seconds",condition())
    }
}
