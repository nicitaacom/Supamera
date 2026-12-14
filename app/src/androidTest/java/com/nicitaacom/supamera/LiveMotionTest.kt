package com.nicitaacom.supamera

import android.opengl.GLES30.*
import android.os.Bundle
import android.test.InstrumentationTestCase

@Suppress("DEPRECATION")
class LiveMotionTest : InstrumentationTestCase() {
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
                        repeat(3) { i ->
                            motion.stage(w, h, 0, false, grade, (i + 1) * 33333333L)
                            glClearColor(.02f, .1f, .2f, 1f)
                            glClear(GL_COLOR_BUFFER_BIT)
                            glEnable(GL_SCISSOR_TEST)
                            glScissor(80 + 16 * i, 110, 120, 140)
                            glClearColor(.95f, .8f, .3f, 1f)
                            glClear(GL_COLOR_BUFFER_BIT)
                            glDisable(GL_SCISSOR_TEST)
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
                            }
                        }
                        instrumentation.sendStatus(
                            0,
                            Bundle().apply {
                                putString("report", "GPU $hz Hz preview x $positions")
                            },
                        )
                        assertEquals(1 + 2 * hz / 30, positions.size)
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
