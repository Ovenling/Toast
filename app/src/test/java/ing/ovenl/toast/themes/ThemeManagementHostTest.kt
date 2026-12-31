package ing.ovenl.toast.themes

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.data.PersonalTheme
import ing.ovenl.toast.ui.ToastChrome
import ing.ovenl.toast.ui.ToastChromeTheme
import java.io.File
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

/** Production native-host UI journeys; does not claim physical Android execution. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeManagementHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val repository=ThemeEditorViewModelTest.Personal()
    private val owner=ThemeEditorViewModel(repository,scope)
    private lateinit var view:View
    private val personal=PersonalTheme("amber","My amber",ThemeCatalog.classic.copy(textColor=0xFFFFBB55),1,1)
    @After fun cleanup() {scope.cancel()}
    private fun content(rows:List<PersonalTheme> = emptyList(),width:Int=393,height:Int=850,font:Float=1f,restoration:StateRestorationTester?=null) {
        org.robolectric.RuntimeEnvironment.setFontScale(font)
        repository.rows.value=rows
        owner.begin(rows.firstOrNull()?.snapshot ?: ThemeCatalog.classic)
        if(rows.isNotEmpty()) owner.select(rows.first().snapshot,rows.first().id)
        val body:@Composable ()->Unit={
            view=LocalView.current
            var editing by rememberSaveable {mutableStateOf(false)}
            val state by owner.state.collectAsState()
            CompositionLocalProvider(LocalDensity provides Density(1f,font)) {ToastChromeTheme {Surface(Modifier.requiredSize(width.dp,height.dp),color=ToastChrome.Background) {
                if(editing) ThemeEditorScreen(owner,state,"Order 4827",false,{owner.discardCustomization();editing=false},{owner.cancel();editing=false})
                else ThemeBrowserScreen(owner,state,"Order 4827",false,{owner.beginCustomization();editing=true},{},{})
            }}}
        }
        if(restoration==null) compose.setContent(body) else restoration.setContent(body)
    }
    private fun menu(id:String) {compose.onNodeWithTag("theme-menu-$id").performScrollTo().performClick()}
    private fun customize(id:String) {menu(id);compose.onNodeWithTag("theme-customize").performClick()}
    private fun preview(name:String) {
        compose.waitUntil(20_000) {compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("editor-preview-sign").assertContentDescriptionEquals(name)
    }
    @Test fun picker_preview_uses_theme_name_and_has_no_standalone_customize_strip() {
        content();preview("Classic")
        compose.onNodeWithTag("theme-customize").assertDoesNotExist()
        compose.onAllNodesWithText("Classic").assertCountEquals(1)
        menu("classic-white-on-black")
        compose.onNodeWithText("Delete").assertDoesNotExist()
        compose.onNodeWithTag("theme-customize").assertIsDisplayed().performClick()
        compose.onNodeWithTag("theme-editor-root").assertExists()
    }
    @Test fun customizing_already_selected_builtin_preserves_its_original_motif_seed() {
        content()
        val evergreen=ThemeCatalog.presets.first {it.id=="evergreen"}
        compose.runOnIdle {owner.begin(evergreen.snapshot)}
        compose.onNodeWithTag("filter-Christmas").performScrollTo().performClick()
        customize("evergreen")
        assertEquals(evergreen.snapshot,owner.state.value.working)
        assertNull(owner.state.value.customizationTarget)
    }
    @Test fun unlisted_restored_custom_snapshot_has_a_preview_menu_without_losing_its_recipe() {
        content()
        val snapshot=ThemeCatalog.classic.copy(textColor=0xFF123456,seed=3498)
        compose.runOnIdle {owner.begin(snapshot)}
        compose.onNodeWithTag("theme-menu-current").performClick()
        compose.onNodeWithText("Delete").assertDoesNotExist()
        compose.onNodeWithTag("theme-customize").performClick()
        assertEquals(snapshot,owner.state.value.working)
        assertNull(owner.state.value.customizationTarget)
    }
    @Test fun customizing_builtin_from_identical_personal_theme_does_not_target_that_personal_row() {
        val evergreen=ThemeCatalog.presets.first {it.id=="evergreen"}
        content(listOf(personal.copy(snapshot=evergreen.snapshot)))
        compose.onNodeWithTag("filter-Christmas").performScrollTo().performClick()
        compose.onNodeWithTag("theme-tile-evergreen").assertIsNotSelected()
        customize("evergreen")
        assertNull(owner.state.value.customizationTarget)
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-mode-update").assertDoesNotExist()
    }
    @Test fun personal_rows_are_compact_and_duplicate_appearances_have_one_selection() {
        content(listOf(personal,personal.copy(id="copy",name="Amber copy")))
        val row=compose.onNodeWithTag("theme-tile-amber").fetchSemanticsNode().boundsInRoot
        val second=compose.onNodeWithTag("theme-tile-copy").fetchSemanticsNode().boundsInRoot
        assertTrue("Single compact row per theme",second.top-row.top<=68f)
        compose.onNodeWithTag("theme-tile-amber").assertIsSelected()
        compose.onNodeWithTag("theme-tile-copy").assertIsNotSelected()
        compose.onNodeWithText("Delete").assertDoesNotExist()
        preview("My amber");capture("my-themes-portrait")
        menu("copy")
        compose.runOnIdle {assertEquals("amber",owner.state.value.selectedPersonalId)}
        compose.onNodeWithTag("theme-customize").performClick()
        compose.runOnIdle {assertEquals("copy",owner.state.value.selectedPersonalId)}
        preview("Amber copy")
    }
    @Test fun editing_personal_theme_defaults_to_update_and_preserves_identity() {
        content(listOf(personal));customize("amber")
        compose.runOnIdle {owner.set("textColor",ControlValue.Color(0xFF11CC99))}
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-mode-update").assertIsSelected()
        compose.onNodeWithTag("personal-name").assertTextContains("My amber")
        compose.onNodeWithTag("personal-save-confirm").assertTextEquals("Update theme")
        capture("update-theme-dialog")
        compose.onNodeWithTag("personal-save-confirm").performClick()
        compose.waitUntil {repository.rows.value.single().snapshot.textColor==0xFF11CC99}
        assertEquals("amber",repository.rows.value.single().id)
        assertEquals(1L,repository.rows.value.single().createdAt)
    }
    @Test fun editing_personal_theme_can_save_separate_copy_and_keep_original() {
        content(listOf(personal));customize("amber")
        compose.runOnIdle {owner.set("textColor",ControlValue.Color(0xFF11CC99))}
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-mode-new").performClick().assertIsSelected()
        compose.onNodeWithTag("personal-name").assertTextContains("My amber copy")
        compose.onNodeWithTag("personal-save-confirm").assertTextEquals("Save as new").performClick()
        compose.waitUntil {repository.rows.value.size==2}
        assertEquals(personal,repository.rows.value.first {it.id==personal.id})
        assertEquals("My amber copy",repository.rows.value.first {it.id!=personal.id}.name)
    }
    @Test fun custom_delete_is_guarded_and_cancelling_keeps_the_theme() {
        content(listOf(personal));menu("amber")
        compose.onNodeWithTag("delete-personal-amber").performClick()
        assertEquals(listOf(personal),repository.rows.value)
        compose.onNodeWithTag("personal-delete-cancel").performClick()
        assertEquals(listOf(personal),repository.rows.value)
        menu("amber");compose.onNodeWithTag("delete-personal-amber").performClick()
        compose.onNodeWithTag("personal-delete-confirm").performClick()
        compose.waitUntil {repository.rows.value.isEmpty()}
        compose.onNodeWithTag("filter-Essentials").assertIsSelected()
    }
    @Test fun save_modes_keep_their_separate_names_and_dialog_cancel_keeps_edits() {
        content(listOf(personal));customize("amber")
        compose.runOnIdle {owner.set("textColor",ControlValue.Color(0xFF11CC99))}
        val working=owner.state.value.working
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-name").performTextReplacement("Renamed amber")
        compose.onNodeWithTag("personal-mode-new").performClick()
        compose.onNodeWithTag("personal-name").performTextReplacement("Evening version")
        compose.onNodeWithTag("personal-mode-update").performClick()
        compose.onNodeWithTag("personal-name").assertTextContains("Renamed amber")
        compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
        assertEquals(listOf(personal),repository.rows.value)
        assertEquals(working,owner.state.value.working)
    }
    @Test fun deletion_during_edit_offers_copy_without_resurrecting_original() {
        content(listOf(personal));customize("amber")
        compose.runOnIdle {owner.set("textColor",ControlValue.Color(0xFF11CC99));repository.rows.value=emptyList()}
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-save-confirm").performClick()
        compose.onNodeWithTag("personal-mode-update").assertIsNotEnabled()
        compose.onNodeWithTag("personal-mode-new").assertIsSelected()
        compose.onNodeWithTag("personal-save-confirm").assertTextEquals("Save as new").performClick()
        compose.waitUntil {repository.rows.value.size==1}
        assertNotEquals(personal.id,repository.rows.value.single().id)
    }
    @Test fun failed_fallback_copy_stays_in_new_mode_and_preserves_its_name_for_retry() {
        content(listOf(personal));customize("amber")
        compose.runOnIdle {owner.set("textColor",ControlValue.Color(0xFF11CC99));repository.rows.value=emptyList()}
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-save-confirm").performClick()
        compose.onNodeWithTag("personal-mode-new").assertIsSelected()
        compose.onNodeWithTag("personal-name").performTextReplacement("Recovered amber")
        compose.runOnIdle {repository.fail=true}
        compose.onNodeWithTag("personal-save-confirm").performClick()
        compose.onNodeWithTag("personal-mode-new").assertIsSelected()
        compose.onNodeWithTag("personal-name").assertTextContains("Recovered amber")
        compose.onNodeWithTag("personal-save-confirm").assertTextEquals("Save as new")
        compose.runOnIdle {repository.fail=false}
        compose.onNodeWithTag("personal-save-confirm").performClick()
        compose.waitUntil {repository.rows.value.size==1}
        assertEquals("Recovered amber",repository.rows.value.single().name)
        assertNotEquals(personal.id,repository.rows.value.single().id)
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h480dp-mdpi")
    fun short_portrait_large_type_keeps_row_menu_and_save_choices_reachable() {
        content(listOf(personal.copy(name="My long evening amber theme")),320,480,2f)
        compose.openThemeMenu("amber")
        compose.onNodeWithTag("theme-customize").performClick()
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-mode-new").performScrollTo().performClick()
        compose.onNodeWithTag("personal-name").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("personal-save-confirm").assertIsDisplayed()
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithTag("personal-save-confirm").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) {it(layouts)}
        assertEquals(2f,layouts.single().layoutInput.density.fontScale)
        capture("save-dialog-large-type")
    }
    @Test fun recreation_preserves_selected_save_mode_and_both_name_drafts() {
        val restoration=StateRestorationTester(compose)
        content(listOf(personal),restoration=restoration);customize("amber")
        compose.onNodeWithTag("theme-save-personal").performClick()
        compose.onNodeWithTag("personal-name").performTextReplacement("Renamed original")
        compose.onNodeWithTag("personal-mode-new").performClick()
        compose.onNodeWithTag("personal-name").performTextReplacement("Separate evening")
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("personal-mode-new").assertIsSelected()
        compose.onNodeWithTag("personal-name").assertTextContains("Separate evening")
        compose.onNodeWithTag("personal-mode-update").performClick()
        compose.onNodeWithTag("personal-name").assertTextContains("Renamed original")
        assertEquals(listOf(personal),repository.rows.value)
        assertEquals(personal.id,owner.state.value.customizationPersonalId)
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_keeps_full_height_choices_and_name_inside_preview() {
        content(listOf(personal,personal.copy(id="copy",name="Amber copy")),850,393)
        preview("My amber")
        val pane=compose.onNodeWithTag("theme-browser-list-pane").fetchSemanticsNode().boundsInRoot
        val sign=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertTrue(sign.right<=pane.left)
        assertEquals(393f,pane.height,.1f)
        compose.onNodeWithTag("theme-customize").assertDoesNotExist()
        capture("my-themes-landscape")
    }
    private fun capture(name:String)=compose.runOnIdle {
        val root=ShadowDialog.getLatestDialog()?.takeIf {it.isShowing}?.window?.decorView ?: view.rootView
        val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/reports/theme-management/$name.png").apply {parentFile!!.mkdirs()}.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }
}
