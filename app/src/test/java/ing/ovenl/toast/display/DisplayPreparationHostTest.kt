package ing.ovenl.toast.display

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Frame-stepped native render checks, not Android compositor/device timing claims. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DisplayPreparationHostTest {
    @get:Rule val compose=createComposeRule()
    private lateinit var view:android.view.View
    private var preparing by mutableStateOf(true)
    private val nativeInsets=AtomicReference(EdgeInsets(0f,0f,0f,0f))
    private val replacementGate=AtomicReference<CountDownLatch?>()
    private val blockedFits=AtomicInteger()
    private val prepared=AtomicReference<AdmissionResult?>()
    private val sign=SignSnapshot("Complete first frame",ThemeSnapshot(typography=Typography(maxSizeSp=48f)))
    @After fun release() { replacementGate.get()?.countDown() }
    private fun start() {
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            view=LocalView.current
            val context=LocalContext.current
            val measurer=rememberTextMeasurer(cacheSize=0)
            val admission=remember {
                val fitter=ComposeSignFitter(measurer,FontResolver(context))
                SignAdmission { request ->
                    replacementGate.get()?.let { blockedFits.incrementAndGet();it.await() }
                    fitter.fit(request)
                }
            }
            Box(Modifier.fillMaxSize().background(Color(0xFF0E161D))) {
                DisplayScreen(sign,0,0,true,true,onExit={},preparing=preparing,
                    onFinalAdmission={ prepared.set(it) },signAdmission=admission,
                    readFrameGeometry={ DisplayGeometry(it,nativeInsets.get(),null,0,0,1f,1f) })
            }
        } }
        compose.waitUntil(30_000) { compose.waitForIdle();prepared.get()?.canShow==true }
        compose.mainClock.autoAdvance=false
    }
    private fun pixels():IntArray {
        lateinit var pixels:IntArray
        compose.runOnIdle {
            val bitmap=android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
            try {
                view.draw(android.graphics.Canvas(bitmap))
                pixels=IntArray(bitmap.width*bitmap.height)
                bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
            } finally { bitmap.recycle() }
        }
        return pixels
    }
    @Test fun every_stepped_reveal_frame_contains_the_prepared_complete_foreground() {
        start()
        compose.runOnIdle { preparing=false }
        var signFrames=0
        repeat(8) { frame ->
            compose.mainClock.advanceTimeByFrame()
            val pixels=pixels()
            val hasSign=compose.onAllNodesWithTag("display-sign").fetchSemanticsNodes().isNotEmpty()
            val ink=pixels.count { it==android.graphics.Color.WHITE }
            val prior=pixels.count { it==0xFF0E161D.toInt() }
            println("SHOW_FRAME frame=$frame hasSign=$hasSign whitePixels=$ink priorPixels=$prior total=${pixels.size}")
            if(hasSign) {
                signFrames++
                compose.onNodeWithTag("display-sign").assertContentDescriptionEquals(sign.message)
                assertTrue("Committed reveal frame $frame must draw actual sign ink",ink>40)
            } else assertTrue("A clock tick before reveal commits must retain the prior themed frame, never black",prior>pixels.size/4)
        }
        assertTrue("The prepared sign must appear during the observed transition",signFrames>0)
    }
    @Test fun native_geometry_change_at_reveal_rejects_the_old_frame_until_reproved() {
        start()
        replacementGate.set(CountDownLatch(1))
        compose.runOnIdle {
            // This is deliberately not Compose state: placement/draw must reread it directly.
            nativeInsets.set(EdgeInsets(0f,180f,0f,0f))
            preparing=false
        }
        repeat(4) {
            compose.mainClock.advanceTimeByFrame()
            assertFalse("Old foreground cannot leak into the changed native safe area",pixels().any { it==android.graphics.Color.WHITE })
        }
        compose.waitUntil(10_000) { blockedFits.get()>0 }
        replacementGate.get()!!.countDown()
        compose.mainClock.autoAdvance=true
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("display-sign").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(pixels().any { it==android.graphics.Color.WHITE })
    }
}
