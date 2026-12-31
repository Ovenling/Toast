package ing.ovenl.toast.editor

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.ToastApp
import ing.ovenl.toast.ToastNavigationState
import ing.ovenl.toast.data.*
import ing.ovenl.toast.history.HistoryTestRepository
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.settings.SettingsViewModel
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.themes.ThemeCatalog
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Real retained root/default policy with observable repositories; no reads in composition. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NewMessageDefaultHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private lateinit var editor:EditorViewModel
    private lateinit var settings:SettingsViewModel
    private lateinit var prefs:MutableStateFlow<Preferences>
    private val history=HistoryTestRepository()
    private val classicDraft=Draft("restored-empty","",ThemeCatalog.classic,true,0)
    private val frozen=ThemeCatalog.presets[3].snapshot.copy(layout=LayoutPreferences(paddingDp=31))
    private fun start(preferences:Preferences=Preferences(historyNoticeSeen=true)) {
        prefs=MutableStateFlow(preferences.copy(historyNoticeSeen=true,draftRestoreEnabled=true))
        val repository=object:PreferencesRepository {
            override val preferences:Flow<Preferences> = prefs
            override suspend fun update(transform:(Preferences)->Preferences) { prefs.value=transform(prefs.value) }
        }
        val drafts=object:DraftRepository {
            override val draft=MutableStateFlow<Draft?>(classicDraft)
            override suspend fun save(draft:Draft) { this.draft.value=draft }
            override suspend fun clear() { draft.value=null }
        }
        editor=EditorViewModel(drafts,repository,history,AndroidTextBoundaries(),scope)
        settings=SettingsViewModel(repository,scope)
        val nav=ToastNavigationState()
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            ToastApp(InputPolicy(),AndroidTextBoundaries(),nav,editor=editor,settings=settings)
        } }
        compose.waitUntil { compose.waitForIdle();editor.state.value.hydrated && settings.state.value.ready }
    }
    @After fun stop() { scope.cancel() }
    private fun confirmNew(expected:ThemeSnapshot) {
        compose.onNodeWithText("New message").assertDoesNotExist()
        // Exercise retained policy directly; its editor entry button was removed.
        compose.runOnIdle { editor.onAction(EditorAction.NewMessage) }
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(classicDraft,editor.state.value.draft)
        compose.onNodeWithText("New message").assertDoesNotExist()
        // Exercise retained policy directly; its editor entry button was removed.
        compose.runOnIdle { editor.onAction(EditorAction.NewMessage) }
        compose.onNodeWithText("Start new message").performClick()
        compose.waitUntil { compose.waitForIdle();editor.state.value.draft.id!=classicDraft.id }
        assertEquals(expected,editor.state.value.draft.theme)
        assertEquals("",editor.state.value.value.text)
        assertEquals(0,history.showCalls)
    }
    @Test fun empty_classic_can_confirm_new_message_to_frozen_configured_default() {
        start(Preferences(defaultThemeId="personal-frozen",defaultThemeSnapshot=frozen))
        compose.onNodeWithTag("message-input").assertTextContains("")
        confirmNew(frozen)
    }
    @Test fun empty_classic_can_confirm_new_message_to_catalog_configured_default() {
        val target=ThemeCatalog.presets[12]
        start(Preferences(defaultThemeId=target.id,defaultThemeSnapshot=target.snapshot))
        confirmNew(target.snapshot)
    }
    @Test fun configured_default_changes_keep_removed_action_hidden_and_current_draft_unchanged() {
        start()
        compose.onNodeWithText("New message").assertDoesNotExist()
        compose.runOnIdle { settings.useTheme(frozen,"personal-frozen") }
        compose.waitUntil { compose.waitForIdle();!settings.state.value.saving && prefs.value.defaultThemeSnapshot==frozen }
        assertEquals(classicDraft,editor.state.value.draft)
        compose.onNodeWithText("New message").assertDoesNotExist()
        compose.runOnIdle { settings.resetTheme() }
        compose.waitUntil { compose.waitForIdle();!settings.state.value.saving && prefs.value.defaultThemeSnapshot==null }
        compose.onNodeWithText("New message").assertDoesNotExist()
        compose.runOnIdle { settings.useTheme(frozen,"personal-frozen") }
        compose.waitUntil { compose.waitForIdle();!settings.state.value.saving && prefs.value.defaultThemeSnapshot==frozen }
        confirmNew(frozen)
    }
    @Test fun genuinely_untouched_empty_classic_reference_has_no_contextual_actions() {
        start()
        compose.onNodeWithText("New message").assertDoesNotExist()
        compose.onNodeWithText("Clear text").assertDoesNotExist()
        compose.onNodeWithText("Your message").assertIsDisplayed()
        assertEquals(classicDraft,editor.state.value.draft)
    }
}
