package ing.ovenl.toast.themes

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.editor.EditorAction
import ing.ovenl.toast.model.Destination
import androidx.compose.runtime.MonotonicFrameClock
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
class ThemeCustomizationRetentionTest {
    private var previous:String?=null
    @Before fun activityContexts() { previous=System.setProperty("robolectric.createActivityContexts","true") }
    @After fun restore() { previous?.let { System.setProperty("robolectric.createActivityContexts",it) } ?: System.clearProperty("robolectric.createActivityContexts") }
    @Test fun activity_recreation_retains_working_copy_navigation_message_and_preview_pause_without_display_window_flags() {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val before=controller.get(); val editor=before.editor; val themes=before.themes
            val value=TextFieldValue("Café",TextRange(5),TextRange(3,5)); editor.onAction(EditorAction.Edit(value))
            themes.begin(editor.state.value.draft.theme); before.navigation.openThemes(); before.navigation.customizeTheme()
            themes.select(ThemeCatalog.presets.first { it.id == "starfield" }.snapshot); themes.set("textColor",ControlValue.Color(0xFFFEDCBA)); themes.pause(true)
            val working=themes.state.value.working; val clock=themes.playback.clock
            controller.recreate(); val after=controller.get()
            assertSame(editor,after.editor); assertSame(themes,after.themes); assertSame(clock,after.themes.playback.clock)
            assertEquals(working,after.themes.state.value.working); assertTrue(after.themes.state.value.paused)
            assertEquals(value,after.editor.state.value.value); assertEquals(Destination.ThemeEditor,after.navigation.destination)
            assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER,after.requestedOrientation)
            assertEquals(0,after.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } finally { controller.pause().stop().destroy() }
    }
    @Test fun theme_preview_lifecycle_signal_skips_a_conflated_background_interval() = runTest {
        val controller=Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity=controller.get(); activity.themes.begin(ThemeCatalog.presets.first { it.id == "starfield" }.snapshot)
            activity.navigation.openThemes(); activity.refreshWindowState()
            val clock=activity.themes.playback.clock
            val frames=Channel<Long>(Channel.UNLIMITED)
            val frameClock=object:MonotonicFrameClock {
                override suspend fun <R> withFrameNanos(onFrame:(Long)->R):R=onFrame(frames.receive())
            }
            backgroundScope.launch(frameClock) { clock.frames(flowOf(true),flowOf(false)).collect() }
            runCurrent(); frames.send(100_000_000); runCurrent(); frames.send(140_000_000); runCurrent()
            assertEquals(40_000_000,clock.elapsedNanos)
            // No scheduler turn between pause and resume: only the synchronous host epoch can exclude this gap.
            controller.pause().stop().start().resume(); activity.refreshWindowState()
            frames.send(90_000_000_000); runCurrent(); assertEquals(40_000_000,clock.elapsedNanos)
            frames.send(90_040_000_000); runCurrent(); assertEquals(80_000_000,clock.elapsedNanos)
        } finally { controller.pause().stop().destroy() }
    }

}
