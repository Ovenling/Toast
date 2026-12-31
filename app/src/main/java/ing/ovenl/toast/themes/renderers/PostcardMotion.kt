package ing.ovenl.toast.themes.renderers

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin

private fun PostcardScene.glow(at: Offset, radius: Float, alpha: Float) {
    val brush = Brush.radialGradient(listOf(ink(0, alpha), ink(0, 0f)), at, radius)
    drawCircle(brush, radius, at)
}

internal fun PostcardScene.harborLights() {
    val tower = p(.15f, .69f)
    val height = short * .42f * zoom
    val lamp = tower - Offset(0f, height)
    val aim = y(.24f + .22f * sin(2 * phase)) + drift.y * h
    shape(ink(0, .36f)) {
        moveTo(lamp.x, lamp.y)
        lineTo(w, aim - y(.09f))
        lineTo(w, aim + y(.09f))
    }
    glow(lamp, height * .48f, .75f)
    stamp(tower, height) {
        shape(ink(3)) {
            moveTo(-.18f, 0f); lineTo(-.09f, -.94f); lineTo(.09f, -.94f); lineTo(.18f, 0f)
        }
        repeat(3) { i ->
            val v = -.87f + i * .28f
            val width = .096f + i * .026f
            shape(ink(4)) {
                moveTo(-width, v); lineTo(width, v)
                lineTo(width + .012f, v + .13f); lineTo(-width - .012f, v + .13f)
            }
        }
        drawRect(ink(0), Offset(-.076f, -1.06f), Size(.152f, .12f))
        drawLine(ink(3), Offset(-.15f, -.94f), Offset(.15f, -.94f), .035f)
        shape(ink(3)) {
            moveTo(-.12f, -1.06f); lineTo(0f, -1.18f); lineTo(.12f, -1.06f)
        }
    }
    shape(ink(3)) {
        moveTo(0f, y(.57f)); lineTo(x(.23f), y(.66f)); lineTo(x(.36f), y(.75f)); lineTo(0f, y(.75f))
    }
    for (i in 0..3) {
        val level = y(.72f + i * .084f)
        shape(ink(if (i % 2 == 0) 1 else 2)) {
            moveTo(0f, h)
            for (j in 0..48) {
                val wave = sin(j * .32f + i * 2 - phase * 3 * bearing.x)
                lineTo(x(j / 48f), level + wave * short * .018f)
            }
            lineTo(w, h)
        }
    }
    repeat(8 + (detail * 24).toInt()) { i ->
        val t = unit(i)
        val u = .15f + (unit(i, 1) - .5f) * (.04f + t * .21f) + .017f * sin(phase * 4 + i)
        val a = p(u, .736f + t * .26f)
        drawLine(ink(0, .75f), a, a + Offset(short * (.01f + .09f * unit(i, 2)), 0f),
            short * .006f, StrokeCap.Round)
    }
    val boat = p(.76f + drift.x, .81f + .019f * sin(phase * 4))
    stamp(boat, short * .19f * zoom, 5f * sin(phase * 4)) {
        shape(ink(3)) {
            moveTo(-.64f, 0f); lineTo(.64f, 0f); lineTo(.42f, .18f); lineTo(-.44f, .18f)
        }
        shape(ink(0)) { moveTo(-.05f, -.08f); lineTo(-.05f, -1.2f); lineTo(-.61f, -.08f) }
        shape(ink(4)) { moveTo(.02f, -.08f); lineTo(.02f, -.98f); lineTo(.52f, -.08f) }
    }
}

internal fun PostcardScene.skyLanterns() {
    repeat(5 + (detail * 18).toInt()) { i ->
        val r = short * zoom * (.018f + .04f * unit(i, 2))
        val at = travelingPoint(i, r * 3, Offset((i % 5 + unit(i)) / 5f, (i / 5 + unit(i, 1)) / 4f))
        glow(at, r * 3, .48f)
        stamp(at, r, 9f * sin(phase * 2 + i)) {
            drawRoundRect(ink(1), Offset(-.77f, -1f), Size(1.54f, 2f), CornerRadius(.4f))
            drawOval(ink(0), Offset(-.52f, -.96f), Size(1.04f, 1.92f))
            for (side in listOf(-1f, 1f)) {
                drawLine(ink(3), Offset(-.55f, side), Offset(.55f, side), .16f)
            }
            drawLine(ink(1), Offset(0f, 1f), Offset(0f, 1.67f), .1f)
            drawCircle(ink(0), .13f, Offset(0f, 1.48f))
        }
    }
    for (i in 0..2) {
        val level = y(.78f + .09f * i)
        shape(ink(i + 2)) {
            moveTo(0f, level - y(.09f))
            cubicTo(x(.42f), level + y(.32f), x(.7f), level - y(.22f), w, level)
            lineTo(w, h); lineTo(0f, h)
        }
    }
}

