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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import kotlin.math.max

/** Fixed-complexity, original vectors. Every pigment obeys the chosen layer's alpha. */
internal object SeasonalMotifRenderer {
    fun draw(scope: DrawScope, kind: String, color: Color, radius: Float) = with(scope) {
        val stroke = max(.7f, radius * .07f) / radius
        scale(radius, radius, Offset.Zero) {
            when (kind) {
                "cat" -> cat(color, stroke)
                "witch-hat" -> witchHat(color, stroke)
                "spider" -> spider(color, stroke)
                "ornament" -> ornament(color, stroke)
                "gingerbread" -> gingerbread(color, stroke)
                "bells" -> bells(color, stroke)
            }
        }
    }

    // Muted illustrated pigments, not emissive white highlights. Bounding the source
    // pigment keeps overlapping strokes and randomly clustered motifs within the recipe's
    // palette; alpha alone cannot do that because every path composites separately.
    internal fun highlightPigment(color: Color, amount: Float): Color {
        val white = amount.coerceIn(0f, 1f) * .18f
        // Explicit component mixing makes each source-channel bound monotonic. Compose's
        // general Color.lerp interpolates in Oklab, which is unnecessary for fixed pigments.
        return Color(color.red + (1f - color.red) * white,
            color.green + (1f - color.green) * white,
            color.blue + (1f - color.blue) * white, color.alpha, color.colorSpace)
    }
    private fun Color.light(amount: Float = .35f) = highlightPigment(this, amount)
    private fun Color.dark(amount: Float = .28f) = lerp(this, Color.Black.copy(alpha = alpha), amount)
    private fun outline(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private fun polygon(vararg xy: Float) = Path().apply {
        moveTo(xy[0], xy[1])
        for (i in 2 until xy.size step 2) lineTo(xy[i], xy[i + 1])
        close()
    }
    private fun DrawScope.line(color: Color, a: Offset, b: Offset, width: Float) =
        drawLine(color, a, b, width, cap = StrokeCap.Round)

    private fun DrawScope.cat(color: Color, stroke: Float) {
        val tail = Path().apply {
            moveTo(.24f, .94f)
            cubicTo(1.04f, 1.18f, 1.27f, .59f, 1.14f, .19f)
            cubicTo(1.07f, -.08f, .8f, -.09f, .76f, .15f)
        }
        drawPath(tail, color, style = outline(.22f))
        val body = Path().apply {
            moveTo(-.25f, -.26f)
            cubicTo(-.48f, -.1f, -.66f, .54f, -.52f, .93f)
            quadraticTo(-.18f, 1.16f, .48f, .94f)
            cubicTo(.67f, .71f, .36f, -.14f, .14f, -.26f)
            close()
        }
        drawPath(body, color)
        drawOval(color.dark(), Offset(-.26f, .18f), Size(.56f, .78f))
        val head = Path().apply {
            moveTo(-.55f, -.51f); lineTo(-.54f, -1.21f); lineTo(-.19f, -.92f)
            quadraticTo(.05f, -1.01f, .28f, -.89f)
            lineTo(.58f, -1.18f); lineTo(.53f, -.51f)
            cubicTo(.35f, -.16f, -.34f, -.13f, -.55f, -.51f); close()
        }
        drawPath(head, color)
        drawPath(polygon(-.44f, -1.01f, -.41f, -.72f, -.25f, -.87f), color.light(.27f))
        drawPath(polygon(.46f, -.99f, .4f, -.72f, .28f, -.85f), color.light(.27f))
        for (x in listOf(-.24f, .23f)) {
            drawOval(color.light(.63f), Offset(x - .115f, -.67f), Size(.23f, .105f))
            line(color.dark(.7f), Offset(x, -.66f), Offset(x, -.58f), stroke * .48f)
        }
        drawPath(polygon(-.047f, -.48f, .055f, -.48f, 0f, -.41f), color.dark(.52f))
        for (flip in listOf(-1f, 1f)) scale(flip, 1f, Offset.Zero) {
            line(color.light(.3f), Offset(.18f, -.4f), Offset(.64f, -.48f), stroke * .45f)
            line(color.light(.3f), Offset(.17f, -.34f), Offset(.6f, -.3f), stroke * .45f)
        }
    }

    private fun DrawScope.witchHat(color: Color, stroke: Float) {
        val crown = Path().apply {
            moveTo(-.73f, .45f)
            cubicTo(-.5f, -.01f, -.29f, -.7f, .05f, -1.36f)
            cubicTo(.36f, -1.46f, .63f, -1.18f, .88f, -1.03f)
            quadraticTo(.39f, -1.14f, .29f, -.84f)
            lineTo(.77f, .45f); close()
        }
        drawPath(crown, color)
        clipPath(crown) {
            drawPath(polygon(.05f, -1.38f, .2f, -.78f, -.14f, .48f, -.72f, .48f), color.dark(.2f))
            drawPath(polygon(-.72f, .06f, .62f, -.06f, .78f, .29f, -.77f, .39f), color.light(.3f))
        }
        val brim = Path().apply {
            moveTo(-1.33f, .51f)
            cubicTo(-.77f, .16f, .63f, .15f, 1.33f, .5f)
            cubicTo(.8f, .95f, -.83f, .86f, -1.33f, .51f); close()
        }
        drawPath(brim, color.dark(.16f))
        val rim = Path().apply { moveTo(-1.19f, .52f); cubicTo(-.4f, .74f, .64f, .76f, 1.19f, .52f) }
        drawPath(rim, color.light(.2f), style = outline(stroke * .6f))
        drawRoundRect(color.light(.58f), Offset(.02f, .01f), Size(.34f, .29f), CornerRadius(.025f), style = outline(stroke * .85f))
        line(color.dark(.35f), Offset(.18f, .02f), Offset(.18f, .26f), stroke * .45f)
    }

    private fun DrawScope.spider(color: Color, stroke: Float) {
        line(color.light(.18f), Offset(0f, -2f), Offset(0f, -.44f), stroke * .48f)
        // Eight articulated legs remain connected to the two-part body.
        for (flip in listOf(-1f, 1f)) scale(flip, 1f, Offset.Zero) {
            for (leg in 0..3) {
                val y = -.31f + leg * .25f
                val kneeY = -.73f + leg * .45f
                val endY = -.92f + leg * .65f
                val path = Path().apply {
                    moveTo(.19f, y); lineTo(.64f + (if (leg in 1..2) .14f else 0f), kneeY)
                    lineTo(1.18f - (if (leg in 1..2) 0f else .11f), endY)
                }
                drawPath(path, color, style = outline(stroke * 1.15f))
            }
        }
        drawOval(color, Offset(-.36f, -.06f), Size(.72f, .91f))
        drawCircle(color.dark(.23f), .29f, Offset(0f, -.27f))
        drawOval(color.light(.3f), Offset(-.16f, .11f), Size(.18f, .31f))
        for (x in listOf(-.105f, .105f)) drawCircle(color.light(.62f), .058f, Offset(x, -.32f))
    }

    private fun DrawScope.ornament(color: Color, stroke: Float) {
        drawOval(color.light(.32f), Offset(-.15f, -1.39f), Size(.3f, .33f), style = outline(stroke * .65f))
        drawRoundRect(color.light(.28f), Offset(-.25f, -1.1f), Size(.5f, .27f), CornerRadius(.025f))
        for (x in listOf(-.12f, 0f, .12f)) line(color.dark(.25f), Offset(x, -1.06f), Offset(x, -.86f), stroke * .4f)
        drawCircle(color, .87f, Offset(0f, .04f))
        val circle = Path().apply { addOval(androidx.compose.ui.geometry.Rect(-.87f, -.83f, .87f, .91f)) }
        clipPath(circle) {
            drawOval(color.dark(.18f), Offset(.44f, -.65f), Size(.75f, 1.7f))
            drawRect(color.light(.26f), Offset(-1f, -.18f), Size(2f, .4f))
            val zigzag = Path().apply {
                moveTo(-1f, .02f)
                for (i in 0..8) lineTo(-1f + i * .25f, if (i % 2 == 0) -.1f else .13f)
            }
            drawPath(zigzag, color.dark(.3f), style = outline(stroke * .65f))
            line(color.light(.38f), Offset(-1f, -.3f), Offset(1f, -.3f), stroke * .55f)
            line(color.light(.38f), Offset(-1f, .35f), Offset(1f, .35f), stroke * .55f)
        }
        drawOval(color.light(.46f), Offset(-.59f, -.55f), Size(.19f, .3f))
    }

    private fun DrawScope.gingerbread(color: Color, stroke: Float) {
        val person = Path().apply {
            moveTo(-.24f, -.47f)
            cubicTo(-.8f, -.72f, -1.14f, -.42f, -.97f, -.18f)
            lineTo(-.49f, .14f); lineTo(-.7f, .9f)
            cubicTo(-.78f, 1.24f, -.28f, 1.35f, -.14f, 1.06f)
            lineTo(0f, .61f); lineTo(.14f, 1.06f)
            cubicTo(.28f, 1.35f, .78f, 1.24f, .7f, .9f)
            lineTo(.49f, .14f); lineTo(.97f, -.18f)
            cubicTo(1.14f, -.42f, .8f, -.72f, .24f, -.47f)
            close()
        }
        drawPath(person, color)
        drawCircle(color, .43f, Offset(0f, -.82f))
        drawCircle(color.light(.23f), .32f, Offset(-.04f, -.84f), style = outline(stroke * .6f))
        for (x in listOf(-.13f, .13f)) drawCircle(color.dark(.52f), .05f, Offset(x, -.85f))
        drawArc(color.light(.62f), 12f, 155f, false, Offset(-.17f, -.86f), Size(.34f, .28f), style = outline(stroke * .65f))
        for (y in listOf(-.19f, .06f, .31f)) drawCircle(color.dark(.32f), .075f, Offset(0f, y))
        for (flip in listOf(-1f, 1f)) scale(flip, 1f, Offset.Zero) {
            line(color.light(.64f), Offset(.68f, -.4f), Offset(.81f, -.18f), stroke)
            line(color.light(.64f), Offset(.32f, .84f), Offset(.61f, .92f), stroke)
        }
    }

    private fun DrawScope.bells(color: Color, stroke: Float) {
        for (flip in listOf(-1f, 1f)) scale(flip, 1f, Offset.Zero) {
            translate(.48f, .06f) { rotate(-22f, Offset.Zero) {
                val bell = Path().apply {
                    moveTo(-.48f, .43f)
                    quadraticTo(-.31f, .18f, -.31f, -.29f)
                    cubicTo(-.32f, -.83f, .32f, -.83f, .31f, -.29f)
                    quadraticTo(.31f, .18f, .48f, .43f); close()
                }
                drawPath(bell, color)
                clipPath(bell) { drawOval(color.dark(.23f), Offset(.1f, -.7f), Size(.51f, 1.3f)) }
                drawOval(color.light(.25f), Offset(-.53f, .31f), Size(1.06f, .31f))
                drawOval(color.dark(.33f), Offset(-.41f, .39f), Size(.82f, .15f))
                drawCircle(color.light(.34f), .13f, Offset(0f, .56f))
                val shine = Path().apply { moveTo(-.16f, -.37f); quadraticTo(-.23f, -.07f, -.22f, .17f) }
                drawPath(shine, color.light(.53f), style = outline(stroke * .8f))
            } }
            val bow = Path().apply {
                moveTo(0f, -.63f)
                cubicTo(.17f, -1.34f, .94f, -1.33f, .99f, -.96f)
                cubicTo(1.02f, -.56f, .44f, -.43f, 0f, -.63f); close()
            }
            drawPath(bow, color.dark(.12f))
            val crease = Path().apply { moveTo(.12f, -.68f); quadraticTo(.48f, -.91f, .8f, -.99f) }
            drawPath(crease, color.light(.3f), style = outline(stroke * .6f))
        }
        drawCircle(color.light(.33f), .17f, Offset(0f, -.64f))
    }
}
