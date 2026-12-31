package ing.ovenl.toast.display

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import ing.ovenl.toast.model.SignSnapshot
import ing.ovenl.toast.text.VerifiedLayout
import ing.ovenl.toast.text.paintSignText
import ing.ovenl.toast.themes.*
import ing.ovenl.toast.themes.layercake.*

/** Shared preview/display surface. The foreground uses its original complete verified measurement. */
@Composable
fun SignSurface(sign: SignSnapshot, layout: VerifiedLayout, motionTimeNanos: Long, modifier: Modifier = Modifier,
                rendererFailed: Boolean = false, onRendererFailure: () -> Unit = {}, diagnostics: AnimationTrace? = null,
                onBackgroundReady: (Boolean) -> Unit = {}) {
    val compatible = layout.matches(sign)
    val gpu = compatible && !rendererFailed && LayercakeCatalog.id(sign.theme) != null
    if(!gpu) SideEffect { onBackgroundReady(true) }
    Box(modifier.semantics { if (compatible) contentDescription = sign.message }) {
        if (gpu) LayercakeBackground(sign.theme, motionTimeNanos, Modifier.matchParentSize(),onReady=onBackgroundReady) {
            diagnostics?.failure(it)
            onRendererFailure()
        }
        Canvas(Modifier.matchParentSize()) {
            val result = drawVerifiedSign(sign, layout, motionTimeNanos, rendererFailed, diagnostics, gpu)
            if (result != ThemeRenderResult.Rendered && !rendererFailed) onRendererFailure()
        }
    }
}

/** Also used by native host/device fixtures. No fitting, bitmap cache or text movement in this path. */
internal fun DrawScope.drawVerifiedSign(sign: SignSnapshot, layout: VerifiedLayout, motionTimeNanos: Long,
                                        rendererFailed: Boolean = false, diagnostics: AnimationTrace? = null, backgroundAlreadyDrawn: Boolean = false): ThemeRenderResult {
    val viewport = Rect(0f, 0f, size.width, size.height)
    // Hide an incompatible foreground before attempting any background/decoration work.
    if (!layout.matches(sign) || !viewport.encloses(layout.safeRectPx)) {
        drawRect(Color.Black)
        return ThemeRenderResult.Rendered
    }
    diagnostics?.draw(motionTimeNanos, drawContext.canvas.nativeCanvas.isHardwareAccelerated)
    val result = ThemeRenderer.drawRecovering(this, sign.theme, viewport, motionTimeNanos, rendererFailed, backgroundAlreadyDrawn) { diagnostics?.failure(it) }
    ThemeRenderer.drawBorder(this, sign.theme, layout.safeRectPx, layout.density.density)
    // A renderer failure changes only its background; preserve the original foreground and geometry.
    val foreground = sign.theme.textColor
    paintSignText(layout.textLayout, layout.originPx, layout.effects, Color(foreground.toInt()),
        Color(sign.theme.decoration.outlineColor.toInt()), Color(sign.theme.decoration.shadowColor.toInt()))
    return result
}
