package com.nicitaacom.supamera

import android.opengl.GLES30.*
import android.os.Bundle
import android.os.SystemClock
import android.test.InstrumentationTestCase
import java.io.File
import kotlin.math.*

@Suppress("DEPRECATION")
class SteadyPhoneTest : InstrumentationTestCase() {
    private val ctx
        get() = instrumentation.targetContext

    private fun report(s: String) =
        instrumentation.sendStatus(0, Bundle().apply { putString("report", s) })

    // A wall of colored blocks that swings like the view of someone walking.
    fun testWalkingClip() {
        val source = File.createTempFile("walk-in-", ".mp4", ctx.filesDir)
        val result = File.createTempFile("walk-out-", ".mp4", ctx.filesDir)
        try {
            syntheticClip(source, rate = 30, seconds = 4) { i ->
                val swing = (60 * sin(2 * PI * i / 30)).roundToInt()
                glDisable(GL_SCISSOR_TEST)
                glClearColor(.35f, .35f, .35f, 1f)
                glClear(GL_COLOR_BUFFER_BIT)
                glEnable(GL_SCISSOR_TEST)
                for (k in 0 until 40) {
                    val x = 60 + k * 37 % 24 * 55 + swing
                    glScissor(x, 20 + k * 53 % 660, 22 + k % 5 * 6, 30)
                    glClearColor(.1f + k % 7 * .13f, .2f + k % 3 * .3f, .3f, 1f)
                    glClear(GL_COLOR_BUFFER_BIT)
                }
                glDisable(GL_SCISSOR_TEST)
            }
            fun sway(stability: Int): Float {
                val grade = Grade(STOCK[0], false, false)
                val start = SystemClock.elapsedRealtime()
                val job = Export(Format(1080, 30), Codec.HEVC, 12_000_000, grade, stability)
                Movie(ctx).render(source, result, job)
                val spent = SystemClock.elapsedRealtime() - start
                report("4 s clip, stabilization $stability: $spent ms")
                return 1 - PathReader.read(ctx, result, job.copy(stability = 2)) {}.crop
            }
            val shaky = sway(0)
            val steady = sway(2)
            report("Border needed to hide the shake: $shaky -> $steady")
            assertTrue(steady < shaky * .5f)
        } finally {
            source.delete()
            result.delete()
        }
    }
}
