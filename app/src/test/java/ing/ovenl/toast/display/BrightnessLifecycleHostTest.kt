package ing.ovenl.toast.display

import android.app.Activity
import android.app.KeyguardManager
import android.content.pm.ActivityInfo
import android.os.Looper
import android.os.PowerManager
import android.view.WindowManager.LayoutParams.*
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.themes.ThemeCatalog
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w400dp-h800dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrightnessLifecycleHostTest {
    private var previous:String?=null
    @Before fun prepareActivityContexts() {
        previous=System.setProperty("robolectric.createActivityContexts","true")
        val app=ApplicationProvider.getApplicationContext<ToastApplication>()
        shadowOf(app).grantPermissions("${app.packageName}.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION")
        val sensors=app.getSystemService(android.hardware.SensorManager::class.java)
        shadowOf(sensors).addSensor(org.robolectric.shadows.ShadowSensor.newInstance(android.hardware.Sensor.TYPE_ACCELEROMETER))
    }
    @After fun restoreActivityContexts() {
        previous?.let {System.setProperty("robolectric.createActivityContexts",it)} ?: System.clearProperty("robolectric.createActivityContexts")
    }

    @Test @Config(sdk=[30,36]) fun disabled_boost_preserves_system_or_prior_window_brightness_and_enabled_boost_restores_it() {
        for(previousBrightness in listOf(BRIGHTNESS_OVERRIDE_NONE,.27f)) {
            val host=Robolectric.buildActivity(Activity::class.java).setup()
            val activity=host.get()
            activity.window.attributes=activity.window.attributes.apply { screenBrightness=previousBrightness }
            val controller=DisplayWindowController(activity)
            try {
                controller.update(Destination.Display,true,true,true,increaseScreenBrightness=false)
                assertEquals(previousBrightness,activity.window.attributes.screenBrightness)
                assertTrue(activity.window.attributes.flags and FLAG_KEEP_SCREEN_ON!=0)
                assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,activity.requestedOrientation)
                controller.update(Destination.Display,true,true,true,increaseScreenBrightness=true)
                assertEquals(1f,activity.window.attributes.screenBrightness)
                controller.update(Destination.Display,true,true,true,increaseScreenBrightness=false)
                assertEquals(previousBrightness,activity.window.attributes.screenBrightness)
                for((resumed,interactive) in listOf(false to true,true to false,false to false)) {
                    controller.update(Destination.Display,resumed,interactive,true,increaseScreenBrightness=true)
                    assertEquals(previousBrightness,activity.window.attributes.screenBrightness)
                    assertEquals(0,activity.window.attributes.flags and FLAG_KEEP_SCREEN_ON)
                }
                controller.update(Destination.Display,true,true,true,increaseScreenBrightness=true)
                controller.update(Destination.Editor,true,true,false,increaseScreenBrightness=true)
                assertEquals(previousBrightness,activity.window.attributes.screenBrightness)
                controller.update(Destination.Display,true,true,true,increaseScreenBrightness=true)
                controller.close()
                assertEquals(previousBrightness,activity.window.attributes.screenBrightness)
            } finally { controller.close(); host.pause().stop().destroy() }
        }
    }

    @Test fun persisted_disabled_choice_survives_background_lock_recreation_and_live_preference_changes() {
        val app=ApplicationProvider.getApplicationContext<ToastApplication>()
        runBlocking { app.repositories.preferences.update { it.copy(increaseScreenBrightness=false) } }
        val host=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            await { host.get().settings.state.value.ready }
            val previousBrightness=host.get().window.attributes.screenBrightness
            host.get().navigation.activate(DisplaySession(SignSnapshot("00427",ThemeCatalog.classic)))
            host.get().refreshWindowState()
            assertActiveWithoutBoost(host.get(),previousBrightness)
            host.pause().stop()
            assertEquals(previousBrightness,host.get().window.attributes.screenBrightness)
            assertEquals(0,host.get().window.attributes.flags and FLAG_KEEP_SCREEN_ON)
            host.start().resume()
            assertActiveWithoutBoost(host.get(),previousBrightness)
            val keyguard=shadowOf(host.get().getSystemService(KeyguardManager::class.java))
            keyguard.setKeyguardLocked(true); host.get().refreshWindowState()
            assertEquals(previousBrightness,host.get().window.attributes.screenBrightness)
            keyguard.setKeyguardLocked(false); host.get().refreshWindowState()
            assertActiveWithoutBoost(host.get(),previousBrightness)
            val power=shadowOf(host.get().getSystemService(PowerManager::class.java))
            power.turnScreenOn(false); host.get().refreshWindowState()
            assertEquals(previousBrightness,host.get().window.attributes.screenBrightness)
            power.turnScreenOn(true); host.get().refreshWindowState()
            host.recreate()
            assertEquals(Destination.Display,host.get().navigation.destination)
            assertActiveWithoutBoost(host.get(),previousBrightness)
            host.get().settings.update { it.copy(increaseScreenBrightness=true) }
            await { host.get().window.attributes.screenBrightness==1f && !host.get().settings.state.value.saving }
            host.get().settings.update { it.copy(increaseScreenBrightness=false) }
            await { host.get().window.attributes.screenBrightness==previousBrightness }
            assertActiveWithoutBoost(host.get(),previousBrightness)
            host.get().exitDisplay()
            assertEquals(previousBrightness,host.get().window.attributes.screenBrightness)
            assertEquals(0,host.get().window.attributes.flags and FLAG_KEEP_SCREEN_ON)
        } finally { host.pause().stop().destroy() }
    }

    private fun assertActiveWithoutBoost(activity:MainActivity,previousBrightness:Float) {
        assertEquals(previousBrightness,activity.window.attributes.screenBrightness)
        assertTrue(activity.window.attributes.flags and FLAG_KEEP_SCREEN_ON!=0)
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED,activity.requestedOrientation)
    }
    private fun await(condition:()->Boolean) {
        val deadline=System.nanoTime()+15_000_000_000L
        while(!condition() && System.nanoTime()<deadline) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10) }
        assertTrue("Expected persisted preference/window state within 15 seconds",condition())
    }
}
