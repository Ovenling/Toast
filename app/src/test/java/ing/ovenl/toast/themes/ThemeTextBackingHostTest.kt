package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.SafeViewport
import ing.ovenl.toast.display.drawVerifiedSign
import ing.ovenl.toast.text.*
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import ing.ovenl.toast.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ThemeTextBackingHostTest {
    @Test fun verified_editor_and_fullscreen_surface_paints_complete_background_before_unchanged_text() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val fitter = ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context), Density(1f), LayoutDirection.Ltr), FontResolver(context))
        for ((width, height) in listOf(480 to 270, 640 to 360)) {
            val bounds = Rect(0f, 0f, width.toFloat(), height.toFloat())
            val safe = bounds.deflate(24f)
            for (preset in ThemeCatalog.presets.take(31).filter { it.snapshot.motion.enabled || it.snapshot.layers.any { layer -> layer is LayerSpec.Motifs } }) {
                val sign = SignSnapshot(" 00427 ", preset.snapshot)
                val layout = (fitter.fit(FitRequest(sign, SafeViewport(safe, safe, 0), 1, 1f, 1f, "en-US")) as FitResult.Fits).layout
                val originalFont = layout.fontSizeSp
                val originalOrigin = layout.originPx
                val originalInk = layout.inkBoundsPx
                fun frame(time: Long, production: Boolean): IntArray {
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    return try {
                        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(width.toFloat(), height.toFloat())) {
                            if (production) drawVerifiedSign(sign, layout, time)
                            else {
                                ThemeRenderer.draw(this, sign.theme, bounds, time)
                                ThemeRenderer.drawBorder(this, sign.theme, layout.safeRectPx)
                                paintSignText(layout.textLayout, layout.originPx, layout.effects, Color(sign.theme.textColor.toInt()),
                                    Color(sign.theme.decoration.outlineColor.toInt()), Color(sign.theme.decoration.shadowColor.toInt()))
                            }
                        }
                        if (production && preset.id == "pumpkin-night" && time == 0L) {
                            val output = java.io.File("build/reports/native-host/landscape-thumbnails/pumpkin-night").apply { mkdirs() }
                            output.resolve("verified-text-${width}x$height.png").outputStream().use {
                                bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                            }
                        }
                        IntArray(width * height).also { bitmap.getPixels(it, 0, width, 0, 0, width, height) }
                    } finally { bitmap.recycle() }
                }
                for (time in listOf(0L, 1_000_000_000L, 5_000_000_000L)) {
                    assertArrayEquals("${preset.id} ${width}x$height shared editor/fullscreen rendering",
                        frame(time, false), frame(time, true))
                }
                assertEquals(sign.message, layout.originalText)
                assertEquals(originalFont, layout.fontSizeSp, 0f)
                assertEquals(originalOrigin, layout.originPx)
                assertEquals(originalInk, layout.inkBoundsPx)
            }
        }
    }
}
