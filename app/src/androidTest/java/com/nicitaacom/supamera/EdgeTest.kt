package com.nicitaacom.supamera

import android.graphics.Color
import android.graphics.Paint
import android.os.Bundle
import android.test.InstrumentationTestCase
import android.view.Surface

@Suppress("DEPRECATION")
class EdgeTest : InstrumentationTestCase() {
    fun testCityLamp() {
        val ctx = instrumentation.targetContext
        val w = 320
        val h = 180
        Egl().use {
            External(cameraInput = true).use { camera ->
                camera.st.setDefaultBufferSize(w, h)
                val surface = Surface(camera.st)
                try {
                    val canvas = surface.lockCanvas(null)
                    val rng = kotlin.random.Random(42)
                    val paint = Paint()
                    for (y in 0 until h) for (x in 0 until w) {
                        val n = rng.nextInt(-8, 9)
                        paint.color = Color.rgb(38 + n, 50 + n, 89 + n)
                        canvas.drawPoint(x + .5f, y + .5f, paint)
                    }
                    paint.color = Color.WHITE
                    canvas.drawRect(144f, 0f, 160f, h.toFloat(), paint)
                    surface.unlockCanvasAndPost(canvas)
                    camera.acquire()
                    val live = Film(ctx, true)
                    val city = Grade(STOCK.first { it.name == "City" }, true, true)
                    Frame(w, h).use { output ->
                        val data = direct(w * h * 4)
                        val original = direct(w * h * 4)
                        camera.drawTo(output, 0, false)
                        output.read(original)
                        fun sample(g: Grade): Double {
                            output.target()
                            live.drawPreview(camera, w, h, g, 0f, 0, false)
                            output.read(data)
                            var dark = 0
                            var bright = 0
                            var sum = 0.0
                            var squares = 0.0
                            var count = 0
                            for (y in 20 until h - 20) for (x in 40..170) {
                                val i = (y * w + x) * 4
                                val green = data[i + 1].toInt() and 255
                                val blue = data[i + 2].toInt() and 255
                                if ((original[i + 1].toInt() and 255) > 220) {
                                    bright++
                                    if (green < 170) dark++
                                } else if (x in 140..164 && blue < 55) dark++
                                if (x in 40..80) {
                                    sum += green
                                    squares += green * green
                                    count++
                                }
                            }
                            assertTrue("Missing the test lamp", bright >= 140 * 14)
                            assertEquals("Black dots at the edge of a white lamp", 0, dark)
                            return kotlin.math.sqrt(squares / count - (sum / count) * (sum / count))
                        }
                        val noisy = sample(city)
                        val clean = sample(city.copy(denoise = 1))
                        instrumentation.sendStatus(
                            0,
                            Bundle().apply {
                                putString(
                                    "report",
                                    "City light: 0 black pixels, dark patch noise $noisy → $clean",
                                )
                            },
                        )
                        assertTrue(clean < noisy * .85)
                    }
                } finally {
                    surface.release()
                }
            }
        }
    }

    fun testPlate() {
        val ctx = instrumentation.targetContext
        Egl().use {
            External(cameraInput = true).use { camera ->
                val w = 640
                val h = 360
                camera.st.setDefaultBufferSize(w, h)
                val target = Surface(camera.st)
                try {
                    val canvas = target.lockCanvas(null)
                    canvas.drawColor(Color.rgb(28, 28, 28))
                    val p = Paint(Paint.ANTI_ALIAS_FLAG)
                    p.color = Color.rgb(215, 215, 215)
                    canvas.drawOval(62f, 44f, 578f, 316f, p)
                    p.color = Color.rgb(144, 144, 144)
                    canvas.drawOval(96f, 76f, 544f, 284f, p)
                    target.unlockCanvasAndPost(canvas)
                    val base = Frame(w, h)
                    val preview = Frame(w, h)
                    val up = Frame(w * 2, h * 2)
                    camera.copy(base)
                    val live = Film(ctx, true)
                    val saved = Film(ctx)
                    val natural = Grade(STOCK[0], false, false)
                    fun count(f: Frame): Int {
                        val bytes = direct(f.w * f.h * 4)
                        f.read(bytes)
                        return (0 until f.w * f.h).count {
                            (bytes.get(4 * it).toInt() and 255) > 217
                        }
                    }
                    preview.target()
                    live.drawPreview(camera, w, h, natural, 0f, 0, false)
                    val clean = count(preview)
                    preview.target()
                    live.drawPreview(
                        camera,
                        w,
                        h,
                        natural.copy(peaks = true, zebra = true),
                        0f,
                        0,
                        false,
                    )
                    val marks = count(preview)
                    up.target()
                    saved.draw(base.id, w, h, natural.copy(sharpen = .34f))
                    val halos = count(up)
                    instrumentation.sendStatus(
                        0,
                        Bundle().apply {
                            putString(
                                "report",
                                "Bright pixels over the source maximum on a plate • preview $clean • guides $marks • upscaled $halos",
                            )
                        },
                    )
                    assertEquals(0, clean)
                    assertEquals(0, marks)
                    assertEquals(0, halos)
                    up.close()
                    preview.close()
                    base.close()
                } finally {
                    target.release()
                }
            }
        }
    }
}
