package ing.ovenl.toast.history

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import ing.ovenl.toast.*
import ing.ovenl.toast.editor.EditorAction
import ing.ovenl.toast.model.Destination
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class HistoryActivityRetentionTest {
    private var previous: String? = null
    @Before fun nativeContext() { previous = System.setProperty("robolectric.createActivityContexts", "true") }
    @After fun restoreContext() { previous?.let { System.setProperty("robolectric.createActivityContexts", it) } ?: System.clearProperty("robolectric.createActivityContexts") }
    @Test fun activity_retains_one_history_editor_and_navigation_across_configuration() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val before = controller.get()
            val history = runCatching { before.history }.getOrNull()
            assertNotNull("The composition root must create the retained HistoryViewModel", history)
            val editor = before.editor; val navigation = before.navigation
            val value = TextFieldValue("Café", TextRange(5), TextRange(3, 5))
            editor.onAction(EditorAction.Edit(value)); navigation.openHistory()
            controller.recreate(); val after = controller.get()
            assertSame(history, after.history); assertSame(editor, after.editor); assertSame(navigation, after.navigation)
            assertEquals(Destination.History, after.navigation.destination); assertEquals(value, after.editor.state.value.value)
            assertEquals(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER, after.requestedOrientation)
            assertEquals(0, after.window.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } finally { controller.pause().stop().destroy() }
    }
}
