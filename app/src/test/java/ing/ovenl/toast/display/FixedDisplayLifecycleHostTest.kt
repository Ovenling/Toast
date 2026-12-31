package ing.ovenl.toast.display

import android.app.KeyguardManager
import android.content.pm.ActivityInfo
import android.os.PowerManager
import android.view.WindowManager.LayoutParams.*
import ing.ovenl.toast.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.themes.ThemeCatalog
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import androidx.test.core.app.ApplicationProvider

/** Actual MainActivity lifecycle/window requests; synthetic sessions do not assert Show admission. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FixedDisplayLifecycleHostTest {
    private var previous:String?=null
    @Before fun contexts() {
        previous=System.setProperty("robolectric.createActivityContexts","true")
        val app=ApplicationProvider.getApplicationContext<android.app.Application>()
        val permission="${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION"
        assertTrue(app.packageManager.getPackageInfo(app.packageName,android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().contains(permission))
        // Android grants this app-owned signature permission on installation. The API-30 host does not.
        assertEquals(android.content.pm.PermissionInfo.PROTECTION_SIGNATURE,app.packageManager.getPermissionInfo(permission,0).protection)
        shadowOf(app).grantPermissions(permission)
        val sensors=app.getSystemService(android.hardware.SensorManager::class.java)
        shadowOf(sensors).addSensor(org.robolectric.shadows.ShadowSensor.newInstance(android.hardware.Sensor.TYPE_ACCELEROMETER))
    }
    @After fun cleanup() {previous?.let {System.setProperty("robolectric.createActivityContexts",it)} ?: System.clearProperty("robolectric.createActivityContexts")}
    @Test fun sessions_animation_pause_background_lock_noninteractive_and_recreation_use_fixed_policy() {
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val normal=c.get().window.attributes.screenBrightness
            for(sessionId in 1L..3L) {
                c.get().navigation.activate(DisplaySession(SignSnapshot("00427",ThemeCatalog.classic),id=sessionId))
                c.get().refreshWindowState(); assertBright(c.get())
                c.get().navigation.setMotionPaused(true);c.get().refreshWindowState();assertBright(c.get())
                c.pause().stop();assertNormal(c.get(),normal)
                c.start().resume();assertBright(c.get())
                val keyguard=shadowOf(c.get().getSystemService(KeyguardManager::class.java))
                keyguard.setKeyguardLocked(true);c.get().refreshWindowState();assertNormal(c.get(),normal)
                keyguard.setKeyguardLocked(false);c.get().refreshWindowState();assertBright(c.get())
                val power=shadowOf(c.get().getSystemService(PowerManager::class.java))
                power.turnScreenOn(false);c.get().refreshWindowState();assertNormal(c.get(),normal)
                power.turnScreenOn(true);c.get().refreshWindowState();assertBright(c.get())
                c.recreate();assertEquals("A live synthetic session needs an available orientation sensor",Destination.Display,c.get().navigation.destination);assertBright(c.get())
                c.get().exitDisplay();assertNormal(c.get(),normal)
            }
            c.get().navigation.prepare(42);c.get().refreshWindowState();assertNormal(c.get(),normal)
            c.get().exitDisplay("Synthetic failed Show");assertNormal(c.get(),normal)
            c.get().navigation.openSettings();c.recreate();assertNormal(c.get(),normal)
        } finally {c.pause().stop().destroy()}
    }
    @Test @Config(sdk=[30]) fun api30_capture_and_active_brightness_requests_match_current_api() {
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val normal=c.get().window.attributes.screenBrightness
            assertNormal(c.get(),normal)
            c.get().navigation.activate(DisplaySession(SignSnapshot("00427",ThemeCatalog.classic)));c.get().refreshWindowState()
            assertBright(c.get());c.pause().stop();assertNormal(c.get(),normal)
        } finally {c.destroy()}
    }
    @Test fun fullscreen_preparation_and_display_keep_the_window_locked_until_exit() {
        val c=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val a=c.get()
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_USER,a.requestedOrientation)
            a.navigation.prepare(42);a.refreshWindowState()
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,a.requestedOrientation)
            assertEquals(0,a.window.attributes.flags and FLAG_KEEP_SCREEN_ON)
            a.navigation.activate(DisplaySession(SignSnapshot("00427",ThemeCatalog.classic),id=42));a.refreshWindowState()
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,a.requestedOrientation)
            c.pause().stop()
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,a.requestedOrientation)
            c.start().resume();c.recreate()
            assertEquals(Destination.Display,c.get().navigation.destination)
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,c.get().requestedOrientation)
            c.get().exitDisplay()
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_USER,c.get().requestedOrientation)
            c.get().navigation.prepare(43);c.get().refreshWindowState()
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,c.get().requestedOrientation)
            c.get().exitDisplay("Synthetic cancelled Show")
            assertEquals(ActivityInfo.SCREEN_ORIENTATION_FULL_USER,c.get().requestedOrientation)
        } finally {c.pause().stop().destroy()}
    }
    private fun assertBright(a:MainActivity) {assertEquals(1f,a.window.attributes.screenBrightness);assertTrue(a.window.attributes.flags and FLAG_KEEP_SCREEN_ON!=0);assertEquals(0,a.window.attributes.flags and FLAG_SECURE)}
    private fun assertNormal(a:MainActivity,brightness:Float) {assertEquals(brightness,a.window.attributes.screenBrightness);assertEquals(0,a.window.attributes.flags and FLAG_KEEP_SCREEN_ON);assertEquals(0,a.window.attributes.flags and FLAG_SECURE)}
}
