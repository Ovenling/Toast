package ing.ovenl.toast.themes

import ing.ovenl.toast.DisplaySession
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.model.SignSnapshot
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThemeSessionRetentionHostTest {
    @Test fun live_display_clock_is_retained_through_activity_rotation_and_session_copy() = runTest {
        val beforeMode = System.setProperty("robolectric.createActivityContexts", "true")
        val context = androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        org.robolectric.Shadows.shadowOf(context.getSystemService(android.hardware.SensorManager::class.java))
            .addSensor(org.robolectric.shadows.ShadowSensor.newInstance(android.hardware.Sensor.TYPE_ACCELEROMETER))
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val source = Channel<Long>(Channel.UNLIMITED)
            val playback = ThemePlayback(ThemeClock { source.receive() })
            val navigation = controller.get().navigation
            val session = DisplaySession(SignSnapshot("00427",ThemeCatalog.presets.first { it.id == "starfield" }.snapshot),id=51,playback=playback)
            navigation.activate(session); controller.get().refreshWindowState()
            backgroundScope.launch { playback.clock.frames(flowOf(true),androidx.compose.runtime.snapshotFlow { navigation.session?.motionPaused ?: true }).collect() }
            runCurrent(); source.send(100_000_000); runCurrent(); source.send(140_000_000); runCurrent()
            assertEquals(40_000_000,playback.clock.elapsedNanos)
            navigation.setMotionPaused(true)
            controller.recreate()
            assertSame(navigation,controller.get().navigation)
            assertSame(playback,controller.get().navigation.session!!.playback)
            assertTrue(controller.get().navigation.session!!.motionPaused)
            navigation.setMotionPaused(false); runCurrent()
            source.send(90_000_000_000); runCurrent()
            assertEquals(40_000_000,playback.clock.elapsedNanos)
            navigation.exitDisplay()
            val newSession = DisplaySession(session.sign,id=52)
            navigation.activate(newSession)
            assertNotSame(playback,newSession.playback); assertEquals(0L,newSession.playback.clock.elapsedNanos)
        } finally {
            controller.pause().stop().destroy()
            beforeMode?.let { System.setProperty("robolectric.createActivityContexts",it) } ?: System.clearProperty("robolectric.createActivityContexts")
        }
    }
}
