package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.platform.app.InstrumentationRegistry
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.display.encloses
import ing.ovenl.toast.display.drawVerifiedSign
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.*
import org.junit.Assert.*
import org.junit.Test

/** Runs on API30+ hardware; compiled in cloud, execution remains a device release gate. */
class ThemeRenderTest {
    @Test fun all_themes_render_stationary_complete_original_messages() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val measurer = TextMeasurer(createFontFamilyResolver(context), Density(1f), LayoutDirection.Ltr, cacheSize = 0)
        val fitter = ComposeSignFitter(measurer, FontResolver(context))
        val bounds = Rect(0f, 0f, 480f, 300f); val safe = bounds.deflate(24f)
        var revision = 0L
        for (preset in ThemeCatalog.presets) for (message in listOf("00427", "Ada Lovelace\nArrivals", "مرحبا 00427", "A".repeat(240), (1..12).joinToString("\n") { "00427" })) {
            val sign = SignSnapshot(message, preset.snapshot)
            val result = fitter.fit(FitRequest(sign, SafeViewport(safe.deflate(effectAllowancePx(sign.theme.layout,1f)), safe, 0), ++revision, 1f, 1f, "en-US"))
            assertTrue("${preset.id}: $result", result is FitResult.Fits)
            val verified = (result as FitResult.Fits).layout
            assertEquals(message, verified.originalText); assertTrue(safe.encloses(verified.inkBoundsPx))
            val protected = verified.inkBoundsPx.inflate(8f).intersect(safe)
            var first: IntArray? = null
            for (time in listOf(0L, 12_000_000_000L)) {
                val bitmap = Bitmap.createBitmap(480, 300, Bitmap.Config.ARGB_8888)
                try {
                    CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(480f, 300f)) {
                        assertEquals(ThemeRenderResult.Rendered,drawVerifiedSign(sign,verified,time))
                    }
                    val pixels = IntArray(480 * 300).also { bitmap.getPixels(it, 0, 480, 0, 0, 480, 300) }
                    first?.let { before ->
                        for (y in kotlin.math.ceil(protected.top).toInt() until protected.bottom.toInt()) for (x in kotlin.math.ceil(protected.left).toInt() until protected.right.toInt()) assertEquals(before[y * 480 + x], pixels[y * 480 + x])
                    }
                    first = pixels
                } finally { bitmap.recycle() }
            }
        }
    }
}
