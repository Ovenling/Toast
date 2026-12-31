package ing.ovenl.toast.editor

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.TextRange
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.model.HorizontalAlignment
import ing.ovenl.toast.model.VerticalAlignment
import ing.ovenl.toast.policy.InputPolicy
import ing.ovenl.toast.text.AndroidTextBoundaries
import ing.ovenl.toast.themes.ThemeCatalog
import ing.ovenl.toast.ui.ToastChromeTheme
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

/** Native raster difference locates the real blinking caret, independently of production placement. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[30,36],qualifiers="w1000dp-h1000dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlaceholderCaretHostTest {
    @get:Rule val compose=createComposeRule()
    private var width by mutableIntStateOf(412)
    private var height by mutableIntStateOf(650)
    private var fontScale by mutableFloatStateOf(1f)
    private var physicalDensity by mutableFloatStateOf(1f)
    private var direction by mutableStateOf(LayoutDirection.Ltr)
    private var theme by mutableStateOf(ThemeCatalog.classic)
    private var value by mutableStateOf(TextFieldValue(""))
    private lateinit var view:View
    private lateinit var focus:androidx.compose.ui.focus.FocusManager
    private val requester=FocusRequester()

    private fun content() {
        compose.setContent {
            view=LocalView.current;focus=LocalFocusManager.current
            CompositionLocalProvider(LocalDensity provides Density(physicalDensity,fontScale),LocalLayoutDirection provides direction) {
                ToastChromeTheme { Box(Modifier.requiredSize(width.dp,height.dp)) {
                    val state=EditorState(Draft("placeholder-test",value.text,theme,false,0),
                        InputPolicy().validate(value.text,value.composition!=null,AndroidTextBoundaries()),
                        value=value,hydrated=true,historyNoticeVisible=false)
                    EditableSignPreview(state,{value=it},requester,{_,_->},null,false,
                        modifier=Modifier.requiredSize(width.dp,height.dp),matchPreviewAspect=true)
                } }
            }
        }
    }

    @Test fun tall_empty_preview_placeholder_and_actual_caret_have_the_same_baseline() {
        content()
        assertAligned("portrait-default")
    }

    @Test fun selected_fonts_weights_and_large_text_keep_one_complete_hint_on_the_caret_line() {
        content()
        for(font in listOf("sans-serif","serif","monospace")) for(size in listOf(1f,2f)) {
            compose.runOnIdle {fontScale=size;theme=ThemeCatalog.classic.copy(
                typography=ThemeCatalog.classic.typography.copy(fontId=font,weight=if(font=="serif") 537 else 700))}
            assertAligned("font-$font-scale$size")
        }
    }
    @Test fun custom_alignment_padding_and_direction_share_the_native_line() {
        content()
        for(vertical in VerticalAlignment.entries) for(horizontal in HorizontalAlignment.entries) for(rtl in listOf(false,true)) {
            compose.runOnIdle {
                direction=if(rtl) LayoutDirection.Rtl else LayoutDirection.Ltr
                theme=ThemeCatalog.classic.copy(layout=ThemeCatalog.classic.layout.copy(vertical=vertical,horizontal=horizontal),
                    typography=ThemeCatalog.classic.typography.copy(fontId="serif",lineHeightEm=1.8f,letterSpacingEm=.08f))
            }
            assertAligned("align-$vertical-$horizontal-rtl$rtl")
        }
    }
    @Test fun landscape_ime_resizes_and_type_then_clear_keep_the_same_focused_field() {
        content()
        compose.runOnIdle {requester.requestFocus()}
        val field=compose.onNodeWithTag("message-input")
        val id=field.fetchSemanticsNode().id
        for(size in listOf(412 to 650,412 to 299,412 to 180,800 to 320,320 to 180,412 to 650)) {
            compose.runOnIdle {width=size.first;height=size.second}
            assertEquals(id,field.fetchSemanticsNode().id)
            field.assertIsFocused()
            assertAligned("viewport-${size.first}x${size.second}")
        }
        field.performTextInput("123456789")
        compose.onNodeWithText("Your message",useUnmergedTree=true).assertDoesNotExist()
        assertEquals("123456789",value.text)
        field.performTextInputSelection(TextRange(0,9))
        field.performTextInput("")
        assertEquals("",value.text)
        assertEquals(id,field.fetchSemanticsNode().id)
        assertAligned("after-type-clear")
    }
    @Test @Config(sdk=[36],qualifiers="w412dp-h915dp-xxxhdpi")
    fun representative_large_phone_density_keeps_the_same_baseline() {
        physicalDensity=2.625f
        content()
        assertAligned("large-phone-density2625")
    }

    private fun assertAligned(name:String) {
        compose.runOnIdle {focus.clearFocus(force=true)}
        compose.waitForIdle()
        val placeholder=compose.onNodeWithText("Your message",useUnmergedTree=true)
        val hintLayout=layout(placeholder)
        val nativeLayout=layout(compose.onNodeWithTag("message-input"))
        val preview=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        val hint=placeholder.fetchSemanticsNode().boundsInRoot
        val scale=preview.width/(640f*physicalDensity)
        assertEquals("The complete hint stays on one line",1,hintLayout.lineCount)
        assertTrue("Hint ink allocation fits its available width",hintLayout.getLineLeft(0)>=-1f &&
            hintLayout.getLineRight(0)<=hintLayout.size.width+1f)
        assertEquals("Hint uses the exact native face",nativeLayout.layoutInput.style.fontFamily,hintLayout.layoutInput.style.fontFamily)
        assertEquals("Hint uses the native font size",nativeLayout.layoutInput.style.fontSize,hintLayout.layoutInput.style.fontSize)
        val before=capture()
        compose.runOnIdle {requester.requestFocus()}
        compose.onNodeWithTag("message-input").assertIsFocused()
        compose.mainClock.autoAdvance=false
        compose.mainClock.advanceTimeBy(16)
        compose.waitForIdle()
        val after=capture()
        save(after,name)
        val changed=mutableListOf<Pair<Int,Int>>()
        for(y in 0 until after.height) for(x in 0 until after.width) {
            if(before.getPixel(x,y)!=after.getPixel(x,y)) changed+=x to y
        }
        before.recycle();after.recycle()
        compose.mainClock.autoAdvance=true
        assertTrue("A real native caret must have been rasterized for $name",changed.isNotEmpty())
        val left=changed.minOf {it.first};val right=changed.maxOf {it.first}
        val top=changed.minOf {it.second};val bottom=changed.maxOf {it.second}
        assertTrue("Only the native caret should change: $left,$top..$right,$bottom",right-left<=(4*physicalDensity*scale).roundToInt().coerceAtLeast(4))
        val cursor=nativeLayout.getCursorRect(0)
        val actualBaseline=top+(nativeLayout.firstBaseline-cursor.top)*scale
        val hintBaseline=hint.top-preview.top+hintLayout.firstBaseline*scale
        val rtl=nativeLayout.getParagraphDirection(0)==androidx.compose.ui.text.style.ResolvedTextDirection.Rtl
        val hintAnchor=when(theme.layout.horizontal) {
            HorizontalAlignment.Center -> (hintLayout.getLineLeft(0)+hintLayout.getLineRight(0))/2f
            HorizontalAlignment.Start -> if(rtl) hintLayout.getLineRight(0) else hintLayout.getLineLeft(0)
            HorizontalAlignment.End -> if(rtl) hintLayout.getLineLeft(0) else hintLayout.getLineRight(0)
        }
        assertEquals("The placeholder and native caret share the selected horizontal anchor for $name",
            (left+right)/2f,hint.left-preview.left+hintAnchor*scale,2f*physicalDensity.coerceAtLeast(1f))
        File("build/reports/placeholder-caret/$name.txt").writeText(
            "caretRaster=($left,$top)-($right,$bottom)\nscale=$scale\nhintBaseline=$hintBaseline\nactualCaretBaseline=$actualBaseline\nhintStyle=${hintLayout.layoutInput.style}\nnativeStyle=${nativeLayout.layoutInput.style}\n")
        assertEquals("Placeholder and actual caret baseline for $name",actualBaseline,hintBaseline,1.5f)
    }
    private fun layout(node:SemanticsNodeInteraction):TextLayoutResult {
        val layouts=mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) {it(layouts)}
        return layouts.single()
    }
    private fun capture():Bitmap {
        val bounds=compose.onNodeWithTag("editor-preview").fetchSemanticsNode().boundsInRoot
        lateinit var bitmap:Bitmap
        compose.runOnIdle {
            bitmap=Bitmap.createBitmap(bounds.width.roundToInt(),bounds.height.roundToInt(),Bitmap.Config.ARGB_8888)
            val canvas=Canvas(bitmap)
            try {canvas.translate(-bounds.left,-bounds.top);view.rootView.draw(canvas)} finally {canvas.setBitmap(null)}
        }
        return bitmap
    }
    private fun save(bitmap:Bitmap,name:String) {
        File("build/reports/placeholder-caret/$name.png").apply {parentFile!!.mkdirs()}
            .outputStream().use {bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
    }
}
