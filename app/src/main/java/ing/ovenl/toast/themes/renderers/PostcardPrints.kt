package ing.ovenl.toast.themes.renderers

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.abs

// Landscape silhouettes use percentages of the frame. Small illustrations keep
// their proportions in both orientations, using the short edge as their ruler.
private fun PostcardScene.cut(color: Color, vararg xy: Int) = shape(color) {
    moveTo(x(xy[0] / 100f), y(xy[1] / 100f))
    for (i in 2 until xy.size step 2) lineTo(x(xy[i] / 100f), y(xy[i + 1] / 100f))
}

internal fun PostcardScene.alpineGlow() {
    val sun = p(.74f, .23f)
    drawCircle(ink(0, .22f), short * .19f * zoom, sun)
    drawCircle(ink(0), short * .135f * zoom, sun)
    repeat(4 + (detail * 8).toInt()) { i ->
        val start = p(unit(i) - .1f, .08f + unit(i, 1) * .38f)
        drawLine(ink(0, .55f), start, start + Offset(x(.04f + .19f * unit(i, 2)), 0f),
            short * (.003f + .003f * (i % 3)), StrokeCap.Round)
    }
    cut(ink(1), -20,58, 12,38, 34,55, 52,34, 61,46, 65,41, 79,58, 100,37, 120,50, 120,120, -20,120)
    cut(ink(0, .82f), 42,46, 52,34, 61,46, 54,41, 56,47, 51,39, 47,44, 47,41)
    cut(ink(2), -20,51, 4,42, 10,44, 24,17, 31,32, 35,31, 56,70, 73,55, 89,34, 120,62, 120,120, -20,120)
    cut(ink(3), -20,51, 4,42, 10,44, 24,17, 20,48, 26,42, 21,56, 49,80, -20,102)
    cut(ink(0), 10,44, 24,17, 31,32, 35,31, 44,48, 34,38, 36,47, 24,25, 25,34, 22,31, 17,43, 17,37)
    cut(ink(0), 73,55, 89,34, 104,48, 89,40, 88,49, 86,43)
    cut(ink(3), -20,57, 8,66, 13,64, 47,83, 75,66, 80,67, 110,51, 120,120, -20,120)
    cut(ink(4), -20,72, 6,78, 40,94, 68,88, 96,72, 120,74, 120,120, -20,120)
    val trees = 14 + (detail * 32).toInt()
    repeat(trees) { i ->
        val u = i.toFloat() / (trees - 1)
        val base = .99f - abs(u - .47f) * .43f
        val height = short * (.07f + unit(i, 1) * .27f) * zoom * (.38f + abs(u - .47f))
        stamp(p(u, base), height) {
            shape(ink(4)) {
                moveTo(0f, -1f)
                lineTo(.15f, -.51f); lineTo(.08f, -.54f); lineTo(.23f, 0f)
                lineTo(-.23f, 0f); lineTo(-.08f, -.54f); lineTo(-.15f, -.51f)
            }
        }
    }
}

internal fun PostcardScene.redMesa() {
    val sun = p(.26f, .29f)
    val radius = short * .2f * zoom
    drawCircle(ink(0), radius, sun)
    repeat(6) { i ->
        val center = sun + Offset(0f, radius * (.06f + i * .15f))
        drawLine(ink(1, .8f), center - Offset(radius * 1.6f, 0f), center + Offset(radius * 1.6f, 0f),
            radius * (.012f + .012f * i))
    }
    cut(ink(1), -20,52, 0,51, 6,42, 7,36, 16,36, 18,49, 32,64, 120,51, 120,120, -20,120)
    cut(ink(2), -20,65, 41,65, 55,58, 59,49, 60,32, 65,32, 66,48, 69,51, 73,42, 74,23,
        76,23, 77,19, 87,19, 88,27, 90,27, 92,49, 106,59, 120,61, 120,120, -20,120)
    cut(ink(1), 77,19, 81,19, 80,44, 76,47, 73,55, 68,58, 73,42, 74,23, 76,23)
    cut(ink(3), -20,62, 28,77, 81,68, 120,70, 120,120, -20,120)
    repeat(4 + (detail * 12).toInt()) { i ->
        val start = p(unit(i), .77f + unit(i, 1) * .2f)
        drawLine(ink(1, .72f), start, start + Offset(x(.025f + .09f * unit(i, 2)), 0f), short * .004f)
    }
    cut(ink(4), -20,75, 14,84, 45,101, 68,98, 90,85, 120,80, 120,120, -20,120)
    fun cactus(u: Float, v: Float, size: Float) = stamp(p(u, v), short * size * zoom) {
        drawLine(ink(4), Offset.Zero, Offset(0f, -1f), .105f, StrokeCap.Round)
        val arms = Path().apply {
            moveTo(0f, -.35f); quadraticTo(-.19f, -.35f, -.19f, -.51f); lineTo(-.19f, -.73f)
            moveTo(0f, -.52f); quadraticTo(.17f, -.52f, .17f, -.67f); lineTo(.17f, -.87f)
        }
        drawPath(arms, ink(4), style = Stroke(.077f, cap = StrokeCap.Round))
    }
    cactus(.115f, .86f, .4f)
    cactus(.885f, .88f, .23f)
    cactus(.81f, .93f, .12f)
}

