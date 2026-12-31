package ing.ovenl.toast.themes.renderers

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import ing.ovenl.toast.model.LayerSpec
import ing.ovenl.toast.model.MotionSpec
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

internal object PostcardRenderer {
    private val scenes = mapOf(
        "alpine-glow" to PostcardScene::alpineGlow,
        "red-mesa" to PostcardScene::redMesa,
        "blue-hour" to PostcardScene::blueHour,
        "lemon-grove" to PostcardScene::lemonGrove,
        "harbor-lights" to PostcardScene::harborLights,
        "sky-lanterns" to PostcardScene::skyLanterns,
        "meteor-lake" to PostcardScene::meteorLake,
        "cloud-nine" to PostcardScene::cloudNine,
        "firefly-fen" to PostcardScene::fireflyFen,
    )
    val kinds get() = scenes.keys

    fun draw(scope: DrawScope, layer: LayerSpec.Pattern, rect: Rect, seed: Long,
             motion: MotionSpec, time: Long, budget: RenderBudget) {
        val requested = 10 + (70 * layer.density.coerceIn(0f, 1f)).toInt()
        val count = budget.pattern(MotionRenderer.count(requested, motion), motion.enabled)
        if (count == 0) return
        // Enclose the rotated viewport so traveling objects always wrap beyond the clip.
        val angle = Math.toRadians(layer.angleDegrees.toDouble())
        val c = abs(cos(angle)).toFloat()
        val s = abs(sin(angle)).toFloat()
        val w = rect.width * c + rect.height * s
        val h = rect.height * c + rect.width * s
        val scene = PostcardScene(scope, w, h, seed, layer, motion, time, (count / 80f))
        scope.withTransform({
            rotate(layer.angleDegrees, rect.center)
            translate(rect.center.x - w / 2, rect.center.y - h / 2)
        }) {
            scenes.getValue(layer.kind)(scene)
        }
    }
}

/** Scene coordinates are local to the sign. Landforms span the frame, while individual
 * objects use the short edge to retain their proportions across devices and thumbnails. */
internal class PostcardScene(
    scope: DrawScope, val w: Float, val h: Float, private val seed: Long, layer: LayerSpec.Pattern,
    private val motion: MotionSpec, private val time: Long, val detail: Float,
) : DrawScope by scope {
    val short = minOf(w, h)
    val zoom = sqrt(layer.scale.coerceIn(.1f, 4f))
    val phase = MotionRenderer.phase(motion, time)
    val drift = MotionRenderer.ambientTravel(motion, time)
    val bearing = Math.toRadians(motion.directionDegrees.toDouble()).let { Offset(cos(it).toFloat(), sin(it).toFloat()) }
    private val paints = layer.colors.take(5).map { argb ->
        val paint = Color(argb.toInt())
        paint.copy(alpha = paint.alpha * (1f - layer.softness.coerceIn(0f, 1f) * .65f))
    }

    fun x(u: Float) = u * w
    fun y(v: Float) = v * h
    fun p(u: Float, v: Float) = Offset(x(u), y(v))
    fun unit(i: Int, lane: Int = 0) = SeededGeometry.unit(seed, i, lane)
    fun ink(index: Int, alpha: Float = 1f): Color {
        val color = paints[index % paints.size]
        return color.copy(alpha = color.alpha * alpha)
    }

    fun shape(color: Color, build: Path.() -> Unit) = drawPath(Path().apply { build(); close() }, color)

    fun stamp(at: Offset, radius: Float, angle: Float = 0f, block: PostcardScene.() -> Unit) {
        withTransform({
            translate(at.x, at.y)
            rotate(angle, Offset.Zero)
            scale(radius, radius, Offset.Zero)
        }) { block(this@PostcardScene) }
    }

    fun travelingPoint(i: Int, margin: Float, start: Offset): Offset {
        val dx = margin / w
        val dy = margin / h
        val travel = MotionRenderer.travel(motion, time, i, period = Offset(1 + 2 * dx, 1 + 2 * dy))
        return p(MotionRenderer.wrap(start.x + travel.x, dx), MotionRenderer.wrap(start.y + travel.y, dy))
    }
}
