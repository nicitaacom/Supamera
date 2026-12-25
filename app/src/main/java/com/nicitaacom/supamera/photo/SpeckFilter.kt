package com.nicitaacom.supamera.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.opengl.GLES30.glViewport
import com.nicitaacom.supamera.Frame
import com.nicitaacom.supamera.direct
import com.nicitaacom.supamera.shader
import kotlin.math.min

/**
 * Smooths specks at five sizes, the largest first. Phone cameras smear their noise into blotches
 * several pixels wide, which a filter that only compares direct neighbours leaves behind.
 */
internal class SpeckFilter(ctx: Context, private val limit: Float) {
    private val clean = ctx.shader("clean")
    private val copy = ctx.shader("copy")

    fun draw(photo: Frame, output: Bitmap, checkCancelled: () -> Unit) {
        val sizes = halves(photo)
        var smooth: Frame? = null
        for (i in sizes.lastIndex downTo 1) {
            checkCancelled()
            // Create the frame first. A new texture takes the place of the last one bound.
            val result = Frame(sizes[i].w, sizes[i].h, deep = true)
            prepare(sizes[i], sizes.getOrNull(i + 1), smooth)
            result.target()
            clean.draw()
            smooth = result
        }
        Frame(photo.w, min(photo.h, 256)).use { strip ->
            prepare(photo, sizes.getOrNull(1), smooth)
            clean.f("dither", 1f / 255)
            drawStrips(strip, output, checkCancelled)
        }
    }

    private fun halves(photo: Frame): List<Frame> {
        val sizes = mutableListOf(photo)
        copy.use()
        while (sizes.size < SIZES && min(sizes.last().w, sizes.last().h) >= 64) {
            val large = sizes.last()
            val half = Frame(large.w / 2, large.h / 2, deep = true)
            half.target()
            copy.bind("frame", large.id)
            copy.draw()
            sizes += half
        }
        return sizes
    }

    private fun prepare(size: Frame, small: Frame?, smallClean: Frame?) {
        val noise = NoiseMeter.measure(size, copy)
        with(clean) {
            use()
            bind("photo", size.id)
            bind("small", (small ?: size).id, 1)
            bind("smallClean", (smallClean ?: size).id, 2)
            f("hasSmall", if (smallClean == null) 0f else 1f)
            xy("pixel", 1f / size.w, 1f / size.h)
            xy("noise", reach(noise.brightness) * 2.6f, reach(noise.color) * 3f)
            f("dither", 0f)
        }
    }

    private fun reach(noise: Float) = noise.coerceIn(.0008f, limit)

    // Short strips let the viewfinder draw in between.
    private fun drawStrips(strip: Frame, output: Bitmap, checkCancelled: () -> Unit) {
        val w = strip.w
        val h = output.height
        val part = Bitmap.createBitmap(w, strip.h, Bitmap.Config.ARGB_8888)
        val pixels = direct(w * strip.h * 4)
        val canvas = Canvas(output)
        try {
            for (y in 0 until h step strip.h) {
                checkCancelled()
                strip.target()
                glViewport(0, -y, w, h)
                clean.draw()
                strip.read(pixels)
                part.copyPixelsFromBuffer(pixels)
                val lines = min(strip.h, h - y)
                canvas.drawBitmap(part, Rect(0, 0, w, lines), Rect(0, y, w, y + lines), null)
            }
        } finally {
            part.recycle()
        }
    }

    private companion object {
        const val SIZES = 5
    }
}
