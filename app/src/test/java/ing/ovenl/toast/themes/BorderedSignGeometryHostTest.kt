package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.test.core.app.ApplicationProvider
import ing.ovenl.toast.display.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.text.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlin.math.abs

/** Actual Android/Compose raster output through the preview/fullscreen target, not a device capture. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BorderedSignGeometryHostTest {
    @Test fun all_five_bordered_presets_draw_balanced_frames_and_centered_text_layouts() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val fitter = ComposeSignFitter(TextMeasurer(createFontFamilyResolver(context), Density(1f), LayoutDirection.Ltr, cacheSize = 0), FontResolver(context))
        val geometry = DisplayGeometry(Rect(0f, 0f, 640f, 360f), EdgeInsets(0f, 0f, 0f, 0f), null, 0, 0, 1f, 1f)
        val csv = StringBuilder("theme,topFrameMargin,bottomFrameMargin,layoutTop,layoutBottom,inkTop,inkBottom,firstBaseline\n")
        val failures = mutableListOf<String>()
        val presets = ThemeCatalog.presets.filter { it.snapshot.decoration.borderStyle != BorderStyle.None }
        assertEquals(4, presets.size)
        for (preset in presets) {
            val sign = SignSnapshot("00427", preset.snapshot)
            val target = requireNotNull(displayFitTarget(sign, geometry))
            val result = fitter.fit(FitRequest(sign, target.viewport, 1L, 1f, 1f, "en-US"))
            assertTrue("${preset.id}: $result", result is FitResult.Fits)
            val layout = (result as FitResult.Fits).layout
            val bitmap = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
            val frame = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
            try {
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(640f, 360f)) {
                    assertEquals(ThemeRenderResult.Rendered, drawVerifiedSign(sign, layout, 0L))
                }
                CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(frame.asImageBitmap()), Size(640f, 360f)) {
                    ThemeRenderer.drawBorder(this, sign.theme, layout.safeRectPx, layout.density.density)
                }
                // Alpha includes antialiasing on the double borders, whose strokes are subpixel.
                val edgeRows = (0 until frame.height).filter { frame.getPixel(24, it) ushr 24 > 0 }
                assertTrue("${preset.id}: missing real frame pixels", edgeRows.isNotEmpty())
                val top = edgeRows.first()
                val bottom = bitmap.height - edgeRows.last() - 1
                val layoutBottom = layout.originPx.y + layout.textLayout.size.height
                csv.append("${preset.id},$top,$bottom,${layout.originPx.y},$layoutBottom,${layout.inkBoundsPx.top},${layout.inkBoundsPx.bottom},${layout.textLayout.firstBaseline}\n")
                if (abs(top - bottom) > 1) failures.add("${preset.id}: top=$top px, bottom=$bottom px")
                if (abs((layout.originPx.y + layoutBottom) / 2f - 180f) > .5f) failures.add("${preset.id}: layout is vertically offset")
                val file = File("build/reports/native-host/buttonless-geometry/${preset.id}.png")
                file.parentFile!!.mkdirs()
                file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally { bitmap.recycle(); frame.recycle() }
        }
        File("build/reports/native-host/buttonless-geometry/margins.csv").writeText(csv.toString())
        assertTrue(failures.joinToString("\n"), failures.isEmpty())
    }
}
