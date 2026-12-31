package ing.ovenl.toast.themes.renderers

import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.themes.ThemeControls
import kotlin.math.*

/** Bounded CPU/Canvas paths only. Softness is layered diffusion/opacity, never an API31 blur. */
internal object PatternRenderer {
    fun draw(scope: DrawScope, layer: LayerSpec.Pattern, rect: Rect, seed: Long, motion: MotionSpec, time: Long, budget: RenderBudget) = with(scope) {
        require(layer.colors.isNotEmpty())
        require(listOf(layer.density, layer.scale, layer.angleDegrees, layer.softness).all { it.isFinite() })
        // Saved postcards remain renderable after the design leaves the picker.
        if (layer.kind in PostcardRenderer.kinds) {
            PostcardRenderer.draw(this, layer, rect, seed, motion, time, budget)
            return@with
        }
        require(layer.kind in ThemeControls.patternKinds)
        if (layer.kind in LoopingPatternRenderer.kinds) {
            LoopingPatternRenderer.draw(this, layer, rect, seed, motion, time, budget)
            return@with
        }
        if (layer.kind in ExpandedPatternRenderer.kinds) {
            ExpandedPatternRenderer.draw(this, layer, rect, seed, motion, time, budget)
            return@with
        }
        val density = layer.density.coerceIn(0f, 1f)
        val scale = layer.scale.coerceIn(.1f, 4f)
        val softness = layer.softness.coerceIn(0f, 1f)
        val palette = layer.colors.take(5).map { Color(it.toInt()) }
        fun color(i: Int, alpha: Float = 1f): Color = palette[Math.floorMod(i, palette.size)].let { it.copy(alpha = it.alpha * alpha * (1f - softness * .65f)) }
        val phase = MotionRenderer.phase(motion, time, layer.kind)
        val travel = MotionRenderer.ambientTravel(motion, time, layer.kind)
        val requested = when(layer.kind) {
            "grain", "mosaic", "checker", "arrivals" -> 24 + (density * 104).toInt()
            else -> 4 + (density * 20).toInt()
        }
        val count = budget.pattern(MotionRenderer.count(requested, motion), motion.enabled)
        if (count == 0) return@with
        rotate(layer.angleDegrees, rect.center) {
            val wide = rect.inflate(max(rect.width, rect.height) * .65f)
            when(layer.kind) {
                "waves", "mist", "aurora", "ribbons" -> repeat(count) { i ->
                    val y = wide.top + (i + .5f) * wide.height / count + travel.y * rect.height
                    val path = Path()
                    for (j in 0..48) {
                        val x = wide.left + j * wide.width / 48
                        val wave = sin(j / 48f * (2 * PI).toFloat() / scale + SeededGeometry.unit(seed, i) * 6 + phase)
                        val yy = y + wave * rect.height * .1f * scale
                        if (j == 0) path.moveTo(x + travel.x * rect.width, yy) else path.lineTo(x + travel.x * rect.width, yy)
                    }
                    val width = rect.height * (if (layer.kind == "ribbons") .018f else .07f) * scale
                    if (layer.kind in listOf("mist", "aurora")) for (halo in 3 downTo 1)
                        drawPath(path, color(i, .1f), style = Stroke(width * (1f + halo * softness), cap = StrokeCap.Round))
                    drawPath(path, color(i, if (layer.kind == "mist") .25f else .75f), style = Stroke(width, cap = StrokeCap.Round))
                }
                "contours" -> repeat(count) { i ->
                    val path = Path()
                    val radius = (i + 1) * max(rect.width, rect.height) / count * scale
                    val center = rect.center + Offset((SeededGeometry.unit(seed, 0) - .5f + travel.x) * rect.width, (SeededGeometry.unit(seed, 0, 1) - .5f + travel.y) * rect.height)
                    for (j in 0..64) {
                        val a = j * 2 * PI / 64
                        val r = radius * (1 + .12 * sin(a * 4 + SeededGeometry.unit(seed, i) * 5 + phase))
                        val x = center.x + cos(a).toFloat() * r.toFloat(); val y = center.y + sin(a).toFloat() * r.toFloat() * .7f
                        if (j == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    path.close(); drawPath(path, color(i), style = Stroke(1f + softness * 2.5f))
                }
                "grain" -> repeat(count) { i ->
                    val p = SeededGeometry.point(seed, i)
                    val center = Offset(wide.left + MotionRenderer.wrap(p.x + travel.x) * wide.width, wide.top + MotionRenderer.wrap(p.y + travel.y) * wide.height)
                    drawCircle(color(i, .65f), (1 + SeededGeometry.unit(seed, i, 2) * 2) * scale, center)
                }
                "mosaic", "checker", "arrivals" -> {
                    val columns = (4 + density * 8).toInt()
                    val cell = wide.width / columns * scale
                    repeat(count) { i ->
                        val x = wide.left + i % columns * cell + travel.x * cell + SeededGeometry.unit(seed, 0) * cell * .4f
                        val y = wide.top + i / columns * cell + travel.y * cell
                        val colorIndex = if (layer.kind == "mosaic") (SeededGeometry.unit(seed, i) * palette.size).toInt() else i % columns + i / columns
                        val inset = if (layer.kind == "checker") 0f else cell * .04f
                        val h = if (layer.kind == "arrivals") cell * .55f else cell
                        drawRect(color(colorIndex), Offset(x + inset, y + inset), Size(max(.1f, cell - inset * 2), max(.1f, h - inset * 2)))
                        if (layer.kind == "arrivals") drawLine(color(colorIndex + 1), Offset(x, y + h / 2), Offset(x + cell, y + h / 2), 1 + softness * 2)
                    }
                }
                "candy" -> {
                    val width = wide.width / count * scale
                    repeat(count) { i ->
                        val x = wide.left + i * width + travel.x * width + SeededGeometry.unit(seed, 0) * width
                        drawRect(color(i), Offset(x, wide.top + travel.y * width), Size(width * .55f, wide.height))
                    }
                }
            }
        }
    }
}
