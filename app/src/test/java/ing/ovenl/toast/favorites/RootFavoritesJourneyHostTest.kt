package ing.ovenl.toast.favorites

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import ing.ovenl.toast.*
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.*
import ing.ovenl.toast.history.*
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RootFavoritesJourneyHostTest {
    @get:Rule val compose = createComposeRule()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val historyRepository = HistoryTestRepository(listOf(historyEntry("history", "History sign", 1736094600000)))
    private val favoriteRepository = FavoritesTestRepository()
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
    private lateinit var favorites: FavoritesViewModel
    private lateinit var activity: ComponentActivity
    private lateinit var view: android.view.View
    @Before fun setup() {
        editor = EditorViewModel(drafts, prefs, historyRepository, AndroidTextBoundaries(), scope)
        history = HistoryViewModel(historyRepository, { editor.onAction(EditorAction.Restore(it)); navigation.openEditor() }, scope)
        favorites = FavoritesViewModel(favoriteRepository, { editor.onAction(EditorAction.Restore(it.asHistoryEntry())); navigation.openEditor() }, AndroidTextBoundaries(), scope)
        compose.setContent {
            activity = LocalActivity.current as ComponentActivity; view = LocalView.current
            ToastApp(InputPolicy(), AndroidTextBoundaries(), navigation, editor = editor, history = history, favorites = favorites)
        }
    }
    @After fun stop() { scope.cancel() }
    private fun edit(message: String, seed: Long = 427) = compose.runOnIdle {
        editor.onAction(EditorAction.Edit(TextFieldValue(message, TextRange(2, 4))))
        editor.onAction(EditorAction.ApplyTheme(ThemeSnapshot(seed = seed)))
    }
    private fun openFavorites() { compose.onNodeWithTag("open-favorites").performScrollTo().performClick(); compose.onNodeWithTag("favorites-root").assertExists() }
    @Test fun editor_save_preserves_selection_draft_and_history_and_exact_restore_uses_replace_guard() {
        edit(" 00427\n\nMeet here ")
        val original = editor.state.value.draft; val value = editor.state.value.value
        compose.onNodeWithTag("save-favorite").performScrollTo().performClick()
        compose.onNodeWithTag("save-favorite").assertIsEnabled()
        compose.onNodeWithText("Saved in favorites").assertExists()
        assertEquals(original, editor.state.value.draft); assertEquals(value, editor.state.value.value)
        assertEquals(0, historyRepository.showCalls); assertNull(editor.state.value.displaySession)
        val favorite = favoriteRepository.rows.value.single()
        edit("Changed message", seed = 99)
        compose.onNodeWithTag("save-favorite").performScrollTo().assertIsEnabled()
        openFavorites(); screenshot("favorites-portrait.png")
        compose.onNodeWithTag("favorites-restore-${favorite.id}").performScrollTo().performClick()
        compose.onNodeWithText("Replace your current message?").assertIsDisplayed()
        compose.onNodeWithText("Keep editing").performClick(); assertEquals("Changed message", editor.state.value.value.text)
        openFavorites(); compose.onNodeWithTag("favorites-restore-${favorite.id}").performScrollTo().performClick()
        compose.onNodeWithText("Replace").performClick()
        assertEquals(favorite.sign, SignSnapshot(editor.state.value.value.text, editor.state.value.draft.theme))
        assertEquals(0, historyRepository.showCalls); assertEquals(listOf(favorite), favoriteRepository.rows.value)
    }
    @Test fun history_star_toggles_exact_membership_and_history_clear_keeps_favorites() {
        compose.onNodeWithTag("open-history").performScrollTo().performClick()
        compose.onNodeWithTag("history-favorite-history").performScrollTo().performClick()
        compose.onNodeWithTag("history-favorite-history").assertIsEnabled()
        assertEquals(historyRepository.active.value.single().sign, favoriteRepository.rows.value.single().sign)
        screenshot("history-favorite-filled.png")
        compose.onNodeWithTag("history-favorite-history").performClick()
        assertTrue(favoriteRepository.rows.value.isEmpty())
        compose.onNodeWithContentDescription("Save to favorites: History sign").assertIsEnabled()
        compose.onNodeWithTag("favorites-undo").assertDoesNotExist()
        compose.onNodeWithText("Favorite removed").assertDoesNotExist()
        screenshot("history-favorite-outline-silent.png")
        compose.onNodeWithTag("history-favorite-history").performClick()
        compose.onNodeWithContentDescription("Remove from favorites: History sign").assertIsEnabled()
        compose.onNodeWithTag("clear-history-button").performClick(); compose.onNodeWithTag("clear-history-confirm").performClick()
        assertTrue(historyRepository.active.value.isEmpty()); assertEquals(1, favoriteRepository.rows.value.size)
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        openFavorites(); compose.onNodeWithTag("favorites-restore-${favoriteRepository.rows.value.single().id}").assertExists()
    }
    @Test fun duplicate_history_rows_share_membership_but_same_text_with_different_theme_does_not() {
        compose.runOnIdle {
            val original = historyRepository.active.value.single()
            historyRepository.active.value = listOf(original, original.copy(id = "duplicate"),
                original.copy(id = "variant", sign = original.sign.copy(theme = original.sign.theme.copy(seed = 987))))
        }
        compose.onNodeWithTag("open-history").performScrollTo().performClick()
        compose.onNodeWithTag("history-favorite-history").performScrollTo().performClick()
        val saved = SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Saved in favorites")
        val unsaved = SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Save to favorites")
        compose.onNodeWithTag("history-favorite-history").assert(saved)
        compose.onNodeWithTag("history-favorite-duplicate").performScrollTo().assert(saved).performClick()
        compose.onNodeWithTag("history-favorite-history").performScrollTo().assert(unsaved)
        compose.onNodeWithTag("history-favorite-duplicate").performScrollTo().assert(unsaved)
        compose.onNodeWithTag("history-favorite-variant").performScrollTo().assert(unsaved)
        compose.onNodeWithTag("favorites-undo").assertDoesNotExist()
        compose.onNodeWithTag("history-favorite-duplicate").performScrollTo().performClick()
        compose.onNodeWithTag("history-favorite-variant").assert(unsaved)
        compose.onNodeWithTag("history-favorite-duplicate").assert(saved)
    }
    @Test fun delayed_undo_disables_other_history_stars_and_editor_save_until_commit() {
        compose.runOnIdle {
            val original = historyRepository.active.value.single()
            historyRepository.active.value = listOf(original, original.copy(id = "other", sign = original.sign.copy(message = "Other sign")))
        }
        compose.onNodeWithTag("open-history").performScrollTo().performClick()
        compose.onNodeWithTag("history-favorite-history").performScrollTo().performClick()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        openFavorites()
        compose.onNodeWithTag("favorites-remove-${favoriteRepository.rows.value.single().id}").performClick()
        val gate = CompletableDeferred<Unit>()
        compose.runOnIdle { favoriteRepository.undoGate = gate }
        compose.onNodeWithTag("favorites-undo").performClick()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("open-history").performScrollTo().performClick()
        compose.onNodeWithTag("history-favorite-other").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        edit("New editor sign")
        compose.onNodeWithTag("save-favorite").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { gate.complete(Unit) }
        compose.onNodeWithTag("save-favorite").assertIsEnabled()
    }
    @Test fun late_save_failure_remains_visible_in_favorites_and_retries_the_original_snapshot() {
        edit("Original favorite", seed = 789)
        val original = SignSnapshot(editor.state.value.value.text, editor.state.value.draft.theme)
        val gate = CompletableDeferred<Unit>(); favoriteRepository.addGate = gate
        compose.onNodeWithTag("save-favorite").performScrollTo().performClick()
        openFavorites()
        compose.runOnIdle { favoriteRepository.addError = StorageError.Full; gate.complete(Unit) }
        compose.onNodeWithText("A favorite could not be saved. Retry saves the original message and theme.").assertIsDisplayed()
        assertTrue(favoriteRepository.rows.value.isEmpty())
        compose.runOnIdle { favoriteRepository.addError = null; favoriteRepository.addGate = null }
        compose.onNodeWithText("Retry").performClick()
        assertEquals(original, favoriteRepository.rows.value.single().sign)
        compose.onNodeWithText("A favorite could not be saved. Retry saves the original message and theme.").assertDoesNotExist()
    }
    @Test fun main_saved_button_stays_enabled_and_repeated_tap_removes_only_that_snapshot() {
        edit("Exact main favorite", seed = 777)
        val original = editor.state.value.value
        compose.onNodeWithTag("save-favorite").performScrollTo().performClick()
        val saved = favoriteRepository.rows.value.single()
        compose.runOnIdle { favorites.save(saved.sign.copy(theme = saved.sign.theme.copy(seed = 778))) }
        compose.onNodeWithTag("save-favorite").assertIsEnabled().performClick()
        assertEquals(listOf(778L), favoriteRepository.rows.value.map { it.sign.theme.seed })
        assertEquals(original, editor.state.value.value); assertEquals(0, historyRepository.showCalls)
        compose.onNodeWithText("Save to favorites").assertExists()
        compose.onNodeWithText("Favorite removed").assertDoesNotExist()
    }
    @Test fun navigating_to_history_does_not_leak_a_pending_favorites_undo() {
        edit("Favorites origin")
        compose.onNodeWithTag("save-favorite").performScrollTo().performClick()
        openFavorites()
        compose.onNodeWithTag("favorites-remove-${favoriteRepository.rows.value.single().id}").performClick()
        compose.onNodeWithTag("favorites-removal-snackbar").assertIsDisplayed()
        compose.runOnIdle { activity.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("open-history").performScrollTo().performClick()
        compose.onNodeWithText("Favorite removed").assertDoesNotExist()
        compose.onNodeWithTag("favorites-undo").assertDoesNotExist()
        compose.onNodeWithText("Undo").assertDoesNotExist()
    }
    @Test fun favorite_removal_is_immediate_and_undo_keeps_exact_snapshot_history_and_editor() {
        edit("Keep editor")
        compose.onNodeWithTag("save-favorite").performScrollTo().performClick()
        val before = editor.state.value.value; val originalHistory = historyRepository.active.value
        val favorite = favoriteRepository.rows.value.single()
        openFavorites(); compose.onNodeWithTag("favorites-remove-${favorite.id}").performScrollTo().performClick()
        compose.onNodeWithTag("favorites-remove-confirm").assertDoesNotExist()
        compose.onNodeWithText("Favorite removed").assertIsDisplayed()
        screenshot("favorites-remove-undo.png")
        assertTrue(favoriteRepository.rows.value.isEmpty()); assertEquals(originalHistory, historyRepository.active.value)
        assertEquals(before, editor.state.value.value)
        compose.onNodeWithTag("favorites-undo").performClick()
        assertEquals(listOf(favorite), favoriteRepository.rows.value)
        compose.onNodeWithTag("favorites-restore-${favorite.id}").assertExists()
    }
    private fun screenshot(name: String) = compose.runOnIdle { saveBitmap(view.rootView, name) }
    private fun saveBitmap(root: android.view.View, name: String) {
        val bitmap = android.graphics.Bitmap.createBitmap(root.width, root.height, android.graphics.Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(bitmap))
        val file = File("build/reports/native-host/favorites/$name"); file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }; bitmap.recycle()
    }
}
