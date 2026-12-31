package ing.ovenl.toast.settings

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
class PreferencesPolicyTest {
    private class Prefs(value:Preferences=Preferences()):PreferencesRepository {
        override val preferences=MutableStateFlow(value)
        override suspend fun update(transform:(Preferences)->Preferences) { preferences.value=transform(preferences.value) }
    }
    private class Drafts(value:Draft?=null):DraftRepository {
        override val draft=MutableStateFlow(value)
        override suspend fun save(draft:Draft) { this.draft.value=draft }
        override suspend fun clear() { draft.value=null }
    }
    @Test fun new_message_uses_explicit_default_only()=runTest {
        val theme=ThemeCatalog.presets[2].snapshot
        val prefs=Prefs(Preferences(defaultThemeId=theme.presetId,defaultThemeSnapshot=theme))
        val vm=EditorViewModel(Drafts(),prefs,HistoryTestRepository(),AndroidTextBoundaries(),backgroundScope)
        runCurrent(); assertEquals(theme,vm.state.value.draft.theme)
    }
    @Test fun frozen_default_does_not_replace_current_or_restored_message()=runTest {
        val custom=ThemeCatalog.classic.copy(palette=listOf(0xFF123456,0xFFFFFFFF),layout=LayoutPreferences(paddingDp=31))
        val prefs=Prefs(Preferences(defaultThemeId="later-deleted-personal-theme",defaultThemeSnapshot=custom,draftRestoreEnabled=true))
        val fresh=EditorViewModel(Drafts(),prefs,HistoryTestRepository(),AndroidTextBoundaries(),backgroundScope)
        val original=Draft("recovered","Keep original",ThemeCatalog.presets[4].snapshot,true,1)
        val restored=EditorViewModel(Drafts(original),prefs,HistoryTestRepository(),AndroidTextBoundaries(),backgroundScope)
        runCurrent(); assertEquals(custom,fresh.state.value.draft.theme); assertEquals(original,restored.state.value.draft)
        prefs.update { it.copy(defaultThemeId=null,defaultThemeSnapshot=null) }; runCurrent()
        assertEquals(custom,fresh.state.value.draft.theme); assertEquals(original,restored.state.value.draft)
        val history=historyEntry("history","Restore exact",theme=ThemeCatalog.presets[6].snapshot)
        restored.onAction(EditorAction.Restore(history)); restored.onAction(EditorAction.ConfirmReplace(true))
        assertEquals(history.sign.theme,restored.state.value.draft.theme)
    }
    @Test fun unsupported_default_is_retained_but_never_admitted()=runTest {
        val unknown=ThemeCatalog.classic.copy(rendererVersion=99)
        val vm=EditorViewModel(Drafts(),Prefs(Preferences(defaultThemeSnapshot=unknown)),HistoryTestRepository(),AndroidTextBoundaries(),backgroundScope)
        runCurrent(); vm.onAction(EditorAction.Edit(TextFieldValue("Keep unknown"))); vm.onAction(EditorAction.Show)
        assertEquals(unknown,vm.state.value.draft.theme); assertEquals(EditorError.UnknownRenderer,vm.state.value.error)
        assertNull(vm.state.value.pendingToken)
    }
    @Test fun no_global_motion_or_awake_switch_exists() {
        val names=Preferences::class.java.declaredFields.map { it.name.lowercase() }
        assertTrue(names.none { "motion" in it || "awake" in it })
        assertTrue(names.none { it in setOf("privacyprotection", "persistentedit", "brightness") })
    }
}
