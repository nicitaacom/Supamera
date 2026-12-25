package com.nicitaacom.supamera.photo

import android.opengl.GLES30.*
import com.nicitaacom.supamera.Frame
import com.nicitaacom.supamera.Program
import com.nicitaacom.supamera.direct
import kotlin.math.*

/** Noise of brightness and color, from 0 to 1. */
internal data class Noise(val brightness: Float, val color: Float)

/** Finds the noise level in the calmest blocks of a picture, away from fine detail. */
internal class NoiseMeter {
    private val luma = ArrayList<Float>()
    private val chroma = ArrayList<Float>()

    /** [rows] holds [h] lines of packed 10-bit colors with red in the lowest bits. */
    fun add(rows: IntArray, w: Int, h: Int) {
        val y = FloatArray(w * h)
        val u = FloatArray(w * h)
        for (i in y.indices) {
            val r = (rows[i] and 1023) / 1023f
            val g = (rows[i] shr 10 and 1023) / 1023f
            val b = (rows[i] shr 20 and 1023) / 1023f
            y[i] = .299f * r + .587f * g + .114f * b
            u[i] = .5f * b - .1687f * r - .3313f * g
        }
        fun roughness(p: FloatArray, i: Int) =
            abs(4 * p[i] - p[i - 1] - p[i + 1] - p[i - w] - p[i + w])
        for (left in 1..w - 1 - BLOCK step BLOCK) {
            var light = 0f
            var a = 0f
            var c = 0f
            for (line in 1 until h - 1) for (x in left until left + BLOCK) {
                val i = line * w + x
                light += y[i]
                a += roughness(y, i)
                c += roughness(u, i)
            }
            val n = BLOCK * (h - 2f)
            // Black and white areas clip their noise away and would hide the rest.
            if (light / n !in .05f..0.92f) continue
            luma.add(a / n / SPREAD)
            chroma.add(c / n / SPREAD)
        }
    }

    fun result() = Noise(calm(luma), calm(chroma))

    private fun calm(blocks: List<Float>) = blocks.sorted().getOrElse(blocks.size * 2 / 5) { 0f }

    companion object {
        private const val BLOCK = 16
        private const val STRIPS = 24
        // Average absolute four-neighbour difference of noise with a deviation of one.
        private const val SPREAD = 3.57f

        /** Measure [frame] in a few strips across its height. */
        fun measure(frame: Frame, copy: Program): Noise {
            val meter = NoiseMeter()
            val rows = BLOCK + 2
            val pixels = direct(frame.w * rows * 4)
            val packed = IntArray(frame.w * rows)
            val count = min(STRIPS, frame.h / rows)
            Frame(frame.w, rows, deep = true).use { strip ->
                copy.use()
                copy.bind("frame", frame.id)
                for (i in 0 until count) {
                    strip.target()
                    glViewport(0, -(frame.h - rows) * i / max(1, count - 1), frame.w, frame.h)
                    copy.draw()
                    val type = GL_UNSIGNED_INT_2_10_10_10_REV
                    glReadPixels(0, 0, frame.w, rows, GL_RGBA, type, pixels)
                    pixels.asIntBuffer().get(packed)
                    meter.add(packed, frame.w, rows)
                }
            }
            return meter.result()
        }
    }
}
