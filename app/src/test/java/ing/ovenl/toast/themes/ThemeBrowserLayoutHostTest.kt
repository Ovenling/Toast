package ing.ovenl.toast.themes

import android.content.Context
import android.graphics.Insets
import android.view.WindowInsets as NativeInsets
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
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.data.PersonalTheme
import ing.ovenl.toast.ui.ToastChrome
import ing.ovenl.toast.ui.ToastChromeTheme
import kotlinx.coroutines.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Real Compose layout and selection behavior; synthetic host fixtures, not device evidence. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeBrowserLayoutHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val repository=ThemeEditorViewModelTest.Personal()
    private val owner=ThemeEditorViewModel(repository,scope)
    private lateinit var view:View
    @After fun cleanup() { scope.cancel() }
    private val personal=PersonalTheme("my-theme","My amber",ThemeCatalog.classic.copy(textColor=0xFFFFBB55),1,1)
    private fun content(width:Int=393,height:Int=850,font:Float=1f,body:@Composable ()->Unit) {
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,font)) {
            view=LocalView.current
            ToastChromeTheme { Surface(Modifier.requiredSize(width.dp,height.dp),color=ToastChrome.Background) { body() } }
        } }
    }
    @Composable private fun browser(state:ThemeEditorState=ThemeEditorState(loading=false)) {
        ThemeBrowserScreen(owner,state,"00427",false,{},{},{})
    }
    private fun assertSelected(tag:String) = compose.onNodeWithTag(tag).assert(SemanticsMatcher.expectValue(SemanticsProperties.Selected,true))

    @Test fun empty_message_picker_has_no_sample_caption() {
        content { ThemeBrowserScreen(owner,ThemeEditorState(loading=false),"",false,{},{},{}) }
        awaitPreview(); capture("blank-message-no-caption")
        compose.onNodeWithText("Sample preview. Your message stays unchanged.").assertDoesNotExist()
        compose.onNodeWithTag("editor-preview-sign").assertIsDisplayed()
    }
    @Test fun evergreen_reselection_keeps_selected_row_and_catalog_name() {
        content {
            val state by owner.state.collectAsState()
            ThemeBrowserScreen(owner,state,"00427",false,{},{},{})
        }
        compose.onNodeWithTag("filter-Christmas").performScrollTo().performClick()
        compose.onNodeWithTag("theme-tile-evergreen").performScrollTo().performClick()
        assertSelected("theme-tile-evergreen")
        val first=owner.state.value.working.seed
        assertEquals("Evergreen",owner.state.value.displayName)
        compose.onNodeWithTag("theme-tile-evergreen").performClick()
        assertSelected("theme-tile-evergreen")
        assertNotEquals(first,owner.state.value.working.seed)
        assertEquals("Evergreen",owner.state.value.displayName)
    }
    @Test fun thumbnail_keeps_its_theme_name_when_editor_message_changes_or_is_blank() {
        var message by mutableStateOf("00427")
        content { ThemeBrowserScreen(owner,ThemeEditorState(loading=false),message,false,{},{},{}) }
        fun thumbnailPixels(): IntArray {
            val row=compose.onNodeWithTag("theme-tile-classic-white-on-black").fetchSemanticsNode().boundsInRoot
            lateinit var result:IntArray
            compose.runOnIdle {
                val root=view.rootView
                val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
                root.draw(Canvas(bitmap))
                result=IntArray(60*32)
                bitmap.getPixels(result,0,60,(row.left+2).toInt(),(row.center.y-16).toInt(),60,32)
                bitmap.recycle()
            }
            return result
        }
        val digits=thumbnailPixels()
        assertTrue("Theme name must be drawn in the classic thumbnail",digits.any { (it and 0x00FFFFFF)==0x00FFFFFF })
        compose.runOnIdle { message="MMMM" }
        val changed=thumbnailPixels()
        assertArrayEquals("Editing the message must not change a theme-name thumbnail",digits,changed)
        compose.runOnIdle { message="" }
        val empty=thumbnailPixels()
        compose.runOnIdle { message="Toast" }
        assertArrayEquals("Blank and Toast drafts must keep the theme name",empty,thumbnailPixels())
        assertArrayEquals("Blank draft must keep the same name preview",digits,empty)
        compose.runOnIdle { message="x".repeat(100_000) }
        assertArrayEquals("Rejected drafts must not replace names with empty swatches",digits,thumbnailPixels())
    }
    @Test fun theme_rows_are_compact_but_keep_accessible_touch_height() {
        content { browser() }
        val row=compose.onNodeWithTag("theme-tile-classic-white-on-black").fetchSemanticsNode().boundsInRoot
        assertTrue("Compact rows should be 48 to 56dp tall; was ${row.height}",row.height in 48f..56f)
    }
    @Test fun no_personal_themes_starts_in_essentials_without_all_and_keeps_personal_tab() {
        content { browser() }
        compose.onNodeWithTag("filter-all").assertDoesNotExist()
        compose.onNodeWithTag("filter-mine").assertExists()
        assertSelected("filter-Essentials")
        compose.onNodeWithTag("theme-tile-classic-white-on-black").assertExists()
        compose.onNodeWithTag("theme-tile-sunrise").assertDoesNotExist()
    }
    @Test fun personal_themes_are_the_initial_category_and_last_deletion_recovers_essentials() {
        var state by mutableStateOf(ThemeEditorState(personalThemes=listOf(personal),loading=false))
        content { browser(state) }
        assertSelected("filter-mine")
        compose.onNodeWithTag("theme-tile-my-theme").assertExists()
        compose.runOnIdle { state=state.copy(personalThemes=emptyList()) }
        assertSelected("filter-Essentials")
        compose.onNodeWithTag("filter-mine").assertExists()
    }
    @Test fun late_initial_personal_read_selects_my_themes_but_later_updates_keep_deliberate_family() {
        var state by mutableStateOf(ThemeEditorState(loading=true))
        content { browser(state) }
        compose.runOnIdle { state=state.copy(personalThemes=listOf(personal),loading=false) }
        assertSelected("filter-mine")
        compose.onNodeWithTag("filter-Gradients").performScrollTo().performClick()
        compose.runOnIdle { state=state.copy(personalThemes=emptyList()) }
        assertSelected("filter-Gradients")
        compose.runOnIdle { state=state.copy(personalThemes=listOf(personal)) }
        assertSelected("filter-Gradients")
    }
    @Test fun portrait_preview_fills_available_width_and_categories_sit_close_below() {
        content { browser() }
        val root=compose.onNodeWithTag("themes-root").fetchSemanticsNode().boundsInRoot
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertEquals(root.left,preview.left,.1f); assertEquals(root.right,preview.right,.1f)
        val filters=compose.onNodeWithTag("theme-filters").fetchSemanticsNode().boundsInRoot
        assertTrue("Categories follow preview",filters.top-preview.bottom<=4f)
        awaitPreview(); capture("portrait")
    }
    @Test fun category_row_stays_fixed_when_personal_theme_list_scrolls() {
        val rows=(1..12).map { personal.copy(id="theme-$it",name="Personal $it") }
        content { browser(ThemeEditorState(personalThemes=rows,loading=false)) }
        val filters=compose.onNodeWithTag("theme-filters").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("theme-tile-theme-12").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-filters").assertIsDisplayed()
        assertEquals(filters,compose.onNodeWithTag("theme-filters").fetchSemanticsNode().boundsInRoot)
        capture("portrait-categories-scrolled")
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_category_row_stays_fixed_when_theme_list_scrolls() {
        val rows=(1..12).map { personal.copy(id="theme-$it",name="Personal $it") }
        content(850,393) { browser(ThemeEditorState(personalThemes=rows,loading=false)) }
        val filters=compose.onNodeWithTag("theme-filters").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("theme-tile-theme-12").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-filters").assertIsDisplayed()
        assertEquals(filters,compose.onNodeWithTag("theme-filters").fetchSemanticsNode().boundsInRoot)
        capture("landscape-categories-scrolled")
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h480dp-mdpi")
    fun compact_category_row_remains_visible_above_scrolled_personal_content() {
        val rows=(1..12).map { personal.copy(id="theme-$it",name="Personal $it") }
        content(320,480,2f) { browser(ThemeEditorState(personalThemes=rows,loading=false)) }
        compose.onNodeWithTag("theme-browser-content").performScrollToNode(hasTestTag("theme-tile-theme-12"))
        compose.onNodeWithTag("theme-tile-theme-12").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-filters").assertIsDisplayed()
        compose.onNodeWithTag("filter-mine").assertIsDisplayed()
        capture("compact-categories-scrolled")
    }
    @Test fun portrait_preview_and_categories_stay_fixed_while_theme_list_scrolls() {
        val rows=(1..12).map { personal.copy(id="theme-$it",name="Personal $it") }
        content { browser(ThemeEditorState(personalThemes=rows,loading=false)) }
        compose.onNodeWithTag("filter-mine").performScrollTo().performClick()
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        val filters=compose.onNodeWithTag("theme-filters").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("theme-tile-theme-12").performScrollTo().assertIsDisplayed()
        assertEquals(preview,compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot)
        assertEquals(filters,compose.onNodeWithTag("theme-filters").fetchSemanticsNode().boundsInRoot)
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_places_header_preview_and_actions_left_with_full_height_picker_right() {
        content(850,393) { browser() }
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        val filters=compose.onNodeWithTag("theme-filters").fetchSemanticsNode().boundsInRoot
        val apply=compose.onNodeWithTag("theme-apply").fetchSemanticsNode().boundsInRoot
        val cancel=compose.onNodeWithTag("theme-cancel").fetchSemanticsNode().boundsInRoot
        assertTrue("Picker must be to the right of the preview",preview.right<=filters.left)
        assertTrue("Actions belong beneath the left preview",cancel.right<=425f && apply.right<=425f && cancel.top>=preview.bottom && apply.top>=preview.bottom)
        val header=compose.onNodeWithText("Themes").fetchSemanticsNode().boundsInRoot
        assertTrue("Header belongs above the left preview",header.right<=425f && header.bottom<=preview.top)
        assertTrue("Right picker starts above the preview",filters.top<preview.top)
        assertTrue(preview.height>120f)
        compose.onNodeWithTag("theme-menu-classic-white-on-black").assertIsDisplayed()
        compose.onNodeWithTag("theme-apply").assertIsDisplayed()
        awaitPreview(); capture("landscape")
    }
    @Test @Config(sdk=[36],qualifiers="w393dp-h500dp-mdpi")
    fun medium_portrait_reserves_a_full_choice_row_below_pinned_categories() {
        content(393,500) { browser() }
        assertUsableChoiceViewport()
        compose.revealThemeFilters()
        compose.onNodeWithTag("theme-tile-classic-white-on-black").performScrollTo().assertIsDisplayed()
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h480dp-mdpi")
    fun short_portrait_large_text_keeps_theme_choices_reachable() {
        content(320,480,2f) { browser() }
        assertUsableChoiceViewport()
        compose.onNodeWithTag("theme-menu-classic-white-on-black").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-apply").assertIsDisplayed()
        compose.onNodeWithTag("theme-cancel").assertIsDisplayed()
        compose.onNodeWithTag("theme-browser-content").performScrollToNode(hasTestTag("theme-tile-ocean-blue"))
        compose.onNodeWithTag("theme-tile-ocean-blue").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-filters").assertIsDisplayed()
        capture("short-portrait-font2")
    }
    @Test @Config(sdk=[36],qualifiers="w640dp-h360dp-mdpi")
    fun narrow_landscape_large_text_retains_preview_and_full_height_choices() {
        content(640,360,2f) { browser() }
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertTrue("Preview should retain a useful height",preview.height>=64f)
        compose.onNodeWithTag("theme-menu-classic-white-on-black").assertIsDisplayed()
        compose.onNodeWithTag("theme-apply").assertIsDisplayed()
        compose.onNodeWithTag("theme-cancel").assertIsDisplayed()
        compose.onNodeWithTag("theme-tile-ocean-blue").performScrollTo().assertIsDisplayed()
        awaitPreview();capture("narrow-landscape-font2")
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_large_text_keeps_choices_reachable_and_preview_inside_screen() {
        content(850,393,2f) { browser() }
        compose.onNodeWithTag("theme-menu-classic-white-on-black").assertIsDisplayed()
        compose.onNodeWithTag("theme-apply").assertIsDisplayed()
        compose.onNodeWithTag("theme-cancel").assertIsDisplayed()
        compose.onNodeWithTag("theme-tile-ocean-blue").performScrollTo().assertIsDisplayed()
        val root=compose.onNodeWithTag("themes-root").fetchSemanticsNode().boundsInRoot
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertTrue(preview.top>=root.top && preview.bottom<=root.bottom)
        assertEquals(16f/9f,preview.width/preview.height,.02f)
        awaitPreview(); capture("landscape-font2")
    }
    @Test fun long_personal_name_keeps_portrait_choices_reachable() {
        assertLongNameChoices(393,850)
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun long_personal_name_keeps_landscape_choices_reachable() {
        assertLongNameChoices(850,393)
    }
    private fun assertLongNameChoices(width:Int,height:Int) {
        val named=personal.copy(name="A personal theme with a long descriptive name ".repeat(20))
        content(width,height) { browser(ThemeEditorState(working=named.snapshot,personalThemes=listOf(named),selectedPersonalId=named.id,loading=false)) }
        compose.onAllNodesWithText(named.name,useUnmergedTree=true)[0].assertTextEquals(named.name)
        assertUsableChoiceViewport()
        compose.revealThemeFilters()
        compose.onNodeWithTag("filter-Essentials").performScrollTo().performClick()
        compose.onNodeWithTag("theme-tile-ocean-blue").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-apply").assertIsDisplayed()
    }
    private fun assertUsableChoiceViewport() {
        val viewport=compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange)).fetchSemanticsNode().boundsInRoot
        assertTrue("Theme choices must retain at least one usable row, viewport was $viewport",viewport.height>=64f)
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_renderer_failure_and_retry_flow_in_right_pane_without_overlap() {
        content(850,393) { browser() }
        compose.runOnIdle { owner.playback.renderingFailed() }
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        val failure=compose.onNodeWithText("Background rendering paused. Your message and theme settings are unchanged.").fetchSemanticsNode().boundsInRoot
        val retry=compose.onNodeWithText("Retry background").fetchSemanticsNode().boundsInRoot
        assertTrue("Failure belongs in the right pane",failure.left>=preview.right)
        assertTrue("Retry follows the failure text",retry.top>=failure.bottom)
        compose.onNodeWithText("Retry background").performScrollTo().performClick()
        compose.runOnIdle { assertFalse(owner.playback.failed) }
        compose.onNodeWithText("Retry background").assertDoesNotExist()
    }
    @Test @Config(sdk=[36],qualifiers="w1200dp-h300dp-mdpi")
    fun very_wide_landscape_preserves_preview_aspect_inside_available_height() {
        content(1200,300) { browser() }
        val root=compose.onNodeWithTag("themes-root").fetchSemanticsNode().boundsInRoot
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertTrue(preview.top>=root.top && preview.bottom<=root.bottom)
        assertEquals("Constrain width before measuring the 16:9 preview",16f/9f,preview.width/preview.height,.02f)
        compose.onNodeWithTag("theme-apply").assertIsDisplayed()
        awaitPreview(); capture("wide-short-landscape")
    }
    @Test fun footer_uses_small_bottom_gap_on_browse_and_customize() {
        var customize by mutableStateOf(false)
        content {
            if(customize) ThemeEditorScreen(owner,ThemeEditorState(loading=false),"00427",false,{},{})
            else browser()
        }
        for(tag in listOf("themes-root","theme-editor-root")) {
            val root=compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            val apply=compose.onNodeWithTag(if(customize) "theme-save-personal" else "theme-apply").fetchSemanticsNode().boundsInRoot
            assertTrue("Footer should use <=12dp after safe insets; gap ${root.bottom-apply.bottom}",root.bottom-apply.bottom<=12f)
            compose.runOnIdle { customize=true }
        }
    }
    @Test fun footer_small_gap_stays_above_navigation_inset() {
        lateinit var insetView:InsetView
        content {
            val actual=LocalView.current
            val platform=remember { InsetView(actual.context) }.also { insetView=it }
            CompositionLocalProvider(LocalView provides platform) { browser() }
        }
        compose.runOnIdle { insetView.dispatchBars(24,28) }
        val root=compose.onNodeWithTag("themes-root").fetchSemanticsNode().boundsInRoot
        val apply=compose.onNodeWithTag("theme-apply").fetchSemanticsNode().boundsInRoot
        assertEquals("Navigation inset remains outside the screen content",822f,root.bottom,.1f)
        assertEquals("Only a small visual gap remains above navigation",12f,root.bottom-apply.bottom,.1f)
    }
    private class InsetView(context:Context):View(context) {
        private var insets=NativeInsets.Builder().build()
        override fun getRootWindowInsets()=insets
        fun dispatchBars(top:Int,bottom:Int) {
            insets=NativeInsets.Builder()
                .setInsets(NativeInsets.Type.statusBars(),Insets.of(0,top,0,0))
                .setInsets(NativeInsets.Type.navigationBars(),Insets.of(0,0,0,bottom))
                .setVisible(NativeInsets.Type.systemBars(),true).build()
            dispatchApplyWindowInsets(insets)
        }
    }
    @Test fun animated_theme_browse_and_customize_have_no_pause_preview_control() {
        val animated=ThemeCatalog.presets.first { it.snapshot.motion.enabled }.snapshot
        var customize by mutableStateOf(false)
        content {
            val state=ThemeEditorState(working=animated,loading=false)
            if(customize) ThemeEditorScreen(owner,state,"00427",false,{},{}) else browser(state)
        }
        compose.onNodeWithTag("theme-pause").assertDoesNotExist()
        compose.runOnIdle { customize=true }
        compose.onNodeWithTag("theme-pause").assertDoesNotExist()
    }
    private fun awaitPreview() { compose.waitUntil(20_000) { compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty() } }
    private fun capture(name:String) { compose.runOnIdle {
        val root=view.rootView; val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/reports/picker-refinement/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    } }
}
