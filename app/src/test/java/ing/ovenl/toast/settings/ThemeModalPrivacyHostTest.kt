package ing.ovenl.toast.settings

import android.view.WindowManager.LayoutParams.FLAG_SECURE
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import ing.ovenl.toast.*
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.EditorViewModel
import ing.ovenl.toast.history.HistoryTestRepository
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.themes.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeModalPrivacyHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val changes=MutableStateFlow(Preferences(historyNoticeSeen=true,increaseScreenBrightness=false))
    private var failRead=false
    private val prefs=object:PreferencesRepository {
        override val preferences=changes.map { if(failRead) throw StorageException(StorageError.ReadFailure); it }
        override suspend fun update(transform:(Preferences)->Preferences) { changes.value=transform(changes.value) }
    }
    private val drafts=object:DraftRepository {
        override val draft=MutableStateFlow<Draft?>(null)
        override suspend fun save(draft:Draft) { this.draft.value=draft }
        override suspend fun clear() { draft.value=null }
    }
    private val personal=object:PersonalThemeRepository {
        override fun observe()=flowOf(emptyList<PersonalTheme>())
        override suspend fun save(theme:PersonalTheme)=Unit
            override suspend fun update(expected:PersonalTheme,replacement:PersonalTheme):PersonalThemeUpdateResult = error("Read-only test repository cannot update themes")
        override suspend fun delete(id:String)=Unit
    }
    private lateinit var settings:SettingsViewModel
    private lateinit var activity:android.app.Activity
    @Before fun setup() {
        val editor=EditorViewModel(drafts,prefs,HistoryTestRepository(),AndroidTextBoundaries(),scope)
        val themes=ThemeEditorViewModel(personal,scope)
        settings=SettingsViewModel(prefs,scope)
        val navigation=ToastNavigationState()
        compose.setContent { activity=LocalActivity.current!!; ToastApp(InputPolicy(),AndroidTextBoundaries(),navigation,editor=editor,themes=themes,settings=settings) }
        compose.onNodeWithTag("browse-themes").performScrollTo().performClick()
        compose.customizeSelectedTheme()
    }
    @After fun cleanup() { scope.cancel() }
    @Test @Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi") fun personal_name_dialog_keeps_its_text_and_window_despite_preference_changes() {
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-name").performTextInput("Synthetic local name")
        val dialog=ShadowDialog.getLatestDialog()
        assertEquals(0,dialog.window!!.attributes.flags and FLAG_SECURE)
        compose.runOnIdle { changes.value=changes.value.copy(increaseScreenBrightness=true) }
        compose.waitForIdle(); assertEquals(0,dialog.window!!.attributes.flags and FLAG_SECURE)
        compose.runOnIdle { changes.value=changes.value.copy(increaseScreenBrightness=false) }
        compose.waitForIdle(); assertEquals(0,dialog.window!!.attributes.flags and FLAG_SECURE)
        compose.runOnIdle { failRead=true; changes.value=changes.value.copy(historyEnabled=false) }
        compose.waitForIdle(); assertEquals(0,dialog.window!!.attributes.flags and FLAG_SECURE)
        assertSame(dialog,ShadowDialog.getLatestDialog()); assertTrue(dialog.isShowing)
        compose.onNodeWithTag("personal-name").assertTextContains("Synthetic local name")
        compose.runOnIdle { failRead=false; settings.retry() }
        compose.waitForIdle(); assertEquals(0,dialog.window!!.attributes.flags and FLAG_SECURE)
        compose.onNodeWithTag("personal-name").assertTextContains("Synthetic local name")
    }
    @Test fun an_open_font_picker_dialog_allows_capture_despite_preference_changes_and_read_failure() {
        compose.onNodeWithTag("choice-typography.fontId").performScrollTo().performClick()
        compose.onNodeWithTag("option-typography.fontId-serif").assertExists()
        val dialog=ShadowDialog.getLatestDialog()
        fun secure()=dialog.window!!.attributes.flags and FLAG_SECURE != 0
        assertFalse(secure())
        compose.runOnIdle { changes.value=changes.value.copy(increaseScreenBrightness=true) }
        compose.waitForIdle(); assertFalse(secure())
        compose.runOnIdle { changes.value=changes.value.copy(increaseScreenBrightness=false) }
        compose.waitForIdle(); assertFalse(secure())
        compose.runOnIdle { failRead=true; changes.value=changes.value.copy(historyEnabled=false) }
        compose.waitForIdle(); assertFalse(secure())
        compose.onNodeWithTag("option-typography.fontId-serif").assertExists()
        assertSame(dialog,ShadowDialog.getLatestDialog()); assertTrue(dialog.isShowing)
    }
}
