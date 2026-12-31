package ing.ovenl.toast.history

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Compiled in cloud; run on API 30/current Android with TalkBack and an external keyboard. */
class ClearHistoryDialogTest {
    @get:Rule val compose = createComposeRule()
    @Test fun each_open_starts_on_cancel_and_cancel_back_leave_confirmation_unused() {
        var visible by mutableStateOf(true); var cancelled = 0; var confirmed = 0
        compose.setContent { MaterialTheme {
            if (visible) ClearHistoryDialog(2, false, null, { visible = false; cancelled++ }, { confirmed++ })
        } }
        compose.onNodeWithText("Clear all history?").assertIsDisplayed()
        compose.onNodeWithText("Cancel").assertIsFocused().performClick(); assertEquals(0, confirmed)
        compose.runOnIdle { visible = true }
        compose.onNodeWithText("Cancel").assertIsFocused()
        androidx.test.espresso.Espresso.pressBack()
        compose.runOnIdle { assertEquals(2, cancelled); assertEquals(0, confirmed) }
    }
    @Test fun confirmation_is_explicit_and_repeat_taps_are_disabled() {
        var pending by mutableStateOf(false); var calls = 0
        compose.setContent { MaterialTheme { ClearHistoryDialog(500, pending, null, {}, { calls++; pending = true }) } }
        compose.onNodeWithText("Delete all 500 saved messages on this device? This can't be undone. Your current message and saved themes will stay.").assertIsDisplayed()
        compose.onNodeWithText("Clear history").assertIsNotFocused().performClick()
        compose.onNodeWithText("Clear history").assertIsNotEnabled().performClick()
        compose.runOnIdle { assertEquals(1, calls) }
    }
}
