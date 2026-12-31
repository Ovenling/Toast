package ing.ovenl.toast.acceptance

import androidx.compose.runtime.MonotonicFrameClock
import ing.ovenl.toast.*
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.themes.*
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
@Config(sdk=[36])
class DisplayActivityInactivityHostTest {
    @Test fun actual_activity_pause_stops_clock_until_actual_resume() = runTest {
        val previous=System.setProperty("robolectric.createActivityContexts","true")
        val activity=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val frames=Channel<Long>(Channel.UNLIMITED)
            val playback=ThemePlayback(ThemeClock { frames.receive() })
            activity.get().navigation.activate(DisplaySession(SignSnapshot("00427",ThemeCatalog.presets.first { it.id == "starfield" }.snapshot),playback=playback))
            activity.get().refreshWindowState()
            val clock=playback.clock
            backgroundScope.launch { clock.frames(flowOf(true),flowOf(false)).collect() }
            runCurrent(); frames.send(100_000_000); runCurrent(); frames.send(140_000_000); runCurrent()
            assertEquals(40_000_000,clock.elapsedNanos); assertTrue(activity.get().displayActive)
            activity.pause().stop(); runCurrent()
            assertFalse(activity.get().displayActive)
            assertEquals(0,activity.get().window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            frames.send(90_000_000_000); runCurrent(); assertEquals(40_000_000,clock.elapsedNanos)
            // Drop the synthetic frame delivered while detached, just as Choreographer does.
            frames.tryReceive()
            activity.start().resume(); runCurrent()
            assertTrue(activity.get().displayActive)
            frames.send(100_000_000_000); runCurrent(); assertEquals(40_000_000,clock.elapsedNanos)
            frames.send(100_040_000_000); runCurrent(); assertEquals(80_000_000,clock.elapsedNanos)
            activity.get().exitDisplay(); runCurrent(); frames.send(101_000_000_000); runCurrent()
            assertEquals(80_000_000,clock.elapsedNanos)
        } finally {
            activity.pause().stop().destroy()
            previous?.let { System.setProperty("robolectric.createActivityContexts",it) } ?: System.clearProperty("robolectric.createActivityContexts")
        }
    }
}
