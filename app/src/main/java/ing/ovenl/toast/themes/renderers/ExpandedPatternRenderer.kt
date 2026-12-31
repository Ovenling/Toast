package ing.ovenl.toast.themes.renderers

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import ing.ovenl.toast.model.LayerSpec
import ing.ovenl.toast.model.MotionSpec
import kotlin.math.*

/** Additive Canvas geometry. Existing recipes never enter this renderer.
 * Each budget unit has a fixed, bounded amount of work; none scales with viewport pixels.
 * The base/clip belong to ThemeRenderer. Whole fields translate continuously, never wrap.
 */
internal object ExpandedPatternRenderer {
    val kinds = setOf("grid", "weave", "brackets", "truchet", "circuits", "rosettes", "runway", "rain")

    fun draw(scope: DrawScope, layer: LayerSpec.Pattern, rect: Rect, seed: Long,
             motion: MotionSpec, time: Long, budget: RenderBudget) = with(scope) {
        val density = layer.density.coerceIn(0f, 1f)
        val scale = layer.scale.coerceIn(.1f, 4f)
        val softness = layer.softness.coerceIn(0f, 1f)
        val requested = ceil((12f + density * 116f) / sqrt(scale)).toInt().coerceIn(1, 128)
        val count = budget.pattern(MotionRenderer.count(requested, motion), motion.enabled)
        if (count == 0) return@with
        val palette = layer.colors.take(5).map { Color(it.toInt()) }
        fun color(index: Int, alpha: Float = 1f): Color = palette[Math.floorMod(index, palette.size)].let {
            it.copy(alpha = it.alpha * alpha * (1f - softness * .65f))
        }
        val minor = min(rect.width, rect.height)
        val stroke = max(.55f, minor * .0035f * sqrt(scale))
        // A circle enclosing the rotated viewport, plus the greatest ambient translation
        // and one extra margin, keeps field boundaries out of even off-origin viewports.
        val extent = hypot(rect.width, rect.height) * .5f + max(rect.width, rect.height) * .35f
        val travel = MotionRenderer.ambientTravel(motion, time, layer.kind)
        rotate(layer.angleDegrees, rect.center) {
            translate(rect.center.x + travel.x * rect.width, rect.center.y + travel.y * rect.height) {
                when (layer.kind) {
                    "grid" -> {
                        val lines = (count + 1) / 2
                        val step = extent * 2f / max(1, lines - 2)
                        val origin = (SeededGeometry.unit(seed, 0) - .5f) * step
                        repeat(count) { i ->
                            val line = i / 2
                            val position = (line - (lines - 1) / 2f) * step + origin
                            val major = line % 5 == 0
                            val ink = color(line, if (major) .65f else .3f)
                            val weight = stroke * if (major) 1.4f else .65f
                            if (i % 2 == 0) drawLine(ink, Offset(position, -extent), Offset(position, extent), weight)
                            else drawLine(ink, Offset(-extent, position), Offset(extent, position), weight)
                        }
                    }
                    "weave" -> lattice(count, extent, seed) { i, column, row, cell ->
                        val thread = max(.5f, stroke * .65f)
                        val half = cell * .5f
                        // Long under-threads meet at cell edges. The short top threads
                        // alternate orientation at each crossing, like plain-woven linen.
                        for (lane in -2..2) {
                            val offset = lane * cell * .105f
                            drawLine(color(i, .22f), Offset(offset, -half), Offset(offset, half), thread)
                            drawLine(color(i + 1, .22f), Offset(-half, offset), Offset(half, offset), thread)
                        }
                        val horizontal = (column + row + (seed and 1L).toInt()) % 2 == 0
                        for (lane in -2..2) {
                            val offset = lane * cell * .105f
                            if (horizontal) drawLine(color(i + 1, .52f), Offset(-cell * .34f, offset), Offset(cell * .34f, offset), thread)
                            else drawLine(color(i, .52f), Offset(offset, -cell * .34f), Offset(offset, cell * .34f), thread)
                        }
                    }
                    "brackets" -> {
                        // Paired L marks occupy the perimeter, leaving generous central air.
                        val perCorner = ceil(count / 4f).toInt()
                        val inset = minor * .045f
                        val step = minor * .34f / max(1, perCorner)
                        repeat(count) { i ->
                            val corner = i % 4
                            val depth = i / 4
                            val sx = if (corner % 2 == 0) -1f else 1f
                            val sy = if (corner < 2) -1f else 1f
                            val jitter = SeededGeometry.unit(seed, corner) * step * .6f
                            val x = sx * (rect.width * .5f - inset - depth * step - jitter)
                            val y = sy * (rect.height * .5f - inset - depth * step - jitter)
                            val arm = minor * (.075f + .035f * sqrt(scale))
                            val path = Path().apply {
                                moveTo(x, y - sy * arm); lineTo(x, y); lineTo(x - sx * arm, y)
                            }
                            drawPath(path, color(corner + depth, .5f), style = Stroke(stroke, cap = StrokeCap.Square))
                        }
                    }
                    "truchet" -> lattice(count, extent, seed) { i, _, _, cell ->
                        val half = cell * .5f
                        val ink = color(i, .64f)
                        val line = Stroke(max(stroke, cell * .055f), cap = StrokeCap.Round)
                        // Opposite quarter circles join the exact midpoints of a tile's
                        // edges, including tiles whose seeded orientation is inverted.
                        if (SeededGeometry.unit(seed, i, 2) < .5f) {
                            drawArc(ink, 0f, 90f, false, Offset(-cell, -cell), Size(cell, cell), style = line)
                            drawArc(ink, 180f, 90f, false, Offset.Zero, Size(cell, cell), style = line)
                        } else {
                            drawArc(ink, 90f, 90f, false, Offset(0f, -cell), Size(cell, cell), style = line)
                            drawArc(ink, 270f, 90f, false, Offset(-cell, 0f), Size(cell, cell), style = line)
                        }
                        drawCircle(color(i + 1, .14f), max(stroke, half * .055f), Offset.Zero)
                    }
                    "circuits" -> lattice(count, extent, seed) { i, column, row, cell ->
                        rotate(if ((column + row) % 2 == 0) 0f else 90f, Offset.Zero) {
                            val bend = (SeededGeometry.unit(seed, i) - .5f) * cell * .24f
                            val half = cell * .5f
                            val path = Path().apply {
                                moveTo(-half, -cell * .24f); lineTo(bend, -cell * .24f)
                                lineTo(bend, cell * .24f); lineTo(half, cell * .24f)
                            }
                            drawPath(path, color(i, .65f), style = Stroke(stroke * 1.25f, cap = StrokeCap.Round))
                            drawLine(color(i + 1, .34f), Offset(-half, cell * .22f), Offset(-cell * .25f, cell * .22f), stroke)
                            drawCircle(color(i + 1, .8f), stroke * 2.25f, Offset(bend, -cell * .24f), style = Stroke(stroke))
                            drawCircle(color(i + 1, .8f), stroke * 2.25f, Offset(-cell * .25f, cell * .22f))
                        }
                    }
                    "rosettes" -> lattice(count, extent, seed) { i, _, _, cell ->
                        val radius = cell * .39f
                        val start = SeededGeometry.unit(seed, i) * 30f
                        repeat(6) { petal ->
                            rotate(start + petal * 60f, Offset.Zero) {
                                val path = Path().apply {
                                    moveTo(0f, 0f)
                                    cubicTo(-radius * .56f, -radius * .32f, -radius * .44f, -radius * .88f, 0f, -radius)
                                    cubicTo(radius * .44f, -radius * .88f, radius * .56f, -radius * .32f, 0f, 0f)
                                    close()
                                }
                                drawPath(path, color(i + petal % 2, .14f))
                                drawPath(path, color(i + petal % 2, .6f), style = Stroke(stroke))
                            }
                        }
                        drawCircle(color(i + 2, .7f), radius * .09f, Offset.Zero, style = Stroke(stroke))
                    }
                    "runway" -> {
                        val horizon = Offset((SeededGeometry.unit(seed, 0) - .5f) * rect.width * .16f,
                            -rect.height * (.27f + SeededGeometry.unit(seed, 1) * .04f))
                        val spread = .66f * sqrt(scale)
                        val endY = extent
                        for (side in listOf(-1f, 1f)) drawLine(color(0, .22f), horizon,
                            Offset(horizon.x + side * (endY - horizon.y) * spread, endY), stroke)
                        repeat(count) { i ->
                            val depth = (i + 1f) / (count + 1f)
                            val y = horizon.y + depth * depth * (endY - horizon.y)
                            val reach = (y - horizon.y) * spread
                            val radius = max(.65f, minor * .014f * depth * depth * sqrt(scale))
                            for (side in listOf(-1f, 1f)) {
                                val point = Offset(horizon.x + side * reach, y)
                                drawCircle(color(i, .07f), radius * (2f + softness), point)
                                drawCircle(color(i, .8f), radius, point)
                            }
                            if (i % 4 == 0) drawLine(color(1, .35f), Offset(horizon.x, y),
                                Offset(horizon.x, y + minor * .02f * depth), max(.5f, stroke * depth), cap = StrokeCap.Round)
                        }
                    }
                    "rain" -> repeat(count) { i ->
                        val point = SeededGeometry.point(seed, i)
                        val end = Offset((point.x - .5f) * extent * 2f, (point.y - .5f) * extent * 2f)
                        val length = minor * (.14f + SeededGeometry.unit(seed, i, 2) * .19f) * sqrt(scale)
                        val start = end - Offset(length * .045f, length)
                        val ink = color(i, .55f)
                        val brush = Brush.linearGradient(listOf(ink.copy(alpha = 0f), ink.copy(alpha = ink.alpha * .25f), ink), start, end)
                        drawLine(brush, start, end, stroke * (1f + softness), cap = StrokeCap.Round)
                        drawLine(color(i, .48f), end - Offset(0f, length * .07f), end, stroke, cap = StrokeCap.Round)
                    }
                }
            }
        }
    }

    /** A small seeded lattice with offscreen rows/columns. Cell callbacks use local coordinates. */
    private inline fun DrawScope.lattice(count: Int, extent: Float, seed: Long,
                                        drawCell: DrawScope.(Int, Int, Int, Float) -> Unit) {
        val columns = ceil(sqrt(count.toFloat())).toInt().coerceAtLeast(1)
        val rows = ceil(count.toFloat() / columns).toInt()
        val cell = extent * 2f / max(1, min(columns, rows) - 2)
        val jitter = Offset((SeededGeometry.unit(seed, 0) - .5f) * cell * .5f,
            (SeededGeometry.unit(seed, 1) - .5f) * cell * .5f)
        repeat(count) { i ->
            val column = i % columns
            val row = i / columns
            translate((column - (columns - 1) / 2f) * cell + jitter.x, (row - (rows - 1) / 2f) * cell + jitter.y) {
                drawCell(i, column, row, cell)
            }
        }
    }
}
