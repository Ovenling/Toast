package ing.ovenl.toast.themes

import android.os.Looper
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.editor.EditorAction
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** Exercises AndroidUiDispatcher/Choreographer with Robolectric's host looper, without replacing
 * the Compose frame clock. No Compose test rule, root.draw, or manual canvas draw is involved.
 * This host does not deliver real window drawing; clock progress is NOT evidence of invalidation,
 * hardware RenderNode updates, or presented pixels. Those require independent device evidence.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36], qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeWindowClockHostTest {
    @Test fun android_window_clock_advances_and_obeys_lifecycle_without_compose_test_clock() {
        org.robolectric.shadows.ShadowChoreographer.setPaused(true)
        val previous=System.setProperty("robolectric.createActivityContexts","true")
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity=controller.get()
            val looper=shadowOf(Looper.getMainLooper())
            repeat(100) {
                looper.idleFor(Duration.ofMillis(20))
                if(!activity.editor.state.value.hydrated) Thread.sleep(10)
            }
            assertTrue(activity.editor.state.value.hydrated)
            activity.editor.onAction(EditorAction.ApplyTheme(ThemeCatalog.presets.first { it.id=="gradient-flow" }.snapshot))
            repeat(60) { looper.idleFor(Duration.ofMillis(16)) }
            val before=activity.editor.previewPlayback.clock.elapsedNanos
            repeat(120) { looper.idleFor(Duration.ofMillis(16)) }
            val after=activity.editor.previewPlayback.clock.elapsedNanos
            println("WINDOW_CLOCK before=$before after=$after")
            assertTrue("Android window frame clock must advance without test-clock driving",after>before)
            assertFalse(activity.editor.previewPlayback.failed)

            controller.pause().stop()
            val stopped=activity.editor.previewPlayback.clock.elapsedNanos
            repeat(120) { looper.idleFor(Duration.ofMillis(16)) }
            assertEquals("Background lifecycle stops the retained playback clock",stopped,activity.editor.previewPlayback.clock.elapsedNanos)
            controller.start().resume()
            repeat(60) { looper.idleFor(Duration.ofMillis(16)) }
            val resumed=activity.editor.previewPlayback.clock.elapsedNanos
            assertTrue("Resuming the window restarts frame collection",resumed>stopped)
            assertTrue("Background elapsed time must not be added on resume",resumed-stopped<2_000_000_000L)
        } finally {
            controller.pause().stop().destroy()
            previous?.let { System.setProperty("robolectric.createActivityContexts",it) } ?: System.clearProperty("robolectric.createActivityContexts")
        }
    }
}
