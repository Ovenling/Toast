package ing.ovenl.toast.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.*
import ing.ovenl.toast.ui.ToastChromeTheme
import ing.ovenl.toast.ui.ToastChrome
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.model.*
import ing.ovenl.toast.policy.*
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.themes.ThemeCatalog
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Real Compose native host layout/semantics. Physical IME and clipboard remain device gates. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36], qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class NightConsoleEditorHostTest {
    @get:Rule val compose=createComposeRule()
    private var state by mutableStateOf(candidate(""))
    private lateinit var view:View
    private var captureWidth=393
    private var captureHeight=850
    private val playback=ing.ovenl.toast.themes.ThemePlayback()
    private var historyOpens=0
    private var settingsOpens=0
    private var themeOpens=0
    private var saveChanges=0
    private var previewAdmission:ing.ovenl.toast.text.AdmissionResult?=null
    private fun candidate(text:String, composition:TextRange?=null)=EditorState(
        Draft("native",text,ThemeCatalog.classic,true,0),
        InputPolicy().validate(text,composition!=null,AndroidTextBoundaries()),
        value=TextFieldValue(text,TextRange(text.length),composition),hydrated=true,historyNoticeVisible=false,newMessageDefaultTheme=ThemeCatalog.classic)
    private fun content(width:Int=393,height:Int=850,font:Float=1f) {
        captureWidth=width;captureHeight=height
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f,font)) {
            view=LocalView.current
            ToastChromeTheme { Surface(Modifier.requiredSize(width.dp,height.dp),color=ToastChrome.Background) {
                EditorScreen(state,{ if(it is EditorAction.SetSaveToHistory) { saveChanges++; state=state.copy(draft=state.draft.copy(saveToHistory=it.enabled)) }; if(it is EditorAction.Edit) state=state.copy(value=it.value,draft=state.draft.copy(message=it.value.text),inputDecision=InputPolicy().validate(it.value.text,it.value.composition!=null,AndroidTextBoundaries())) },
                    onPreviewResult={ _,result -> previewAdmission=result },onHistory={historyOpens++},onSettings={settingsOpens++},onThemes={themeOpens++},previewPlayback=playback,foregroundActive=true)
            } }
        } }
    }
    @Test fun removed_privacy_control_does_not_change_the_restored_draft_flag() {
        state=candidate("Private").let { it.copy(draft=it.draft.copy(saveToHistory=false)) };content()
        compose.onNodeWithTag("dont-save-message-row").assertDoesNotExist()
        compose.onNodeWithText("Don't save this message").assertDoesNotExist()
        compose.onAllNodes(isToggleable(),useUnmergedTree=true).assertCountEquals(0)
        assertEquals(0,saveChanges);assertFalse(state.draft.saveToHistory)
    }
    @Test fun editor_header_and_show_have_compact_safe_area_spacing() {
        content()
        val root=compose.onNodeWithTag("editor-root").fetchSemanticsNode().boundsInRoot
        val header=compose.onNodeWithTag("open-history").fetchSemanticsNode().boundsInRoot
        val show=compose.onNodeWithTag("show-button").fetchSemanticsNode().boundsInRoot
        assertTrue("Header extra top gap is compact",header.top-root.top<=12f)
        assertTrue("Show bottom extra gap is at most 12dp",root.bottom-show.bottom<=12f)
    }
    @Test fun large_text_short_viewport_keeps_complete_show_target_inside_bounds() {
        content(320,280,2f)
        val root=compose.onNodeWithTag("editor-root").fetchSemanticsNode().boundsInRoot
        for(tag in listOf("show-button")) {
            val bounds=compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertTrue("$tag is completely inside the usable viewport",bounds.left>=root.left && bounds.top>=root.top && bounds.right<=root.right && bounds.bottom<=root.bottom)
            assertTrue("$tag keeps a 48dp target",bounds.height>=48f)
        }
    }
    @Test fun empty_screen_contains_one_native_field_inside_landscape_preview_and_no_legacy_controls() {
        content()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(1)
        val input=compose.onNodeWithTag("message-input").fetchSemanticsNode().boundsInRoot
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertTrue("The native field belongs inside the preview",preview.left<=input.left && preview.top<=input.top && preview.right>=input.right && preview.bottom>=input.bottom)
        assertEquals(16f/9f,preview.width/preview.height,.01f)
        compose.onNodeWithTag("message-edit-affordance").assertDoesNotExist()
        compose.onNodeWithText("Tap to edit your message").assertDoesNotExist()
        compose.onNodeWithText("Your message").assertIsDisplayed()
        listOf("Message","Editor","Portrait","Landscape","Tap to edit","New message","Clear text").forEach { compose.onNodeWithText(it).assertDoesNotExist() }
        compose.onNodeWithTag("show-button").assertIsDisplayed().assertIsNotEnabled()
        capture("empty-editor")
    }
    @Test fun icon_header_has_original_mark_title_then_accessible_routes_and_theme_row() {
        content()
        val logo=compose.onNodeWithTag("toast-mark").fetchSemanticsNode().boundsInRoot
        val title=compose.onNodeWithText("Toast").fetchSemanticsNode().boundsInRoot
        val history=compose.onNodeWithContentDescription("History").fetchSemanticsNode().boundsInRoot
        val settings=compose.onNodeWithContentDescription("Settings").fetchSemanticsNode().boundsInRoot
        assertTrue(logo.right<=title.left); assertTrue(title.right<=history.left); assertTrue(history.right<=settings.left)
        assertTrue(history.width>=48 && history.height>=48 && settings.width>=48 && settings.height>=48)
        compose.onNodeWithContentDescription("History").performClick(); compose.onNodeWithContentDescription("Settings").performClick()
        compose.onNodeWithTag("browse-themes").performClick()
        assertEquals(1,historyOpens);assertEquals(1,settingsOpens);assertEquals(1,themeOpens)
        compose.onNodeWithText("Classic").assertExists(); compose.onNodeWithText("White on black").assertExists()
    }
    @Test fun direct_input_preserves_selection_replacement_and_exact_unicode_spaces_zeroes_and_newlines() {
        content()
        compose.onNodeWithTag("message-input").performTextInput(" 00427\nمرحبا 👋 ")
        compose.onNodeWithTag("message-input").performTextInputSelection(TextRange(2,5))
        assertEquals(TextRange(2,5),state.value.selection)
        compose.onNodeWithTag("message-input").performTextInput("09")
        assertEquals(" 0097\nمرحبا 👋 ",state.value.text)
        compose.onNodeWithTag("message-input").assertIsFocused()
        compose.onNodeWithText("Your message").assertDoesNotExist()
        capture("editing-unicode")
    }
    @Test fun composing_and_invalid_original_stay_in_native_preview_with_show_disabled() {
        state=candidate("Aé",TextRange(1,2)); content()
        assertEquals(TextRange(1,2),state.value.composition)
        compose.onNodeWithTag("show-button").assertIsNotEnabled()
        compose.onNodeWithTag("editor-preview-sign").assertDoesNotExist()
        capture("composing-editor")
        compose.runOnIdle { state=candidate("A".repeat(241)) }
        compose.onNodeWithTag("message-input").assertTextContains("A".repeat(241))
        compose.onNodeWithTag("show-button").assertIsNotEnabled()
        compose.onNodeWithTag("editor-preview-sign").assertDoesNotExist()
        compose.onNodeWithText("Clear text").assertDoesNotExist()
        compose.onNodeWithText("New message").assertDoesNotExist()
        capture("invalid-editor")
    }
    @Test fun space_only_input_does_not_show_empty_placeholder() {
        state=candidate("   ");content()
        compose.onNodeWithText("Your message").assertDoesNotExist()
        compose.onNodeWithTag("message-input").assertTextContains("   ")
        compose.onNodeWithTag("show-button").assertIsNotEnabled()
    }
    @Test fun footer_remains_reachable_in_320dp_ime_height_at_double_font_and_input_scrolls_into_view() {
        content(320,280,2f)
        compose.onNodeWithText("Don't save this message").assertDoesNotExist()
        compose.onNodeWithTag("show-button").assertIsDisplayed()
        compose.onNodeWithTag("editor-preview").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("message-input").assertIsDisplayed()
        val footer=compose.onNodeWithTag("editor-footer").fetchSemanticsNode().boundsInRoot
        val button=compose.onNodeWithTag("show-button").fetchSemanticsNode().boundsInRoot
        assertTrue(footer.left<=button.left && footer.top<=button.top && footer.right>=button.right && footer.bottom>=button.bottom)
        capture("small-ime-font2")
    }
    @Test fun show_action_contains_visible_official_expand_glyph() {
        content()
        val label=compose.onNodeWithText("Show",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        compose.runOnIdle {
            val root=view.rootView
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            var distinct=0
            val backing=ing.ovenl.toast.ui.ToastChrome.DisabledPrimary.toArgb()
            for(y in (label.center.y-12).toInt() until (label.center.y+12).toInt())
                for(x in (label.left-40).toInt() until (label.left-16).toInt())
                    if(bitmap.getPixel(x,y)!=backing) distinct++
            bitmap.recycle()
            assertTrue("The expand glyph must render beside Show",distinct>30)
        }
    }
    @Test fun native_ime_connection_composes_then_commits_without_rewriting_original() {
        content()
        compose.onNodeWithTag("message-input").performClick()
        lateinit var connection:android.view.inputmethod.InputConnection
        compose.runOnIdle {
            connection=requireNotNull(view.onCreateInputConnection(android.view.inputmethod.EditorInfo()))
            connection.setComposingText(" 00é",1)
        }
        compose.waitForIdle()
        assertEquals(" 00é",state.value.text)
        assertEquals(TextRange(0,4),state.value.composition)
        compose.onNodeWithTag("show-button").assertIsNotEnabled()
        compose.runOnIdle { state=state.copy(historyEnabled=false) }
        assertEquals(TextRange(0,4),state.value.composition)
        compose.runOnIdle { connection.finishComposingText() }
        compose.waitForIdle()
        assertNull(state.value.composition)
        assertEquals(" 00é",state.value.text)
        assertTrue(state.inputDecision is InputDecision.Accepted)
    }
    @Test fun selected_animation_keeps_running_while_native_text_is_focused() {
        val theme=ThemeCatalog.presets.first { it.snapshot.motion.enabled }.snapshot
        state=candidate("Taxi").let { it.copy(draft=it.draft.copy(theme=theme)) }
        compose.mainClock.autoAdvance=false
        content()
        compose.onNodeWithTag("message-input").performClick()
        compose.mainClock.advanceTimeBy(200)
        val before=playback.clock.elapsedNanos
        compose.mainClock.advanceTimeBy(200)
        assertTrue("Editing must not pause the chosen animation",playback.clock.elapsedNanos>before)
        compose.waitUntil(30_000) {
            compose.mainClock.advanceTimeByFrame()
            compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("editor-preview-sign").assertExists()
        capture("animated-native-edit")
    }
    @Test fun narrow_portrait_keeps_full_width_landscape_input_and_footer() {
        content(320,640)
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertEquals(320f,preview.width,.1f)
        assertEquals(16f/9f,preview.width/preview.height,.01f)
        compose.onNodeWithTag("show-button").assertIsDisplayed()
        capture("narrow-320")
    }
    @Test @Config(qualifiers="w850dp-h393dp-mdpi")
    fun landscape_host_keeps_native_field_and_footer_visible_without_scrolling() {
        content(850,393)
        compose.onNodeWithTag("message-input").performTextInput("Landscape")
        compose.onNodeWithTag("message-input").assertIsDisplayed()
        compose.onNodeWithTag("show-button").assertIsDisplayed()
        capture("landscape-host")
    }
    @Test fun double_font_portrait_reflows_without_hiding_header_routes_or_show() {
        content(font=2f)
        compose.onNodeWithContentDescription("History").assertIsDisplayed()
        compose.onNodeWithContentDescription("Settings").assertIsDisplayed()
        // Compose 1.9.4 performScrollTo combines transformed position with unscaled size.
        // Scroll the actual viewport, then check its canonical, layer-scaled native field.
        compose.onNodeWithTag("editor-preview").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("message-input").assertIsDisplayed()
        compose.onNodeWithTag("show-button").assertIsDisplayed()
        capture("portrait-font2")
    }
    @Test fun admitted_unfocused_sign_uses_verified_surface_without_duplicate_accessible_foreground() {
        state=candidate("00427");content()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("message-input").assertTextContains("00427")
        val rendered=compose.onNodeWithTag("editor-preview-sign").fetchSemanticsNode()
        assertTrue("The native input owns speech; its decorative verified foreground must not be announced twice",
            rendered.config.contains(SemanticsProperties.HideFromAccessibility))
        capture("populated-verified-preview")
    }
    @Test fun native_clipboard_copies_selection_and_pastes_without_replacing_entire_message() {
        content()
        val field=compose.onNodeWithTag("message-input")
        field.performTextInput("Toast 00427")
        field.performTextInputSelection(TextRange(0,5))
        capture("native-selection")
        field.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.CopyText) { assertTrue(it()) }
        field.performTextInputSelection(TextRange(11))
        field.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.PasteText) { assertTrue(it()) }
        assertEquals("Toast 00427Toast",state.value.text)
    }
    @Test fun unknown_renderer_keeps_original_native_input_and_recovery_route_without_publishing_sign() {
        state=candidate("Original").let { it.copy(draft=it.draft.copy(theme=it.draft.theme.copy(rendererId="future"))) }
        content()
        compose.onNodeWithTag("message-input").assertTextContains("Original")
        compose.onNodeWithTag("editor-preview-sign").assertDoesNotExist()
        compose.onNodeWithTag("show-button").assertIsNotEnabled()
        compose.onNodeWithTag("browse-themes").performClick()
        assertEquals(1,themeOpens)
    }
    @Test @Config(sdk=[30],qualifiers="w393dp-h850dp-mdpi")
    fun minimum_api_30_keeps_native_editing_selection_and_landscape_preview() {
        content()
        compose.onNodeWithTag("message-input").performTextInput("00427")
        compose.onNodeWithTag("message-input").performTextInputSelection(TextRange(1,3))
        compose.onNodeWithTag("message-input").performTextInput("09")
        assertEquals("00927",state.value.text)
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        assertEquals(16f/9f,preview.width/preview.height,.01f)
        compose.onNodeWithTag("show-button").assertIsDisplayed()
        capture("api30-native-edit")
    }
    @Test fun decorative_theme_sample_does_not_wrap_or_clip_at_double_font() {
        content(font=2f)
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText("Aa",useUnmergedTree=true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(1,layouts.single().lineCount)
        val layout=layouts.single()
        // Native Text reports its full paragraph allocation as overflow even when its single
        // rendered line fits (paragraph=66px, actual line=34px, measured Text=35px). Check the
        // actual line bounds rather than that aggregate allocation flag.
        assertTrue(layout.getLineLeft(0)>=0f)
        assertTrue(layout.getLineRight(0)<=layout.size.width)
        assertTrue(layout.getLineBottom(0)<=layout.size.height)
    }
    @Test fun focused_editor_keeps_verified_theme_surface_and_fitted_native_selection_geometry() {
        val theme=ThemeCatalog.presets.first { it.id=="amber-board" }.snapshot
        state=candidate("Taxi").let { it.copy(draft=it.draft.copy(theme=theme)) };content()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("message-input").performClick()
        compose.onNodeWithTag("editor-preview-sign").assertExists()
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithTag("message-input").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue("Native selection must use fitted sign type, not the old fixed 28sp field",layouts.single().layoutInput.style.fontSize.value>28f)
        compose.onNodeWithTag("message-input").performTextInputSelection(TextRange(1,3))
        compose.onNodeWithTag("message-input").performTextInput("OO")
        assertEquals("TOOi",state.value.text)
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("editor-preview-sign").fetchSemanticsNodes().isNotEmpty() }
        capture("live-amber-edit")
    }
    @Test fun unknown_renderer_dark_foreground_remains_visibly_editable_on_recovery_canvas() {
        val theme=ThemeCatalog.presets.first { it.id=="black-on-white" }.snapshot.copy(rendererId="future")
        state=candidate("Original").let { it.copy(draft=it.draft.copy(theme=theme)) };content()
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithTag("message-input").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(androidx.compose.ui.graphics.Color.White,layouts.single().layoutInput.style.color)
        compose.onNodeWithTag("message-input").performTextInputSelection(TextRange(0,8))
        compose.onNodeWithTag("message-input").performTextInput("Retained")
        assertEquals("Retained",state.value.text)
        compose.onNodeWithTag("show-button").assertIsNotEnabled()
        capture("unknown-dark-recovery")
    }
    @Test fun raw_carriage_returns_have_a_verified_live_preview_without_rewriting_native_input() {
        state=candidate("A\r\nB");content()
        // Raster painting is Main-affine; drain the host Main queue while awaiting its proof.
        compose.waitUntil(30_000) { compose.waitForIdle(); previewAdmission?.layout!=null }
        compose.onNodeWithTag("editor-preview-sign").assertExists()
        assertEquals("A\r\nB",state.value.text)
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithTag("message-input").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals("A\nB",layouts.single().layoutInput.text.text)
        compose.onNodeWithTag("message-input").performTextInputSelection(TextRange(3,4))
        compose.onNodeWithTag("message-input").performTextInput("C")
        assertEquals("A\r\nC",state.value.text)
    }
    @Test fun over_byte_limit_paste_keeps_original_in_readable_recovery_type() {
        state=candidate("A".repeat(9000));content()
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithTag("message-input").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(28f,layouts.single().layoutInput.style.fontSize.value,0f)
        assertEquals(9000,state.value.text.length)
        compose.onNodeWithTag("show-button").assertIsNotEnabled()
    }
    @Test fun touch_caret_uses_the_same_scaled_glyph_positions_as_the_live_sign() {
        state=candidate("Taxi");content()
        compose.waitUntil(30_000) { compose.waitForIdle(); previewAdmission?.layout!=null }
        val fit=requireNotNull(previewAdmission?.layout)
        val cursor=fit.textLayout.getCursorRect(2)
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        val scale=preview.width/640f
        compose.onNodeWithTag("editor-preview").performTouchInput {
            click(androidx.compose.ui.geometry.Offset((fit.originPx.x+cursor.left)*scale,(fit.originPx.y+cursor.center.y)*scale))
        }
        compose.onNodeWithTag("message-input").performTextInput("O")
        assertEquals("TaOxi",state.value.text)
    }
    @Test fun composing_text_keeps_current_theme_color_and_fitted_landscape_typography() {
        val theme=ThemeCatalog.presets.first { it.id=="taxi-yellow" }.snapshot
        state=candidate("Taxi",TextRange(0,4)).let { it.copy(draft=it.draft.copy(theme=theme)) };content()
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithTag("message-input").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals(androidx.compose.ui.graphics.Color(theme.textColor.toInt()),layouts.single().layoutInput.style.color)
        assertTrue(layouts.single().layoutInput.style.fontSize.value>28f)
        compose.onNodeWithTag("show-button").assertIsNotEnabled()
        capture("composing-taxi-theme")
    }
    @Test fun placeholder_uses_selected_theme_foreground_with_reduced_opacity() {
        val theme=ThemeCatalog.presets.first { it.id=="taxi-yellow" }.snapshot
        state=candidate("").let { it.copy(draft=it.draft.copy(theme=theme)) };content()
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        compose.onNodeWithText("Your message",useUnmergedTree=true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val color=layouts.single().layoutInput.style.color
        assertEquals(androidx.compose.ui.graphics.Color(theme.textColor.toInt()).copy(alpha=.45f),color)
        capture("taxi-placeholder")
    }
    private fun readableCopy(text:String,name:String) {
        val node=compose.onNodeWithText(text,useUnmergedTree=true).performScrollTo()
        node.assertIsDisplayed()
        capture(name)
        val layouts=mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
        node.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertEquals("Explanatory copy inherits production Surface foreground",ing.ovenl.toast.ui.ToastChrome.Text,layouts.single().layoutInput.style.color)
    }
    @Test fun composing_explanation_inherits_readable_production_foreground() {
        state=candidate("Aé",TextRange(1,2));content()
        readableCopy("Finish composing your text before showing it.","composing-readable-copy")
    }
    @Test fun rejected_original_explanation_inherits_readable_production_foreground() {
        state=candidate("A".repeat(241));content()
        readableCopy("Use at most 240 characters. Your complete draft has been kept.","invalid-readable-copy")
    }
    @Test fun removed_history_notice_stays_hidden_while_recovery_explanation_is_readable() {
        state=candidate("").copy(historyNoticeVisible=true,recoveryError=ing.ovenl.toast.data.StorageError.ReadFailure,
            readRecoveryError=ing.ovenl.toast.data.StorageError.ReadFailure)
        content()
        compose.onNodeWithText("Messages you show are saved on this device. Change this in Settings.").assertDoesNotExist()
        compose.onNodeWithText("Got it").assertDoesNotExist()
        readableCopy("Draft recovery storage is unavailable. Recent edits may not survive closing the app.","recovery-readable-copy")
        compose.onNodeWithText("Retry").performScrollTo().assertIsDisplayed()
    }
    private fun capture(name:String) {
        compose.runOnIdle {
            val root=view.rootView
            val bitmap=Bitmap.createBitmap(root.width,root.height,Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bitmap))
            val crop=Bitmap.createBitmap(bitmap,0,0,minOf(captureWidth,bitmap.width),minOf(captureHeight,bitmap.height))
            File("build/reports/native-host/night-console/editor/fix-1/$name.png").apply {parentFile!!.mkdirs()}.outputStream().use {crop.compress(Bitmap.CompressFormat.PNG,100,it)}
            if(crop!==bitmap) crop.recycle()
            bitmap.recycle()
        }
    }
}
