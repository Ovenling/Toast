package ing.ovenl.toast.themes.renderers

import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import ing.ovenl.toast.model.*
import ing.ovenl.toast.themes.ThemeControls
import kotlin.math.*

/** Original normalized vector motifs; no platform emoji, bitmaps, network assets or message cache. */
internal object MotifRenderer {
    fun draw(scope: DrawScope, layer: LayerSpec.Motifs, rect: Rect, seed: Long, motion: MotionSpec, time: Long, budget: RenderBudget) = with(scope) {
        require(layer.kind in ThemeControls.motifKinds)
        require(listOf(layer.size, layer.x, layer.y, layer.opacity).all { it.isFinite() })
        val count = budget.motifs(MotionRenderer.count(layer.count.coerceIn(0, 64), motion), motion.enabled)
        val color = Color(layer.color.toInt()).let { it.copy(alpha = it.alpha * layer.opacity.coerceIn(0f, 1f)) }
        val radius = min(rect.width, rect.height) * layer.size.coerceIn(0f, 1f) * .5f
        if (radius <= 0f || color.alpha <= 0f) return@with
        // Every motif belongs to the background and continues behind text, which paints last.
        repeat(count) { i ->
            val point = if (layer.kind == "cobweb" && i < 4) Offset(if (i % 2 == 0) .03f else .97f, if (i < 2) .03f else .97f) else SeededGeometry.point(seed, i)
            val r = radius * (.7f + SeededGeometry.unit(seed, i, 2) * .6f)
            // The whole painted motif, including random scale, rotated confetti, strokes
            // and light halos, must leave the clipped viewport before its center wraps.
            val extent=outerExtentPx(layer.kind,r)
            val padding=Offset(extent/rect.width,extent/rect.height)
            val drift = MotionRenderer.travel(motion,time,i,layer.kind,
                Offset(1f+2f*padding.x,1f+2f*padding.y))
            // Preserve the established time-zero/custom-offset placement; only travel
            // uses the larger offscreen interval, including when motion is frozen.
            val start=Offset(MotionRenderer.wrap(point.x+layer.x.coerceIn(0f,1f)-.5f),
                MotionRenderer.wrap(point.y+layer.y.coerceIn(0f,1f)-.5f))
            val center = Offset(rect.left + MotionRenderer.wrap(start.x+drift.x,padding.x) * rect.width,
                rect.top + MotionRenderer.wrap(start.y+drift.y,padding.y) * rect.height)
            translate(center.x, center.y) { motif(layer.kind, color, r, i) }
        }
    }
    /** Conservative axis extent, including internal motif rotations, plus antialias coverage. */
    internal fun outerExtentPx(kind:String,r:Float):Float {
        val stroke=max(.7f,r*.07f)
        val extent=when(kind) {
            "cat" -> r*1.4f+stroke/2f
            "witch-hat" -> r*1.5f+stroke/2f
            "spider" -> r*2.05f+stroke/2f
            "ornament" -> r*1.5f+stroke/2f
            "gingerbread" -> r*1.3f+stroke/2f
            "bells" -> r*1.45f+stroke/2f
            "compass" -> r*1.05f+stroke/2f
            "bat" -> r*1.3f+stroke/2f
            "potion" -> r*1.15f+stroke/2f
            "candle" -> r*1.6f+stroke/2f
            "holly" -> r*1.2f+stroke/2f
            "gift" -> r*1.2f+stroke/2f
            "balloon" -> r*1.7f+stroke/2f
            "pennant" -> r*1.3f+stroke/2f
            "lights" -> max(r*2.5f,r*.9f+stroke/2f)
            "confetti" -> hypot(r,r*.35f)
            "cobweb" -> r+stroke/(2f*cos(PI.toFloat()/8f))
            "evergreen" -> r*1.2f+stroke
            "ghost" -> r*1.2f
            "pumpkin" -> r+stroke
            "firework" -> max(r*1.07f,r*.85f+stroke/2f)
            else -> r+stroke/2f
        }
        return extent+1f
    }
    private fun DrawScope.motif(kind: String, color: Color, r: Float, index: Int) {
        val stroke = max(.7f, r * .07f)
        fun line(a: Offset, b: Offset, width: Float = stroke, c: Color = color) = drawLine(c, a, b, width, cap = StrokeCap.Round)
        when(kind) {
            "cat", "witch-hat", "spider", "ornament", "gingerbread", "bells" ->
                SeasonalMotifRenderer.draw(this, kind, color, r)
            "compass", "bat", "potion", "candle", "holly", "gift", "balloon", "pennant" ->
                ExpandedMotifRenderer.draw(this, kind, color, r)
            "pumpkin" -> {
                drawOval(color, Offset(-r, -r * .7f), Size(r * 2, r * 1.5f))
                for (x in listOf(-.4f, .4f)) drawOval(color.copy(alpha = color.alpha * .3f), Offset(r * x - r * .25f, -r * .65f), Size(r * .5f, r * 1.4f), style = Stroke(stroke))
                line(Offset(0f, -r * .65f), Offset(r * .12f, -r), stroke * 2)
                val eye = Path().apply { moveTo(-r * .55f, -r * .1f); lineTo(-r * .3f, -r * .35f); lineTo(-r * .1f, -r * .05f); close() }
                drawPath(eye, Color(0xFF21112F)); scale(-1f, 1f, Offset.Zero) { drawPath(eye, Color(0xFF21112F)) }
                drawArc(Color(0xFF21112F), 10f, 160f, false, Offset(-r * .4f, r * .1f), Size(r * .8f, r * .35f), style = Stroke(stroke))
            }
            "ghost" -> {
                val path = Path().apply {
                    moveTo(-r * .7f, r * .8f); lineTo(-r * .7f, 0f)
                    cubicTo(-r * .7f, -r * 1.2f, r * .7f, -r * 1.2f, r * .7f, 0f)
                    lineTo(r * .7f, r * .8f); lineTo(r * .35f, r * .5f); lineTo(0f, r * .8f); lineTo(-r * .35f, r * .5f); close()
                }
                drawPath(path, color)
                for (x in listOf(-.25f, .25f)) drawCircle(Color(0xFF251B3B), r * .09f, Offset(r * x, -r * .12f))
            }
            "cobweb" -> {
                repeat(8) { j -> val a = j * PI / 4; line(Offset.Zero, Offset(cos(a).toFloat() * r, sin(a).toFloat() * r)) }
                for (ring in 1..4) {
                    val path = Path()
                    for (j in 0..8) { val a = j * PI / 4; val p = Offset(cos(a).toFloat() * r * ring / 4, sin(a).toFloat() * r * ring / 4); if (j == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
                    drawPath(path, color, style = Stroke(stroke))
                }
            }
            "evergreen" -> {
                for (tier in 0..2) {
                    val width = r * (.5f + tier * .25f); val y = -r + tier * r * .5f
                    val path = Path().apply { moveTo(0f, y); lineTo(width, y + r); lineTo(-width, y + r); close() }
                    drawPath(path, color)
                }
                line(Offset(0f, r * .6f), Offset(0f, r * 1.2f), stroke * 2)
            }
            "snow" -> repeat(6) { j ->
                rotate(j * 60f, Offset.Zero) {
                    line(Offset.Zero, Offset(0f, r)); line(Offset(0f, r * .6f), Offset(r * .25f, r * .8f)); line(Offset(0f, r * .6f), Offset(-r * .25f, r * .8f))
                }
            }
            "lights" -> {
                // translate() changes the canvas transform, not DrawScope.center.
                for (halo in 3 downTo 1) drawCircle(color.copy(alpha = color.alpha * .08f), r * (1 + halo * .5f), center = Offset.Zero)
                drawCircle(color, r * .65f, center = Offset.Zero)
                drawCircle(color.copy(alpha = color.alpha * .35f), r * .9f, center = Offset.Zero, style = Stroke(stroke))
            }
            "confetti" -> rotate(index * 37f, Offset.Zero) { drawRoundRect(color, Offset(-r * .35f, -r), Size(r * .7f, r * 2), CornerRadius(r * .12f)) }
            "firework" -> repeat(12) { j ->
                val a = j * PI / 6; val unit = Offset(cos(a).toFloat(), sin(a).toFloat())
                line(unit * r * .3f, unit * r * .85f); drawCircle(color, r * .07f, unit * r)
            }
            "bubble" -> {
                drawCircle(color.copy(alpha = color.alpha * .15f), r, center = Offset.Zero)
                drawCircle(color, r, center = Offset.Zero, style = Stroke(stroke))
                drawArc(color, 210f, 75f, false, Offset(-r * .65f, -r * .65f), Size(r * 1.3f, r * 1.3f), style = Stroke(stroke))
            }
            "star" -> {
                line(Offset(-r, 0f), Offset(r, 0f)); line(Offset(0f, -r), Offset(0f, r))
                drawCircle(color, r * .25f, center = Offset.Zero)
            }
        }
    }
}
