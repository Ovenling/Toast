package ing.ovenl.toast.history

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.data.UndoToken
import ing.ovenl.toast.model.ThemeSnapshot
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HistoryJourneyHostTest {
    @get:Rule val compose = createComposeRule()
    private fun screen(state: HistoryUiState, restore: (String) -> Unit = {}, delete: (String) -> Unit = {}, undo: () -> Unit = {}, search: (String) -> Unit = {}, clear: () -> Unit = {}) {
        compose.setContent { MaterialTheme { HistoryScreen(state, search, restore, delete, undo, clear, {}, {}, {}, {}, { "Stored theme label" }) } }
    }
    @Test fun empty_and_search_empty_have_different_copy_and_clear_uses_all_count() {
        var state by mutableStateOf(HistoryUiState(loading = false)); var clears = 0
        compose.setContent { MaterialTheme { HistoryScreen(state, {}, {}, {}, {}, { clears++ }, {}, {}, {}, {}) } }
        compose.onNodeWithText("Keeps your 500 most recent signs").assertIsDisplayed()
        compose.onNodeWithText("No saved signs yet").assertIsDisplayed()
        compose.onNodeWithTag("clear-history-button").assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(query = "missing", clearCount = 2) }
        compose.onNodeWithText("No matching signs").assertIsDisplayed()
        compose.onNodeWithTag("clear-history-button").assertIsEnabled().performClick(); assertEquals(1, clears)
    }
    @Test fun labelled_actions_keep_full_text_while_message_is_only_drawn_inside_thumbnail() {
        val row = historyEntry("1", " 00427\n\nAda ", theme = ThemeSnapshot(seed = 427)); val restores = mutableListOf<String>(); val deletes = mutableListOf<String>(); var query = ""
        screen(HistoryUiState(entries = listOf(row), clearCount = 1, loading = false), restores::add, deletes::add, search = { query = it })
        compose.onNodeWithTag("history-search").performTextInput("Ada"); assertEquals("Ada", query)
        compose.onNodeWithTag("history-restore-1").assertHasClickAction().performClick(); assertEquals(listOf("1"), restores)
        compose.onNodeWithContentDescription("Delete saved message:  00427\n\nAda ").assertHasClickAction().performClick(); assertEquals(listOf("1"), deletes)
        compose.onNodeWithText("Stored theme label").assertExists()
        compose.onAllNodesWithText(row.sign.message, useUnmergedTree = true).assertCountEquals(0)
        compose.onNodeWithTag("history-restore-1").assert(hasContentDescription("Restore saved message: ${row.sign.message}"))
        compose.onNodeWithTag("history-thumbnail-1", useUnmergedTree = true).assertExists()
        compose.onNodeWithTag("history-thumbnail-1", useUnmergedTree = true).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.ContentDescription))
    }
    @Test fun deletion_notification_has_live_region_and_explicit_undo() {
        var undos = 0
        screen(HistoryUiState(loading = false, undoToken = UndoToken("1", 0, 8000, 1), notice = HistoryNotice.Deleted), undo = { undos++ })
        compose.onNodeWithText("Message deleted").assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.LiveRegion, androidx.compose.ui.semantics.LiveRegionMode.Polite))
        compose.onNodeWithText("Undo").assertIsDisplayed().performClick(); assertEquals(1, undos)
    }
    @Test fun expiry_and_history_unfavorite_never_leave_removed_or_expired_feedback() {
        val saved = ing.ovenl.toast.favorites.FavoritesUiState(loading = false,
            notice = ing.ovenl.toast.favorites.FavoriteNotice.Removed,
            undoToken = ing.ovenl.toast.data.FavoriteUndoToken("favorite", Long.MAX_VALUE, 1))
        compose.setContent { MaterialTheme { HistoryScreen(HistoryUiState(loading = false,
            notice = HistoryNotice.UndoExpired), {}, {}, {}, {}, {}, {}, {}, {}, {}, favorites = saved) } }
        compose.onNodeWithText("Favorite removed").assertDoesNotExist()
        compose.onNodeWithText("Undo expired").assertDoesNotExist()
        compose.onNodeWithText("Undo").assertDoesNotExist()
    }

    @Test fun restored_deletion_keeps_the_row_without_success_confirmation() {
        val restored = historyEntry("1", "Restored message")
        screen(HistoryUiState(entries = listOf(restored), clearCount = 1, loading = false,
            notice = HistoryNotice.DeletionUndone))
        compose.onNodeWithText("Deletion undone").assertDoesNotExist()
        compose.onNodeWithTag("history-restore-1").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("history-delete-1").assertExists()
        compose.onNodeWithTag("clear-history-button").assertIsEnabled()
    }
    @Test fun large_font_history_keeps_actions_search_and_rows_reachable_and_renders_host_evidence() {
        lateinit var view: android.view.View
        val rows = listOf(historyEntry("1", " 00427\nAda ", 1736094600000), historyEntry("2", "Arrivals", 1736008200000))
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f, 2f)) {
            view = LocalView.current
            MaterialTheme { HistoryScreen(HistoryUiState(entries = rows, clearCount = 2, loading = false), {}, {}, {}, {}, {}, {}, {}, {}, {}) }
        } }
        compose.onNodeWithTag("history-search").assertIsDisplayed()
        compose.onNodeWithTag("clear-history-button").assertIsDisplayed()
        compose.onNodeWithTag("history-delete-1").performScrollTo().assertIsDisplayed()
        compose.runOnIdle {
            val root = view.rootView
            val bitmap = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bitmap))
            val file = File("build/reports/native-host/task-6/history-200-percent.png"); file.parentFile!!.mkdirs()
            file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
        }
    }
    @Test fun failed_read_never_shows_empty_history_as_a_success() {
        screen(HistoryUiState(loading = false, error = ing.ovenl.toast.data.StorageError.ReadFailure))
        compose.onNodeWithText("No saved signs yet").assertDoesNotExist()
        compose.onNodeWithText("History is unavailable for this action. Your saved data has been kept. Try again.").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertIsDisplayed()
    }

}
