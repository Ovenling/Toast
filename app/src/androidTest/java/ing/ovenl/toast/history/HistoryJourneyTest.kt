package ing.ovenl.toast.history

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import ing.ovenl.toast.*
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.EditorAction
import ing.ovenl.toast.model.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Compiled only in cloud. Repeat on API 30/current Android, 200% font scale and TalkBack. */
class HistoryJourneyTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private lateinit var history: HistoryRepository
    private lateinit var entry: HistoryEntry
    @Before fun syntheticHistory() {
        history = (compose.activity.application as ToastApplication).repositories.history
        runBlocking {
            history.clear()
            entry = (history.show(SignSnapshot(" 00427\n\nAda ", ThemeSnapshot(seed = 427)), history.generation(), 100) as HistoryWrite.Saved).entry
        }
        compose.waitUntil(15_000) { compose.activity.editor.state.value.hydrated }
        compose.runOnIdle { compose.activity.exitDisplay(); compose.activity.editor.onAction(EditorAction.ClearText) }
        compose.onNodeWithTag("open-history").performScrollTo().performClick()
    }
    @Test fun full_snapshot_restore_does_not_reshow() {
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("history-restore-${entry.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("history-restore-${entry.id}").performClick()
        compose.runOnIdle { assertEquals(entry.sign.message, compose.activity.editor.state.value.value.text); assertEquals(entry.sign.theme, compose.activity.editor.state.value.draft.theme) }
        assertEquals(1, runBlocking { history.observe("").first().single().useCount })
    }
    @Test fun labelled_delete_undo_and_explicit_clear() {
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("history-delete-${entry.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("history-delete-${entry.id}").performClick()
        compose.waitUntil(15_000) { compose.activity.history.state.value.notice == HistoryNotice.Deleted }
        compose.onNodeWithText("Message deleted").assertIsDisplayed()
        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("history-delete-${entry.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("clear-history-button").performClick()
        compose.onNodeWithText("Cancel").assertIsFocused().performClick()
        compose.onNodeWithTag("history-delete-${entry.id}").assertExists()
        compose.onNodeWithTag("clear-history-button").performClick()
        compose.onNodeWithTag("clear-history-confirm").performClick()
        compose.waitUntil(15_000) { compose.activity.history.state.value.notice == HistoryNotice.Cleared }
        compose.onNodeWithText("History cleared").assertIsDisplayed()
        compose.onNodeWithTag("history-delete-${entry.id}").assertDoesNotExist()
    }
    @Test fun restore_requires_explicit_replacement_of_a_changed_draft() {
        val value = androidx.compose.ui.text.input.TextFieldValue("My draft", androidx.compose.ui.text.TextRange(2, 5))
        compose.runOnIdle { compose.activity.editor.onAction(EditorAction.Edit(value)) }
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("history-restore-${entry.id}").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("history-restore-${entry.id}").performClick()
        compose.onNodeWithText("Replace your current message?").assertIsDisplayed()
        compose.onNodeWithText("Keep editing").performClick()
        compose.runOnIdle { assertEquals(value, compose.activity.editor.state.value.value) }
        compose.onNodeWithTag("open-history").performScrollTo().performClick()
        compose.onNodeWithTag("history-restore-${entry.id}").performClick()
        compose.onNodeWithText("Replace").performClick()
        compose.runOnIdle { assertEquals(entry.sign.message, compose.activity.editor.state.value.value.text); assertEquals(entry.sign.theme, compose.activity.editor.state.value.draft.theme) }
    }

}
