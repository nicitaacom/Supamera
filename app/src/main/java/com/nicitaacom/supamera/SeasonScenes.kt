package com.nicitaacom.supamera

import android.graphics.Path
import android.graphics.RectF
import kotlin.math.*

internal fun SeasonalPainter.scene(theme: Season, part: Trim) {
    val winter = theme == Season.NEW_YEAR
    val rail = part == Trim.RAIL
    val heading = part == Trim.HEADING
    if (heading) {
        val radius = theme.sheetStyle().radius.toFloat()
        c.clipPath(
            Path().apply {
                addRoundRect(RectF(0f, 0f, w, h + radius), radius, radius, Path.Direction.CW)
            }
        )
    }
    if (winter && !heading) {
        winterControls(rail)
        return
    }
    if (winter) gradient(0xff213b4e, 0xff0f1e30) else gradient(0xff9e400c, 0xff261309)
    val ground = if (heading) h - 5 else if (rail) h - 10 else 47f
    repeat((w * .20f).toInt()) {
        val x = rng.nextFloat() * w
        val y = rng.nextFloat() * (if (rail) h else ground)
        dot(x, y, .35f + rng.nextFloat() * .63f, if (winter) 0x91e2f6ff else 0xb5ffbd68)
    }
    val focus = if (heading) w - 112 else if (rail) w * .50f else 55f
    if (winter) {
        halo(focus, ground - 14f, 59f, 0x459ad8fc)
        fun sled(y: Float, tone: Long) {
            val path = Path()
            path.moveTo(0f, y)
            var x = 0f
            while (x < w) {
                path.quadTo(x + 33, y + rng.nextFloat() * 15 - 7, x + 66, y + rng.nextFloat() * 6)
                x += 66
            }
            path.lineTo(w, h)
            path.lineTo(0f, h)
            path.close()
            fill(tone)
            c.drawPath(path, p)
        }
        sled(ground - 11, 0xff35536a)
        for (i in 0..(w / 14).toInt()) {
            val x = i * 14f + rng.nextFloat() * 7
            fir(x, ground - 4, 9 + rng.nextFloat() * 16)
        }
        sled(ground - 5, 0xff6386a1)
        fir(focus - 28, ground, 32f)
        fir(focus - 41, ground, 24f)
        fir(focus + 30, ground, 27f)
        cottage(focus, ground - 2)
        fir(focus + 19, ground + 3, 19f)
        sled(ground, 0xffbfd8df)
        sled(ground + 2, 0xff25473e)
        fadeLeft(0xff102433)
        mug(w - 80, h - 8)
        pine(1f, 4f, 1f)
    } else {
        halo(focus, ground - 24, 37f, 0xbaff901c)
        dot(focus, ground - 24, 13f, 0xffffdf85)
        dot(focus + 5, ground - 27, 11f, 0xff993d0e)
        for (i in 0..(w / 23).toInt()) {
            val x = i * 23f
            val top = ground - rng.nextFloat() * 13 - 5
            c.save()
            c.rotate(rng.nextFloat() * 23 - 11, x, ground)
            box(x - 6, top, x + 6, ground + 7, 0xff261209, 3f)
            line(x, top + 3, x, top + 11, 0xff88421d, 1.4f)
            line(x - 2, top + 5, x + 2, top + 5, 0xff88421d, 1.4f)
            c.restore()
        }
        val soil =
            Path().apply {
                moveTo(0f, ground - 6)
                for (i in 0..(w / 17).toInt() + 1) lineTo(17f * i, ground + rng.nextFloat() * 8 - 6)
                lineTo(w, h)
                lineTo(0f, h)
                close()
            }
        fill(0xff190e09)
        c.drawPath(soil, p)
        if (!rail) {
            bat(focus - 8, ground - 28, 6f)
            bat(focus + 22, ground - 34, 4f)
            pumpkin(focus + 9, ground - 9, 13f)
            pumpkin(focus - 8, ground - 5, 8f)
            candle(focus - 25, ground)
        }
        if (heading) {
            fadeLeft(0xff3e1a09)
            web(4f, 3f, 29f)
            candle(w - 78, h - 6)
        } else {
            if (!rail) box(w * .5f - 78, 4f, w * .5f + 78, 42f, 0xe723120b, 11f)
            web(0f, 0f, 35f)
            c.save()
            c.translate(w, h)
            c.rotate(180f)
            web(0f, 0f, 35f)
            c.restore()
            if (rail) pumpkin(12f, h * .38f, 10f)
        }
    }
}

