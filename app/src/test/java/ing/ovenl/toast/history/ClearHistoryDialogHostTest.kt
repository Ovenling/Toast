package ing.ovenl.toast.history

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.data.StorageError
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Synthetic native host UI only; real TalkBack/keyboard/window behavior stays a device gate. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ClearHistoryDialogHostTest {
    @get:Rule val compose = createComposeRule()
    @Test fun exact_copy_live_all_record_count_and_cancel_focus_each_open() {
        var visible by mutableStateOf(true); var count by mutableIntStateOf(2); var confirmed = 0
        compose.setContent { MaterialTheme { if (visible) ClearHistoryDialog(count, false, null, { visible = false }, { confirmed++ }) } }
        compose.onNodeWithText("Clear all history?").assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.Heading, Unit))
        compose.onNodeWithText("Delete all 2 saved messages on this device? This can't be undone. Your current message and saved themes will stay.").assertIsDisplayed()
        pumpDialogFocus()
        compose.onNodeWithText("Cancel").assertIsFocused().performClick(); assertEquals(0, confirmed)
        compose.runOnIdle { count = 1; visible = true }
        compose.onNodeWithText("Delete all 1 saved message on this device? This can't be undone. Your current message and saved themes will stay.").assertIsDisplayed()
        pumpDialogFocus()
        compose.onNodeWithText("Cancel").assertIsFocused()
        compose.onNodeWithText("Clear history").assertIsNotFocused().performClick(); assertEquals(1, confirmed)
    }
    @Test fun back_is_cancel_and_never_confirm() {
        var cancelled = 0; var confirmed = 0
        compose.setContent { MaterialTheme { ClearHistoryDialog(2, false, null, { cancelled++ }, { confirmed++ }) } }
        compose.runOnIdle { (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        assertEquals(1, cancelled); assertEquals(0, confirmed)
    }
    @Test fun in_flight_disables_repeat_confirm_and_dismiss_and_error_allows_retry_cancel() {
        var pending by mutableStateOf(true); var error by mutableStateOf<StorageError?>(null); var confirmed = 0; var cancelled = 0
        compose.setContent { MaterialTheme { ClearHistoryDialog(3, pending, error, { cancelled++ }, { confirmed++ }) } }
        compose.onNodeWithText("Clear history").assertIsNotEnabled().performClick()
        compose.onNodeWithText("Cancel").assertIsNotEnabled().performClick(); assertEquals(0, confirmed); assertEquals(0, cancelled)
        compose.runOnIdle { pending = false; error = StorageError.WriteFailure }
        compose.onNodeWithText("Clear all history?").assertIsDisplayed()
        compose.onNodeWithText("Your history couldn't be cleared. Your saved messages are still here. Try again or cancel.").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertIsEnabled().performClick(); assertEquals(1, confirmed)
        compose.onNodeWithText("Cancel").assertIsEnabled().performClick(); assertEquals(1, cancelled)
    }
    private fun pumpDialogFocus() {
        compose.runOnIdle {
            val view = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
            view.dispatchWindowFocusChanged(true)
        }
    }
    @Test fun modal_actions_remain_reachable_at_200_percent() {
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        compose.setContent { MaterialTheme { ClearHistoryDialog(500, false, null, {}, {}) } }
        pumpDialogFocus()
        compose.onNodeWithText("Cancel").assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText("Clear history").assertIsDisplayed()
        compose.onNodeWithText("Cancel").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { action ->
            val result = mutableListOf<androidx.compose.ui.text.TextLayoutResult>(); action(result)
            assertEquals(2f, result.single().layoutInput.density.fontScale)
        }
        compose.runOnIdle {
            val root = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
            val bitmap = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bitmap))
            val file = java.io.File("build/reports/native-host/task-6/clear-history-200-percent.png"); file.parentFile!!.mkdirs()
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
        }
    }
    @Test fun traversal_orders_cancel_before_destructive_confirmation() {
        compose.setContent { MaterialTheme { ClearHistoryDialog(2, false, null, {}, {}) } }
        compose.onNodeWithText("Cancel").assert(SemanticsMatcher.expectValue(SemanticsProperties.TraversalIndex, 1f))
        compose.onNodeWithTag("clear-history-confirm").assert(SemanticsMatcher.expectValue(SemanticsProperties.TraversalIndex, 2f))
    }
}
