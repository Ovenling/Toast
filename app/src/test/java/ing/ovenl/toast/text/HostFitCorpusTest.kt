package ing.ovenl.toast.text

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.display.encloses
import ing.ovenl.toast.model.*
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Bounded default-face corpus smoke check using native host shaping/rasterization, not device proof. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HostFitCorpusTest {
    @Test fun native_host_corpus_never_publishes_partial_or_unverified_text() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val measurer=TextMeasurer(createFontFamilyResolver(context),Density(1f),LayoutDirection.Ltr,cacheSize=0)
        val fitter=ComposeSignFitter(measurer,FontResolver(context))
        val fixtures=Json.parseToJsonElement(File("src/androidTest/assets/text-corpus.json").readText()).jsonArray
        val evidence=StringBuilder("fixture,widthDp,heightDp,fontScale,result,sizeSp,complete\n")
        var revision=0L
        for(fixture in fixtures) for((w,h) in listOf(200f to 120f,120f to 200f)) {
            val item=fixture.jsonObject
            val name=item.getValue("id").jsonPrimitive.content
            val sign=SignSnapshot(item.getValue("text").jsonPrimitive.content,ThemeSnapshot())
            val viewport=SafeViewport(Rect(0f,0f,w,h),Rect(0f,0f,w,h),if(w>h) 90 else 0)
            val result=fitter.fit(FitRequest(sign,viewport,++revision,1f,1f,"en-US"))
            when(result) {
                is FitResult.Fits -> {
                    val layout=result.layout
                    assertEquals(sign.message,layout.originalText)
                    assertTrue(layout.matches(sign)); assertTrue(viewport.inkLimitRectPx.encloses(layout.inkBoundsPx))
                    assertFalse(layout.textLayout.didOverflowHeight); assertFalse(layout.textLayout.didOverflowWidth)
                    assertEquals(layout.textLayout.layoutInput.text.length,layout.textLayout.getLineEnd(layout.textLayout.lineCount-1,visibleEnd=false))
                    for(line in 0 until layout.textLayout.lineCount) assertFalse(layout.textLayout.isLineEllipsized(line))
                    assertTrue(layout.fontSizeSp>=8f)
                    evidence.append("$name,$w,$h,1,fit,${layout.fontSizeSp},true\n")
                }
                is FitResult.Rejected -> {
                    assertTrue("Required host Latin fixture rejected: $name ${result.detail}",item.getValue("mayReject").jsonPrimitive.boolean)
                    assertTrue(result.detail.isNotBlank())
                    evidence.append("$name,$w,$h,1,${result.reason},,not-published\n")
                }
            }
        }
        File("build/reports/native-host/host-fit-corpus.csv").apply { parentFile!!.mkdirs() }.writeText(evidence.toString())
    }
}
