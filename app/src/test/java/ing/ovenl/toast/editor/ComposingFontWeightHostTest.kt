package ing.ovenl.toast.editor

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.*
import ing.ovenl.toast.themes.ThemeCatalog
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[30,36],qualifiers="w640dp-h360dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ComposingFontWeightHostTest {
    @get:Rule val compose=createComposeRule()
    private val context=ApplicationProvider.getApplicationContext<android.content.Context>()
    private val text="Toast 00427"
    private fun state(font:String,weight:Int):EditorState {
        val theme=ThemeCatalog.classic.copy(typography=ThemeCatalog.classic.typography.copy(fontId=font,weight=weight,maxSizeSp=64f))
        return EditorState(Draft("composing-font",text,theme,false,0),InputPolicy().validate(text,true,AndroidTextBoundaries()),
            value=TextFieldValue(text,TextRange(3),TextRange(0,3)),hydrated=true,historyNoticeVisible=false,newMessageDefaultTheme=theme)
    }
    @Test fun composing_native_field_raster_uses_same_exact_system_face_as_proof() {
        var editor by mutableStateOf(state("sans-serif",537))
        compose.setContent {CompositionLocalProvider(LocalDensity provides Density(1f)) {
            Box(Modifier.requiredSize(640.dp,360.dp)) {
                EditableSignPreview(editor,{},remember {FocusRequester()},{_,_->},null,false)
            }
        }}
        val measurer=TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0)
        for(family in listOf("sans-serif","serif","monospace")) for(weight in listOf(100,537,538,900)) {
            compose.runOnIdle {editor=state(family,weight)}
            val layouts=mutableListOf<TextLayoutResult>()
            compose.onNodeWithTag("message-input").performSemanticsAction(SemanticsActions.GetTextLayoutResult) {it(layouts)}
            val actual=layouts.single()
            val font=FontResolver(context).resolveForLayout(editor.draft.theme.typography) as FontResolution.Ready
            val expected=measurer.measure(actual.layoutInput.text,actual.layoutInput.style.copy(fontFamily=font.fontFamily,fontSynthesis=FontSynthesis.None),
                constraints=actual.layoutInput.constraints,density=Density(1f),skipCache=true)
            assertArrayEquals("Composing $family/$weight must render the same selected system face as proof",pixels(expected),pixels(actual))
            assertEquals(FontSynthesis.None,actual.layoutInput.style.fontSynthesis)
            for(offset in 0..text.length) assertEquals(expected.getCursorRect(offset),actual.getCursorRect(offset))
            assertNotNull(editor.value.composition)
        }
    }
    @Test fun unavailable_composing_font_is_explicit_and_keeps_original_edit_buffer() {
        val editor=state("missing-font",537)
        compose.setContent {CompositionLocalProvider(LocalDensity provides Density(1f)) {
            EditableSignPreview(editor,{},remember {FocusRequester()},{_,_->},null,false)
        }}
        compose.onNodeWithText("The selected font is unavailable. Choose another font before showing this message.").assertIsDisplayed()
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        val notice=compose.onNodeWithTag("editing-font-unavailable").fetchSemanticsNode().boundsInRoot
        assertTrue("Recovery must sit inside the lower preview, not cover the field top",notice.top>=preview.center.y)
        assertTrue(notice.left>=preview.left && notice.right<=preview.right && notice.bottom<=preview.bottom)
        compose.onNodeWithTag("message-input").assertTextContains(text)
        assertEquals(TextRange(0,3),editor.value.composition)
    }
    private fun pixels(layout:TextLayoutResult):IntArray {
        val bitmap=Bitmap.createBitmap(640,360,Bitmap.Config.ARGB_8888)
        try {
            layout.multiParagraph.paint(Canvas(bitmap.asImageBitmap()))
            return IntArray(640*360).also {bitmap.getPixels(it,0,640,0,0,640,360)}
        } finally {bitmap.recycle()}
    }
}