// A single snowy horizon stays above the actions on the tall menu,
// or to the left of the mode selector below the portrait viewfinder.
private fun SeasonalPainter.winterControls(rail: Boolean) {
    val horizon = if (rail) 33f else 42f
    val center = if (rail) w * .48f else (w - 265f).coerceIn(56f, 92f) * .5f
    val span = if (rail) w else center * 2
    gradient(0xff152e42, 0xff091823)
    halo(center, horizon - 11f, 46f, 0x7659839e)
    repeat((span * .31f).toInt()) {
        val x = rng.nextFloat() * span
        val y = 2 + rng.nextFloat() * (horizon - 6)
        dot(x, y, .27f + rng.nextFloat() * .52f, 0xc0e4fcff)
    }
    dot(center - 17, horizon - 24, 4.2f, 0xffffedc6)
    dot(center - 15, horizon - 25.3f, 3.8f, 0xff294459)
    for (i in 0..7) {
        val x = span * (i + .55f) / 8f
        fir(x, horizon - 2f, 9f + rng.nextFloat() * 9)
    }
    for (s in listOf(-1f, 1f)) {
        fir(center + s * 23, horizon - 1, 24f)
        fir(center + s * 31, horizon, 18f)
    }
    c.save()
    c.translate(center, horizon)
    c.scale(.83f, .83f)
    cottage(0f, 0f)
    c.restore()
    halo(center, horizon - 6, 19f, 0x63ffb255)
    val drift =
        Path().apply {
            moveTo(0f, horizon - 2)
            quadTo(span * .3f, horizon + 2, span * .7f, horizon - 1)
            quadTo(span * .9f, horizon - 3, span, horizon)
            lineTo(span, horizon + 4)
            lineTo(0f, horizon + 4)
            close()
        }
    fill(0xffabc8d4)
    c.drawPath(drift, p)
    line(0f, horizon + 4, span, horizon + 4, 0xff496a80, 1.2f)
    if (rail) {
        line(.5f, 0f, .5f, h, 0x8bc4e4ee, .8f)
        pine(w, 0f, -1f)
        repeat(5) {
            val x = 14f + it * 24
            line(x, h - 5, x + 6, h - 5, 0x408fb5cd, .8f)
            dot(x + 10, h - 5, 1.15f, 0x99dbb679)
            line(x + 14, h - 5, x + 20, h - 5, 0x408fb5cd, .8f)
        }
    } else {
        fill(0xff152e42)
        p.shader =
            android.graphics.LinearGradient(
                span - 18,
                0f,
                span + 4,
                0f,
                0x00152e42,
                0xff152e42.toInt(),
                android.graphics.Shader.TileMode.CLAMP,
            )
        c.drawRect(span - 18, 0f, w, horizon + 5, p)
        p.shader = null
        line(12f, 51f, w - 12, 51f, 0x4470a4ba, .7f)
        // A fine woven border along the bottom, away from touch targets.
        for (i in 0..(w / 8).toInt()) {
            val x = i * 8f
            line(x, h - 6, x + 4, h - 3, 0x8069a5a1, .9f)
            line(x + 4, h - 3, x + 8, h - 6, 0x91dbc793, .9f)
        }
    }
}

private fun SeasonalPainter.fadeLeft(tone: Long) {
    fill(tone)
    p.shader =
        android.graphics.LinearGradient(
            w - 178f,
            0f,
            w - 102f,
            0f,
            tone.toInt(),
            (tone and 0xffffffL).toInt(),
            android.graphics.Shader.TileMode.CLAMP,
        )
    c.drawRect(0f, 0f, w, h, p)
    p.shader = null
}

private fun SeasonalPainter.fir(x: Float, y: Float, s: Float) {
    c.save()
    c.translate(x, y)
    c.scale(s / 30f, s / 30f)
    line(0f, -1f, 0f, -25f, 0xff222e32, 2f)
    for (j in 0..3) {
        val t = -16f - j * 5
        val a = 9f - j * 1.6f
        shape(0xff0d3036, 0f, t, -a, t + 13, -a * .4f, t + 12, 0f, t + 14, a, t + 13)
        shape(0xffb5d7e5, 0f, t, -a * .9f, t + 11, -a * .2f, t + 7, 0f, t + 9, a * .74f, t + 10)
        line(-a * .7f, t + 10, 0f, t + 6, 0xffeef3ef, .6f)
    }
    c.restore()
}

