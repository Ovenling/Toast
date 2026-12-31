package ing.ovenl.toast.settings

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.*
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.*
import ing.ovenl.toast.history.HistoryTestRepository
import ing.ovenl.toast.model.Destination
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.ThemeCatalog
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsRecoveryHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val original=Draft("saved","Original",ThemeCatalog.presets[2].snapshot,true,1)
    private var prefsFail=false
    private var draftsFail=false
    private val prefsRevision=MutableStateFlow(0)
    private val prefs=object:PreferencesRepository {
        var saved=Preferences(historyNoticeSeen=true,draftRestoreEnabled=true)
        override val preferences:Flow<Preferences> get()=prefsRevision.map { if(prefsFail) throw StorageException(StorageError.ReadFailure); saved }
        override suspend fun update(transform:(Preferences)->Preferences) { saved=transform(saved); prefsRevision.value++ }
    }
    private val drafts=object:DraftRepository {
        var saved:Draft?=original
        override val draft:Flow<Draft?> get()=flow { if(draftsFail) throw StorageException(StorageError.ReadFailure); emit(saved) }
        override suspend fun save(draft:Draft) { saved=draft }
        override suspend fun clear() { saved=null }
    }
    private lateinit var editor:EditorViewModel
    private lateinit var settings:SettingsViewModel
    private val nav=ToastNavigationState()
    @After fun cleanup() { scope.cancel() }
    private fun start() {
        editor=EditorViewModel(drafts,prefs,HistoryTestRepository(),AndroidTextBoundaries(),scope)
        settings=SettingsViewModel(prefs,scope)
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            ToastApp(InputPolicy(),AndroidTextBoundaries(),nav,editor=editor,settings=settings)
        } }
    }
    private fun openSettings() {
        // Focusing the native field can scroll the editor header out of the small host viewport.
        compose.onNodeWithTag("open-settings").performScrollTo().assertIsDisplayed().assertIsEnabled().performClick()
        compose.waitForIdle()
        assertEquals(compose.onRoot().printToString(),Destination.Settings,nav.destination)
        compose.onNodeWithTag("settings-root").assertIsDisplayed()
    }
    @Test fun root_retry_after_initial_preferences_failure_recovers_editor_without_replacing_committed_edits() {
        prefsFail=true; start()
        compose.onNodeWithTag("message-input").performTextInput("New committed")
        openSettings()
        compose.onNodeWithText("Retry").performScrollTo().performClick() // Still failing is recoverable.
        compose.onNodeWithContentDescription("Back to editor").performClick()
        compose.onNodeWithTag("message-input").assertTextContains("New committed")
        openSettings()
        compose.runOnIdle { prefsFail=false }
        compose.onNodeWithText("Retry").performScrollTo().performClick()
        compose.waitUntil(15_000) { compose.waitForIdle(); editor.state.value.hydrated && settings.state.value.ready }
        compose.onNodeWithContentDescription("Back to editor").performClick()
        compose.onNodeWithTag("message-input").assertTextContains("New committed")
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        compose.onNodeWithTag("show-button").assertIsEnabled()
        assertNull(editor.state.value.recoveryError)
    }
    @Test fun draft_only_failure_has_a_root_retry_and_preserves_ime_composition_and_recovery_copy() {
        draftsFail=true; start()
        val composing=TextFieldValue("é",TextRange(2),TextRange(0,2))
        compose.runOnIdle { editor.onAction(EditorAction.Edit(composing)) }
        openSettings()
        compose.onNodeWithText("Retry").performScrollTo().assertIsEnabled()
        compose.runOnIdle { draftsFail=false }
        compose.onNodeWithText("Retry").performClick()
        compose.waitUntil(15_000) { compose.waitForIdle(); editor.state.value.hydrated }
        compose.runOnIdle { assertEquals(composing,editor.state.value.value); assertEquals(original,editor.state.value.draft); assertEquals(original,drafts.saved) }
        compose.onNodeWithContentDescription("Back to editor").performClick()
        compose.onNodeWithTag("show-button").assertIsNotEnabled()
    }
    @Test fun later_preferences_read_failure_retries_existing_owner_without_rehydrating_over_current_content() {
        start(); compose.waitUntil { editor.state.value.hydrated }
        compose.onNodeWithTag("message-input").performTextReplacement("Current")
        val current=editor.state.value.draft
        compose.runOnIdle { prefsFail=true; prefsRevision.value++ }
        openSettings()
        val newDefault=ThemeCatalog.presets[4].snapshot
        compose.runOnIdle { prefsFail=false; prefs.saved=prefs.saved.copy(historyEnabled=false,defaultThemeSnapshot=newDefault) }
        compose.onNodeWithText("Retry").performScrollTo().performClick()
        compose.waitUntil(15_000) { compose.waitForIdle(); settings.state.value.ready && editor.state.value.recoveryError==null }
        assertEquals(current,editor.state.value.draft); assertFalse(editor.state.value.historyEnabled)
        compose.onNodeWithContentDescription("Back to editor").performClick()
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        compose.onNodeWithTag("show-button").assertIsEnabled()
        compose.runOnIdle { editor.onAction(EditorAction.NewMessage); editor.onAction(EditorAction.ConfirmNewMessage(true)) }
        compose.waitForIdle(); assertEquals(newDefault,editor.state.value.draft.theme)
    }
}
