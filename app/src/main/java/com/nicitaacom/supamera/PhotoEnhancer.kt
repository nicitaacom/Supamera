package com.nicitaacom.supamera

import android.content.Context
import android.graphics.*
import android.opengl.GLES30.*
import android.opengl.GLUtils
import java.util.concurrent.CancellationException
import kotlin.math.*

/** Exposure and grain estimates shared by every tile, including the borders. */
internal data class PhotoScene(
    val noise: Float,
    val shadows: Float,
    val highlights: Float,
    val contrast: Float,
)

internal fun analyzePhoto(input: Bitmap): PhotoScene {
    val w = input.width
    val h = input.height
    val levels = IntArray(256)
    val residual = IntArray(1021)
    val rows = IntArray(w * 3)
    fun luma(index: Int): Int {
        val p = rows[index]
        return (54 * Color.red(p) + 183 * Color.green(p) + 19 * Color.blue(p) + 128) shr 8
    }
    var samples = 0
    // Sample whole strips. Neighbour distances must stay at the original pixel scale.
    for (y in 0 until h step max(1, h / 88)) {
        val top = max(0, y - 1)
        input.getPixels(rows, 0, w, 0, top, w, min(h - top, y + 2 - top))
        for (x in 0 until w step max(1, w / 160)) {
            val i = (y - top) * w + x
            val v = luma(i)
            levels[v]++
            val sum =
                luma(if (x == 0) i else i - 1) +
                    luma(if (x == w - 1) i else i + 1) +
                    luma(if (y == 0) i else i - w) +
                    luma(if (y == h - 1) i else i + w)
            residual[abs(4 * v - sum)]++
            samples++
        }
    }
    fun percentile(counts: IntArray, p: Float): Float {
        var index = (samples * p).toInt()
        for (i in counts.indices) {
            index -= counts[i]
            if (index < 0) return i.toFloat()
        }
        return counts.lastIndex.toFloat()
    }
    // The absolute four-neighbour Laplacian has median ~3.02 sigma for white noise.
    val noise = (percentile(residual, .5f) / 3.02f).coerceIn(.5f, 18f)
    val middle = percentile(levels, .50f) / 255
    val low = percentile(levels, .05f) / 255
    val high = percentile(levels, .95f) / 255
    return PhotoScene(
        noise,
        (.12f + (.48f - middle) * 2.4f).coerceIn(0f, 1.05f),
        ((middle - .54f) * 1.6f).coerceIn(0f, .52f),
        (.10f + (.76f - high + low) * .32f).coerceIn(.06f, .28f),
    )
}

/** Full-image inference, with a fixed-size GPU working set even for large photos. */
internal fun enhancePhoto(
    ctx: Context,
    input: Bitmap,
    colors: ByteArray? = null,
    cancelled: () -> Boolean = { false },
): Bitmap {
    val scene = analyzePhoto(input)
    val w = input.width
    val h = input.height
    val tw = min(w, 1024)
    val th = min(h, 768)
    val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val patch = Bitmap.createBitmap(tw + 2, th + 2, Bitmap.Config.ARGB_8888)
    val tile = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
    try {
        val read = Canvas(patch)
        val write = Canvas(output)
        val pixels = direct(tw * th * 4)
        Egl(background = true).use {
            val filter = ctx.shader("enhance")
            val target = Frame(tw, th)
            val table = texture(GL_TEXTURE_3D)
            AiColor.upload(colors)
            val tex = texture()
            filter.use()
            filter.bind("colors", table, 1, GL_TEXTURE_3D)
            filter.f("learned", if (colors == null) 0f else 1f)
            filter.bind("photo", tex)
            // The learned table already corrects exposure and contrast.
            if (colors == null)
                filter.vec("scene", scene.noise, scene.shadows, scene.highlights, scene.contrast)
            else filter.vec("scene", scene.noise, 0f, 0f, 0f)
            glTexImage2D(
                GL_TEXTURE_2D,
                0,
                GL_RGBA8,
                tw + 2,
                th + 2,
                0,
                GL_RGBA,
                GL_UNSIGNED_BYTE,
                null,
            )
            for (y in 0 until h step th) for (x in 0 until w step tw) {
                if (cancelled()) throw CancellationException()
                val width = min(tw, w - x)
                val height = min(th, h - y)
                // Include one real neighbour across each seam. Clamp only at the photo boundary.
                val source =
                    Rect(
                        max(0, x - 1),
                        max(0, y - 1),
                        min(w, x + width + 1),
                        min(h, y + height + 1),
                    )
                val sample = Rect(source).apply { offset(1 - x, 1 - y) }
                patch.eraseColor(Color.BLACK)
                read.drawBitmap(input, source, sample, null)
                GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, patch)
                filter.vec(
                    "bounds",
                    sample.left.toFloat(),
                    sample.top.toFloat(),
                    sample.right - 1f,
                    sample.bottom - 1f,
                )
                target.target()
                glViewport(0, 0, width, height)
                filter.draw()
                target.read(pixels)
                check(glGetError() == GL_NO_ERROR) { "Could not enhance photo" }
                tile.copyPixelsFromBuffer(pixels)
                write.drawBitmap(
                    tile,
                    Rect(0, 0, width, height),
                    Rect(x, y, x + width, y + height),
                    null,
                )
            }
        }
        return output
    } catch (e: Throwable) {
        output.recycle()
        throw e
    } finally {
        tile.recycle()
        patch.recycle()
    }
}
