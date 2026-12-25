package com.nicitaacom.supamera.photo

import android.content.Context
import android.graphics.Bitmap
import android.opengl.GLES30.*
import com.nicitaacom.supamera.Egl
import com.nicitaacom.supamera.Frame
import com.nicitaacom.supamera.Program
import com.nicitaacom.supamera.direct
import com.nicitaacom.supamera.shader
import com.nicitaacom.supamera.texture
import kotlin.math.*

/**
 * Develops sensor data like film. Detail comes from the sensor, before the phone smears it. Color
 * and brightness follow the phone's own photo of the same moment.
 */
internal class SensorDeveloper(private val ctx: Context) {
    /** A new picture of [size], or an exception if it does not turn out like [photo]. */
    fun develop(photo: Bitmap, series: SensorSeries, size: PhotoSize): Bitmap {
        val output = Bitmap.createBitmap(size.w, size.h, Bitmap.Config.ARGB_8888)
        try {
            Egl(background = true).use {
                val finished = Frame(photo.width, photo.height).also { it.write(photo) }
                val copy = ctx.shader("copy")
                val look = colors(copy, "frame", finished)
                val light = series.light()
                val gain = FloatArray(3) { linear(look, it) / light[it] }
                val merger = SensorMerger(ctx, series, size, gain)
                val wanted = look.seenFrom(merger.movementFrom(finished))
                finished.close()
                val merged = merger.use { it.merge() }
                // Clean before coloring. Noise is still the same everywhere, and the colors then
                // follow the real brightness of thin dark lines.
                val clean = SpeckFilter(ctx, NOISE).copy(merged)
                merged.close()
                val paint = painter(ColorMatch.fit(colors(copy, "frame", clean), wanted))
                val away = difference(colors(paint, "photo", clean), wanted)
                check(away < LIMIT) { "Sensor photo is off by $away" }
                paint.xy("pixel", 1f / size.w, 1f / size.h)
                paint.f("sharpen", sharpening(size.w / series.upright.w.toFloat()))
                paint.f("dither", 1f / 255)
                paint.drawStrips(output)
                check(glGetError() == GL_NO_ERROR) { "Could not develop sensor data" }
            }
            return output
        } catch (e: Throwable) {
            output.recycle()
            throw e
        }
    }

    /** Shrinking a picture to half sharpens it by itself. More would only add halos and grain. */
    private fun sharpening(scale: Float) = .7f * ((scale - .5f) * 4).coerceIn(0f, 1f)

    /** A shader that colors a picture with the [weights] from [ColorMatch]. */
    private fun painter(weights: FloatArray): Program {
        // Create all tables first. A new texture takes the place of the last one bound.
        val tables = List(3) { color ->
            val data = direct(weights.size / 3 * 4)
            for (i in weights.indices) if (i % 12 / 4 == color) data.putFloat(weights[i])
            data.rewind()
            val id = texture(GL_TEXTURE_3D)
            val (w, h, d) = Triple(ColorMatch.ACROSS, ColorMatch.DOWN, ColorMatch.LEVELS)
            glTexImage3D(GL_TEXTURE_3D, 0, GL_RGBA16F, w, h, d, 0, GL_RGBA, GL_FLOAT, data)
            id
        }
        return ctx.shader("color_match").apply {
            use()
            listOf("red", "green", "blue").forEachIndexed { color, name ->
                bind(name, tables[color], color + 1, GL_TEXTURE_3D)
            }
        }
    }

    /** Draws [picture] so small that no noise is left. [shader] reads it as [name]. */
    private fun colors(shader: Program, name: String, picture: Frame): Colors {
        glActiveTexture(GL_TEXTURE7)
        Layers(SMALL, SMALL, GL_RGBA16F).use { small ->
            small.open()
            shader.use()
            shader.bind(name, picture.id)
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_NEAREST)
            glGenerateMipmap(GL_TEXTURE_2D)
            shader.draw()
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
            val data = direct(SMALL * SMALL * 16)
            glReadPixels(0, 0, SMALL, SMALL, GL_RGBA, GL_FLOAT, data)
            data.rewind()
            val all = FloatArray(SMALL * SMALL * 4).also { data.asFloatBuffer().get(it) }
            return Colors(SMALL, SMALL, FloatArray(SMALL * SMALL * 3) { all[it / 3 * 4 + it % 3] })
        }
    }

    /** The average light of one color, without the brightening that photos have for screens. */
    private fun linear(photo: Colors, color: Int): Float {
        var sum = 0.0
        for (i in color until photo.values.size step 3) sum += photo.values[i].toDouble().pow(2.2)
        return (sum / (photo.values.size / 3)).toFloat()
    }

    /** These colors at the places where the first sensor picture shows the same things. */
    private fun Colors.seenFrom(movement: FloatArray): Colors {
        val result = FloatArray(values.size) { Float.NaN }
        for (y in 0 until h) for (x in 0 until w) {
            val u = (x + .5f) / w - .5f
            val v = (y + .5f) / h - .5f
            val fromX = x - (movement[0] + movement[1] * u + movement[2] * v) * w
            val fromY = y - (movement[3] + movement[4] * u + movement[5] * v) * h
            val left = floor(fromX).toInt()
            val top = floor(fromY).toInt()
            if (left < 0 || top < 0 || left >= w - 1 || top >= h - 1) continue
            val a = fromX - left
            val b = fromY - top
            for (c in 0..2) {
                fun row(j: Int): Float {
                    val at = ((top + j) * w + left) * 3 + c
                    return values[at] * (1 - a) + values[at + 3] * a
                }
                result[(y * w + x) * 3 + c] = row(0) * (1 - b) + row(1) * b
            }
        }
        return Colors(w, h, result)
    }

    private fun difference(a: Colors, b: Colors): Float {
        var sum = 0.0
        var count = 0
        for (i in a.values.indices) if (!b.values[i].isNaN()) {
            sum += abs(a.values[i] - b.values[i])
            count++
        }
        return if (count > 0) (sum / count).toFloat() else 1f
    }

    private companion object {
        /** Fine enough to show thin dark lines, small enough to hide noise. */
        const val SMALL = 320
        /** The most noise to expect after merging, from 0 to 1. */
        const val NOISE = .03f        /** Average color error, from 0 to 1. A photo that is further off is not used. */
        const val LIMIT = .03f
    }
}
