package com.nicitaacom.supamera

import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.test.InstrumentationTestCase
import android.view.Surface
import kotlin.math.*

@Suppress("DEPRECATION")
class ColorChartTest : InstrumentationTestCase() {
    fun testPreviewAndColor() {
        val ctx = instrumentation.targetContext
        val colors = intArrayOf(Color.RED, Color.BLUE, Color.MAGENTA, Color.YELLOW)
        val rects = arrayOf(0 to 0, 1 to 0, 1 to 1, 0 to 1)
        Egl().use {
            val film = Film(ctx)
            val live = Film(ctx, live = true)
            External(cameraInput = true).use { producer ->
                producer.st.setDefaultBufferSize(320, 180)
                val target = Surface(producer.st)
                try {
                    for (degrees in listOf(0, 90, 180, 270)) for (mirror in listOf(false, true)) {
                        val vertical = degrees % 180 == 90
                        val w = if (vertical) 180 else 320
                        val h = if (vertical) 320 else 180
                        val canvas = target.lockCanvas(null)
                        val paint = Paint()
                        canvas.drawColor(Color.rgb(110, 110, 110))
                        rects.forEachIndexed { i, (right, bottom) ->
                            val x = right * 240f
                            val y = bottom * 130f
                            paint.color = colors[i]
                            canvas.drawRect(x, y, x + 80f, y + 50f, paint)
                        }
                        paint.color = Color.WHITE
                        canvas.drawRect(140f, 70f, 180f, 110f, paint)
                        paint.color = Color.BLACK
                        canvas.drawRect(60f, 70f, 100f, 110f, paint)
                        target.unlockCanvasAndPost(canvas)
                        val input = Frame(w, h)
                        val output = Frame(w, h)
                        producer.copy(input, degrees, mirror)
                        output.target()
                        film.draw(input.id, w, h, Grade(STOCK.first(), true, true))
                        val data = direct(w * h * 4)
                        output.read(data)
                        val offline =
                            direct(w * h * 4).apply {
                                put(data)
                                rewind()
                            }
                        output.target()
                        live.drawPreview(
                            producer,
                            w,
                            h,
                            Grade(STOCK.first(), true, true),
                            0f,
                            degrees,
                            mirror,
                        )
                        output.read(data)
                        var worst = 0
                        for (i in 0 until w * h * 4) {
                            worst =
                                max(
                                    worst,
                                    abs(
                                        (data.get(i).toInt() and 255) -
                                            (offline.get(i).toInt() and 255)
                                    ),
                                )
                        }
                        assertTrue("Preview vs export deviated by $worst", worst <= 2)
                        fun value(x: Int, y: Int, c: Int) =
                            data.get(((h - 1 - y) * w + x) * 4 + c).toInt() and 255
                        var delta = 0
                        var maxGreen = 0
                        for (y in 0 until h) for (x in 0 until w) {
                            val r = value(x, y, 0)
                            val g = value(x, y, 1)
                            val b = value(x, y, 2)
                            if ((x in w / 2 - 5..w / 2 + 5) || (y in h / 2 - 5..h / 2 + 5)) {
                                delta = maxOf(delta, maxOf(r, g, b) - minOf(r, g, b))
                            }
                            maxGreen = max(maxGreen, g - max(r, b))
                        }
                        for ((i, corner) in rects.withIndex()) {
                            val x = if (corner.first == 0) w / 10 else 9 * w / 10
                            val y = if (corner.second == 0) h / 10 else 9 * h / 10
                            val c = colors[((if (mirror) i xor 1 else i) - degrees / 90 + 4) % 4]
                            val expected = intArrayOf(Color.red(c), Color.green(c), Color.blue(c))
                            repeat(3) { ch ->
                                assertEquals(
                                    "Corner $i rotation $degrees mirror $mirror",
                                    expected[ch].toDouble(),
                                    value(x, y, ch).toDouble(),
                                    35.0,
                                )
                            }
                        }
                        val spanX = (0 until w).count { value(it, h / 2, 1) > 215 }
                        val spanY = (0 until h).count { value(w / 2, it, 1) > 215 }
                        assertEquals(40, spanX)
                        assertEquals(40, spanY)
                        assertTrue(delta < 2)
                        assertTrue(maxGreen < 2)
                        output.target()
                        live.drawPreview(
                            producer,
                            w,
                            h,
                            Grade(STOCK.first(), true, true, peaks = true, zebra = true),
                            0f,
                            degrees,
                            mirror,
                        )
                        output.read(data)
                        var coloredEdges = 0
                        for (y in 0 until h) for (x in 0 until w) {
                            if (abs(x - w / 2) > w / 3 && abs(y - h / 2) > h / 5) continue
                            if (abs(x - w / 2) > w / 10 && abs(y - h / 2) > h / 10) continue
                            val r = value(x, y, 0)
                            val g = value(x, y, 1)
                            val b = value(x, y, 2)
                            if (maxOf(r, g, b) - minOf(r, g, b) > 1) coloredEdges++
                        }
                        assertEquals(0, coloredEdges)
                        instrumentation.sendStatus(
                            0,
                            Bundle().apply {
                                putString(
                                    "report",
                                    "$degrees mirror=$mirror • corners OK • square ${spanX}x${spanY} • neutral RGB spread $delta • excess green $maxGreen • tinted guide pixels $coloredEdges • preview vs export $worst",
                                )
                            },
                        )
                        input.close()
                        output.close()
                    }
                } finally {
                    target.release()
                }
            }
        }
    }
}
