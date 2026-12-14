package com.nicitaacom.supamera

import android.content.Context
import kotlin.math.*

class Motion(context: Context, private val w: Int, private val h: Int) {
    private val matcher = context.shader("flow")
    private val warp = context.shader("interpolate")
    private val vectors = Frame(max(w / 14, 8), max(h / 14, 8))
    private val pixels = direct(vectors.w * vectors.h * 4)
    private val temp = Frame(w, h)
    private var offsetX = 0f
    private var offsetY = 0f
    private var prevX = 0f
    private var prevY = 0f

    fun reset() {
        offsetX = 0f
        offsetY = 0f
        prevX = 0f
        prevY = 0f
    }

    fun offsetX(t: Float) = prevX * (1 - t) + offsetX * t

    fun offsetY(t: Float) = prevY * (1 - t) + offsetY * t

    fun estimate(a: Frame, b: Frame, stability: Int) {
        b.mipmaps()
        vectors.target()
        with(matcher) {
            use()
            bind("prevFrame", a.id)
            bind("nextFrame", b.id, 1)
            xy("pixel", 1f / w, 1f / h)
            draw()
        }
        if (stability > 0) stabilize(stability)
    }

    private fun stabilize(level: Int) {
        // Robust global shift from confident blocks. Ease back to center during a pan.
        vectors.read(pixels)
        val xs = IntArray(65)
        val ys = IntArray(65)
        var count = 0
        repeat(vectors.w * vectors.h) {
            val x = (pixels.get().toInt() and 255) - 128
            val y = (pixels.get().toInt() and 255) - 128
            val trust = pixels.get().toInt() and 255
            pixels.get()
            if (trust > 80) {
                val scale = 255f / (trust * 4)
                xs[(32 + (x * scale).roundToInt()).coerceIn(0, 64)]++
                ys[(32 + (y * scale).roundToInt()).coerceIn(0, 64)]++
                count++
            }
        }
        fun median(hist: IntArray): Float {
            if (count < 20) return 0f
            var sum = 0
            for (i in hist.indices) {
                sum += hist[i]
                if (sum > count / 2) return i - 32f
            }
            return 0f
        }
        val gain = if (level == 1) .76f else .91f
        val bound = if (level == 1) .032f else .065f
        prevX = offsetX
        prevY = offsetY
        offsetX = ((offsetX + median(xs) / w) * gain).coerceIn(-bound, bound)
        offsetY = ((offsetY + median(ys) / h) * gain).coerceIn(-bound, bound)
    }

    fun between(a: Frame, b: Frame, phase: Float): Int {
        if (phase <= .012f) return a.id
        if (phase >= .988f) return b.id
        temp.target()
        with(warp) {
            use()
            bind("prevFrame", a.id)
            bind("nextFrame", b.id, 1)
            bind("vectors", vectors.id, 2)
            xy("pixel", 1f / w, 1f / h)
            f("t", phase)
            draw()
        }
        return temp.id
    }
}
