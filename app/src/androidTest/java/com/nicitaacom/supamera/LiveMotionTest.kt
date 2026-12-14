package com.nicitaacom.supamera

import android.graphics.Bitmap
import android.graphics.Color
import android.opengl.GLES30.*
import android.os.Bundle
import android.test.InstrumentationTestCase
import android.view.Surface
import kotlin.math.*

@Suppress("DEPRECATION")
class LiveMotionTest : InstrumentationTestCase() {
    // A narrow light against a dark, noisy wall must stay straight throughout a pan.
    // Measure the light in each row of the interpolated frames, not just the keyframes.
    fun testPanningLight() {
        val ctx = instrumentation.targetContext
        val w = 640
        val h = 360
        val data = direct(w * h * 4)
        val wall = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        Egl().use {
            External(cameraInput = true).use { camera ->
                camera.st.setDefaultBufferSize(w, h)
                val surface = Surface(camera.st)
                try {
                    val film = Film(ctx, live = true)
                    val failures = mutableListOf<String>()
                    Frame(w, h).use { target ->
                        for (name in
                            listOf("Vision 250D", "Vision 500T", "VHS '89", "Natural", "Night")) {
                            val grade =
                                Grade(STOCK.first { it.name == name }, true, true, denoise = 1)
                            val random = kotlin.random.Random(42)
                            var worst = 0.0
                            var error = 0.0
                            var tick = 0
                            val positions = listOf(196, 209, 229, 220, 216)
                            LiveMotion(ctx).use { motion ->
                                for ((index, x) in positions.withIndex()) {
                                    for (i in pixels.indices) {
                                        val dx = abs(i % w - x)
                                        val light = max(0, 60 - dx) + random.nextInt(0, 21)
                                        pixels[i] =
                                            if (dx <= 3) Color.WHITE
                                            else Color.rgb(light / 2, light, 70 + light)
                                    }
                                    wall.setPixels(pixels, 0, w, 0, 0, w, h)
                                    val canvas = surface.lockCanvas(null)
                                    canvas.drawBitmap(wall, 0f, 0f, null)
                                    surface.unlockCanvasAndPost(canvas)
                                    camera.acquire()
                                    val previous =
                                        motion.stage(w, h, 0, false, grade, (index + 1) * 33333333L)
                                    film.drawPreview(
                                        camera,
                                        w,
                                        h,
                                        grade,
                                        index / 30f,
                                        0,
                                        false,
                                        true,
                                        previous,
                                    )
                                    motion.prepare()
                                    var step = 0
                                    while (motion.hasWork) {
                                        motion.present(
                                            w,
                                            h,
                                            ++tick * 1_000_000_000L / 90,
                                            90,
                                            target,
                                        )
                                        if (index == 0 || ++step == 3) continue
                                        target.read(data)
                                        val centers =
                                            DoubleArray(h - 80) { row ->
                                                var mass = 0.0
                                                var sum = 0.0
                                                for (col in 130..300) {
                                                    val i = ((row + 40) * w + col) * 4
                                                    val value =
                                                        max(0, (data[i + 1].toInt() and 255) - 115)
                                                    mass += value
                                                    sum += col * value
                                                }
                                                check(mass > 0) {
                                                    "Missing light in $name row $row"
                                                }
                                                sum / mass
                                            }
                                        val center = centers.average()
                                        val prev = positions[index - 1]
                                        error =
                                            max(
                                                error,
                                                abs(center - (prev + (x - prev) * step / 3.0)),
                                            )
                                        worst = max(worst, centers.maxOf { abs(it - center) })
                                    }
                                }
                            }
                            assertEquals(13, tick)
                            val report =
                                "$name deviation %.2f px, position error %.2f px"
                                    .format(worst, error)
                            instrumentation.sendStatus(
                                0,
                                Bundle().apply { putString("report", report) },
                            )
                            // VHS intentionally jitters scanlines. Other looks should remain
                            // straight.
                            if (worst > (if (grade.look.vhs > 0) 1.6 else .6) || error > 1.5)
                                failures += report
                        }
                    }
                    assertTrue(failures.joinToString(), failures.isEmpty())
                } finally {
                    wall.recycle()
                    surface.release()
                }
            }
        }
    }

    // All pixels are generated here. Read only a single scanline of a test shape.
    fun testPosition() {
        val ctx = instrumentation.targetContext
        Egl().use {
            val w = 640
            val h = 360
            val grade = Grade(STOCK.first(), false, false)
            val row = direct(w * 4)
            Frame(w, h).use { target ->
                for (hz in listOf(60, 90, 120, 240)) {
                    LiveMotion(ctx).use { motion ->
                        motion.reset()
                        var tick = 0
                        val positions = mutableListOf<Double>()
                        fun stage(i: Int) {
                            motion.stage(w, h, 0, false, grade, (i + 1) * 33333333L)
                            glClearColor(.02f, .1f, .2f, .09f)
                            glClear(GL_COLOR_BUFFER_BIT)
                            glEnable(GL_SCISSOR_TEST)
                            glScissor(80 + 16 * i + if (i == 2) 8 else 0, 110, 120, 140)
                            glClearColor(.95f, .8f, .3f, .79f)
                            glClear(GL_COLOR_BUFFER_BIT)
                            glDisable(GL_SCISSOR_TEST)
                            motion.prepare()
                        }
                        repeat(2) { i ->
                            stage(i)
                            while (motion.hasWork) {
                                motion.present(w, h, ++tick * 1_000_000_000L / hz, hz, target)
                                row.clear()
                                glReadPixels(0, h / 2, w, 1, GL_RGBA, GL_UNSIGNED_BYTE, row)
                                var mass = 0.0
                                var weight = 0.0
                                repeat(w) { x ->
                                    val intensity =
                                        ((row[x * 4].toInt() and 255) - 10).coerceAtLeast(0)
                                    mass += intensity
                                    weight += x * intensity
                                }
                                positions.add(kotlin.math.round(weight / mass * 10) / 10.0)
                                // Queue the third camera exposure while the second
                                // is still being interpolated, as on a loaded device.
                                if (tick == 2) stage(2)
                            }
                        }
                        instrumentation.sendStatus(
                            0,
                            Bundle().apply {
                                putString("report", "GPU $hz Hz preview x $positions")
                            },
                        )
                        assertEquals(1 + 2 * hz / 30, positions.size)
                        val steps = hz / 30
                        for ((index, x) in positions.withIndex()) {
                            val expected =
                                if (index <= steps) 139.5 + 16.0 * index / steps
                                else 155.5 + 24.0 * (index - steps) / steps
                            assertEquals(
                                "Pending exposure changed active motion at $hz Hz",
                                expected,
                                x,
                                1.0,
                            )
                        }
                        assertTrue(
                            "Motion stuck or reversed",
                            positions.zipWithNext { a, b -> b - a }.all { it > .1 },
                        )
                    }
                }
            }
        }
    }
}
