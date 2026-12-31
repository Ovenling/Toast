package ing.ovenl.toast.settings

import android.view.WindowManager.LayoutParams.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import ing.ovenl.toast.MainActivity
import ing.ovenl.toast.ToastApplication
import ing.ovenl.toast.editor.EditorAction
import ing.ovenl.toast.themes.ThemeCatalog
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.Assert.*

/** Compile-only in the cloud. Run on a clean synthetic-data test install on API30 and current Android. */
class SettingsJourneyTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Before fun baseline() {
        compose.waitUntil(15_000) { compose.activity.editor.state.value.hydrated && compose.activity.settings.state.value.ready }
        runBlocking { (compose.activity.application as ToastApplication).repositories.preferences.update { it.copy(historyEnabled=true,historyNoticeSeen=true) } }
        compose.runOnIdle { compose.activity.exitDisplay(); compose.activity.navigation.openEditor(); compose.activity.editor.onAction(EditorAction.ClearText) }
    }
    @Test fun settings_changes_cannot_block_capture_and_back_preserves_the_open_message() {
        compose.onNodeWithTag("message-input").performTextReplacement(" 00427 ")
        compose.onNodeWithTag("open-settings").performScrollTo().performClick()
        compose.onNodeWithTag("settings-privacy").assertDoesNotExist()
        compose.waitUntil(10_000) { compose.activity.window.attributes.flags and FLAG_SECURE == 0 }
        runBlocking { (compose.activity.application as ToastApplication).repositories.preferences.update { it.copy(increaseScreenBrightness=false) } }
        compose.waitUntil(10_000) { compose.activity.window.attributes.flags and FLAG_SECURE == 0 }
        compose.onNodeWithContentDescription("Back to editor").performClick()
        compose.onNodeWithTag("message-input").assertTextContains(" 00427 ")
        assertEquals(0,compose.activity.window.attributes.flags and FLAG_KEEP_SCREEN_ON)
    }
    @Test fun new_message_theme_setting_is_removed_and_open_draft_is_preserved() {
        val custom=ThemeCatalog.classic.copy(layout=ThemeCatalog.classic.layout.copy(paddingDp=29),textColor=0xFFFFFF00)
        compose.runOnIdle { compose.activity.editor.onAction(EditorAction.ApplyTheme(custom)) }
        compose.onNodeWithTag("message-input").performTextReplacement("Keep current")
        compose.onNodeWithTag("open-settings").performScrollTo().performClick()
        compose.onNodeWithTag("settings-use-theme").assertDoesNotExist()
        compose.onNodeWithTag("settings-reset-theme").assertDoesNotExist()
        compose.onNodeWithText("New message theme").assertDoesNotExist()
        compose.runOnIdle { assertEquals(custom,compose.activity.editor.state.value.draft.theme); assertEquals("Keep current",compose.activity.editor.state.value.draft.message) }
    }
}
