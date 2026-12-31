package ing.ovenl.toast.themes

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets as NativeInsets
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeEditorLayoutHostTest {
    @get:Rule val compose=createComposeRule()
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val owner=ThemeEditorViewModel(ThemeEditorViewModelTest.Personal(),scope)
    private lateinit var view:View
    private lateinit var insetView:InsetView
    @After fun cleanup() {scope.cancel()}
    private fun content(width:Int=393,height:Int=850,font:Float=1f,insetFixture:Boolean=false,message:String="00427") {
        compose.setContent {CompositionLocalProvider(LocalDensity provides Density(1f,font)) {
            view=LocalView.current
            insetView=remember {InsetView(view.context)}
            CompositionLocalProvider(LocalView provides if(insetFixture) insetView else view) {
                ToastChromeTheme {Surface(Modifier.requiredSize(width.dp,height.dp),color=ToastChrome.Background) {
                    val state by owner.state.collectAsState()
                    ThemeEditorScreen(owner,state,message,false,{},{})
                }}
            }
        }}
    }
    @Test fun portrait_section_tabs_stay_directly_below_preview_after_scrolling() {
        content()
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        val tabs=compose.onNodeWithTag("theme-sections").fetchSemanticsNode().boundsInRoot
        assertEquals(preview.bottom,tabs.top,.1f)
        compose.expandThemeSpacing(); compose.onNodeWithTag("slider-layout.paddingDp").performScrollTo().assertIsDisplayed()
        assertEquals(tabs,compose.onNodeWithTag("theme-sections").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag("section-Background").assertIsDisplayed().performClick()
        compose.onNodeWithTag("choice-rendererId").performScrollTo().assertIsDisplayed()
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_section_tabs_stay_at_the_top_of_the_right_pane_after_scrolling() {
        content(850,393)
        val root=compose.onNodeWithTag("theme-editor-root").fetchSemanticsNode().boundsInRoot
        val tabs=compose.onNodeWithTag("theme-sections").fetchSemanticsNode().boundsInRoot
        assertEquals(root.top,tabs.top,.1f)
        compose.expandThemeSpacing(); compose.onNodeWithTag("slider-layout.paddingDp").performScrollTo().assertIsDisplayed()
        assertEquals(tabs,compose.onNodeWithTag("theme-sections").fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithTag("section-Decorations").assertIsDisplayed().performClick()
        compose.onNodeWithTag("slider-layout.borderWidthDp").performScrollTo().assertIsDisplayed()
    }
    @Test fun blank_message_preview_has_no_sample_caption_or_readability_controls() {
        content(message="")
        capture("blank-message")
        compose.onNodeWithText("Sample preview. Your message stays unchanged.").assertDoesNotExist()
        compose.onNodeWithTag("section-Decorations").assertIsDisplayed().performClick()
        for (tag in listOf("toggle-readability.enabled","hex-readability.plateColor","slider-readability.plateOpacity","theme-repair"))
            compose.onNodeWithTag(tag).assertDoesNotExist()
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h480dp-mdpi")
    fun compact_portrait_keeps_tabs_available_above_deep_controls() {
        content(320,480,2f)
        compose.expandThemeSpacing()
        compose.expandThemeSpacing(); compose.onNodeWithTag("slider-layout.paddingDp").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-sections").assertIsDisplayed()
        val before=compose.onNodeWithTag("theme-sections").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithTag("section-Background").performScrollTo().performClick()
        compose.onNodeWithTag("choice-rendererId").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-sections").assertIsDisplayed()
        assertEquals(before.top,compose.onNodeWithTag("theme-sections").fetchSemanticsNode().boundsInRoot.top,.1f)
    }
    @Test fun portrait_preview_is_full_width_and_stays_pinned_while_settings_scroll() {
        content()
        val root=compose.onNodeWithTag("theme-editor-root").fetchSemanticsNode().boundsInRoot
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertEquals(root.left,preview.left,.1f); assertEquals(root.right,preview.right,.1f)
        compose.expandThemeSpacing(); compose.onNodeWithTag("slider-layout.paddingDp").performScrollTo().assertIsDisplayed()
        assertEquals(preview,compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot)
        capture("portrait-scrolled")
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_keeps_header_preview_and_actions_left_and_full_height_settings_right() {
        content(850,393)
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        val sections=compose.onNodeWithTag("theme-sections").fetchSemanticsNode().boundsInRoot
        val settings=compose.onNodeWithTag("theme-editor-settings").fetchSemanticsNode().boundsInRoot
        val back=compose.onNodeWithTag("theme-back-browser").fetchSemanticsNode().boundsInRoot
        val apply=compose.onNodeWithTag("theme-save-personal").fetchSemanticsNode().boundsInRoot
        assertTrue(preview.right<=sections.left && back.right<=425f && back.bottom<=preview.top)
        assertTrue(apply.right<=425f && apply.top>=preview.bottom)
        assertEquals(0f,settings.top,.1f); assertEquals(393f,settings.bottom,.1f)
        compose.expandThemeSpacing(); compose.onNodeWithTag("slider-layout.paddingDp").performScrollTo().assertIsDisplayed()
        assertEquals(preview,compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot)
        capture("landscape-scrolled")
    }
    @Test fun arbitrary_weight_numeric_edit_changes_state_without_moving_pinned_preview() {
        content()
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        compose.openThemeNumber("typography.weight")
        compose.onNodeWithTag("number-typography.weight").performTextReplacement("537")
        compose.onNodeWithTag("number-apply-typography.weight").performClick()
        assertEquals(537,owner.state.value.working.typography.weight)
        assertEquals(preview,compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot)
        capture("portrait-weight537")
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h480dp-mdpi")
    fun short_portrait_large_font_keeps_all_controls_and_actions_reachable() {
        content(320,480,2f)
        compose.waitUntil(20_000) {compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithTag("theme-editor-settings").performScrollToNode(hasTestTag("choice-typography.weight"))
        compose.onNodeWithTag("choice-typography.weight").performScrollTo().assertIsDisplayed()
        compose.expandThemeSpacing(); compose.onNodeWithTag("slider-layout.paddingDp").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-save-personal").assertIsDisplayed()
        compose.onNodeWithTag("theme-save-personal").assertIsDisplayed()
        compose.onNodeWithTag("theme-cancel").assertIsDisplayed()
        capture("short-portrait-font2",expectPreview=false)
    }
    @Test @Config(sdk=[36],qualifiers="w640dp-h360dp-mdpi")
    fun landscape_large_font_keeps_preview_and_settings_usable() {
        content(640,360,2f)
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertTrue("Preview retains usable height: $preview",preview.height>=48f)
        assertEquals(16f/9f,preview.width/preview.height,.03f)
        compose.onNodeWithTag("choice-typography.weight").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-save-personal").assertIsDisplayed()
        compose.onNodeWithTag("theme-save-personal").assertIsDisplayed()
        compose.onNodeWithTag("theme-cancel").assertIsDisplayed()
        capture("landscape-font2")
    }
    @Test fun system_and_keyboard_insets_keep_footer_above_keyboard_and_numeric_controls_reachable() {
        content(insetFixture=true)
        compose.runOnIdle {insetView.dispatch(24,28,310)}
        val root=compose.onNodeWithTag("theme-editor-root").fetchSemanticsNode().boundsInRoot
        val apply=compose.onNodeWithTag("theme-save-personal").fetchSemanticsNode().boundsInRoot
        assertEquals(24f,root.top,.1f); assertEquals(540f,root.bottom,.1f)
        assertTrue(apply.bottom<=540f)
        compose.onNodeWithTag("choice-typography.weight").performScrollTo().assertIsDisplayed()
        capture("portrait-ime-insets")
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_keyboard_and_bars_keep_left_actions_above_keyboard_and_right_settings_reachable() {
        content(850,393,insetFixture=true)
        compose.runOnIdle {insetView.dispatch(24,28,160)}
        val root=compose.onNodeWithTag("theme-editor-root").fetchSemanticsNode().boundsInRoot
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        val apply=compose.onNodeWithTag("theme-save-personal").fetchSemanticsNode().boundsInRoot
        val settings=compose.onNodeWithTag("theme-editor-settings").fetchSemanticsNode().boundsInRoot
        assertEquals(24f,root.top,.1f); assertEquals(233f,root.bottom,.1f)
        assertTrue(apply.bottom<=233f && apply.top>=preview.bottom)
        assertEquals(root.top,settings.top,.1f); assertEquals(root.bottom,settings.bottom,.1f)
        assertEquals(16f/9f,preview.width/preview.height,.03f)
        compose.onNodeWithTag("choice-typography.weight").performScrollTo().assertIsDisplayed()
        capture("landscape-ime-insets")
    }
    @Test @Config(sdk=[36],qualifiers="w640dp-h360dp-mdpi")
    fun short_landscape_large_font_with_keyboard_keeps_preview_save_and_both_actions_reachable() {
        content(640,360,2f,insetFixture=true)
        compose.runOnIdle {insetView.dispatch(24,28,160)}
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertTrue("Combined constraints must not collapse preview: $preview",preview.height>=48f)
        compose.onNodeWithTag("theme-save-personal").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-cancel").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("theme-save-personal").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("choice-typography.weight").performScrollTo().assertIsDisplayed()
        capture("landscape-font2-ime-insets")
        compose.onNodeWithTag("editor-preview").performScrollTo().assertIsDisplayed()
        val fullPreview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertEquals("Scrolling the left pane must reveal the complete preview",16f/9f,fullPreview.width/fullPreview.height,.03f)
        capture("landscape-font2-ime-preview")
    }
    private fun capture(name:String,expectPreview:Boolean=true) {
        if(expectPreview) compose.waitUntil(20_000) {compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty()}
        compose.runOnIdle {
        val root=view.rootView; val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/reports/customizer-refinement/$name.png").apply {parentFile!!.mkdirs()}.outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
        bitmap.recycle()
    }}
    private class InsetView(context:Context):View(context) {
        private var insets=NativeInsets.Builder().build()
        override fun getRootWindowInsets()=insets
        fun dispatch(top:Int,bottom:Int,ime:Int) {
            insets=NativeInsets.Builder().setInsets(NativeInsets.Type.statusBars(),Insets.of(0,top,0,0))
                .setInsets(NativeInsets.Type.navigationBars(),Insets.of(0,0,0,bottom))
                .setInsets(NativeInsets.Type.ime(),Insets.of(0,0,0,ime))
                .setVisible(NativeInsets.Type.systemBars(),true).setVisible(NativeInsets.Type.ime(),ime>0).build()
            dispatchApplyWindowInsets(insets)
        }
    }
}
