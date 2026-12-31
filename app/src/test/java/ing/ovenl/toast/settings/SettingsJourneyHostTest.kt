package ing.ovenl.toast.settings

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.*
import ing.ovenl.toast.data.*
import ing.ovenl.toast.editor.*
import ing.ovenl.toast.display.*
import ing.ovenl.toast.history.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsJourneyHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val drafts=object:DraftRepository {
        override val draft=MutableStateFlow<Draft?>(null)
        override suspend fun save(draft:Draft) { this.draft.value=draft }
        override suspend fun clear() { draft.value=null }
    }
    private var failWrites=false
    private var gate:CompletableDeferred<Unit>?=null
    private val prefs=object:PreferencesRepository {
        override val preferences=MutableStateFlow(Preferences(historyNoticeSeen=true))
        override suspend fun update(transform:(Preferences)->Preferences) {
            gate?.await()
            if(failWrites) throw StorageException(StorageError.WriteFailure)
            preferences.value=transform(preferences.value)
        }
    }
    private val history=HistoryTestRepository(listOf(historyEntry("saved","Existing")))
    private lateinit var settings:SettingsViewModel
    private lateinit var editor:EditorViewModel
    private val nav=ToastNavigationState()
    private lateinit var view:android.view.View
    private var scale by mutableFloatStateOf(1f)
    @Before fun setup() {
        settings=SettingsViewModel(prefs,scope)
        editor=EditorViewModel(drafts,prefs,history,AndroidTextBoundaries(),scope)
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,scale)) {
            view=LocalView.current
            ToastApp(InputPolicy(),AndroidTextBoundaries(),nav,editor=editor,settings=settings,physicalDegrees=0,active=true,preparationActive=true,
                readFrameGeometry={ DisplayGeometry(it,EdgeInsets(0f,0f,0f,0f),null,0,0,1f,scale) })
        } }
    }
    @After fun cleanup() { scope.cancel() }
    private fun open() { compose.onNodeWithTag("open-settings").performClick() }
    private fun click(tag:String) { compose.onNodeWithTag(tag).performScrollTo().performClick() }
    @Test fun history_off_preserves_existing_records() {
        compose.onNodeWithTag("message-input").performTextInput("Keep draft")
        open()
        compose.onNodeWithTag("settings-draft").assertIsOff().performClick().assertIsOn()
        compose.onNodeWithTag("settings-history").assertIsOn().performClick()
        compose.runOnIdle {
            assertFalse(prefs.preferences.value.historyEnabled)
            assertEquals("Existing",history.active.value.single().sign.message)
            assertEquals("Keep draft",editor.state.value.draft.message)
        }
        compose.onNodeWithContentDescription("Back to editor").performClick()
        compose.onNodeWithTag("message-input").assertTextContains("Keep draft")
        // Raster painting is Main-affine; drain the host Main queue while awaiting its proof.
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.fitResult is FitResult.Fits }
        compose.onNodeWithTag("show-button").performClick()
        compose.waitUntil(30_000) { compose.waitForIdle(); editor.state.value.displaySession!=null }
        assertEquals(0,history.showCalls); assertEquals("Existing",history.active.value.single().sign.message)
        assertEquals("Keep draft",drafts.draft.value!!.message)
    }
    @Test fun new_message_theme_setting_is_removed_without_changing_the_current_theme() {
        val custom=ThemeCatalog.classic.copy(palette=listOf(0xFF123456,0xFFFFFFFF),layout=LayoutPreferences(paddingDp=31))
        compose.runOnIdle { editor.onAction(EditorAction.ApplyTheme(custom)) }
        open()
        compose.onNodeWithTag("settings-use-theme").assertDoesNotExist()
        compose.onNodeWithTag("settings-reset-theme").assertDoesNotExist()
        compose.onNodeWithText("New message theme").assertDoesNotExist()
        compose.runOnIdle { assertNull(prefs.preferences.value.defaultThemeSnapshot); assertEquals(custom,editor.state.value.draft.theme) }
    }
    @Test fun no_global_motion_or_awake_switch_exists() {
        open()
        compose.onNodeWithText("Keep screen awake",substring=true).assertDoesNotExist()
        compose.onNodeWithText("Reduced motion",substring=true).assertDoesNotExist()
        for(tag in listOf("settings-privacy","settings-persistent-edit")) compose.onNodeWithTag(tag).assertDoesNotExist()
        compose.onNodeWithTag("settings-brightness").assertIsOn()
    }
    @Test fun failed_write_retry_and_repeated_navigation_preserve_saved_value_and_current_draft() {
        compose.onNodeWithTag("message-input").performTextInput(" 00427 ")
        open(); failWrites=true; click("settings-history")
        compose.onNodeWithText("Settings could not be saved. Your previous settings are still in use.").assertExists()
        assertTrue(prefs.preferences.value.historyEnabled)
        compose.onNodeWithContentDescription("Back to editor").performClick(); open()
        failWrites=false; compose.onNodeWithText("Retry").performScrollTo().performClick()
        compose.runOnIdle { assertFalse(prefs.preferences.value.historyEnabled) }
        repeat(2) { compose.onNodeWithContentDescription("Back to editor").performClick(); open() }
        compose.runOnIdle { assertEquals(" 00427 ",editor.state.value.draft.message) }
    }
    @Test fun a_pending_write_survives_back_and_reentry_without_duplicate_updates() {
        open(); gate=CompletableDeferred(); click("settings-history")
        compose.onNodeWithTag("settings-history").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Back to editor").performClick(); open()
        compose.onNodeWithText("Saving settings…").assertDoesNotExist()
        compose.onNodeWithTag("settings-history").assertIsNotEnabled()
        compose.onNodeWithTag("settings-use-theme").assertDoesNotExist()
        compose.runOnIdle { gate!!.complete(Unit) }
        compose.waitUntil { !prefs.preferences.value.historyEnabled }
        compose.onNodeWithTag("settings-history").assertIsOff()
    }
    @Test fun all_core_actions_have_accessible_semantics_at_200_percent() {
        compose.runOnIdle { scale=2f }; open()
        for(tag in listOf("settings-history","settings-draft")) {
            compose.onNodeWithTag(tag).performScrollTo().assertHasClickAction().assertIsDisplayed()
            val bounds=compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            assertTrue("48 dp action height $tag",bounds.height>=48f)
        }
        screenshot("settings-200-percent-bottom.png")
        compose.onNodeWithTag("settings-history").performScrollTo()
        screenshot("settings-200-percent-top.png")
    }
    @Test fun retained_new_message_policy_uses_frozen_default_only_after_confirmation() {
        val frozen=ThemeCatalog.classic.copy(palette=listOf(0xFF123456,0xFFFFFFFF),layout=LayoutPreferences(paddingDp=31))
        compose.runOnIdle { editor.onAction(EditorAction.ApplyTheme(frozen)) }
        compose.runOnIdle { prefs.preferences.value=prefs.preferences.value.copy(defaultThemeSnapshot=frozen) }
        open(); compose.onNodeWithContentDescription("Back to editor").performClick()
        compose.runOnIdle { editor.onAction(EditorAction.ApplyTheme(ThemeCatalog.presets[3].snapshot)) }
        compose.onNodeWithTag("message-input").performTextInput("Keep until confirmed")
        compose.onNodeWithText("New message").assertDoesNotExist()
        // Exercise retained policy directly; its editor entry button was removed.
        compose.runOnIdle { editor.onAction(EditorAction.NewMessage) }
        compose.onNodeWithText("Cancel").performClick()
        compose.onNodeWithTag("message-input").assertTextContains("Keep until confirmed")
        compose.onNodeWithText("New message").assertDoesNotExist()
        // Exercise retained policy directly; its editor entry button was removed.
        compose.runOnIdle { editor.onAction(EditorAction.NewMessage) }
        compose.onNodeWithText("Start new message").performClick()
        compose.runOnIdle { assertEquals("",editor.state.value.draft.message); assertEquals(frozen,editor.state.value.draft.theme) }
    }
    private fun screenshot(name:String) {
        val folder=File("build/reports/native-host/task-9").apply { mkdirs() }
        compose.runOnIdle {
            val root=view.rootView
            val bitmap=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bitmap)); File(folder,name).outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }; bitmap.recycle()
        }
    }
}
