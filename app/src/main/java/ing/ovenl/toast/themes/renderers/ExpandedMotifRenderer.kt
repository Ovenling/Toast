package ing.ovenl.toast.themes.renderers

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import kotlin.math.max

/** Original, fixed-complexity vectors. Every coordinate is local to the motif's translated origin. */
internal object ExpandedMotifRenderer {
    fun draw(scope: DrawScope, kind: String, color: Color, radius: Float) = with(scope) {
        // Scaling the same small vector paths keeps all details resolution-independent.
        val stroke = max(.7f, radius * .07f) / radius
        scale(radius, radius, Offset.Zero) {
            when (kind) {
                "compass" -> compass(color, stroke)
                "bat" -> bat(color, stroke)
                "potion" -> potion(color, stroke)
                "candle" -> candle(color, stroke)
                "holly" -> holly(color, stroke)
                "gift" -> gift(color, stroke)
                "balloon" -> balloon(color, stroke)
                "pennant" -> pennant(color, stroke)
            }
        }
    }

    /** Secondary pigments retain the layer's alpha; neither shading nor highlights bypass opacity. */
    private fun Color.tint(toward: Color, amount: Float) = lerp(this, toward.copy(alpha = alpha), amount)
    private fun Color.light(amount: Float = .42f) = tint(Color.White, amount)
    private fun Color.dark(amount: Float = .36f) = tint(Color.Black, amount)
    private fun outline(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private fun polygon(vararg xy: Float) = Path().apply {
        moveTo(xy[0], xy[1])
        for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
        close()
    }
    private fun DrawScope.line(color: Color, a: Offset, b: Offset, width: Float) =
        drawLine(color, a, b, width, cap = StrokeCap.Round)

    private fun DrawScope.compass(color: Color, stroke: Float) {
        drawCircle(color.copy(alpha = color.alpha * .16f), .82f, Offset.Zero)
        drawCircle(color, .82f, Offset.Zero, style = outline(stroke * .7f))
        repeat(8) { index ->
            rotate(index * 45f, Offset.Zero) {
                line(color.light(), Offset(0f, -.88f), Offset(0f, -.98f), stroke * .65f)
            }
        }
        repeat(4) { index ->
            rotate(45f + index * 90f, Offset.Zero) {
                drawPath(polygon(0f, -.66f, .105f, 0f, 0f, .1f, -.105f, 0f), color.dark(.2f))
            }
        }
        repeat(4) { index ->
            rotate(index * 90f, Offset.Zero) {
                drawPath(polygon(0f, -1f, -.19f, 0f, 0f, .13f), color.light())
                drawPath(polygon(0f, -1f, .19f, 0f, 0f, .13f), color)
            }
        }
        drawCircle(color.dark(), .15f, Offset.Zero)
        drawCircle(color.light(.65f), .075f, Offset.Zero)
    }

    private fun DrawScope.bat(color: Color, stroke: Float) {
        val wing = Path().apply {
            moveTo(-.12f, -.13f)
            cubicTo(-.48f, -.75f, -.85f, -.88f, -1.3f, -.42f)
            quadraticTo(-.9f, -.42f, -.97f, .04f)
            quadraticTo(-.68f, -.08f, -.64f, .33f)
            quadraticTo(-.39f, .11f, -.25f, .51f)
            quadraticTo(-.16f, .19f, -.12f, -.13f)
            close()
        }
        val rib = Path().apply {
            moveTo(-.16f, -.12f)
            cubicTo(-.51f, -.44f, -.91f, -.49f, -1.16f, -.43f)
            moveTo(-.17f, -.08f)
            quadraticTo(-.56f, -.21f, -.64f, .23f)
        }
        for (flip in listOf(1f, -1f)) scale(flip, 1f, Offset.Zero) {
            drawPath(wing, color)
            drawPath(rib, color.light(.22f), style = outline(stroke * .6f))
        }
        drawPath(polygon(-.2f, -.12f, -.24f, -.58f, -.03f, -.32f,
            .03f, -.32f, .24f, -.58f, .2f, -.12f), color.dark())
        drawOval(color.dark(), Offset(-.21f, -.29f), Size(.42f, .86f))
        for (x in listOf(-.077f, .077f)) drawCircle(color.light(.7f), .039f, Offset(x, -.13f))
    }

    private fun DrawScope.potion(color: Color, stroke: Float) {
        val bottle = Path().apply {
            moveTo(-.25f, -.92f); lineTo(-.25f, -.51f)
            cubicTo(-.31f, -.34f, -.76f, -.13f, -.74f, .38f)
            cubicTo(-.73f, .78f, -.52f, .94f, 0f, .94f)
            cubicTo(.52f, .94f, .73f, .78f, .74f, .38f)
            cubicTo(.76f, -.13f, .31f, -.34f, .25f, -.51f)
            lineTo(.25f, -.92f); close()
        }
        drawPath(bottle, color.light(.62f).copy(alpha = color.alpha * .3f))
        clipPath(bottle) {
            val liquid = Path().apply {
                moveTo(-.85f, .19f)
                cubicTo(-.4f, -.03f, .25f, .4f, .85f, .11f)
                lineTo(.85f, 1f); lineTo(-.85f, 1f); close()
            }
            drawPath(liquid, color)
            drawOval(color.dark(.16f), Offset(-.64f, .69f), Size(1.28f, .26f))
            drawCircle(color.light(.62f), .095f, Offset(-.29f, .44f))
            drawCircle(color.light(.45f), .06f, Offset(.26f, .6f))
            drawCircle(color.light(.6f), .045f, Offset(.06f, .3f))
        }
        drawPath(bottle, color.light(.64f), style = outline(stroke))
        drawRoundRect(color.dark(.22f), Offset(-.29f, -1.12f), Size(.58f, .25f), CornerRadius(.055f))
        line(color.light(.35f), Offset(-.17f, -1.06f), Offset(.15f, -1.06f), stroke * .65f)
        val reflection = Path().apply { moveTo(-.4f, -.12f); quadraticTo(-.59f, .04f, -.58f, .27f) }
        drawPath(reflection, color.light(.8f), style = outline(stroke * .8f))
    }

    private fun DrawScope.candle(color: Color, stroke: Float) {
        val flameColor = color.tint(Color(0xFFFFBF58), .62f)
        drawCircle(flameColor.copy(alpha = color.alpha * .075f), .48f, Offset(0f, -1.1f))
        drawRoundRect(color, Offset(-.34f, -.72f), Size(.68f, 1.65f), CornerRadius(.07f))
        drawRoundRect(color.dark(.16f), Offset(.16f, -.65f), Size(.16f, 1.53f), CornerRadius(.06f))
        drawOval(color.light(.45f), Offset(-.34f, -.79f), Size(.68f, .18f))
        val wax = Path().apply {
            moveTo(-.31f, -.7f)
            cubicTo(-.1f, -.57f, -.23f, -.2f, -.1f, -.18f)
            cubicTo(.07f, -.16f, -.01f, -.58f, .1f, -.61f)
            cubicTo(.21f, -.65f, .14f, -.35f, .26f, -.4f)
            lineTo(.31f, -.72f); close()
        }
        drawPath(wax, color.light(.38f))
        line(color.dark(.65f), Offset(0f, -.74f), Offset(.025f, -.91f), stroke * .7f)
        val flame = Path().apply {
            moveTo(0f, -1.54f)
            cubicTo(-.07f, -1.28f, -.32f, -1.2f, -.18f, -.94f)
            cubicTo(-.09f, -.78f, .18f, -.86f, .2f, -1.07f)
            cubicTo(.22f, -1.26f, .03f, -1.31f, 0f, -1.54f)
            close()
        }
        drawPath(flame, flameColor)
        drawPath(Path().apply {
            moveTo(.005f, -1.26f); cubicTo(-.13f, -1.06f, -.1f, -.88f, .02f, -.9f)
            cubicTo(.13f, -.96f, .07f, -1.12f, .005f, -1.26f); close()
        }, flameColor.light(.67f))
    }

    private fun DrawScope.holly(color: Color, stroke: Float) {
        val leaf = Path().apply {
            moveTo(-.03f, .2f)
            quadraticTo(.18f, -.01f, .12f, -.28f)
            quadraticTo(.41f, -.2f, .4f, -.5f)
            quadraticTo(.7f, -.39f, .75f, -.73f)
            quadraticTo(.94f, -.65f, 1.16f, -.71f)
            quadraticTo(.97f, -.48f, 1.1f, -.25f)
            quadraticTo(.78f, -.24f, .88f, .03f)
            quadraticTo(.6f, -.06f, .55f, .2f)
            quadraticTo(.3f, .08f, -.03f, .2f)
            close()
        }
        for (flip in listOf(-1f, 1f)) scale(flip, 1f, Offset.Zero) {
            drawPath(leaf, if (flip < 0) color.light(.12f) else color)
            val vein = Path().apply { moveTo(.05f, .14f); quadraticTo(.56f, -.24f, 1.01f, -.59f) }
            drawPath(vein, color.dark(.3f), style = outline(stroke * .55f))
            line(color.light(.32f), Offset(.43f, -.15f), Offset(.43f, -.36f), stroke * .4f)
        }
        val berry = color.tint(Color(0xFFC94456), .72f)
        for (center in listOf(Offset(-.17f, .23f), Offset(.16f, .22f), Offset(.01f, .46f))) {
            drawCircle(berry.dark(.12f), .18f, center)
            drawCircle(berry.light(.42f), .047f, center + Offset(-.045f, -.052f))
        }
    }

    private fun DrawScope.gift(color: Color, stroke: Float) {
        drawRoundRect(color, Offset(-.77f, -.47f), Size(1.54f, 1.4f), CornerRadius(.055f))
        drawRect(color.dark(.18f), Offset(.51f, -.43f), Size(.26f, 1.31f))
        drawRect(color.light(.48f), Offset(-.12f, -.48f), Size(.24f, 1.41f))
        drawRect(color.light(.4f), Offset(-.77f, .04f), Size(1.54f, .22f))
        drawRoundRect(color.dark(.11f), Offset(-.86f, -.61f), Size(1.72f, .22f), CornerRadius(.035f))
        drawRect(color.light(.55f), Offset(-.12f, -.61f), Size(.24f, .22f))
        val bow = Path().apply {
            moveTo(0f, -.59f)
            cubicTo(-.12f, -1.15f, -.64f, -1.27f, -.8f, -.98f)
            cubicTo(-.97f, -.64f, -.47f, -.46f, 0f, -.59f)
            close()
        }
        for (flip in listOf(-1f, 1f)) scale(flip, 1f, Offset.Zero) {
            drawPath(bow, color.light(.4f))
            val fold = Path().apply { moveTo(-.1f, -.64f); quadraticTo(-.43f, -.91f, -.66f, -.87f) }
            drawPath(fold, color.dark(.22f), style = outline(stroke * .55f))
        }
        drawCircle(color.light(.65f), .115f, Offset(0f, -.61f))
    }

    private fun DrawScope.balloon(color: Color, stroke: Float) {
        val string = Path().apply {
            moveTo(0f, .72f)
            cubicTo(-.3f, 1.01f, .31f, 1.13f, .1f, 1.39f)
            cubicTo(-.02f, 1.51f, -.16f, 1.56f, -.08f, 1.68f)
        }
        drawPath(string, color.light(.56f), style = outline(stroke * .6f))
        val balloon = Path().apply {
            moveTo(0f, .67f)
            cubicTo(-.17f, .56f, -.65f, .12f, -.65f, -.3f)
            cubicTo(-.65f, -1.18f, .65f, -1.18f, .65f, -.3f)
            cubicTo(.65f, .12f, .17f, .56f, 0f, .67f)
            close()
        }
        drawPath(balloon, color)
        clipPath(balloon) {
            drawOval(color.dark(.12f), Offset(.35f, -.68f), Size(.52f, 1.35f))
        }
        drawPath(polygon(0f, .61f, -.11f, .79f, .11f, .79f), color.dark(.15f))
        drawOval(color.light(.54f), Offset(-.42f, -.7f), Size(.14f, .37f))
        drawCircle(color.light(.32f), .065f, Offset(-.29f, -.79f))
    }

    private fun DrawScope.pennant(color: Color, stroke: Float) {
        val rope = Path().apply { moveTo(-1.28f, -.55f); cubicTo(-.44f, -.22f, .44f, -.22f, 1.28f, -.55f) }
        drawPath(rope, color.dark(.2f), style = outline(stroke))
        for (index in -1..1) {
            val x = index * .78f
            val y = if (index == 0) -.3f else -.4f
            val flagColor = when (index) { -1 -> color.light(.35f); 1 -> color.dark(.16f); else -> color }
            drawPath(polygon(x - .3f, y - .045f, x + .3f, y + .045f, x + .025f, y + 1.05f), flagColor)
            line(flagColor.light(.36f), Offset(x - .23f, y + .01f), Offset(x + .23f, y + .075f), stroke * .7f)
        }
    }
}
