package ing.ovenl.toast.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import ing.ovenl.toast.model.Draft
import ing.ovenl.toast.model.ThemeSnapshot
import ing.ovenl.toast.model.TextDirection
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
import java.util.concurrent.CountDownLatch

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],qualifiers="w393dp-h850dp-mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class EditorResponsivenessHostTest {
    @get:Rule val compose=createComposeRule()
    @Test fun accepted_input_can_request_show_while_preview_proof_is_still_pending() {
        val release=CountDownLatch(1)
        val admission=SignAdmission { release.await(); FitResult.Rejected(FitFailure.UnsafeGeometry,"Synthetic blocked preview") }
        var clicked=false
        val text="007"
        val state=EditorState(Draft("responsiveness",text,ThemeCatalog.classic,false,0),
            InputPolicy().validate(text,false,AndroidTextBoundaries()),value=TextFieldValue(text,TextRange(text.length)),
            hydrated=true,historyNoticeVisible=false,newMessageDefaultTheme=ThemeCatalog.classic)
        try {
            compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
                Box(Modifier.requiredSize(393.dp,850.dp)) {
                    EditorScreen(state,{ if(it==EditorAction.Show) clicked=true },signAdmission=admission)
                }
            } }
            compose.onNodeWithTag("show-button").assertIsEnabled().performClick()
            assertTrue(clicked)
        } finally { release.countDown() }
    }
    @Test fun successful_async_proof_does_not_change_native_size_line_breaks_or_caret_geometry() =
        assertStableProof(" 007\tAda\r\nToast ")

    @Test fun rtl_locale_and_explicit_direction_retain_pending_native_geometry() =
        assertStableProof("مرحبا 007",theme=ThemeCatalog.classic.copy(typography=ThemeCatalog.classic.typography.copy(direction=TextDirection.Rtl)),locale="ar-EG")

    @Test fun high_density_and_font_scale_retain_pending_native_geometry() =
        assertStableProof("007 Ada",density=Density(3f,2f))

    @Test fun composing_to_committed_input_keeps_native_composition_then_stable_proof_geometry() =
        assertStableProof("Ada 007",initiallyComposing=true)

    @Test fun fallback_proof_does_not_replace_the_current_edit_geometry() =
        assertStableProof("A longer message with enough words to wrap across several lines",fallback=true)

    private fun assertStableProof(text:String,theme:ThemeSnapshot=ThemeCatalog.classic,density:Density=Density(1f),
                                  locale:String="en-US",initiallyComposing:Boolean=false,fallback:Boolean=false) {
        val context=androidx.test.core.app.ApplicationProvider.getApplicationContext<android.content.Context>()
        val fitter=ComposeSignFitter(androidx.compose.ui.text.TextMeasurer(
            androidx.compose.ui.text.font.createFontFamilyResolver(context),density,androidx.compose.ui.unit.LayoutDirection.Ltr,cacheSize=0),FontResolver(context))
        val release=CountDownLatch(1)
        val admission=SignAdmission(object:SignFitter {
            override fun fit(request:FitRequest)=fitter.fit(request)
            override fun fitForAdmission(request:FitRequest)=fitter.fitForAdmission(request)
            override fun fitPrepared(request:FitRequest,candidate:SignLayoutCandidate):FitResult {
                release.await()
                return if(fallback) fitter.fit(request.copy(viewport=request.viewport.copy(
                    textRectPx=request.viewport.textRectPx.deflate(40f*density.density))))
                else fitter.fitPrepared(request,candidate)
            }
        })
        var state by mutableStateOf(EditorState(Draft("stable-proof",text.replace("\r\n","\n"),theme,false,0),
            InputPolicy().validate(text,initiallyComposing,AndroidTextBoundaries()),
            value=TextFieldValue(text,TextRange(3),composition=if(initiallyComposing) TextRange(0,3) else null),
            hydrated=true,historyNoticeVisible=false,newMessageDefaultTheme=theme))
        val configuration=android.content.res.Configuration(context.resources.configuration).apply {
            setLocales(android.os.LocaleList.forLanguageTags(locale))
        }
        var result:AdmissionResult?=null
        var nativeView:android.view.View?=null
        fun captureNative():android.graphics.Bitmap {
            lateinit var image:android.graphics.Bitmap
            compose.runOnIdle {
                val view=requireNotNull(nativeView)
                image=android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
                view.draw(android.graphics.Canvas(image))
            }
            return image
        }
        fun nativeLayout():TextLayoutResult {
            val layouts=mutableListOf<TextLayoutResult>()
            compose.onNodeWithTag("message-input").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.GetTextLayoutResult) { it(layouts) }
            return layouts.single()
        }
        try {
            compose.setContent { CompositionLocalProvider(LocalDensity provides density,
                androidx.compose.ui.platform.LocalConfiguration provides configuration) {
                nativeView=androidx.compose.ui.platform.LocalView.current
                Box(Modifier.requiredSize(393.dp,850.dp)) {
                    EditorScreen(state,{},onPreviewResult={ _,proof -> result=proof },signAdmission=admission)
                }
            } }
            if(initiallyComposing) {
                compose.onNodeWithTag("show-button").assertIsNotEnabled()
                nativeLayout() // Native composing text remains present before it has admission.
                compose.runOnIdle {
                    assertNotNull(state.value.composition)
                    state=state.copy(value=state.value.copy(composition=null),
                        inputDecision=InputPolicy().validate(text,false,AndroidTextBoundaries()))
                }
            }
            val before=nativeLayout()
            val beforePixels=captureNative()
            compose.onNodeWithTag("show-button").assertIsEnabled()
            assertNull(result)
            release.countDown()
            compose.waitUntil(30_000) { compose.waitForIdle(); result?.canShow==true }
            val after=nativeLayout()
            val afterPixels=captureNative()
            try { assertTrue("Background proof must not switch the visible text painter or geometry",beforePixels.sameAs(afterPixels)) }
            finally { beforePixels.recycle(); afterPixels.recycle() }
            assertEquals(before.layoutInput.text,after.layoutInput.text)
            assertEquals(before.layoutInput.style.fontSize,after.layoutInput.style.fontSize)
            assertEquals(before.size,after.size)
            assertEquals(before.lineCount,after.lineCount)
            for(line in 0 until before.lineCount) {
                assertEquals(before.getLineEnd(line),after.getLineEnd(line))
                assertEquals(before.getLineBaseline(line),after.getLineBaseline(line),0f)
            }
            for(offset in 0..before.layoutInput.text.length)
                assertEquals("Caret $offset moved after proof",before.getCursorRect(offset),after.getCursorRect(offset))
            assertEquals(text,state.value.text)
        } finally { release.countDown() }
    }

}
