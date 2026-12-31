package ing.ovenl.toast.text

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.Modifier
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.captureToImage
import ing.ovenl.toast.display.SignSurface
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.display.encloses
import ing.ovenl.toast.model.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

class ComposeSignFitterTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var measurer: TextMeasurer
    private lateinit var fitter: ComposeSignFitter
    private var preview by mutableStateOf<Pair<SignSnapshot,VerifiedLayout>?>(null)
    @Before fun setup() {
        compose.setContent {
            measurer = rememberTextMeasurer(cacheSize = 0)
            preview?.let { (sign,layout) ->
                CompositionLocalProvider(LocalDensity provides layout.density) {
                    SignSurface(sign,layout,0,Modifier.requiredSize(layout.safeRectPx.right.dp,layout.safeRectPx.bottom.dp).testTag("corpus-surface"))
                }
            }
        }
        compose.waitForIdle()
        fitter = ComposeSignFitter(measurer, FontResolver(InstrumentationRegistry.getInstrumentation().targetContext))
    }
    @Test fun minimum_rectangles_preserve_entire_corpus() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val corpus = Json.parseToJsonElement(instrumentation.context.assets.open("text-corpus.json").bufferedReader().readText()).jsonArray
        val evidence = StringBuilder("fixture,font,weight,scale,width,height,status,sizeSp,inkBounds,elapsedNanos,detail\n")
        for (item in corpus) for (font in listOf("sans-serif","serif")) for (weight in listOf(400,700)) for (scale in listOf(1f,2f)) for ((w,h) in listOf(200f to 120f,120f to 200f)) {
            val fixture = item.jsonObject
            val name = fixture.getValue("id").jsonPrimitive.content
            val text = fixture.getValue("text").jsonPrimitive.content
            val sign = SignSnapshot(text,ThemeSnapshot(typography=Typography(fontId=font,weight=weight)))
            val request = FitRequest(sign,SafeViewport(Rect(0f,0f,w,h),Rect(0f,0f,w,h),0),1,scale,1f,"en-US")
            val start = System.nanoTime()
            val result = fitter.fit(request)
            val elapsed = System.nanoTime()-start
            when(result) {
                is FitResult.Fits -> {
                    assertComplete(sign,result.layout)
                    evidence.append("$name,$font,$weight,$scale,$w,$h,fit,${result.layout.fontSizeSp},\"${result.layout.inkBoundsPx}\",$elapsed,\n")
                    val artifactName="$name-$font-$weight-$scale-$w-$h"
                    retainMask(artifactName,result.layout)
                    compose.runOnIdle { preview=sign to result.layout }
                    val bitmap=compose.onNodeWithTag("corpus-surface").captureToImage().asAndroidBitmap()
                    val screenshot=File(instrumentation.targetContext.getExternalFilesDir(null),"fit-corpus/$artifactName-device.png")
                    screenshot.outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
                }
                is FitResult.Rejected -> {
                    assertTrue("Every rejection needs a reason",result.detail.isNotBlank())
                    assertTrue("Basic Latin must be supported: $name ${result.detail}",fixture["mayReject"]?.jsonPrimitive?.boolean == true)
                    evidence.append("$name,$font,$weight,$scale,$w,$h,${result.reason},,,${elapsed},\"${result.detail.replace("\"","\"\"")}\"\n")
                }
            }
        }
        File(instrumentation.targetContext.getExternalFilesDir(null),"fit-corpus-bounds.csv").writeText(evidence.toString())
    }
    @Test fun logical_end_includes_trailing_blank_lines() {
        val sign=SignSnapshot("A\n\n\n\n\n\n\n\n\n\n\n",ThemeSnapshot())
        val result=fitter.fit(FitRequest(sign,SafeViewport(Rect(0f,0f,200f,120f),Rect(0f,0f,200f,120f),0),3,1f,1f,"en-US"))
        assertTrue(result is FitResult.Fits)
        val layout=(result as FitResult.Fits).layout
        assertEquals(12,layout.textLayout.lineCount)
        assertComplete(sign,layout)
    }
    @Test fun direct_fitter_calls_remeasure_without_retaining_private_layouts() {
        val sign=SignSnapshot("Taxi 007",ThemeSnapshot())
        val request=FitRequest(sign,SafeViewport(Rect(0f,0f,400f,300f),Rect(0f,0f,400f,300f),0),1,1f,1f,"en-US")
        val first=(fitter.fit(request) as FitResult.Fits).layout
        val second=(fitter.fit(request.copy(sign=sign.copy(theme=sign.theme.copy(textColor=0xFFFF0000L,palette=listOf(0xFFFFFFFFL))),revision=2)) as FitResult.Fits).layout
        assertNotSame(first.textLayout,second.textLayout)
        assertEquals(2,second.revision)
        assertEquals(0,fitter.cachedLayoutCount)
    }
    @Test fun admission_checks_both_minima_and_preserves_rejected_sign() {
        val sign=SignSnapshot("A\n\n\n\n\n\n\n\n\n\n\n",ThemeSnapshot())
        val request=FitRequest(sign,SafeViewport(Rect(0f,0f,800f,600f),Rect(0f,0f,800f,600f),0),8,2f,1f,"en-US")
        val result=SignAdmission(fitter).evaluate(request)
        assertFalse(result.canShow)
        assertEquals(sign,result.sign)
        assertNotNull(result.failure)
    }
    @Test fun actual_layout_publication_rejects_stale_results_and_hides_invalid_old_frames() {
        val sign=SignSnapshot("Taxi 007",ThemeSnapshot())
        val request=FitRequest(sign,SafeViewport(Rect(0f,0f,400f,300f),Rect(0f,0f,400f,300f),0),7,1f,1f,"en-US")
        val admission=SignAdmission(fitter)
        val publication=VerifiedLayoutPublication()
        publication.begin(request)
        val old=admission.evaluate(request)
        assertTrue(publication.publish(old))
        assertNotNull(publication.visible)
        val newer=request.copy(revision=8,sign=sign.copy(message="Taxi 008"))
        publication.begin(newer)
        assertNull(publication.visible)
        val current=admission.evaluate(newer)
        assertTrue(publication.publish(current))
        assertFalse(publication.publish(old))
        assertEquals(8L,publication.visible!!.revision)
        publication.begin(newer.copy(revision=9,viewport=SafeViewport(Rect(0f,0f,50f,50f),Rect(0f,0f,50f,50f),0)))
        assertNull(publication.visible)
    }
    @Test fun fitter_retains_no_historical_layouts_and_cancellation_never_becomes_a_fit_result() {
        val rect=Rect(0f,0f,400f,300f)
        val request=FitRequest(SignSnapshot("Ref 000",ThemeSnapshot()),SafeViewport(rect,rect,0),1,1f,1f,"en-US")
        for(index in 0..35) assertTrue(fitter.fit(request.copy(sign=request.sign.copy(message="Ref $index"))) is FitResult.Fits)
        assertEquals(0,fitter.cachedLayoutCount)
        val cancelled=ComposeSignFitter(measurer,FontResolver(InstrumentationRegistry.getInstrumentation().targetContext),isCancelled={ true })
        assertThrows(java.util.concurrent.CancellationException::class.java) { cancelled.fit(request) }
    }
    @Test fun effects_use_the_outer_ink_limit_and_mapping_is_owned() {
        val sign=SignSnapshot("007\tTaxi",ThemeSnapshot(layout=LayoutPreferences(outlineWidthDp=2,shadowRadiusDp=2)))
        val ink=Rect(0f,0f,216f,136f)
        val text=Rect(8f,8f,208f,128f)
        val result=fitter.fit(FitRequest(sign,SafeViewport(text,ink,0),1,1f,1f,"en-US"))
        assertTrue(result is FitResult.Fits)
        val layout=(result as FitResult.Fits).layout
        assertEquals(ink,layout.safeRectPx)
        assertComplete(sign,layout)
        val exposed=layout.displayToOriginal
        exposed[exposed.lastIndex]=0
        assertEquals(sign.message.length,layout.displayToOriginal.last())
    }
    @Test fun normally_fitting_uppercase_words_stay_intact_before_emergency_wrapping() {
        val sign=SignSnapshot("ALICE",ThemeSnapshot())
        val rect=Rect(0f,0f,200f,120f)
        val result=fitter.fit(FitRequest(sign,SafeViewport(rect,rect,0),1,1f,1f,"en-US"))
        assertTrue(result is FitResult.Fits)
        val layout=(result as FitResult.Fits).layout
        assertEquals(1,layout.textLayout.lineCount)
        assertEquals(sign.message,layout.textLayout.layoutInput.text.text)
        assertComplete(sign,layout)
    }
    @Test fun genuinely_overlong_reference_uses_emergency_mapping_after_normal_failure() {
        val sign=SignSnapshot("A".repeat(240),ThemeSnapshot())
        val rect=Rect(0f,0f,200f,120f)
        val result=fitter.fit(FitRequest(sign,SafeViewport(rect,rect,0),1,1f,1f,"en-US"))
        assertTrue(result is FitResult.Fits)
        val layout=(result as FitResult.Fits).layout
        val derived=layout.textLayout.layoutInput.text.text
        assertTrue(derived.contains('\u200B'))
        assertEquals(sign.message,derived.replace("\u200B",""))
        derived.forEachIndexed { index,char ->
            if(char!='\u200B') assertEquals(char,sign.message[layout.displayToOriginal[index]])
        }
        assertComplete(sign,layout)
    }
    private fun assertComplete(sign: SignSnapshot, verified: VerifiedLayout) {
        val layout=verified.textLayout
        assertFalse(layout.didOverflowWidth)
        assertFalse(layout.didOverflowHeight)
        assertEquals(layout.layoutInput.text.length,layout.getLineEnd(layout.lineCount-1,visibleEnd=false))
        for (line in 0 until layout.lineCount) assertFalse(layout.isLineEllipsized(line))
        assertEquals(sign.message,verified.originalText)
        assertEquals(sign.message.length,verified.displayToOriginal.last())
        assertTrue(verified.safeRectPx.encloses(verified.inkBoundsPx))
    }
    private fun retainMask(name: String, layout: VerifiedLayout) {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val raster=InkBoundsVerifier().rasterize(layout.textLayout,layout.effects,layout.density,layout.layoutDirection,androidx.compose.ui.geometry.Offset(layout.originPx.x-kotlin.math.floor(layout.originPx.x),layout.originPx.y-kotlin.math.floor(layout.originPx.y)))
        if(raster==null) {
            // A verified tiled proof can exceed the optional whole-mask allocation budget.
            // Keep its exact bounds and the separately captured device surface; never allocate
            // an unbounded artifact or turn an unavailable whole mask into a failed fit.
            File(context.getExternalFilesDir(null),"fit-corpus/$name-tiled-proof.txt").apply { parentFile?.mkdirs() }
                .writeText("Bounded strip proof; whole bitmap mask unavailable.\nInk: ${layout.inkBoundsPx}\nSafe: ${layout.safeRectPx}\nFont sp: ${layout.fontSizeSp}\n")
            return
        }
        val file=File(context.getExternalFilesDir(null),"fit-corpus/$name.png")
        try { file.parentFile?.mkdirs(); file.outputStream().use { raster.first.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) } }
        finally { raster.first.recycle() }
    }
}
