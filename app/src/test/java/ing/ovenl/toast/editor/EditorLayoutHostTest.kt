package ing.ovenl.toast.editor

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Insets
import android.view.View
import android.view.WindowInsets as NativeInsets
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.themes.ThemeCatalog
import ing.ovenl.toast.themes.ThemePlayback
import ing.ovenl.toast.ui.ToastChrome
import ing.ovenl.toast.ui.ToastChromeTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Actual native Compose layout/input checks; physical keyboard and rotation remain device gates. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorLayoutHostTest {
    @get:Rule val compose=createComposeRule()
    private var state by mutableStateOf(candidate("007 Ada"))
    private var width by mutableStateOf(393)
    private var height by mutableStateOf(850)
    private var landscape by mutableStateOf(false)
    private var saves=0
    private var shows=0
    private val playback=ThemePlayback()
    private lateinit var view:View
    private fun candidate(text:String,composition:TextRange?=null)=EditorState(
        Draft("layout",text,ThemeCatalog.classic,true,0),
        InputPolicy().validate(text,composition!=null,AndroidTextBoundaries()),
        value=TextFieldValue(text,TextRange(text.length),composition),hydrated=true,
        historyNoticeVisible=false,newMessageDefaultTheme=ThemeCatalog.classic)
    private fun content(w:Int=393,h:Int=850,font:Float=1f,explanation:String?=null,themeLabel:String?=null,insetView:InsetView?=null) {
        width=w;height=h;landscape=w>h
        compose.setContent {
            val configuration=Configuration(LocalConfiguration.current).apply {
                orientation=if(landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            }
            view=LocalView.current
            CompositionLocalProvider(LocalDensity provides Density(1f,font),LocalConfiguration provides configuration,
                LocalView provides (insetView ?: view)) {
                ToastChromeTheme { Surface(Modifier.requiredSize(width.dp,height.dp),color=ToastChrome.Background) {
                    EditorScreen(state,{ action -> when(action) {
                        is EditorAction.Edit -> state=state.copy(value=action.value,draft=state.draft.copy(message=action.value.text),
                            inputDecision=InputPolicy().validate(action.value.text,action.value.composition!=null,AndroidTextBoundaries()))
                        is EditorAction.SetSaveToHistory -> { saves++;state=state.copy(draft=state.draft.copy(saveToHistory=action.enabled)) }
                        EditorAction.Show -> shows++
                        else -> Unit
                    } },explanation=explanation,themeLabel=themeLabel,previewPlayback=playback)
                } }
            }
        }
    }
    @Test fun portrait_preview_spans_the_available_screen_width_and_keeps_its_16_by_9_aspect() {
        content()
        val root=bounds("editor-root")
        for(tag in listOf("editor-preview")) {
            val target=bounds(tag)
            assertEquals("$tag reaches the left edge",root.left,target.left,.1f)
            assertEquals("$tag reaches the right edge",root.right,target.right,.1f)
        }
        val preview=bounds("editor-preview")
        assertEquals("Portrait Main uses the canonical landscape sign",16f/9f,preview.width/preview.height,.01f)
        compose.onNodeWithTag("message-edit-affordance").assertDoesNotExist()
        compose.onNodeWithText("Tap to edit your message").assertDoesNotExist()
        compose.runOnIdle { height=700 }
        assertEquals("A shorter portrait window must not change the full-width sign size",preview,bounds("editor-preview"))
        capture("portrait")
    }
    @Test fun main_has_no_per_message_privacy_switch_or_privacy_callbacks() {
        content()
        compose.onNodeWithTag("dont-save-message-row").assertDoesNotExist()
        compose.onAllNodes(isToggleable(),useUnmergedTree=true).assertCountEquals(0)
        assertEquals(0,saves)
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_keeps_one_directly_editable_preview_left_of_theme_and_pinned_actions() {
        content(850,393)
        assertLandscapeGeometry()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(1)
        compose.onNodeWithTag("message-input").performTextInputSelection(TextRange(0,3))
        compose.onNodeWithTag("message-input").performTextInput("0042")
        assertEquals("0042 Ada",state.value.text)
        compose.onNodeWithTag("message-input").assertIsFocused()
        compose.onNodeWithTag("show-button").performClick()
        assertEquals(1,shows)
        capture("landscape")
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_appbar_spans_both_columns_above_preview_and_controls() {
        content(850,393)
        val root=bounds("editor-root"); val preview=bounds("editor-preview"); val controls=bounds("browse-themes")
        val mark=bounds("toast-mark"); val settings=bounds("open-settings")
        assertTrue("App mark belongs at the full-screen left edge: $mark", mark.left < root.left+24f)
        assertTrue("Settings belongs at the full-screen right edge: $settings", settings.right > root.right-24f)
        assertTrue("The whole toolbar is above both columns", maxOf(mark.bottom,settings.bottom)<=minOf(preview.top,controls.top))
    }
    @Test @Config(sdk=[36],qualifiers="w850dp-h393dp-mdpi")
    fun landscape_scrolls_recovery_without_moving_preview_or_show() {
        content(850,393,explanation="Recovery context with readable details. ".repeat(25))
        val preview=bounds("editor-preview");val show=bounds("show-button")
        compose.runOnIdle { playback.renderingFailed() }
        compose.onNodeWithText("Retry background").performScrollTo().assertIsDisplayed()
        assertEquals(preview,bounds("editor-preview"));assertEquals(show,bounds("show-button"))
        val retry=compose.onNodeWithText("Retry background").fetchSemanticsNode().boundsInRoot
        assertTrue("Renderer recovery belongs in the control pane",retry.left>=preview.right)
        compose.onNodeWithText("Retry background").performClick()
        assertFalse(playback.failed)
        compose.onNodeWithTag("browse-themes").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("show-button").assertIsDisplayed()
    }
    @Test @Config(sdk=[36],qualifiers="w640dp-h320dp-mdpi")
    fun small_landscape_at_200_percent_retains_editing_scrolling_and_whole_action_targets() {
        content(640,320,2f,themeLabel="My specially named amber theme with a long title")
        assertLandscapeGeometry()
        compose.onNodeWithTag("browse-themes").performScrollTo().assertIsDisplayed()
        assertInside("editor-preview");assertInside("show-button")
        compose.onNodeWithTag("message-input").performTextInput("!")
        assertEquals("007 Ada!",state.value.text)
        capture("small-landscape-font2")
    }
    @Test @Config(sdk=[36],qualifiers="w1200dp-h300dp-mdpi")
    fun wide_short_landscape_fits_complete_preview_aspect_inside_available_height() {
        content(1200,300)
        assertLandscapeGeometry()
        assertInside("editor-preview")
        assertEquals(16f/9f,bounds("editor-preview").width/bounds("editor-preview").height,.02f)
        capture("wide-short-landscape")
    }
    @Test @Config(sdk=[36],qualifiers="w320dp-h480dp-mdpi")
    fun short_portrait_large_text_retains_full_width_preview_and_accessible_show() {
        content(320,480,2f)
        compose.onNodeWithTag("editor-preview").performScrollTo().assertIsDisplayed()
        assertEquals(bounds("editor-root").width,bounds("editor-preview").width,.1f)
        assertEquals(16f/9f,bounds("editor-preview").width/bounds("editor-preview").height,.01f)
        assertInside("show-button")
        compose.onNodeWithTag("browse-themes").performScrollTo().assertIsDisplayed()
        capture("short-portrait-font2")
    }
    @Test fun navigation_and_ime_insets_keep_full_width_targets_inside_the_safe_screen() {
        val context=androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        val insets=InsetView(context)
        content(insetView=insets)
        compose.runOnIdle { insets.dispatch(24,28,300) }
        val root=bounds("editor-root")
        assertEquals(24f,root.top,.1f);assertEquals(550f,root.bottom,.1f)
        assertEquals(root.width,bounds("editor-preview").width,.1f)
        assertEquals(16f/9f,bounds("editor-preview").width/bounds("editor-preview").height,.01f)
        assertInside("show-button")
        assertEquals(12f,root.bottom-bounds("show-button").bottom,.1f)
    }
    @Test @Config(sdk=[36],qualifiers="w640dp-h320dp-mdpi")
    fun landscape_ime_at_200_percent_keeps_controls_and_complete_show_reachable() {
        val context=androidx.test.core.app.ApplicationProvider.getApplicationContext<Context>()
        val insets=InsetView(context)
        content(640,320,2f,insetView=insets)
        compose.runOnIdle { insets.dispatch(24,28,180) }
        val preview=bounds("editor-preview")
        assertInside("editor-preview")
        compose.onNodeWithTag("browse-themes").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("show-button").performScrollTo().assertIsDisplayed()
        assertInside("show-button")
        assertTrue("Show retains its complete accessible touch target",bounds("show-button").height>=48f)
        assertEquals("Scrolling controls cannot move the native preview",preview,bounds("editor-preview"))
        capture("landscape-ime-font2")
    }
    @Test fun rotating_the_layout_retains_native_focus_selection_and_composing_original() {
        content()
        fun dispatchIme(bottom:Int) {
            view.dispatchApplyWindowInsets(NativeInsets.Builder()
                .setInsets(NativeInsets.Type.ime(),Insets.of(0,0,0,bottom))
                .setVisible(NativeInsets.Type.ime(),bottom>0).build())
        }
        compose.onNodeWithTag("message-input").performClick().performTextInputSelection(TextRange(1,4))
        val nativeNode=compose.onNodeWithTag("message-input").fetchSemanticsNode().id
        compose.runOnIdle {
            state=state.copy(value=state.value.copy(composition=TextRange(0,3)),
                inputDecision=InputPolicy().validate(state.value.text,true,AndroidTextBoundaries()))
            width=850;height=393;landscape=true
        }
        fun assertRetained() {
            compose.onAllNodes(hasSetTextAction()).assertCountEquals(1)
            assertEquals("The native field itself survives the pane move",nativeNode,compose.onNodeWithTag("message-input").fetchSemanticsNode().id)
            compose.onNodeWithTag("message-input").assertIsFocused()
            assertEquals("007 Ada",state.value.text)
            assertEquals(TextRange(1,4),state.value.selection)
            assertEquals(TextRange(0,3),state.value.composition)
            compose.onNodeWithTag("show-button").assertIsNotEnabled()
        }
        assertRetained()
        compose.runOnIdle { dispatchIme(180) }
        assertRetained()
        compose.runOnIdle { width=393;height=850;landscape=false }
        assertRetained()
        compose.runOnIdle { dispatchIme(0) }
        assertRetained()
    }
    private fun bounds(tag:String)=compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
    private fun assertLandscapeGeometry() {
        val preview=bounds("editor-preview")
        val theme=bounds("browse-themes");val show=bounds("show-button")
        assertTrue("Theme controls must be right of the preview: preview=$preview, theme=$theme",preview.right<=theme.left)
        assertTrue("Footer must be right of the preview",preview.right<=show.left)
        assertTrue("Landscape preview retains a useful height",preview.height>=120f)
        assertInside("show-button")
    }
    private fun assertInside(tag:String) {
        val root=bounds("editor-root");val target=compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("$tag stays within $root: $target",target.left>=root.left && target.top>=root.top && target.right<=root.right && target.bottom<=root.bottom)
    }
    private fun capture(name:String) {
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty() }
        compose.runOnIdle {
        val root=view.rootView;val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bitmap))
        File("build/reports/editor-layout-refinement/$name.png").apply { parentFile!!.mkdirs() }.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) }
        bitmap.recycle()
        }
    }
    private class InsetView(context:Context):View(context) {
        private var insets=NativeInsets.Builder().build()
        override fun getRootWindowInsets()=insets
        fun dispatch(top:Int,bottom:Int,ime:Int) {
            insets=NativeInsets.Builder()
                .setInsets(NativeInsets.Type.statusBars(),Insets.of(0,top,0,0))
                .setInsets(NativeInsets.Type.navigationBars(),Insets.of(0,0,0,bottom))
                .setInsets(NativeInsets.Type.ime(),Insets.of(0,0,0,ime))
                .setVisible(NativeInsets.Type.systemBars(),true).setVisible(NativeInsets.Type.ime(),ime>0).build()
            dispatchApplyWindowInsets(insets)
        }
    }
}
