package ing.ovenl.toast.settings

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.*
import ing.ovenl.toast.history.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.themes.ThemeCatalog
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.test.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
class DefaultIntentRepairTest {
    private val original=Draft("saved"," 00427 ",ThemeCatalog.classic,true,1)
    private class Drafts(value:Draft?):DraftRepository {
        override val draft=MutableStateFlow(value)
        override suspend fun save(draft:Draft) { this.draft.value=draft }
        override suspend fun clear() { draft.value=null }
    }
    private class Prefs(value:Preferences):PreferencesRepository {
        override val preferences=MutableStateFlow(value)
        override suspend fun update(transform:(Preferences)->Preferences) { preferences.value=transform(preferences.value) }
    }
    @Test fun frozen_and_catalog_defaults_never_read_unavailable_personal_storage_at_startup_or_new_message()=runTest {
        val catalog=ThemeCatalog.presets[2].snapshot
        val frozen=catalog.copy(rendererVersion=99)
        for((prefs,expected) in listOf(Preferences(defaultThemeSnapshot=catalog) to catalog,
            Preferences(defaultThemeId="unrelated",defaultThemeSnapshot=frozen) to frozen,Preferences() to ThemeCatalog.classic)) {
            val fresh=EditorViewModel(Drafts(null),Prefs(prefs),HistoryTestRepository(),AndroidTextBoundaries(),backgroundScope)
            runCurrent(); assertTrue(fresh.state.value.hydrated); assertEquals(expected,fresh.state.value.draft.theme)
            val restored=EditorViewModel(Drafts(original),Prefs(prefs.copy(draftRestoreEnabled=true)),HistoryTestRepository(),AndroidTextBoundaries(),backgroundScope)
            runCurrent(); restored.onAction(EditorAction.NewMessage); restored.onAction(EditorAction.ConfirmNewMessage(true)); runCurrent()
            assertEquals("",restored.state.value.draft.message); assertEquals(expected,restored.state.value.draft.theme)
            assertNull(restored.state.value.recoveryError)
        }
    }
    private fun newerIntents():List<Pair<String,(EditorViewModel)->Unit>> = listOf(
        "clear-undo" to { vm -> vm.onAction(EditorAction.ClearText); vm.onAction(EditorAction.UndoClear) },
        "equal-theme" to { vm -> vm.onAction(EditorAction.ApplyTheme(ThemeCatalog.presets[2].snapshot)); vm.onAction(EditorAction.ApplyTheme(original.theme)) },
        "equal-text" to { vm -> vm.onAction(EditorAction.Edit(TextFieldValue("Different"))); vm.onAction(EditorAction.Edit(TextFieldValue(original.message))) },
        "equal-selection" to { vm -> vm.onAction(EditorAction.Edit(TextFieldValue(original.message,TextRange(2)))); vm.onAction(EditorAction.Edit(TextFieldValue(original.message))) },
        "equal-restore" to { vm -> vm.onAction(EditorAction.Restore(historyEntry("same",original.message,theme=original.theme))) },
        "restore-cancel" to { vm -> vm.onAction(EditorAction.Restore(historyEntry("other","Different",theme=original.theme))); vm.onAction(EditorAction.ConfirmReplace(false)) },
        "show-cancel" to { vm -> vm.onAction(EditorAction.Show); vm.onAction(EditorAction.CancelShow) },
        "save-choice" to { vm -> vm.onAction(EditorAction.SetSaveToHistory(false)); vm.onAction(EditorAction.SetSaveToHistory(true)) },
    )
    @Test fun later_equal_input_intents_invalidate_queued_new_message() = runTest {
        for((name,intent) in newerIntents()) {
            val vm=EditorViewModel(Drafts(original),Prefs(Preferences(draftRestoreEnabled=true)),HistoryTestRepository(),AndroidTextBoundaries(),backgroundScope) { 1L }
            runCurrent(); vm.onAction(EditorAction.NewMessage); vm.onAction(EditorAction.ConfirmNewMessage(true))
            intent(vm); val before=vm.state.value
            runCurrent()
            assertEquals(name,before.draft,vm.state.value.draft); assertEquals(name,before.value,vm.state.value.value)
            assertEquals(name,before.canUndoClear,vm.state.value.canUndoClear); assertEquals(name,before.recoveryError,vm.state.value.recoveryError)
        }
    }
}