private fun SeasonalPainter.cottage(x: Float, y: Float) {
    c.save()
    c.translate(x, y)
    box(-14f, -14f, 14f, 0f, 0xff653b35)
    box(-14f, -14f, 1f, 0f, 0xff915044)
    box(6f, -23f, 10f, -12f, 0xff94534c)
    line(5f, -23f, 11f, -23f, 0xfff4f3e7, 2f)
    shape(0xff7c3736, -18f, -12f, -8f, -23f, 6f, -23f, 18f, -12f)
    shape(0xffe6f4f6, -19f, -12f, -9f, -25f, 7f, -25f, 19f, -12f, 2f, -12f, -8f, -21f, -15f, -12f)
    box(-3f, -11f, 3f, 0f, 0xff2e2534)
    for (a in listOf(-9f, 8f)) {
        halo(a, -7f, 12f, 0xccffa33a)
        box(a - 3, -10f, a + 3, -4f, 0xffffda82, 1f)
        line(a, -10f, a, -4f, 0xff864132, .8f)
        line(a - 3, -7f, a + 3, -7f, 0xff864132, .7f)
    }
    c.restore()
}

private fun SeasonalPainter.pine(x: Float, y: Float, side: Float) {
    c.save()
    c.translate(x, y)
    c.scale(side, 1f)
    line(0f, 0f, 42f, 7f, 0xff8a6042, 2f)
    repeat(18) {
        val xx = it * 2f
        val yy = xx * .155f
        line(xx, yy, xx + 9, yy - 5, 0xff75a693, 1.2f)
        line(xx, yy, xx + 8, yy + 6, 0xff338173, 1.5f)
        line(xx, yy, xx + 6, yy + 8, 0xff2b5b54, .9f)
        if (it % 4 == 0) line(xx, yy, xx + 7, yy - 3, 0xe9d5ece8, 1.6f)
    }
    for (i in 0..2) {
        val xx = 15f + i * 5
        dot(xx, 8f + i % 2 * 4, 2.7f, 0xffb51d35)
        dot(xx - 1, 7f + i % 2 * 4, .85f, 0xffffad83)
    }
    c.restore()
}

internal fun SeasonalPainter.garland() {
    val n = (w / 86).roundToInt().coerceAtLeast(2)
    val span = w / n
    fun y(t: Float) = 1f + sin(t.toDouble() * PI).toFloat() * 5f
    repeat(n) { i ->
        val start = span * i
        repeat(12) { j ->
            line(
                start + span * j / 12,
                y(j / 12f),
                start + span * (j + 1) / 12,
                y((j + 1) / 12f),
                0xffb9976b,
                .8f,
            )
        }
        repeat(4) { j ->
            val t = (j + .5f) / 4
            val x = start + span * t
            val yy = y(t) + 2
            val lamp =
                when ((i + j) % 4) {
                    0 -> 0xffff8366
                    1 -> 0xffffd681
                    2 -> 0xff88dbc7
                    else -> 0xfff9c87d
                }
            halo(x, yy, 7f, (lamp and 0xffffffL) or 0x66000000L)
            line(x, yy - 2, x, yy, 0xffc7ba8a, .8f)
            dot(x, yy, 1.55f, lamp)
            dot(x - .3f, yy - .4f, .55f, 0xffffffff)
        }
    }
    pine(0f, 1f, 1f)
    pine(w, 1f, -1f)
}

internal fun SeasonalPainter.scarf(x: Float, y: Float) {
    c.save()
    c.translate(x, y)
    c.rotate(-9f)
    box(3f, 0f, 9f, 17f, 0xff862039, 1.5f)
    box(0f, 0f, 6f, 12f, 0xffbb3048, 1.5f)
    for (yy in listOf(7f, 10f)) line(0f, yy, 6f, yy, 0xffffcf91, 1.1f)
    line(4f, 14f, 9f, 14f, 0xffffdb97, 1f)
    for (i in 0..3) line(4f + i * 1.4f, 16f, 4f + i * 1.4f, 19f, 0xffbd4551, .8f)
    box(-3f, -1f, 12f, 4f, 0xffc63650, 2f)
    c.restore()
}