internal fun PostcardScene.meteorLake() {
    repeat(10 + (detail * 42).toInt()) { i ->
        val star = p(unit(i), unit(i, 1) * .7f)
        drawCircle(ink(if (i % 3 == 0) 1 else 0), short * (.002f + unit(i, 2) * .004f), star)
        if (i % 6 == 0) {
            drawLine(ink(0), star - Offset(0f, short * .018f), star + Offset(0f, short * .018f), short * .003f)
            drawLine(ink(0), star - Offset(short * .012f, 0f), star + Offset(short * .012f, 0f), short * .003f)
        }
    }
    repeat(2 + (detail * 5).toInt()) { i ->
        val length = short * zoom * (.19f + unit(i) * .22f)
        val start = Offset(.1f + unit(i, 1) * .9f, .04f + unit(i, 2) * .72f)
        val head = travelingPoint(i, length, start)
        val tail = head - bearing * length
        val trail = Brush.linearGradient(listOf(ink(0, 0f), ink(0)), tail, head)
        drawLine(trail, tail, head, short * .008f, StrokeCap.Round)
        glow(head, short * .08f, .7f)
        drawCircle(ink(0), short * .009f, head)
    }
    // Mirror the peaks about the waterline, then break up their reflection.
    val horizon = y(.77f)
    for (side in listOf(-1, 1)) for (ridge in 0..2) {
        shape(ink(ridge + 1, if (side < 0) 1f else .76f)) {
            moveTo(0f, horizon)
            for (j in 0..14) {
                val height = (.08f + .22f * unit(j + ridge * 17)) * (1f - .33f * ridge)
                lineTo(x(j / 14f), horizon + side * y(height))
            }
            lineTo(w, horizon)
        }
    }
    drawLine(ink(4), Offset(0f, horizon), Offset(w, horizon), short * .006f)
    repeat(6 + (detail * 14).toInt()) { i ->
        val at = p(unit(i) + .035f * sin(phase * 3 + i), .78f + unit(i, 1) * .22f)
        drawLine(ink(4, .67f), at, at + Offset(x(.02f + .1f * unit(i, 2)), 0f), short * .004f)
    }
}

internal fun PostcardScene.cloudNine() {
    drawCircle(ink(3), short * .13f * zoom, p(.79f, .24f))
    repeat(3 + (detail * 9).toInt()) { i ->
        val r = short * (.055f + .084f * unit(i)) * zoom
        val start = Offset(unit(i, 1), .1f + unit(i, 2) * .9f)
        val at = travelingPoint(i, r * 2.3f, start)
        stamp(at, r) {
            drawRoundRect(ink(0), Offset(-2f, -.54f), Size(4f, .68f), CornerRadius(.34f))
            drawCircle(ink(0), .59f, Offset(-.95f, -.45f))
            drawCircle(ink(0), .86f, Offset(.03f, -.72f))
            drawCircle(ink(0), .51f, Offset(.98f, -.4f))
            drawLine(ink(1), Offset(-1.64f, .06f), Offset(1.66f, .06f), .13f, StrokeCap.Round)
        }
    }
    val balloon = p(.23f + drift.x * .38f, .245f + .045f * sin(phase * 2) + drift.y * .38f)
    stamp(balloon, short * .14f * zoom, 5f * sin(phase * 2)) {
        for (side in listOf(-1f, 1f)) {
            drawLine(ink(4), Offset(.38f * side, 1f), Offset(.21f * side, 1.62f), .036f)
        }
        drawRoundRect(ink(4), Offset(-.23f, 1.55f), Size(.46f, .33f), CornerRadius(.065f))
        for ((i, width) in listOf(1f, .68f, .25f).withIndex()) {
            shape(ink(if (i == 1) 3 else 2)) {
                moveTo(0f, -1f)
                cubicTo(-width * 1.34f, -1f, -width * 1.2f, .42f, -width * .31f, 1.24f)
                lineTo(width * .31f, 1.24f)
                cubicTo(width * 1.2f, .42f, width * 1.34f, -1f, 0f, -1f)
            }
        }
    }
}

internal fun PostcardScene.fireflyFen() {
    val moon = p(.72f, .21f)
    glow(moon, short * .29f * zoom, .58f)
    drawCircle(ink(0), short * .084f * zoom, moon)
    val stems = 9 + (detail * 28).toInt()
    repeat(stems) { i ->
        val u = (i + unit(i)) / stems
        val height = y((.09f + unit(i, 1) * .48f) * (.5f + kotlin.math.abs(2 * u - 1f)))
        val bend = short * (.07f * sin(phase * 2 + u * 5) + .15f * (unit(i, 2) - .5f))
        val tip = Offset(x(u) + bend, h - height)
        val stem = Path().apply {
            moveTo(x(u), h)
            quadraticTo(x(u), h - height * .65f, tip.x, tip.y)
        }
        val color = ink(1 + i % 4)
        drawPath(stem, color, style = Stroke(short * .007f * zoom))
        if (i % 3 == 0) {
            drawLine(color, tip, tip - Offset(bend * .19f, short * .084f * zoom),
                short * .026f * zoom, StrokeCap.Round)
        } else {
            shape(color) {
                moveTo(x(u), h)
                quadraticTo(x(u) - bend, h - height * .55f, tip.x, tip.y)
                quadraticTo(x(u) - bend, h - height * .25f, x(u + .041f), h)
            }
        }
    }
    repeat(5 + (detail * 29).toInt()) { i ->
        val orbit = phase * (2 + i % 3) + i
        val at = p(unit(i) + drift.x * .28f, unit(i, 1) + drift.y * .28f) +
            Offset(cos(orbit), sin(orbit * 2) * .5f) * (short * .063f)
        val r = short * (.005f + unit(i, 2) * .009f) * zoom
        glow(at, r * 6, .64f)
        drawCircle(ink(0), r, at)
    }
}
