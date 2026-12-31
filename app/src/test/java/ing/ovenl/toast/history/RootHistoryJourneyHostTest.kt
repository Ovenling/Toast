package ing.ovenl.toast.history

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.*
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import java.io.File
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Production root/native host integration, using synthetic repositories and content. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RootHistoryJourneyHostTest {
    @get:Rule val compose = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val row = historyEntry("1", " 00427\n\nAda ", 1736094600000, ThemeSnapshot(seed = 427, layout = LayoutPreferences(paddingDp = 23)))
    private val repository = HistoryTestRepository(listOf(row, historyEntry("2", "Arrivals", 1736008200000)))
    private val drafts = object: DraftRepository {
        override val draft = MutableStateFlow<Draft?>(null)
        override suspend fun save(draft: Draft) { this.draft.value = draft }
        override suspend fun clear() { draft.value = null }
    }
    private val prefs = object: PreferencesRepository {
        override val preferences = MutableStateFlow(Preferences(historyNoticeSeen = true))
        override suspend fun update(transform: (Preferences) -> Preferences) { preferences.value = transform(preferences.value) }
    }
    private val navigation = ToastNavigationState()
    private lateinit var editor: EditorViewModel
    private lateinit var history: HistoryViewModel
    private lateinit var activity: ComponentActivity
    private lateinit var view: android.view.View
    @Before fun setup() {
        editor = EditorViewModel(drafts, prefs, repository, AndroidTextBoundaries(), scope)
        history = HistoryViewModel(repository, { editor.onAction(EditorAction.Restore(it)); navigation.openEditor() }, scope)
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            activity = LocalActivity.current as ComponentActivity; view = LocalView.current
            ToastApp(InputPolicy(), AndroidTextBoundaries(), navigation, editor = editor, history = history)
        } }
    }
    @After fun stop() { scope.cancel() }
    private fun openHistory() { compose.onNodeWithTag("open-history").performScrollTo().performClick(); compose.onNodeWithTag("history-root").assertExists() }
    @Test fun restore_full_snapshot_returns_to_editor_and_preserves_replace_guard_without_history_write() {
        val before = TextFieldValue("My draft", TextRange(3, 5)); compose.runOnIdle { editor.onAction(EditorAction.Edit(before)) }
        openHistory(); compose.onNodeWithTag("history-restore-1").performScrollTo().performClick()
        compose.onNodeWithText("Replace your current message?").assertIsDisplayed()
        compose.onNodeWithText("Keep editing").performClick(); assertEquals(before, editor.state.value.value)
        openHistory(); compose.onNodeWithTag("history-restore-1").performScrollTo().performClick()
        compose.onNodeWithText("Replace").performClick()
        assertEquals(row.sign.message, editor.state.value.value.text); assertEquals(row.sign.theme, editor.state.value.draft.theme)
        assertEquals(0, repository.showCalls); assertEquals(1, repository.active.value.first { it.id == "1" }.useCount)
        assertEquals(Destination.Editor, navigation.destination)
    }
    @Test fun deletion_and_clear_leave_complete_draft_preferences_and_display_session_unchanged() {
        val value = TextFieldValue("Café", TextRange(5), TextRange(3, 5)); compose.runOnIdle { editor.onAction(EditorAction.Edit(value)) }
        val original = editor.state.value.draft; val preferences = prefs.preferences.value
        openHistory(); screenshot("history-dark.png")
        compose.onNodeWithTag("history-delete-1").performScrollTo().performClick()
        compose.onNodeWithText("Message deleted").assertIsDisplayed(); compose.onNodeWithText("Undo").performClick()
        compose.onNodeWithTag("clear-history-button").performClick(); compose.onNodeWithText("Cancel").performClick()
        assertEquals(0, repository.clearCalls)
        compose.onNodeWithTag("clear-history-button").performClick(); screenshotDialog("clear-history-dark.png")
        compose.onNodeWithTag("clear-history-confirm").performClick()
        compose.onNodeWithText("History cleared").assertIsDisplayed()
        assertEquals(original, editor.state.value.draft); assertEquals(value, editor.state.value.value)
        assertEquals(preferences, prefs.preferences.value); assertNull(editor.state.value.displaySession)
        assertEquals(1, repository.clearCalls)
    }
    @Test fun back_from_modal_cancels_then_back_from_history_returns_to_editor() {
        openHistory(); compose.onNodeWithTag("clear-history-button").performClick()
        compose.runOnIdle { (org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithText("Clear all history?").assertDoesNotExist(); assertEquals(0, repository.clearCalls)
        assertEquals(Destination.History, navigation.destination)
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("editor-root").assertExists(); assertEquals(Destination.Editor, navigation.destination)
    }
    @Test fun search_and_new_arrivals_keep_clear_count_live_and_commit_keeps_rows_until_done() {
        repository.clearGate = CompletableDeferred(); openHistory()
        compose.onNodeWithTag("history-search").performTextInput("Ada")
        compose.onNodeWithTag("clear-history-button").performClick()
        compose.onNodeWithText("Delete all 2 saved messages on this device? This can't be undone. Your current message and saved themes will stay.").assertIsDisplayed()
        compose.runOnIdle { repository.active.value += historyEntry("3", "Taxi") }
        compose.onNodeWithText("Delete all 3 saved messages on this device? This can't be undone. Your current message and saved themes will stay.").assertIsDisplayed()
        compose.onNodeWithTag("clear-history-confirm").performClick()
        compose.onNodeWithTag("clear-history-confirm").assertIsNotEnabled().performClick()
        assertEquals(1, repository.clearCalls); assertEquals(3, history.state.value.clearCount)
        assertEquals(listOf("1"), history.state.value.entries.map { it.id })
        compose.runOnIdle { repository.clearGate!!.complete(Unit) }
        compose.onNodeWithText("History cleared").assertIsDisplayed(); assertTrue(history.state.value.entries.isEmpty())
    }
    private fun screenshot(name: String) { compose.runOnIdle { saveBitmap(view.rootView, name) } }
    private fun screenshotDialog(name: String) { compose.runOnIdle { saveBitmap(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, name) } }
    private fun saveBitmap(root: android.view.View, name: String) {
        val bitmap = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(bitmap))
        val file = File("build/reports/native-host/task-6/$name"); file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
    }
}
