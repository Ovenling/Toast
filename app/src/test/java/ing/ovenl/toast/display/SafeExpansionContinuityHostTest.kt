package ing.ovenl.toast.display

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.util.concurrent.atomic.AtomicInteger

/** A first-frame/pending-refit probe, not physical-device evidence. The expected snapshot is
 * deliberately held while the inset shrinks to model the period before replacement publication. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SafeExpansionContinuityHostTest {
    @get:Rule val compose=createComposeRule()
    private lateinit var view:android.view.View
    private fun whitePixels():Int {
        var count=0
        compose.runOnIdle {
            val root=view
            val bitmap=android.graphics.Bitmap.createBitmap(root.width,root.height,android.graphics.Bitmap.Config.ARGB_8888)
            try {
                root.draw(android.graphics.Canvas(bitmap))
                val pixels=IntArray(bitmap.width*bitmap.height)
                bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
                count=pixels.count { pixel -> (pixel ushr 24)>0 && (pixel and 0xFFFFFF)==0xFFFFFF }
            } finally { bitmap.recycle() }
        }
        return count
    }
    @Test fun a_proved_old_sign_stays_visible_when_only_the_safe_area_expands() {
        val draws=AtomicInteger()
        var inset by mutableFloatStateOf(80f)
        var change by mutableStateOf<(DisplayGeometry)->DisplayGeometry>({ it })
        var expected by mutableStateOf<DisplayGeometry?>(null)
        var proof by mutableStateOf<AdmissionResult?>(null)
        val sign=SignSnapshot("00427",ThemeSnapshot(typography=Typography(maxSizeSp=48f)))
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            val context=LocalContext.current
            view=LocalView.current
            val measurer=rememberTextMeasurer(cacheSize=0)
            val admission=remember { SignAdmission(ComposeSignFitter(measurer,FontResolver(context))) }
            LaunchedEffect(expected) {
                expected?.let { geometry ->
                    val target=displayFitTarget(sign,geometry)!!
                    proof=withContext(Dispatchers.Default) { admission.evaluate(FitRequest(sign,target.viewport,1L,1f,1f,"en-US")) }
                }
            }
            Box(Modifier.fillMaxSize().background(Color.Black)) {
            FrameGeometryLayer(expected,{ bounds -> change(DisplayGeometry(bounds,EdgeInsets(0f,inset,0f,0f),null,0,0,1f,1f)) },
                { observed -> if(expected==null) expected=observed },
                proof?.layout?.let { layout -> expected?.let { geometry ->
                    val target=displayFitTarget(sign,geometry)!!
                    PublishedDisplayLayout(layout,geometry).forTarget(FitRequest(sign,target.viewport,1L,1f,1f,"en-US"),geometry)
                } }) {
                Box(Modifier.fillMaxSize()) {
                    proof?.layout?.let { layout -> SignSurface(sign,layout,0L,Modifier.fillMaxSize().drawWithContent {
                        draws.incrementAndGet(); drawContent()
                    }) }
                }
            }
            }
        } }
        compose.waitUntil(30_000) { compose.waitForIdle(); proof!=null }
        val initialPixels=whitePixels()
        assertTrue("Initial complete foreground must actually paint visible pixels",initialPixels>0)
        val result=proof!!
        assertTrue(result.canShow)
        val old=expected!!
        val beforeRequest=FitRequest(sign,displayFitTarget(sign,old)!!.viewport,1L,1f,1f,"en-US")
        val expanded=old.copy(insetsPx=EdgeInsets(0f,0f,0f,0f))
        val afterRequest=beforeRequest.copy(viewport=displayFitTarget(sign,expanded)!!.viewport,revision=2L)
        assertTrue(afterRequest.viewport.inkLimitRectPx.encloses(result.layout!!.inkBoundsPx))
        assertTrue(afterRequest.viewport.textRectPx.encloses(result.layout!!.textRectPx))
        val publication=VerifiedLayoutPublication()
        publication.begin(beforeRequest); assertTrue(publication.publish(result))
        publication.begin(afterRequest)
        assertSame("Production retention policy confirms this exact old proof is still valid",result.layout,publication.visible)
        val before=whitePixels()
        assertEquals("Unchanged cached foreground remains painted",initialPixels,before)
        compose.runOnIdle { inset=0f }
        compose.waitForIdle()
        val after=whitePixels()
        assertEquals("Safe expansion must retain the complete foreground pixel count while replacement fitting is pending",before,after)
        for(unsafe in listOf<(DisplayGeometry)->DisplayGeometry>(
            { it.copy(insetsPx=EdgeInsets(0f,160f,0f,0f)) },
            { it.copy(hingePx=Rect(0f,100f,it.boundsPx.width,150f)) },
            { it.copy(physicalDegrees=180) },{ it.copy(windowDegrees=180) },
            { it.copy(physicalDegrees=null) },{ it.copy(geometryReady=false) })) {
            compose.runOnIdle { change=unsafe }
            assertEquals("Unsafe late frame change must suppress even a cached native foreground",0,whitePixels())
            compose.runOnIdle { change={ it } }
            assertEquals(before,whitePixels())
        }
    }
}
