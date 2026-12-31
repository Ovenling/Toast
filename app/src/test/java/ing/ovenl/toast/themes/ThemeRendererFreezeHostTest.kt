package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.display.SignSurface
import ing.ovenl.toast.model.LayerSpec
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.ComposeSignFitter
import ing.ovenl.toast.text.FitRequest
import ing.ovenl.toast.text.FitResult
import ing.ovenl.toast.text.FontResolver
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Characterizes an intentionally malformed recipe, not the reported device failure.
 * The test clock and software bitmap draw are deliberate fault-path controls; neither proves
 * hardware rendering, automatic invalidation, or that any valid preset throws on a device.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30, 36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeRendererFreezeHostTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var view: android.view.View

    @Test fun time_dependent_synthetic_fault_recovers_to_the_unchanged_initial_theme() {
        println("FREEZE_PROBE time-dependent start API=${android.os.Build.VERSION.SDK_INT}")
        val valid = ThemeCatalog.presets.first { it.id == "snowfall" }.snapshot
        // At t=0 travel returns before examining direction; positive time reaches its finite check.
        // Such malformed data demonstrates recovery behavior, not a fault in a valid preset.
        val malformed = valid.copy(motion = valid.motion.copy(directionDegrees = Float.NaN))
        val rect = Rect(0f, 0f, 300f, 200f)
        fun render(time: Long): Pair<ThemeRenderResult, IntArray> {
            val bitmap = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
            var result = ThemeRenderResult.Fallback
            try {
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), rect.size) {
                    result = ThemeRenderer.drawRecovering(this, malformed, rect, time)
                }
                val pixels = IntArray(300 * 200)
                bitmap.getPixels(pixels, 0, 300, 0, 0, 300, 200)
                return result to pixels
            } finally { bitmap.recycle() }
        }
        val first = render(0L)
        val failedMovingFrame = render(1_000_000_000L)
        assertEquals(ThemeRenderResult.Rendered, first.first)
        assertEquals(ThemeRenderResult.Paused, failedMovingFrame.first)
        assertArrayEquals("Recovery can leave an apparently normal but frozen themed frame",
            first.second, failedMovingFrame.second)
    }

    @Test fun malformed_layer_fallback_stops_live_surface_playback_until_explicit_retry() {
        println("FREEZE_PROBE surface start API=${android.os.Build.VERSION.SDK_INT}")
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val valid = ThemeCatalog.presets.first { it.id == "snowfall" }.snapshot
        val malformed = valid.copy(layers = valid.layers +
            LayerSpec.Pattern("mist", emptyList(), .5f, 1f, 0f, .5f))
        assertTrue("The malformed layer still uses a supported renderer", ThemeRenderer.supports(malformed))

        val rect = Rect(0f, 0f, 300f, 200f)
        val probe = Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888)
        try {
            CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(probe.asImageBitmap()), rect.size) {
                assertThrows(IllegalArgumentException::class.java) {
                    ThemeRenderer.draw(this, malformed, rect, 1_000_000_000L)
                }
                assertEquals(ThemeRenderResult.Fallback,
                    ThemeRenderer.drawRecovering(this, malformed, rect, 1_000_000_000L))
            }
        } finally { probe.recycle() }

        val original = SignSnapshot("00427", valid)
        val fitter = ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context), Density(1f), LayoutDirection.Ltr), FontResolver(context))
        val safe = Rect(20f, 20f, 280f, 180f)
        val layout = (fitter.fit(FitRequest(original, SafeViewport(safe, safe, 0), 1, 1f, 1f, "en-US")) as FitResult.Fits).layout
        println("FREEZE_PROBE fit ready")
        var sign by mutableStateOf(original)
        val playback = ThemePlayback(diagnosticSurface = AnimationSurface.Editor)
        var lastComposition = "not composed"
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(1f)) {
                view = LocalView.current
                val time by rememberThemeTime(playback, sign.theme, active = true)
                SideEffect {
                    val observation = "clock=${System.identityHashCode(playback.clock)} failed=${playback.failed} malformed=${sign.theme == malformed}"
                    if (observation != lastComposition) println("FREEZE_COMPOSE $observation")
                    lastComposition = observation
                }
                SignSurface(sign, layout, time, Modifier.requiredSize(300.dp, 200.dp),
                    playback.failed, playback::renderingFailed, playback.diagnostics)
            }
        }
        compose.mainClock.advanceTimeBy(1_000)
        drawWindow()
        assertTrue("Start from demonstrably running playback", playback.clock.elapsedNanos > 0L)
        assertFalse(playback.failed)
        println("FREEZE_PROBE initial playback running")

        compose.runOnIdle { sign = original.copy(theme = malformed) }
        compose.mainClock.advanceTimeByFrame()
        drawWindow() // Actual SignSurface callback invokes playback.renderingFailed().
        assertTrue("The actual draw failure must mark playback failed", playback.failed)
        val stoppedClock = playback.clock
        val stopped = stoppedClock.elapsedNanos
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals("Failed playback remains stopped while the surface is active", stopped, stoppedClock.elapsedNanos)
        compose.runOnIdle { playback.setHostActive(true) }
        compose.mainClock.advanceTimeBy(2_000)
        assertEquals("A host-active refresh alone must not silently retry failure", stopped, stoppedClock.elapsedNanos)
        compose.onAllNodesWithContentDescription(original.message).assertCountEquals(1)
        println("FREEZE_PROBE fault stopped playback")

        compose.runOnIdle {
            sign = original
            playback.retry()
            assertFalse(playback.failed)
            assertNotSame(stoppedClock, playback.clock)
            assertEquals(0L, playback.clock.elapsedNanos)
            // With autoAdvance disabled, explicitly publish these test-written global snapshot
            // changes before advancing only the Compose clock. Otherwise no new effect is attached.
            Snapshot.sendApplyNotifications()
        }
        // Deliver the new LaunchedEffect and snapshotFlow gate without an unbounded idle wait.
        try {
            compose.waitUntil(10_000) {
                compose.mainClock.advanceTimeByFrame()
                playback.clock.elapsedNanos > 0L
            }
        } finally {
            println("FREEZE_RETRY actualClock=${System.identityHashCode(playback.clock)} failed=${playback.failed} malformed=${sign.theme == malformed} latestComposition=$lastComposition trace=${playback.diagnostics?.snapshot()}")
        }
        println("FREEZE_PROBE retry clock advanced")
        drawWindow()
        assertTrue("A valid recipe can run after explicit retry", playback.clock.elapsedNanos > 0L)
        assertFalse(playback.failed)
    }

    private fun drawWindow() {
        compose.runOnIdle {
            val root = view.rootView
            val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            try { root.draw(android.graphics.Canvas(bitmap)) } finally { bitmap.recycle() }
        }
    }
}
