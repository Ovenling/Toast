package ing.ovenl.toast.display

import androidx.compose.runtime.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.geometry.Rect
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

/** Real Display composition and native frame pixels, with only replacement measurement delayed. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DisplayContinuityHostTest {
    @get:Rule val compose=createComposeRule()
    private lateinit var view:android.view.View
    private val gate=AtomicReference<CountDownLatch?>()
    private val waits=AtomicInteger()
    private val exits=mutableListOf<String?>()
    private var top by mutableFloatStateOf(80f)
    private var physical by mutableStateOf<Int?>(0)
    private val nativePhysical=AtomicReference<Int?>(null)
    private var nativeWindow by mutableIntStateOf(0)
    private var displayGeneration by mutableIntStateOf(0)
    private var hinge by mutableStateOf<Rect?>(null)
    private var windowWidth by mutableIntStateOf(400)
    private var windowHeight by mutableIntStateOf(600)
    private var observedBounds=Rect.Zero
    private val fitFacts=java.util.concurrent.ConcurrentLinkedQueue<String>()
    private val sign=SignSnapshot("00427",ThemeSnapshot(typography=Typography(maxSizeSp=48f)))
    @After fun release() { gate.get()?.countDown() }
    private fun start(sizedWindow: Boolean=false) {
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            view=LocalView.current
            val context=LocalContext.current
            val measurer=rememberTextMeasurer(cacheSize=0)
            val admission=remember { val fitter=ComposeSignFitter(measurer,FontResolver(context)); SignAdmission { request ->
                gate.get()?.let { waits.incrementAndGet(); it.await() }
                fitter.fit(request).also { result -> fitFacts.add("revision=${request.revision} viewport=${request.viewport} result=${result.javaClass.simpleName}") }
            } }
            val display: @Composable () -> Unit={
                key(displayGeneration) {
                    DisplayScreen(sign,physical,0,true,true,onExit={ exits+=it },signAdmission=admission,
                        readFrameGeometry={ bounds -> observedBounds=bounds; DisplayGeometry(bounds,EdgeInsets(0f,top,0f,0f),hinge,nativePhysical.get() ?: physical,nativeWindow,1f,1f) })
                }
            }
            if(sizedWindow) Box(Modifier.fillMaxSize().background(Color.Black)) { Box(Modifier.requiredSize(windowWidth.dp,windowHeight.dp)) { display() } }
            else display()
        } }
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("display-sign").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals(sign.message)
        assertTrue(pixels().any { it == android.graphics.Color.WHITE })
    }
    private fun pixels(name:String?=null):IntArray {
        lateinit var result:IntArray
        compose.runOnIdle {
            val bitmap=android.graphics.Bitmap.createBitmap(view.width,view.height,android.graphics.Bitmap.Config.ARGB_8888)
            try {
                view.draw(android.graphics.Canvas(bitmap))
                if(name!=null) java.io.File("build/reports/native-host/rotation-continuity/$name.png").apply { parentFile!!.mkdirs() }
                    .outputStream().use { bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it) }
                result=IntArray(bitmap.width*bitmap.height)
                bitmap.getPixels(result,0,bitmap.width,0,0,bitmap.width,bitmap.height)
            } finally { bitmap.recycle() }
        }
        return result
    }
    private fun awaitReplacement(before: IntArray) {
        compose.waitUntil(30_000) {
            compose.waitForIdle()
            val current=pixels()
            assertTrue("Every sampled replacement frame must retain visible text: observed=$observedBounds exits=$exits fits=$fitFacts",
                current.any { it==android.graphics.Color.WHITE })
            !before.contentEquals(current)
        }
    }
    @Test fun safe_expansion_keeps_complete_pixels_through_pending_fit_then_publishes_replacement() {
        start()
        val before=pixels()
        assertArrayEquals(before,pixels())
        gate.set(CountDownLatch(1))
        compose.runOnIdle { top=0f }
        compose.waitUntil(10_000) { compose.waitForIdle(); waits.get()>0 }
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals(sign.message)
        assertArrayEquals("Complete old foreground, not merely one surviving pixel",before,pixels())
        assertTrue(exits.isEmpty())
        gate.get()!!.countDown()
        awaitReplacement(before)
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals(sign.message)
        assertTrue("Replacement has no white pixels: observed=$observedBounds exits=$exits fits=$fitFacts",pixels().any { it==android.graphics.Color.WHITE })
        assertTrue(exits.isEmpty())
    }
    @Test @Config(sdk=[36],qualifiers="w600dp-h1000dp")
    fun safe_window_growth_keeps_complete_pixels_until_actual_replacement_is_ready() {
        start(sizedWindow=true)
        assertEquals(Rect(0f,0f,400f,600f),observedBounds)
        val before=pixels()
        gate.set(CountDownLatch(1))
        compose.runOnIdle { windowWidth=500; windowHeight=800 }
        compose.waitUntil(10_000) { compose.waitForIdle(); waits.get()>0 }
        assertEquals(Rect(0f,0f,500f,800f),observedBounds)
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals(sign.message)
        assertArrayEquals("Whole original foreground survives same-mapping window growth",before,pixels())
        gate.get()!!.countDown()
        awaitReplacement(before)
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals(sign.message)
        assertTrue(pixels().any { it==android.graphics.Color.WHITE }); assertTrue(exits.isEmpty())
    }
    @Test fun unsafe_inset_shrink_hides_foreground_while_replacement_is_pending() {
        start(); gate.set(CountDownLatch(1))
        compose.runOnIdle { top=160f }
        compose.waitUntil(10_000) { compose.waitForIdle(); waits.get()>0 }
        assertFalse(pixels().any { it==android.graphics.Color.WHITE })
        compose.onNodeWithTag("display-sign").assertDoesNotExist()
    }
    @Test fun new_hinge_hides_foreground_while_replacement_is_pending() {
        start(); gate.set(CountDownLatch(1))
        compose.runOnIdle { hinge=Rect(0f,100f,1000f,150f) }
        compose.waitUntil(10_000) { compose.waitForIdle(); waits.get()>0 }
        assertFalse(pixels().any { it==android.graphics.Color.WHITE })
        compose.onNodeWithTag("display-sign").assertDoesNotExist()
    }
    @Test fun changed_rotation_retains_complete_original_frame_while_replacement_is_pending() {
        start(); val before=pixels(); gate.set(CountDownLatch(1))
        compose.runOnIdle { physical=90 }
        compose.waitUntil(10_000) { compose.waitForIdle(); waits.get()>0 }
        assertArrayEquals("Sensor rotation must retain the entire coherent original frame until replacement admission",before,pixels())
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals(sign.message)
        gate.get()!!.countDown()
        awaitReplacement(before)
        assertTrue(exits.isEmpty())
    }
    @Test fun retained_rotation_frame_still_hides_when_native_safe_area_becomes_unsafe() {
        start(); val before=pixels(); gate.set(CountDownLatch(1))
        compose.runOnIdle { physical=90 }
        compose.waitUntil(10_000) { compose.waitForIdle();waits.get()>0 }
        assertArrayEquals(before,pixels())
        compose.runOnIdle { top=160f }
        assertFalse("Retaining orientation must never bypass new native insets",pixels().any { it==android.graphics.Color.WHITE })
        compose.onNodeWithTag("display-sign").assertDoesNotExist()
    }
    @Test fun retained_rotation_frame_never_survives_a_changed_native_window_transform() {
        start(); val before=pixels(); gate.set(CountDownLatch(1))
        compose.runOnIdle { physical=90 }
        compose.waitUntil(10_000) { compose.waitForIdle();waits.get()>0 }
        assertArrayEquals(before,pixels())
        compose.runOnIdle { nativeWindow=90;top=79f }
        assertFalse("Native window movement must not inherit the old affine proof",pixels().any { it==android.graphics.Color.WHITE })
    }
    @Test @Config(sdk=[36],qualifiers="w600dp-h1000dp")
    fun retained_rotation_frame_never_survives_unsafe_native_window_shrink() {
        start(sizedWindow=true); val before=pixels(); gate.set(CountDownLatch(1))
        compose.runOnIdle { physical=90 }
        compose.waitUntil(10_000) { compose.waitForIdle();waits.get()>0 }
        assertArrayEquals(before,pixels())
        compose.runOnIdle { windowWidth=300;windowHeight=450 }
        assertFalse("Shrinking native bounds require new all-text-visible admission",pixels().any { it==android.graphics.Color.WHITE })
    }
    @Test fun frame_stepped_native_sensor_changes_keep_whole_frame_through_latest_wins_cancellation() {
        start()
        val before=pixels("original")
        compose.mainClock.autoAdvance=false
        gate.set(CountDownLatch(1))
        repeat(12) { turn ->
            val started=waits.get()
            compose.runOnIdle {
                // Native reader changes first: even the draw before recomposition must be coherent.
                nativePhysical.set(listOf(270,180,0,90)[turn%4])
                top=76f-turn*4f // Safe expansion also defeats admission's local-target cache.
            }
            assertArrayEquals("Native pre-composition draw at turn $turn",before,pixels())
            repeat(4) { frame ->
                compose.mainClock.advanceTimeByFrame()
                assertArrayEquals("Complete retained frame turn=$turn frame=$frame",before,
                    pixels(if(frame==3 && turn in listOf(0,5,11)) "pending-$turn" else null))
            }
            compose.waitUntil(10_000) { waits.get()>started }
        }
        gate.get()!!.countDown()
        var replaced=false
        compose.waitUntil(30_000) {
            compose.mainClock.advanceTimeByFrame()
            val current=pixels()
            assertTrue("No sampled replacement frame may lose text",current.any { it==android.graphics.Color.WHITE })
            replaced=!before.contentEquals(current)
            replaced
        }
        assertTrue(replaced)
        val replacement=pixels("latest-replacement")
        compose.onNodeWithTag("display-sign").assertContentDescriptionEquals(sign.message)
        // Recreate only the display with the final target held fixed. This independently
        // renders the latest request, so a stale but nonblank replacement cannot pass.
        gate.set(null)
        compose.mainClock.autoAdvance=true
        compose.runOnIdle { displayGeneration++ }
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("display-sign").fetchSemanticsNodes().isNotEmpty() }
        assertArrayEquals("Replacement must be the full latest-only target, not an earlier admitted candidate",
            pixels("latest-only-reference"),replacement)
        assertEquals(90,nativePhysical.get())
        assertEquals(32f,top,0f)
        assertTrue(exits.isEmpty())
    }

}
