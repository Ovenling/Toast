package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.*
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.*
import ing.ovenl.toast.history.HistoryThemeThumbnail
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeSurfaceHostTest {
    @get:Rule val compose = createComposeRule()
    private lateinit var view: android.view.View
    private fun bitmap(): Bitmap {
        lateinit var bitmap: Bitmap
        compose.runOnIdle {
            val root = view.rootView
            bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
            root.draw(android.graphics.Canvas(bitmap))
        }
        return bitmap
    }
    @Test fun sign_surface_renders_the_selected_theme_and_one_unchanged_original_semantic_node() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val sign = SignSnapshot("00427", ThemeCatalog.presets.single { it.id == "gradient-flow" }.snapshot)
        val fitter = ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context), Density(1f), LayoutDirection.Ltr), FontResolver(context))
        val safe = Rect(20f, 20f, 280f, 180f)
        val verified = (fitter.fit(FitRequest(sign, SafeViewport(safe, safe, 0), 1, 1f, 1f, "en-US")) as FitResult.Fits).layout
        var time by mutableLongStateOf(0L)
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            view = LocalView.current
            SignSurface(sign, verified, time, Modifier.requiredSize(300.dp, 200.dp))
        } }
        compose.onAllNodesWithContentDescription("00427").assertCountEquals(1)
        val first = bitmap()
        try {
            fun difference(later: Bitmap): Pair<Int,Double> {
                var changed=0; var total=0L
                for(y in 0 until 200) for(x in 0 until 300) {
                    val a=first.getPixel(x,y); val b=later.getPixel(x,y)
                    var delta=0
                    for(shift in listOf(0,8,16)) delta+=kotlin.math.abs(((a ushr shift) and 255)-((b ushr shift) and 255))
                    if(delta>=3) changed++
                    total+=delta
                }
                return changed to total.toDouble()/(300*200*3)
            }
            // Twelve seconds aliases the zero crossing of Gradient Flow's 24-second sine cycle.
            // Observe several short intervals instead of assuming every later phase differs.
            for (seconds in listOf(1L,3L,5L)) {
                compose.runOnIdle { time = seconds * 1_000_000_000 }
                val later = bitmap()
                try {
                    val (changed,mean)=difference(later)
                    println("SURFACE_MOTION seconds=$seconds changedPixels=$changed meanChannelDelta=$mean")
                    assertTrue("SignSurface must visibly change across its background at $seconds seconds",changed>500 && mean>.25)
                } finally { later.recycle() }
            }
            for(seconds in listOf(12L,24L)) {
                compose.runOnIdle { time = seconds * 1_000_000_000 }
                val returned=bitmap()
                try { assertTrue("Gradient sine field returns to origin at $seconds seconds",difference(returned).second<.02) }
                finally { returned.recycle() }
            }
            assertSame(sign.theme.typography, verified.typography)
            assertEquals(sign.message, verified.originalText)
            compose.onAllNodesWithContentDescription("00427").assertCountEquals(1)
        } finally { first.recycle() }
    }
    @Test fun renderer_failure_preserves_original_text_and_offers_buttonless_semantic_retry() {
        val sign = SignSnapshot(" 00427 ", ThemeCatalog.classic.copy(rendererId="unsupported-renderer"))
        val playback = ThemePlayback()
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            view = LocalView.current
            DisplayScreen(sign,0,0,true,true,onExit={},playback=playback,
                readFrameGeometry={ DisplayGeometry(it,EdgeInsets(0f,0f,0f,0f),null,0,0,1f,1f) })
        } }
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("display-sign").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithContentDescription(sign.message).assertCountEquals(1)
        bitmap().recycle() // Native host View drawing invokes the real Canvas failure path.
        compose.onNodeWithContentDescription("Background rendering paused. Your message and theme settings are unchanged.").assertExists()
        compose.onNodeWithTag("display-controls").assertDoesNotExist()
        val action=compose.onNodeWithTag("display-root").fetchSemanticsNode()
            .config[androidx.compose.ui.semantics.SemanticsActions.CustomActions].single { it.label=="Background paused · Retry" }
        compose.runOnIdle { assertTrue(action.action()); assertFalse(playback.failed) }
        assertEquals("unsupported-renderer",sign.theme.rendererId)
        compose.onAllNodesWithContentDescription(sign.message).assertCountEquals(1)
    }
    @Test fun theme_only_swatches_remain_available_to_picker_and_editor_recovery() {
        val theme = ThemeCatalog.presets[4].snapshot
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            view = LocalView.current
            HistoryThemeThumbnail(theme, Modifier.requiredSize(300.dp, 200.dp))
        } }
        val first = bitmap()
        try { assertNotEquals(first.getPixel(2, 2), first.getPixel(290, 190)) }
        finally { first.recycle() }
        compose.onAllNodes(hasContentDescription("00427")).assertCountEquals(0)
    }
    @Test fun history_thumbnail_uses_full_theme_renderer_with_saved_message_and_without_motion() {
        val theme = ThemeCatalog.presets[4].snapshot
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            view = LocalView.current
            HistoryThemeThumbnail(SignSnapshot("00427", theme), Modifier.requiredSize(300.dp, 200.dp))
        } }
        val first = bitmap()
        try {
            assertNotEquals(first.getPixel(2, 2), first.getPixel(290, 190))
            val foreground = theme.textColor.toInt()
            var textPixels = 0
            for (y in 12 until 188) for (x in 12 until 288) {
                if (first.getPixel(x, y) == foreground) textPixels++
            }
            assertTrue("Saved text must be painted inside the themed thumbnail", textPixels > 20)
            compose.mainClock.advanceTimeBy(1000)
            val later = bitmap()
            try { assertTrue("History previews remain frozen", first.sameAs(later)) }
            finally { later.recycle() }
        } finally { first.recycle() }
        compose.onAllNodes(hasContentDescription("00427")).assertCountEquals(0)
    }
    @Test fun six_periodic_theme_and_saved_sign_thumbnails_remain_frozen() {
        val additions = LoopingThemeCatalog.presets
        assertEquals(6, additions.size)
        var theme by mutableStateOf(additions.first().snapshot)
        var savedSign by mutableStateOf(false)
        // These components own no live clock. Let Compose settle each swatch/sign change
        // before capturing its baseline; otherwise the first frame can still be the old swatch.
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(1f)) {
            view = LocalView.current
            if (savedSign) HistoryThemeThumbnail(SignSnapshot("Full original\n00427", theme), Modifier.requiredSize(300.dp, 200.dp))
            else HistoryThemeThumbnail(theme, Modifier.requiredSize(300.dp, 200.dp))
        } }
        for (preset in additions) for (withMessage in listOf(false, true)) {
            compose.runOnIdle { theme = preset.snapshot; savedSign = withMessage }
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            val first = bitmap()
            try {
                if (withMessage) assertTrue("${preset.id} baseline must contain its saved text", (0 until first.height).any { y -> (0 until first.width).any { x -> first.getPixel(x, y) == theme.textColor.toInt() } })
                compose.mainClock.advanceTimeBy(20_000)
                val later = bitmap()
                try {
                    assertTrue("${preset.id} thumbnail animated ($withMessage)", first.sameAs(later))
                }
                finally { later.recycle() }
            } finally { first.recycle() }
        }
    }

}
