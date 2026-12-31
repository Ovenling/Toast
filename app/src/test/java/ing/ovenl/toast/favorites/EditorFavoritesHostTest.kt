package ing.ovenl.toast.favorites

import androidx.compose.ui.test.*
import androidx.compose.runtime.*
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import ing.ovenl.toast.editor.EditorAction
import ing.ovenl.toast.policy.InputDecision
import ing.ovenl.toast.data.StorageError
import org.junit.Assert.*
import androidx.compose.ui.test.junit4.createComposeRule
import ing.ovenl.toast.editor.EditorScreen
import ing.ovenl.toast.editor.EditorState
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.model.ThemeSnapshot
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.ui.ToastChromeTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorFavoritesHostTest {
    @get:Rule val compose = createComposeRule()

    @Test fun editor_exposes_favorites_beside_history_and_saves_without_showing() {
        val draft = Draft("draft", "Meet by the cafe", ThemeSnapshot(seed = 834), true, 0)
        val state = EditorState(draft, InputPolicy().validate(draft.message, false, AndroidTextBoundaries()), hydrated = true)
        compose.setContent { ToastChromeTheme { EditorScreen(state, {}) } }
        compose.onNodeWithTag("open-history").assertExists()
        compose.onNodeWithTag("open-favorites").assertHasClickAction()
        compose.onNodeWithTag("save-favorite").performScrollTo().assertIsEnabled().assertHasClickAction()
    }
    @Test fun saving_preserves_native_focus_and_selection_and_does_not_show() {
        val draft = Draft("draft", "Meet by the cafe", ThemeSnapshot(seed = 834), true, 0)
        var state by mutableStateOf(EditorState(draft, InputPolicy().validate(draft.message, false, AndroidTextBoundaries()), hydrated = true))
        var saves = 0; var shows = 0
        compose.setContent { ToastChromeTheme { EditorScreen(state, { action ->
            when (action) {
                is EditorAction.Edit -> state = state.copy(value = action.value)
                EditorAction.Show -> shows++
                else -> Unit
            }
        }, onSaveFavorite = { saves++ }) } }
        compose.onNodeWithTag("message-input").performClick().performTextInputSelection(TextRange(2, 5))
        compose.onNodeWithTag("save-favorite").performScrollTo().performClick()
        compose.onNodeWithTag("message-input").assertIsFocused()
        assertEquals(TextRange(2, 5), state.value.selection); assertEquals(1, saves); assertEquals(0, shows)
    }
    @Test fun composing_blank_and_failed_read_disable_save_and_saved_state_has_semantic_label() {
        val draft = Draft("draft", "Café", ThemeSnapshot(), true, 0)
        var state by mutableStateOf(EditorState(draft, InputDecision.Composing, hydrated = true,
            value = TextFieldValue(draft.message, TextRange(5), TextRange(3, 5))))
        var saved by mutableStateOf(false)
        var readError by mutableStateOf<StorageError?>(null)
        compose.setContent { ToastChromeTheme { EditorScreen(state, {}, favoriteSaved = saved, favoritesReadError = readError) } }
        compose.onNodeWithTag("save-favorite").performScrollTo().assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(value = TextFieldValue(" "), inputDecision = InputPolicy().validate(" ", false, AndroidTextBoundaries())) }
        compose.onNodeWithTag("save-favorite").assertIsNotEnabled()
        compose.runOnIdle { state = state.copy(value = TextFieldValue(draft.message), inputDecision = InputPolicy().validate(draft.message, false, AndroidTextBoundaries())); readError = StorageError.ReadFailure }
        compose.onNodeWithTag("save-favorite").assertIsNotEnabled()
        compose.runOnIdle { readError = null; saved = true }
        compose.onNodeWithTag("save-favorite").assertIsEnabled().assert(SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Saved in favorites"))
        assertEquals("Remove from favorites", compose.onNodeWithTag("save-favorite").fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsActions.OnClick].label)
    }
    @Test fun saved_busy_button_announces_removal_and_blocks_duplicate_taps() {
        compose.setContent { ToastChromeTheme { SaveFavoriteButton(saved=true, saving=true, enabled=true, onSave={}) } }
        compose.onNodeWithTag("save-favorite").assertIsNotEnabled().assert(SemanticsMatcher.expectValue(
            androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "Removing favorite…"))
    }

}
