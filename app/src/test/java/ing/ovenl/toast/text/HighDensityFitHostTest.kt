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
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HighDensityFitHostTest {
    @Test fun short_high_density_sign_retains_requested_size_without_budget_downsizing() {
        val context=ApplicationProvider.getApplicationContext<android.content.Context>()
        val measurer=TextMeasurer(createFontFamilyResolver(context),Density(3f),LayoutDirection.Ltr,cacheSize=0)
        val sign=SignSnapshot("0017",ThemeSnapshot(typography=Typography(maxSizeSp=128f)))
        val rect=Rect(0f,0f,1080f,600f)
        val started=System.nanoTime()
        val result=ComposeSignFitter(measurer,FontResolver(context)).fit(FitRequest(sign,SafeViewport(rect,rect,0),1,1f,3f,"en-US"))
        assertTrue(result.toString(),result is FitResult.Fits)
        val layout=(result as FitResult.Fits).layout
        val elapsed=(System.nanoTime()-started)/1_000_000.0
        File("build/reports/native-host/task-10/high-density.csv").apply { parentFile!!.mkdirs() }
            .writeText("sdk,density,message,widthPx,heightPx,ceilingSp,selectedSp,hostFitMs\n36,3,0017,1080,600,128,${layout.fontSizeSp},$elapsed\n")
        var measures=0
        val chosen=CandidateSearch.nearLargest(128f, { size ->
            measures++
            val input=layout.textLayout.layoutInput
            measurer.measure(input.text,input.style.copy(fontSize=androidx.compose.ui.unit.TextUnit(size,androidx.compose.ui.unit.TextUnitType.Sp)),
                overflow=androidx.compose.ui.text.style.TextOverflow.Visible,softWrap=true,maxLines=Int.MAX_VALUE,
                constraints=input.constraints,layoutDirection=input.layoutDirection,density=input.density,skipCache=true)
                .takeUnless { it.didOverflowWidth || it.didOverflowHeight }
        }) { _,candidate ->
            InkBoundsVerifier().verify(candidate,layout.originPx,rect,layout.effects,layout.density,layout.layoutDirection)?.let { candidate }
        }
        assertEquals(128f,chosen!!.first,0f)
        assertEquals("The first metric/ink-valid candidate must stop the binary proposal search",1,measures)
        File("build/reports/native-host/task-10/high-density-search.csv").writeText("density,ceilingSp,selectedSp,candidateMeasurements,additionalFinalMeasurementsInFitter\n3,128,${chosen.first},$measures,0\n")
        assertEquals("Raster allocation budget must not unnecessarily downsize complete short text",128f,layout.fontSizeSp,0f)
        assertTrue(rect.encloses(layout.inkBoundsPx)); assertEquals(sign.message,layout.originalText)
    }
}