internal fun PostcardScene.blueHour() {
    stamp(p(.74f, .2f), short * .105f * zoom, -20f) {
        shape(ink(0)) {
            moveTo(.37f, -1f)
            cubicTo(-1.55f, -.95f, -1.05f, 1.7f, .84f, .63f)
            cubicTo(-.14f, .66f, -.49f, -.45f, .37f, -1f)
        }
    }
    repeat(8 + (24 * detail).toInt()) { i ->
        drawCircle(ink(if (i % 3 == 0) 0 else 1), short * (.001f + unit(i, 2) * .004f),
            p(unit(i), unit(i, 1) * .48f))
    }
    for (row in 0..2) {
        val count = 18 - 4 * row
        val width = w / count
        repeat(count + 2) { i ->
            val index = i + row * 20
            val left = (i - 1 + .24f * row) * width
            val roof = y(.55f + row * .14f - unit(index) * .19f)
            drawRect(ink(row + 1), Offset(left, roof), Size(width + 1f, h))
            if (row > 0) repeat(1 + (detail * 5).toInt()) { light ->
                val u = .14f + (light % 3) * .27f
                val v = .15f + ((unit(index + 66, light) * 5).toInt() + 5 * (light / 3)) * .19f
                drawRect(ink(0, .85f), Offset(left + width * u, roof + width * v), Size(width * .13f, width * .083f))
            }
        }
    }
    cut(ink(4), 10,120, 10,42, 12,42, 12,34, 14,34, 14,29, 20,29, 20,34, 22,34, 22,42, 24,42, 24,120)
    drawLine(ink(4), p(.17f, .31f), p(.17f, .13f), short * .009f)
    drawCircle(ink(0), short * .009f, p(.17f, .13f))
    repeat(4) { i -> drawLine(ink(0), p(.135f + i * .023f, .37f), p(.135f + i * .023f, .51f), x(.006f)) }
    cut(ink(4), -20,80, 31,90, 31,100, 70,100, 70,86, 87,86, 87,73, 120,73, 120,120, -20,120)
}

internal fun PostcardScene.lemonGrove() {
    fun lemon(u: Float, v: Float, size: Float, angle: Float) = stamp(p(u, v), short * size * zoom, angle) {
        shape(ink(1)) {
            moveTo(0f, -1.16f)
            cubicTo(.18f, -.86f, 1.5f, -.25f, .14f, 1.01f)
            quadraticTo(0f, 1.24f, -.14f, 1.01f)
            cubicTo(-1.32f, .06f, -.46f, -.86f, 0f, -1.16f)
        }
        drawOval(ink(0), Offset(-.68f, -.88f), Size(1.2f, 1.65f))
        drawOval(ink(4, .78f), Offset(-.46f, -.59f), Size(.19f, .42f))
    }
    fun sprig(u: Float, v: Float, size: Float, angle: Float) = stamp(p(u, v), short * size * zoom, angle) {
        drawLine(ink(3), Offset.Zero, Offset(.95f, 0f), .018f)
        val leaves = 4 + (detail * 5).toInt()
        repeat(leaves) { i ->
            val side = if (i % 2 == 0) -1 else 1
            stamp(Offset(.9f * i / leaves, 0f), .5f - .16f * i / leaves, side * (30f + unit(i) * 40f)) {
                shape(ink(if (side < 0) 2 else 3)) {
                    moveTo(0f, 0f); cubicTo(.16f, -.31f, .69f, -.21f, 1f, 0f)
                    cubicTo(.57f, .29f, .27f, .28f, 0f, 0f)
                }
                drawLine(ink(4, .65f), Offset.Zero, Offset(.79f, 0f), .022f)
            }
        }
    }
    sprig(-.05f, .07f, .59f, 12f)
    sprig(.09f, -.06f, .46f, 82f)
    sprig(1.03f, .94f, .62f, 195f)
    sprig(.96f, 1.08f, .55f, 246f)
    sprig(.93f, -.06f, .36f, 133f)
    sprig(.04f, 1.04f, .32f, -42f)
    lemon(.1f, .18f, .126f, -29f)
    lemon(.83f, .84f, .115f, 37f)
    lemon(.94f, .74f, .082f, -10f)
}
