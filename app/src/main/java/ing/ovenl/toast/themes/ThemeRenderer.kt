package ing.ovenl.toast.themes

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import ing.ovenl.toast.model.*
import ing.ovenl.toast.themes.renderers.*

/** Shared API30 foreground/Canvas renderer. Layercake backgrounds are supplied separately by GLES.
 * No text, font lookup, state, clock, semantics or persistent pixels live in the background renderer.
 */
object ThemeRenderer {
    /** A failed renderer keeps the recipe's own opaque base. */
    fun fallbackBackground(theme: ThemeSnapshot): Long =
        ((theme.layers.firstOrNull() as? LayerSpec.Solid)?.color ?: theme.palette.firstOrNull() ?: 0xFF000000L) or 0xFF000000L

    fun supports(theme: ThemeSnapshot): Boolean = theme.rendererVersion == 1 && (theme.rendererId in listOf("layered", "radial") || ing.ovenl.toast.themes.layercake.LayercakeCatalog.id(theme) != null)
    fun draw(scope: DrawScope, theme: ThemeSnapshot, viewport: Rect, timeNanos: Long, backgroundAlreadyDrawn: Boolean = false) {
        require(supports(theme))
        require(viewport.width > 0 && viewport.height > 0 && listOf(viewport.left, viewport.top, viewport.right, viewport.bottom).all { it.isFinite() })
        val base = theme.layers.firstOrNull() as? LayerSpec.Solid
        require(base != null && base.opacity == 1f && base.color ushr 24 == 255L) { "A fully opaque base is required" }
        val procedural = ing.ovenl.toast.themes.layercake.LayercakeCatalog.id(theme) != null
        require(!procedural || backgroundAlreadyDrawn) { "Layercake requires its GLES background surface" }
        val budget = RenderBudget()
        val time = if (theme.motion.enabled) timeNanos.coerceAtLeast(0) else 0L
        with(scope) {
            clipRect(viewport.left, viewport.top, viewport.right, viewport.bottom) {
                // At most eight layers, 64 motifs and 80 moving particles for the entire frame.
                if (!procedural) theme.layers.take(8).forEachIndexed { index, layer ->
                    when (layer) {
                        is LayerSpec.Solid -> SolidGradientRenderer.solid(this, layer, viewport)
                        is LayerSpec.Gradient -> SolidGradientRenderer.gradient(this, layer, viewport, theme.rendererId == "radial", theme.motion, time)
                        is LayerSpec.Pattern -> PatternRenderer.draw(this, layer, viewport, theme.seed + index * 101, theme.motion, time, budget)
                        is LayerSpec.Motifs -> MotifRenderer.draw(this, layer, viewport, theme.seed + index * 101, theme.motion, time, budget)
                    }
                }
            }
        }
    }
    /** Foreground frame uses the already verified safe geometry; thumbnails supply their own frame. */
    fun drawBorder(scope: DrawScope, theme: ThemeSnapshot, safeRect: Rect, densityScale: Float = scope.density) = with(scope) {
        val width = theme.layout.borderWidthDp.coerceIn(0, 12) * densityScale
        if (width > 0f && theme.decoration.borderStyle != BorderStyle.None) {
            val double = theme.decoration.borderStyle == BorderStyle.Double
            val stroke = if (double) width / 3 else width
            val frame = safeRect.deflate(stroke / 2)
            if (frame.width > 0f && frame.height > 0f) {
                val dash = if (theme.decoration.borderStyle == BorderStyle.Dashed) PathEffect.dashPathEffect(floatArrayOf(width * 3, width * 2)) else null
                drawRect(Color(theme.decoration.borderColor.toInt()), frame.topLeft, frame.size, style = Stroke(stroke, pathEffect = dash))
                val inner = frame.deflate(width - stroke)
                if (double && inner.width > 0f && inner.height > 0f) drawRect(Color(theme.decoration.borderColor.toInt()), inner.topLeft, inner.size, style = Stroke(stroke))
            }
        }
    }
    /** A failed moving frame retries the same renderer at its intentional initial frame. If that
     * fails too, only the background becomes the recipe's opaque base. The caller explains and offers Retry.
     * VM errors (including OOM) are not swallowed as a successful render.
     */
    fun drawRecovering(scope: DrawScope, theme: ThemeSnapshot, viewport: Rect,
                       timeNanos: Long, alreadyFailed: Boolean = false, backgroundAlreadyDrawn: Boolean = false, onFailure: (RuntimeException) -> Unit = {}): ThemeRenderResult {
        try {
            draw(scope, theme, viewport, if (alreadyFailed) 0 else timeNanos, backgroundAlreadyDrawn)
            return if (alreadyFailed) ThemeRenderResult.Paused else ThemeRenderResult.Rendered
        } catch (error: RuntimeException) {
            onFailure(error)
            if (!alreadyFailed && timeNanos != 0L) try {
                draw(scope, theme, viewport, 0, backgroundAlreadyDrawn)
                return ThemeRenderResult.Paused
            } catch (error: RuntimeException) {
            onFailure(error) /* A broken recipe still must not obscure the original text. */ }
            with(scope) { drawRect(Color(fallbackBackground(theme).toInt()), viewport.topLeft, viewport.size) }
            return ThemeRenderResult.Fallback
        }
    }
}

enum class ThemeRenderResult { Rendered, Paused, Fallback }

