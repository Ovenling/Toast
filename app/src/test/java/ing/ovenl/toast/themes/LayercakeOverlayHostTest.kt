package ing.ovenl.toast.themes

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import ing.ovenl.toast.model.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Actual Android Canvas compositing on both supported API endpoints. This does NOT emulate GLES. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[30,36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LayercakeOverlayHostTest {
    private fun frame(theme: ThemeSnapshot, external: Boolean): Pair<ThemeRenderResult, IntArray> {
        val bitmap=Bitmap.createBitmap(80,40,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFFCC00CC.toInt())
        var result=ThemeRenderResult.Fallback
        CanvasDrawScope().draw(Density(1f),LayoutDirection.Ltr,Canvas(bitmap.asImageBitmap()),Size(80f,40f)) {
            result=ThemeRenderer.drawRecovering(this,theme,Rect(0f,0f,80f,40f),1_000_000_000L,
                backgroundAlreadyDrawn=external)
        }
        return (result to IntArray(80*40).also { bitmap.getPixels(it,0,80,0,0,80,40) }).also { bitmap.recycle() }
    }

    @Test fun shader_foreground_preserves_external_background() {
        val theme=ThemeSnapshot(rendererId="layercake:aurora")
        val (status,pixels)=frame(theme,true)
        assertEquals(ThemeRenderResult.Rendered,status)
        assertTrue(pixels.all { it==0xFFCC00CC.toInt() })
    }

    @Test fun absent_or_unknown_gpu_background_reports_real_fallback_instead_of_claiming_canvas_equivalence() {
        val theme=ThemeSnapshot(rendererId="layercake:aurora")
        val (status,pixels)=frame(theme,false)
        assertEquals(ThemeRenderResult.Fallback,status)
        assertTrue(pixels.all { it==ThemeRenderer.fallbackBackground(theme).toInt() })
        assertEquals(ThemeRenderResult.Fallback,frame(theme.copy(rendererId="layercake:missing"),true).first)
    }

    @Test fun gpu_mount_flag_does_not_change_existing_canvas_themes() {
        for(preset in ThemeCatalog.presets.take(31)) assertArrayEquals(preset.id,
            frame(preset.snapshot,false).second,frame(preset.snapshot,true).second)
    }
}