private fun SeasonalPainter.mug(x: Float, y: Float) {
    c.save()
    c.translate(x, y)
    box(-13f, -3f, 13f, 0f, 0xffbf3544, 2f)
    repeat(5) { line(-8f + it * 4, -3f, -7f + it * 4, 0f, 0xffffdfa1, .8f) }
    stroke(0xffd69262, 2f)
    c.drawCircle(7f, -10f, 4f, p)
    box(-7f, -16f, 7f, -3f, 0xffb83239, 3f)
    line(-5f, -13f, -5f, -7f, 0xffff9586, 1f)
    flake(0f, -9f, 3.8f, 0xfff3ece0)
    line(-7f, -16f, 7f, -16f, 0xffffe8cb, 1.9f)
    repeat(2) { i ->
        val dx = -3f + 6 * i
        stroke(0xabf0eddd, 1f)
        c.drawPath(
            Path().apply {
                moveTo(dx, -19f)
                cubicTo(dx + 5, -22f, dx - 5, -24f, dx, -29f)
            },
            p,
        )
    }
    c.restore()
}

internal fun SeasonalPainter.pumpkin(x: Float, y: Float, r: Float) {
    c.save()
    c.translate(x, y)
    c.scale(r / 10, r / 10)
    halo(0f, 0f, 16f, 0xaaff7a17)
    line(-1f, -7f, 1f, -10f, 0xff659152, 2.2f)
    line(1f, -10f, 4f, -11f, 0xff8cb977, 1.4f)
    for (i in -1..1) {
        fill(if (i == 0) 0xfffb7519 else 0xffc64117)
        c.drawOval(-5.3f + i * 4.8f, -7.2f, 5.3f + i * 4.8f, 7.2f, p)
    }
    shape(0xff421908, -7f, -1f, -3f, -4f, -1f, 0f)
    shape(0xff421908, 7f, -1f, 3f, -4f, 1f, 0f)
    shape(0xffffd66b, -6f, 1f, -1f, 3f, 0f, 2f, 2f, 3f, 6f, 1f, 3f, 5f, -3f, 5f)
    c.restore()
}

private fun SeasonalPainter.candle(x: Float, y: Float) {
    box(x - 3, y - 14, x + 3, y, 0xffdfb884, 1f)
    line(x - 2, y - 14, x - 2, y - 7, 0xffffedd6, 1.8f)
    halo(x, y - 17, 14f, 0xbfff9139)
    shape(0xffffa52e, x - 2.5f, y - 16, x + 1, y - 25, x + 2.5f, y - 17, x, y - 14)
    dot(x, y - 17, 1.6f, 0xfffff4ae)
}

private fun SeasonalPainter.bat(x: Float, y: Float, s: Float) {
    c.save()
    c.translate(x, y)
    c.scale(s / 10, s / 10)
    shape(
        0xff140b08,
        -12f,
        -5f,
        -5f,
        -4f,
        -1f,
        0f,
        0f,
        -3f,
        1f,
        0f,
        6f,
        -5f,
        12f,
        -5f,
        8f,
        -1f,
        8f,
        3f,
        4f,
        2f,
        0f,
        6f,
        -4f,
        2f,
        -8f,
        3f,
        -8f,
        -1f,
    )
    c.restore()
}

internal fun SeasonalPainter.web(x: Float, y: Float, len: Float) {
    val col = 0xb9ffbf78L
    c.save()
    c.translate(x, y)
    for (i in 0..4) {
        val a = i * PI / 8
        line(0f, 0f, (cos(a) * len).toFloat(), (sin(a) * len).toFloat(), col, .52f)
    }
    repeat(3) { j ->
        val radius = len * (.24f + .25f * j)
        val q = Path().apply { moveTo(radius, 0f) }
        for (i in 1..4) {
            val a = i * PI / 8
            val mid = a - PI / 16
            q.quadTo(
                (cos(mid) * radius * .78).toFloat(),
                (sin(mid) * radius * .78).toFloat(),
                (cos(a) * radius).toFloat(),
                (sin(a) * radius).toFloat(),
            )
        }
        stroke(col, .5f)
        c.drawPath(q, p)
    }
    c.restore()
}

internal fun SeasonalPainter.vines() {
    val path = Path().apply { moveTo(0f, 0f) }
    val n = ceil(w / 34).toInt()
    repeat(n) {
        val x = it * 34f
        path.quadTo(x + 17, 10f, x + 34, 1f)
        shape(0xffffa330, x + 7, 3f, x + 14, 11f, x + 11, 4f)
        shape(0xfff8660c, x + 21, 5f, x + 19, 12f, x + 25, 4f)
    }
    stroke(0xff2b1306, 4f)
    c.drawPath(path, p)
    stroke(0xffdf651c, 1.5f)
    c.drawPath(path, p)
    web(0f, 0f, 29f)
    bat(w * .5f, 9f, 9f)
    web(w - 29f, 0f, 18f)
}
