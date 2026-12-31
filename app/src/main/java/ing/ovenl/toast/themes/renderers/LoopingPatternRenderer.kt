package ing.ovenl.toast.themes.renderers

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import ing.ovenl.toast.model.LayerSpec
import ing.ovenl.toast.model.MotionNormalization
import ing.ovenl.toast.model.MotionSpec
import kotlin.math.*

/** An infinite periodic field, cropped to the viewport rather than a finite translated picture.
 * Only new loop-* recipes enter here. No old snapshot, renderer version or clock is rewritten.
 */
internal object LoopingPatternRenderer {
    val kinds = setOf("loop-lines", "loop-checker", "loop-grid", "loop-dots")

    /** Local tile coordinates. Reduce in Double before Float conversion to retain subpixel
     * motion during long sessions. The period includes the complete palette, not just one cell.
     * Cardinal components are exact so a diagonal artwork rotation cannot spoil a full repeat.
     */
    fun translationCells(motion: MotionSpec, timeNanos: Long, artworkAngle: Float, period: Int): Offset {
        require(period > 0 && artworkAngle.isFinite())
        require(motion.intensity.isFinite() && motion.directionDegrees.isFinite())
        if (!motion.enabled || timeNanos <= 0 || motion.intensity <= 0f) return Offset.Zero
        val radians = Math.toRadians((motion.directionDegrees.toDouble() - artworkAngle) % 360)
        fun cardinal(value: Double): Double = when {
            abs(value) < 1e-12 -> 0.0
            abs(abs(value) - 1.0) < 1e-12 -> sign(value)
            else -> value
        }
        val distance = timeNanos.toDouble() / 1_000_000_000.0 * .5 *
            MotionNormalization.normalizeSpeed(motion.speed).toDouble() * motion.intensity.coerceIn(0f, 1f).toDouble()
        fun phase(component: Double): Float {
            val remainder = (distance * component) % period.toDouble()
            return (if (remainder < 0.0) remainder + period else remainder).toFloat()
        }
        return Offset(phase(cardinal(cos(radians))), phase(cardinal(sin(radians))))
    }

    fun draw(scope: DrawScope, layer: LayerSpec.Pattern, rect: Rect, seed: Long,
             motion: MotionSpec, time: Long, budget: RenderBudget) = with(scope) {
        val density = layer.density.coerceIn(0f, 1f)
        val scale = layer.scale.coerceIn(.1f, 4f)
        val softness = layer.softness.coerceIn(0f, 1f)
        val palette = layer.colors.take(5).map { Color(it.toInt()) }
        fun color(index: Int) = palette[Math.floorMod(index, palette.size)].let {
            it.copy(alpha = it.alpha * (1f - softness * .65f))
        }
        val tiled = layer.kind == "loop-checker" || layer.kind == "loop-dots"
        val requested = ceil((if (tiled) 24f + density * 56f else 10f + density * 24f) / sqrt(scale)).toInt()
        val count = budget.pattern(MotionRenderer.count(requested, motion), motion.enabled)
        // When another layer has exhausted the frame budget, skip this whole field. Never
        // paint a partial lattice whose missing rows could travel into the visible viewport.
        if (count < if (tiled) 16 else if (layer.kind == "loop-grid") 8 else 4) return@with
        val radians = Math.toRadians(layer.angleDegrees.toDouble())
        val c = abs(cos(radians)); val s = abs(sin(radians))
        val halfWidth = ((rect.width * c + rect.height * s) * .5).toFloat() + 1f
        val halfHeight = ((rect.width * s + rect.height * c) * .5).toFloat() + 1f
        val step = if (tiled) {
            // The +2 rows/columns include both cropped edge tiles at every phase.
            // Coarsening the whole periodic field is bounded and never clips to a particle cap.
            var cell = sqrt(4f * halfWidth * halfHeight / count) * scale.coerceAtLeast(1f)
            while ((ceil(2f * halfWidth / cell).toInt() + 2) * (ceil(2f * halfHeight / cell).toInt() + 2) > count) cell *= 1.08f
            cell
        } else if (layer.kind == "loop-grid") {
            2f * (halfWidth + halfHeight) / (count - 6)
        } else 2f * halfHeight / (count - 3)
        val period = if (layer.kind == "loop-checker") max(2, palette.size) else palette.size
        val movement = translationCells(motion, time, layer.angleDegrees, period)
        val offset = Offset(
            ((SeededGeometry.unit(seed, 0) * period + movement.x) % period) * step,
            ((SeededGeometry.unit(seed, 0, 1) * period + movement.y) % period) * step,
        )
        fun indices(extent: Float, position: Float): IntRange =
            floor((-extent - position) / step).toInt()..ceil((extent - position) / step).toInt()
        val columns = indices(halfWidth, offset.x)
        val rows = indices(halfHeight, offset.y)
        if (layer.kind == "loop-checker" && palette.size > 1) {
            // A field-wide first color prevents AA hairlines between adjacent tiles and is
            // itself part of the pattern; it is never a rectangle behind the text.
            drawRect(color(0), rect.topLeft, rect.size)
        }
        rotate(layer.angleDegrees, rect.center) {
            translate(rect.center.x, rect.center.y) {
                when (layer.kind) {
                    "loop-lines" -> for (row in rows) {
                        drawRect(color(row), Offset(-halfWidth, row * step + offset.y), Size(halfWidth * 2f, step * .28f))
                    }
                    "loop-grid" -> {
                        val stroke = max(.8f, step * .035f)
                        for (column in columns) drawLine(color(column), Offset(column * step + offset.x, -halfHeight), Offset(column * step + offset.x, halfHeight), stroke)
                        for (row in rows) drawLine(color(row), Offset(-halfWidth, row * step + offset.y), Offset(halfWidth, row * step + offset.y), stroke)
                    }
                    "loop-checker" -> for (row in rows) for (column in columns) {
                        val index = Math.floorMod(row + column, period)
                        if (index != 0) drawRect(color(index), Offset(column * step + offset.x, row * step + offset.y), Size(step, step))
                    }
                    "loop-dots" -> for (row in rows) for (column in columns) {
                        drawCircle(color(row + column), step * .16f, Offset((column + .5f) * step + offset.x, (row + .5f) * step + offset.y))
                    }
                }
            }
        }
    }
}
