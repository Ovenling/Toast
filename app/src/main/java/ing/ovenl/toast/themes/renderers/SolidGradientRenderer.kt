package ing.ovenl.toast.themes.renderers

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import ing.ovenl.toast.model.*
import kotlin.math.*

internal object SolidGradientRenderer {
    fun solid(scope: DrawScope, layer: LayerSpec.Solid, rect: Rect) = with(scope) {
        require(layer.opacity.isFinite())
        val color = Color(layer.color.toInt())
        drawRect(color.copy(alpha = color.alpha * layer.opacity.coerceIn(0f, 1f)), rect.topLeft, rect.size)
    }
    fun gradient(scope: DrawScope, layer: LayerSpec.Gradient, rect: Rect, radial: Boolean, motion: MotionSpec, time: Long) = with(scope) {
        require(layer.stops.size in 2..5 && layer.stops.zipWithNext().all { (a, b) -> a.position <= b.position })
        require(listOf(layer.angleDegrees, layer.centerX, layer.centerY, layer.scale).all { it.isFinite() })
        val stops = layer.stops.map { require(it.position.isFinite()); it.position.coerceIn(0f, 1f) to Color(it.color.toInt()) }.toTypedArray()
        val phase = MotionRenderer.phase(motion, time, "gradient")
        val drift = MotionRenderer.ambientTravel(motion, time, "gradient")
        val center = Offset(rect.left + rect.width * (layer.centerX.coerceIn(0f, 1f) + drift.x * .25f), rect.top + rect.height * (layer.centerY.coerceIn(0f, 1f) + drift.y * .25f))
        val angle = Math.toRadians(layer.angleDegrees.toDouble() + sin(phase) * 20)
        val radius = hypot(rect.width, rect.height) * .5f * layer.scale.coerceIn(.1f, 4f)
        val vector = Offset(cos(angle).toFloat(), sin(angle).toFloat()) * radius
        val brush = if (radial) Brush.radialGradient(*stops, center = center, radius = radius)
            else Brush.linearGradient(*stops, start = center - vector, end = center + vector)
        drawRect(brush, rect.topLeft, rect.size)
    }
}
