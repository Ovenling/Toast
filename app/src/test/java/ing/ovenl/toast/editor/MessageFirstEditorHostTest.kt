package ing.ovenl.toast.editor

import android.content.res.Configuration
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AdmissionResult
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.themes.ThemeCatalog
import ing.ovenl.toast.ui.ToastChrome
import ing.ovenl.toast.ui.ToastChromeTheme
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MessageFirstEditorHostTest {
    @get:Rule val compose=createComposeRule()
    private var height by mutableIntStateOf(850)
    private var state by mutableStateOf(EditorState(
        Draft("message-first","Order\n4827",ThemeCatalog.presets.first { it.id=="amber-board" }.snapshot,false,0),
        InputPolicy().validate("Order\n4827",false,AndroidTextBoundaries()),
        value=TextFieldValue("Order\n4827",TextRange(10)),hydrated=true,historyNoticeVisible=false))
    private lateinit var view:android.view.View
    private var proof:AdmissionResult?=null
    private val actions=mutableListOf<EditorAction>()
    private val frames=PreviewFrames()
    private var locales=""
    private fun content(themeLabel:String?=null) {
        compose.setContent {
            view=LocalView.current
            val configuration=Configuration(LocalConfiguration.current).apply { orientation=Configuration.ORIENTATION_PORTRAIT }
            locales=configuration.locales.toLanguageTags()
            CompositionLocalProvider(LocalDensity provides Density(1f),LocalConfiguration provides configuration,LocalPreviewFrames provides frames) {
                ToastChromeTheme { Surface(Modifier.requiredSize(393.dp,height.dp),color=ToastChrome.Background) {
                    EditorScreen(state,{ action ->
                        actions+=action
                        if(action is EditorAction.Edit) state=state.copy(value=action.value,draft=state.draft.copy(message=action.value.text),
                            inputDecision=InputPolicy().validate(action.value.text,action.value.composition!=null,AndroidTextBoundaries()))
                    },onPreviewResult={ _,result -> proof=result },themeLabel=themeLabel)
                } }
            }
        }
    }
    @Test fun portrait_message_uses_full_width_16_by_9_between_header_and_current_theme() {
        content()
        val root=bounds("editor-root");val preview=bounds("editor-preview");val theme=bounds("browse-themes")
        assertEquals(root.left,preview.left,.1f);assertEquals(root.right,preview.right,.1f)
        assertEquals("The requested full-width sign keeps its 16:9 shape",16f/9f,preview.width/preview.height,.01f)
        assertTrue("The theme row follows the giant preview",theme.top>=preview.bottom && theme.top-preview.bottom<=20f)
        compose.onNodeWithText("Tap to edit your message").assertDoesNotExist()
        compose.onNodeWithTag("message-edit-affordance").assertDoesNotExist()
        compose.onNodeWithTag("save-favorite").assertIsDisplayed()
        compose.onNodeWithTag("show-button").assertIsDisplayed()
        compose.onAllNodes(hasSetTextAction()).assertCountEquals(1)
        compose.waitUntil(30_000) { compose.waitForIdle(); proof?.layout!=null }
        val layout=requireNotNull(proof?.layout)
        val scale=preview.width/640f
        assertTrue("The complete native ink retains a margin before either clip edge",
            layout.inkBoundsPx.left*scale>=8f && layout.inkBoundsPx.right*scale<=preview.width-8f)
        val finalLetter=layout.textLayout.getBoundingBox(4)
        assertTrue("The final r's complete glyph cell stays inside the preview",
            (layout.originPx.x+finalLetter.right)*scale<=preview.width-8f)
        capture("message-first-portrait")
    }
    @Test fun approved_my_amber_fixture_keeps_large_sans_message_and_complete_glyph_bounds() {
        val theme=ThemeCatalog.classic.copy(textColor=0xFFFFBF47,
            typography=ThemeCatalog.classic.typography.copy(weight=700))
        state=state.copy(draft=state.draft.copy(theme=theme))
        content(themeLabel="My amber")
        compose.onNodeWithTag("browse-themes").assertTextContains("My amber")
        compose.waitUntil(30_000) { compose.waitForIdle(); proof?.layout!=null }
        val layout=requireNotNull(proof?.layout)
        val preview=bounds("editor-preview")
        val scale=preview.width/640f
        assertEquals("Order\n4827",layout.originalText)
        assertTrue("The two-line fixture remains a readable full-width sign",layout.fontSizeSp*scale>60f)
        assertTrue("All amber glyph ink stays clear of the preview clip edges",
            layout.inkBoundsPx.left*scale>=8f && layout.inkBoundsPx.right*scale<=preview.width-8f)
        capture("message-first-my-amber")
    }
    @Test fun main_removes_per_message_history_control_without_changing_restored_privacy() {
        content()
        compose.onNodeWithText("Don't save this message").assertDoesNotExist()
        compose.onNodeWithTag("dont-save-message-row").assertDoesNotExist()
        compose.onAllNodes(isToggleable(),useUnmergedTree=true).assertCountEquals(0)
        assertFalse(state.draft.saveToHistory)
        assertTrue(actions.none { it is EditorAction.SetSaveToHistory })
        compose.runOnIdle { state=state.copy(draft=state.draft.copy(saveToHistory=true),historyEnabled=false) }
        compose.onNodeWithText("Don't save this message").assertDoesNotExist()
        assertTrue(state.draft.saveToHistory)
        assertTrue(actions.none { it is EditorAction.SetSaveToHistory })
    }
    @Test fun portrait_proof_and_touch_caret_share_canonical_landscape_coordinates() {
        content()
        compose.waitUntil(30_000) { compose.waitForIdle(); proof?.layout!=null }
        val layout=requireNotNull(proof?.layout)
        val preview=bounds("editor-preview")
        assertTrue("Main must be fitted as a landscape sign",layout.safeRectPx.width>layout.safeRectPx.height)
        // The canonical preview belongs to the message; no edit-hint strip is reserved.
        val canvasWidth=layout.safeRectPx.right+layout.safeRectPx.left
        val canvasHeight=layout.safeRectPx.bottom+layout.safeRectPx.top
        assertEquals(preview.width/preview.height,canvasWidth/canvasHeight,.003f)
        assertNotNull("Main retains the exact canonical landscape frame for navigation",
            frames.read(requireNotNull(proof).sign,true,Density(1f),locales))
        val cursor=layout.textLayout.getCursorRect(2)
        val scale=preview.width/canvasWidth
        compose.onNodeWithTag("editor-preview").performTouchInput {
            click(Offset((layout.originPx.x+cursor.left)*scale,(layout.originPx.y+cursor.center.y)*scale))
        }
        compose.onNodeWithTag("message-input").performTextInput("!")
        assertEquals("Or!der\n4827",state.value.text)
    }
    @Test fun bottom_aligned_message_keeps_its_complete_ink_inside_the_preview() {
        state=state.copy(draft=state.draft.copy(theme=state.draft.theme.copy(
            layout=state.draft.theme.layout.copy(vertical=ing.ovenl.toast.model.VerticalAlignment.Bottom))))
        content()
        compose.waitUntil(30_000) { compose.waitForIdle(); proof?.layout!=null }
        val layout=requireNotNull(proof?.layout)
        val preview=bounds("editor-preview")
        val scale=preview.width/(layout.safeRectPx.right+layout.safeRectPx.left)
        assertTrue("Bottom-aligned ink cannot escape the preview",
            layout.inkBoundsPx.bottom*scale<=preview.height)
    }
    @Test fun entire_light_theme_preview_remains_tappable_without_an_edit_hint() {
        val theme=ThemeCatalog.presets.first { it.id=="taxi-yellow" }.snapshot
        state=state.copy(draft=state.draft.copy(theme=theme))
        content()
        compose.onNodeWithText("Tap to edit your message").assertDoesNotExist()
        compose.onNodeWithTag("message-input").performClick().assertIsFocused()
    }
    @Test fun shrinking_for_ime_keeps_the_same_native_field_and_composition() {
        content()
        val field=compose.onNodeWithTag("message-input")
        field.performClick().performTextInputSelection(TextRange(1,4))
        val id=field.fetchSemanticsNode().id
        compose.runOnIdle {
            state=state.copy(value=state.value.copy(composition=TextRange(0,5)),
                inputDecision=InputPolicy().validate(state.value.text,true,AndroidTextBoundaries()))
            height=440
        }
        assertEquals(id,field.fetchSemanticsNode().id)
        field.assertIsFocused()
        assertEquals(TextRange(1,4),state.value.selection)
        assertEquals(TextRange(0,5),state.value.composition)
        compose.onNodeWithTag("show-button").assertIsDisplayed().assertIsNotEnabled()
        compose.runOnIdle { height=850 }
        assertEquals(id,field.fetchSemanticsNode().id)
        assertEquals(TextRange(0,5),state.value.composition)
    }
    private fun capture(name:String) {
        compose.runOnIdle {
            val rootView=view.rootView
            val bitmap=android.graphics.Bitmap.createBitmap(rootView.width,rootView.height,android.graphics.Bitmap.Config.ARGB_8888)
            rootView.draw(android.graphics.Canvas(bitmap))
            java.io.File("build/reports/ui-mockups/$name.png").apply { parentFile!!.mkdirs() }
                .outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
            bitmap.recycle()
        }
    }
    private fun bounds(tag:String)=compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
}
