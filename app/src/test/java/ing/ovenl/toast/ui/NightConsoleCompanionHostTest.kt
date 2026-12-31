package ing.ovenl.toast.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.data.*
import ing.ovenl.toast.history.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.settings.*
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

/** Approved companion layout contracts exercised through native Compose semantics and pixels. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NightConsoleCompanionHostTest {
    @get:Rule val compose=createComposeRule()
    private lateinit var view:View
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val personal=ThemeEditorViewModelTest.Personal()
    private val owner=ThemeEditorViewModel(personal,scope)
    private var restored=0; private var deleted=0; private var back=0
    private val entries=listOf("Order 4827","Order 0091","Welcome","Gate 12").mapIndexed { i,message ->
        val theme=when(i) { 1->ThemeCatalog.presets.first { it.name=="Taxi Yellow" }.snapshot; 2->ThemeCatalog.presets.first { it.name=="Ocean Blue" }.snapshot; 3->ThemeCatalog.presets.first { it.name=="Midnight" }.snapshot; else->ThemeCatalog.classic }
        HistoryEntry("row-$i","key-$i",SignSnapshot(message,theme),1,1791225720000L-i*3600000L,1,null)
    }
    @After fun cleanup() { scope.cancel() }
    private fun content(width:Int=393,height:Int=850,font:Float=1f,body:@Composable ()->Unit) {
        org.robolectric.RuntimeEnvironment.setFontScale(font)
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,font)) {
            view=LocalView.current
            ToastChromeTheme { Surface(Modifier.requiredSize(width.dp,height.dp),color=ToastChrome.Background) { body() } }
        } }
    }
    @Composable private fun history(state:HistoryUiState,historyEnabled:Boolean=true) {
        HistoryScreen(state,{}, {restored++},{deleted++},{},{},{},{},{},{back++},ThemeCatalog::nameOf,historyEnabled=historyEnabled)
    }
    @Test fun history_uses_back_icon_flat_sibling_restore_delete_targets_and_frozen_thumbnails() {
        content { history(HistoryUiState(entries=entries,loading=false,clearCount=4)) }
        compose.onNodeWithContentDescription("Back to editor").assertIsDisplayed().performClick(); assertEquals(1,back)
        val restore=compose.onNodeWithTag("history-restore-row-0").fetchSemanticsNode().boundsInRoot
        val delete=compose.onNodeWithTag("history-delete-row-0").fetchSemanticsNode().boundsInRoot
        assertTrue("Restore and delete share one flat row",delete.top<restore.bottom && delete.bottom>restore.top)
        assertTrue("Separate trailing target",restore.right<=delete.left)
        assertTrue(delete.width>=48f && delete.height>=48f)
        val next=compose.onNodeWithTag("history-restore-row-1").fetchSemanticsNode().boundsInRoot
        assertTrue("Compact rows fit within 76dp including divider",next.top-restore.top<=76f)
        compose.onNodeWithTag("history-delete-row-0").performClick(); assertEquals(1,deleted); assertEquals(0,restored)
        compose.onNodeWithTag("history-restore-row-0").performClick(); assertEquals(1,restored)
        capture("history")
    }
    @Test fun empty_history_has_truthful_centered_help_and_disabled_clear_but_search_remains() {
        content { history(HistoryUiState(loading=false)) }
        compose.onNodeWithTag("history-search").assertIsDisplayed()
        compose.onNodeWithText("Messages you choose to save will appear here.").assertIsDisplayed()
        compose.onNodeWithTag("clear-history-button").assertIsDisplayed().assertIsNotEnabled()
        val empty=compose.onNodeWithText("No saved signs yet").fetchSemanticsNode().boundsInRoot
        assertTrue("Empty hierarchy occupies the middle",empty.top>300f && empty.bottom<650f)
        capture("history-empty")
    }
    @Test fun settings_has_display_and_messages_without_legacy_controls_or_informational_footer() {
        content { SettingsScreen(SettingsState(Preferences(),ready=true),"Classic","Classic",{},{},{},{},{back++}) }
        listOf("settings-privacy","settings-persistent-edit","settings-brightness-slider").forEach { compose.onNodeWithTag(it).assertDoesNotExist() }
        compose.onNodeWithText("Display").assertIsDisplayed()
        compose.onNodeWithTag("settings-brightness").assertIsOn()
        compose.onNodeWithText("Messages").assertIsDisplayed()
        compose.onNodeWithText("Toast works offline",substring=true).assertDoesNotExist()
        compose.onNodeWithText("Ordinary screens follow",substring=true).assertDoesNotExist()
        compose.onNodeWithTag("settings-history").assertIsOn()
        compose.onNodeWithTag("settings-draft").assertIsOff()
        compose.onNodeWithContentDescription("Back to editor").performClick(); assertEquals(1,back)
        capture("settings")
    }
    @Test fun themes_has_no_search_landscape_preview_current_row_and_reachable_family_filters() {
        owner.begin(ThemeCatalog.classic)
        content { val state by owner.state.collectAsState(); ThemeBrowserScreen(owner,state,"",true,{},{},{back++}) }
        compose.onNodeWithTag("theme-search").assertDoesNotExist()
        compose.onNodeWithContentDescription("Back to editor").assertIsDisplayed()
        compose.onNodeWithTag("theme-menu-classic-white-on-black").assertIsDisplayed()
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertEquals(16f/9f,preview.width/preview.height,.02f)
        compose.onNodeWithTag("filter-Essentials").performScrollTo().performClick()
        compose.onNodeWithTag("theme-tile-classic-white-on-black").assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected,true))
        awaitPreview(); capture("themes")
    }
    @Test fun customize_has_footer_save_picker_swatch_and_no_direction_descriptor() {
        owner.begin(ThemeCatalog.classic)
        content { val state by owner.state.collectAsState(); ThemeEditorScreen(owner,state,"Order 4827",true,{back++},{}) }
        assertFalse(ThemeControls.descriptors(ThemeCatalog.classic).any { it.id=="typography.direction" })
        compose.onNodeWithTag("choice-typography.direction").assertDoesNotExist()
        val save=compose.onNodeWithTag("theme-save-personal").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val cancel=compose.onNodeWithTag("theme-cancel").fetchSemanticsNode().boundsInRoot
        assertEquals("Save belongs beside Cancel in the footer",cancel.top,save.top,.1f)
        compose.onNodeWithTag("theme-apply").assertDoesNotExist()
        compose.onNodeWithTag("picker-textColor").assertIsDisplayed()
        compose.onNodeWithTag("picker-textColor").assertTextContains("White")
        awaitPreview(); capture("customize")
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-name").assertIsDisplayed()
        captureDialog("personal-save")
        assertDialogInset()
    }
    @Test fun clear_modal_uses_live_count_cancel_first_disabled_inflight_and_retry_without_secure_flag() {
        var state by mutableStateOf(HistoryUiState(entries=entries,loading=false,clearCount=4))
        var confirmed=0
        content {HistoryScreen(state,{}, {},{},{},{state=state.copy(clearDialogVisible=true)},{state=state.copy(clearDialogVisible=false)},{confirmed++},{},{})}
        capture("clear-dialog-background")
        compose.onNodeWithTag("clear-history-button").performClick()
        compose.onNodeWithText("Delete all 4 saved messages on this device? This can't be undone. Your current message and saved themes will stay.").assertIsDisplayed()
        assertDialogInset();captureDialog("clear-dialog")
        compose.runOnIdle {state=state.copy(clearInFlight=true)}
        compose.onNodeWithText("Cancel").assertIsNotEnabled();compose.onNodeWithTag("clear-history-confirm").assertIsNotEnabled()
        compose.runOnIdle {(org.robolectric.shadows.ShadowDialog.getLatestDialog() as androidx.activity.ComponentDialog).onBackPressedDispatcher.onBackPressed()}
        compose.onNodeWithText("Clear all history?").assertIsDisplayed()
        compose.runOnIdle {state=state.copy(clearInFlight=false,error=StorageError.WriteFailure)}
        compose.onNodeWithText("Retry").performClick();assertEquals(1,confirmed)
        compose.onNodeWithText("Cancel").performClick();compose.onNodeWithText("Clear all history?").assertDoesNotExist()
    }
    @Test fun no_match_is_distinct_from_empty_and_history_off_copy_does_not_promise_saves() {
        var state by mutableStateOf(HistoryUiState(loading=false,query="missing",clearCount=4))
        content {history(state,historyEnabled=false)}
        compose.onNodeWithText("No matching signs").assertIsDisplayed();compose.onNodeWithText("No saved signs yet").assertDoesNotExist()
        capture("history-no-match")
        compose.runOnIdle {state=state.copy(query="",clearCount=0)}
        compose.onNodeWithText("History saving is off in Settings. Existing saved signs stay here.").assertIsDisplayed()
        capture("history-off-empty")
    }
    @Test fun settings_read_failure_keeps_retry_and_capture_allowed_copy() {
        var retries=0
        content {SettingsScreen(SettingsState(error=SettingsError.Read),"Classic","Classic",{},{},{},{retries++},{})}
        compose.onNodeWithText("Settings could not be loaded. Your stored data has been kept. Try again.").assertIsDisplayed()
        compose.onNodeWithText("Retry").performClick();assertEquals(1,retries)
        compose.onNodeWithTag("settings-history").assertIsNotEnabled();capture("settings-read-error")
    }
    @Test fun every_preset_remains_reachable_through_its_family_filter_without_all() {
        owner.begin(ThemeCatalog.classic)
        content {val state by owner.state.collectAsState();ThemeBrowserScreen(owner,state,"",false,{},{},{})}
        for(family in ThemeFamily.entries) {
            compose.revealThemeFilters()
            compose.onNodeWithTag("filter-${family.name}").performScrollTo().performClick()
            for(preset in ThemeCatalog.presets.filter {it.family==family}) compose.onNodeWithTag("theme-tile-${preset.id}").performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("filter-all").assertDoesNotExist()
        compose.revealThemeFilters();compose.onNodeWithTag("filter-mine").performScrollTo().performClick()
        compose.onNodeWithText("No personal themes yet").performScrollTo().assertIsDisplayed();capture("themes-personal-empty")
    }
    @Test fun color_swatch_opens_real_picker_and_explicit_set_preserves_alpha_channels() {
        owner.begin(ThemeCatalog.classic)
        content {val state by owner.state.collectAsState();ThemeEditorScreen(owner,state,"00427",false,{},{})}
        compose.onNodeWithTag("picker-textColor").performClick()
        compose.onNode(hasText("Text color") and hasAnyAncestor(isDialog())).assertIsDisplayed();assertDialogInset();captureDialog("color-picker")
        compose.onNodeWithTag("hex-textColor").performScrollTo().performTextReplacement("#12FFFF80")
        compose.onNodeWithTag("color-alpha-textColor").performScrollTo().performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.SetProgress) {it(.5f)}
        compose.onNodeWithTag("color-picker-confirm").performClick()
        assertEquals(0x8012FFFFL,owner.state.value.working.textColor)
        compose.onNodeWithTag("picker-textColor").assertTextContains("#12FFFF80")
    }
    @Test fun unknown_renderer_dialog_retains_original_and_apply_requires_explicit_recovery() {
        val original=ThemeCatalog.classic.copy(rendererVersion=99);owner.begin(original)
        content {val state by owner.state.collectAsState();ThemeBrowserScreen(owner,state,"00427",true,{},{},{})}
        compose.onNodeWithTag("recovery-keep").assertIsDisplayed();assertDialogInset();captureDialog("unknown-renderer")
        compose.onNodeWithTag("recovery-keep").performClick();compose.onNodeWithTag("theme-apply").assertIsNotEnabled();assertEquals(original,owner.state.value.working)
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h850dp-mdpi") fun customize_320dp_200percent_reflows_labels_fields_and_actions() {
        owner.begin(ThemeCatalog.classic)
        content(320,850,2f) {val state by owner.state.collectAsState();ThemeEditorScreen(owner,state,"00427",true,{},{})}
        assertOneLine(compose.onNodeWithText("Customize"));awaitPreview()
        compose.onNodeWithTag("picker-textColor").performScrollTo().assertIsDisplayed()
        assertTrue(compose.onNodeWithTag("picker-textColor").fetchSemanticsNode().boundsInRoot.width>=260f)
        capture("customize-320-font2")
        compose.onNodeWithTag("choice-typography.fontId").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-save-personal").assertIsDisplayed();compose.onNodeWithTag("theme-cancel").assertIsDisplayed()
        compose.onNodeWithTag("theme-save-personal").performClick();compose.onNodeWithTag("personal-name").assertIsDisplayed()
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).assertIsDisplayed();assertDialogFont("Save",2f);assertDialogInset();captureDialog("personal-save-320-font2")
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h850dp-mdpi") fun themes_320dp_200percent_keeps_name_row_and_menu_reachable() {
        owner.begin(ThemeCatalog.classic)
        content(320,850,2f) {val state by owner.state.collectAsState();ThemeBrowserScreen(owner,state,"",false,{},{},{})}
        awaitPreview()
        assertOneLine(compose.onAllNodesWithText("Classic",useUnmergedTree=true)[0])
        compose.onNodeWithText("Customize",useUnmergedTree=true).assertDoesNotExist()
        compose.onNodeWithTag("theme-menu-classic-white-on-black").assertIsDisplayed()
        compose.onNodeWithTag("theme-apply").assertIsDisplayed();compose.onNodeWithTag("theme-cancel").assertIsDisplayed()
        capture("themes-320-font2")
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h850dp-mdpi") fun picker_320dp_200percent_keeps_visual_controls_and_footer_reachable() {
        owner.begin(ThemeCatalog.classic)
        content(320,850,2f) {val state by owner.state.collectAsState();ThemeEditorScreen(owner,state,"00427",false,{},{})}
        compose.onNodeWithTag("picker-textColor").performScrollTo().performClick()
        compose.onNodeWithTag("color-alpha-textColor").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("color-picker-confirm").assertIsDisplayed();compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).assertIsDisplayed();assertDialogFont("Text color",2f)
        assertDialogInset();captureDialog("color-picker-320-font2")
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h850dp-mdpi") fun settings_320dp_200percent_keeps_messages_actions_reachable() {
        content(320,850,2f) {SettingsScreen(SettingsState(ready=true),"Classic","Classic",{},{},{},{},{})}
        compose.onNodeWithTag("settings-history").performScrollTo().assertIsDisplayed();capture("settings-320-font2")
        compose.onNodeWithTag("settings-use-theme").assertDoesNotExist()
        compose.onNodeWithTag("settings-reset-theme").assertDoesNotExist();capture("settings-320-font2-actions")
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi") fun clear_dialog_landscape_is_centered_with_reachable_actions() {
        content(850,393) {history(HistoryUiState(entries=entries,loading=false,clearCount=4,clearDialogVisible=true))}
        compose.onNodeWithText("Cancel").assertIsDisplayed();compose.onNodeWithTag("clear-history-confirm").assertIsDisplayed()
        assertDialogInset();captureDialog("clear-dialog-landscape")
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h850dp-mdpi") fun clear_dialog_320dp_200percent_keeps_cancel_before_confirmation() {
        content(320,850,2f) {history(HistoryUiState(loading=false,clearCount=500,clearDialogVisible=true))}
        compose.onNodeWithText("Cancel").assertIsDisplayed().assert(SemanticsMatcher.expectValue(SemanticsProperties.TraversalIndex,1f))
        compose.onNodeWithTag("clear-history-confirm").assertIsDisplayed();assertDialogFont("Clear all history?",2f)
        compose.runOnIdle {org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView.dispatchWindowFocusChanged(true)}
        compose.onNodeWithText("Cancel").assertIsFocused();assertDialogInset();captureDialog("clear-dialog-320-font2")
    }
    @Test @Config(sdk=[36],qualifiers="w393dp-h480dp-mdpi") fun reduced_height_theme_body_scrolls_above_pinned_apply_cancel() {
        owner.begin(ThemeCatalog.classic)
        content(393,480) {val state by owner.state.collectAsState();ThemeEditorScreen(owner,state,"00427",false,{},{})}
        compose.onNodeWithTag("picker-textColor").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-save-personal").assertIsDisplayed();compose.onNodeWithTag("theme-cancel").assertIsDisplayed();awaitPreview();capture("customize-ime-height-substitute")
    }
    @Test fun settings_no_longer_exposes_new_message_theme_section() {
        content {SettingsScreen(SettingsState(ready=true),"Classic White on Black","Classic White on Black",{},{},{},{},{})}
        compose.onNodeWithTag("settings-use-theme").assertDoesNotExist()
        compose.onNodeWithTag("settings-reset-theme").assertDoesNotExist()
        compose.onNodeWithText("New message theme").assertDoesNotExist()
        compose.onNodeWithText("Classic White on Black").assertDoesNotExist()
    }
    @Test fun personal_theme_named_like_a_catalog_preset_keeps_its_complete_name() {
        val theme=ThemeCatalog.classic.copy(textColor=0xFFFFFF00)
        personal.rows.value=listOf(PersonalTheme("exact-name","Classic White on Black",theme,1,1));owner.begin(theme)
        content {val state by owner.state.collectAsState();ThemeBrowserScreen(owner,state,"",false,{},{},{})}
        compose.revealThemeFilters();compose.onNodeWithTag("filter-mine").performScrollTo().performClick()
        compose.onNodeWithTag("theme-tile-exact-name").performScrollTo().assertTextContains("Classic White on Black")
        compose.onAllNodesWithText("Classic White on Black").assertCountEquals(1)
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h850dp-mdpi") fun narrow_large_text_footer_does_not_split_action_words() {
        owner.begin(ThemeCatalog.classic)
        content(320,850,2f) {val state by owner.state.collectAsState();ThemeEditorScreen(owner,state,"00427",false,{},{})}
        assertOneLine(compose.onNodeWithTag("theme-cancel"));compose.onNodeWithTag("theme-save-personal").assertIsDisplayed().assertTextContains("Save")
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi") fun landscape_naming_picker_and_dismissal_keep_centered_actions_reachable() {
        owner.begin(ThemeCatalog.classic)
        content(850,393) {val state by owner.state.collectAsState();ThemeEditorScreen(owner,state,"00427",false,{},{})}
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-name").performTextInput("Landscape look")
        compose.onNodeWithTag("personal-save-confirm").assertIsDisplayed().assertIsEnabled();assertDialogInset();captureDialog("personal-save-landscape")
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        compose.onNodeWithTag("picker-textColor").performScrollTo().performClick()
        compose.onNodeWithTag("color-alpha-textColor").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("hex-textColor").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("color-picker-confirm").assertIsDisplayed();assertDialogInset();captureDialog("color-picker-landscape")
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick();compose.onNode(isDialog()).assertDoesNotExist()
    }
    private fun assertOneLine(node:SemanticsNodeInteraction) {
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        node.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) {it(layouts)}
        assertEquals("Reflow the surrounding controls instead of breaking a single action/title word",1,layouts.single().lineCount)
    }
    private fun assertDialogFont(title:String,expected:Float) {
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onAllNodes(hasText(title) and hasAnyAncestor(isDialog()),useUnmergedTree=true)[0].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) {it(layouts)}
        assertEquals("The separate native dialog must actually use the requested font scale",expected,layouts.single().layoutInput.density.fontScale)
    }
    private fun assertDialogInset() {compose.runOnIdle {
        val root=org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        assertEquals(android.view.Gravity.CENTER_VERTICAL,org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.attributes.gravity and android.view.Gravity.VERTICAL_GRAVITY_MASK)
        assertEquals(0,org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.attributes.flags and android.view.WindowManager.LayoutParams.FLAG_SECURE)
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap))
        val y=bitmap.height/2
        val opaque=(0 until bitmap.width).filter {android.graphics.Color.alpha(bitmap.getPixel(it,y))>0}
        assertTrue(opaque.isNotEmpty())
        assertEquals("Native surface is horizontally centered",bitmap.width/2f,(opaque.first()+opaque.last()+1)/2f,1f)
        assertEquals("Rounded modal must be inset from the full-width native window",0,android.graphics.Color.alpha(bitmap.getPixel(8,bitmap.height/2)))
        assertTrue(android.graphics.Color.alpha(bitmap.getPixel(bitmap.width/2,bitmap.height/2))>0);bitmap.recycle()
    }}
    private fun awaitPreview() { compose.waitUntil(20000) {compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty()} }
    private fun capture(name:String) { compose.runOnIdle {
        val root=view.rootView; val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap)); write(bitmap,name); bitmap.recycle()
    } }
    private fun captureDialog(name:String) { compose.runOnIdle {
        val root=org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888);root.draw(Canvas(bitmap));write(bitmap,name);bitmap.recycle()
    } }
    private fun write(bitmap:Bitmap,name:String) { File("build/reports/night-console/companion/$name.png").apply {parentFile!!.mkdirs()}.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)} }
}
