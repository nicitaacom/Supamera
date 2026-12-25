package com.nicitaacom.supamera.photo

import android.content.Context
import android.opengl.GLES30.*
import com.nicitaacom.supamera.Frame
import com.nicitaacom.supamera.LumaPicture
import com.nicitaacom.supamera.Program
import com.nicitaacom.supamera.shader
import com.nicitaacom.supamera.texture
import java.io.Closeable
import kotlin.math.*

/**
 * Merges a [series] into one picture of [size]. Every photo pixel collects the sensor pixels around
 * it from all exposures, so color, detail and noise improve in a single step. [gain] brightens red,
 * green and blue to about the level of the finished photo.
 */
internal class SensorMerger(
    private val ctx: Context,
    private val series: SensorSeries,
    private val size: PhotoSize,
    private val gain: FloatArray,
) : Closeable {
    private val sensor = series.layout.size
    private val views = PhotoSize(series.upright.w / 2, series.upright.h / 2)
    private val unpack = ctx.shader("sensor_unpack")
    private val viewer = ctx.shader("sensor_view")
    private val bytes = texture()
    private val values = Layers(sensor.w, sensor.h, GL_R16UI)
    private val aligned = LinedUpBlend(ctx, views.w, views.h)
    private val first = Frame(views.w, views.h, deep = true)
    private val next = Frame(views.w, views.h, deep = true)
    private val still = aligned.view()
    private val moved = aligned.view()

    init {
        val stride = series.pictures.first().stride
        glBindTexture(GL_TEXTURE_2D, bytes)
        glTexStorage2D(GL_TEXTURE_2D, 1, GL_R8UI, stride, sensor.h)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST)
        look(series.pictures.first(), first, still)
    }

    /** Where the first exposure moved compared with [photo], as [LinedUpBlend.movement]. */
    fun movementFrom(photo: Frame): FloatArray {
        val copy = ctx.shader("copy")
        copy.use()
        next.target()
        photo.withMipmaps {
            copy.bind("frame", photo.id)
            copy.draw()
        }
        aligned.look(next, moved)
        return aligned.movement(moved, still) ?: FloatArray(6)
    }

    fun merge(): Frame {
        // Large photos are put together in strips. The sums of a whole one would take 200 MB.
        val strips = ceil(size.w * size.h / STRIP_PIXELS).toInt()
        val rows = (size.h + strips - 1) / strips
        val collect = ctx.shader("sensor_merge")
        val finish = ctx.shader("sensor_finish")
        val limit = .01f + 1.5f * NoiseMeter.measure(first, ctx.shader("copy")).brightness
        val movements = arrayOfNulls<FloatArray>(series.pictures.size)
        val merged = Frame(size.w, size.h, deep = true)
        Layers(size.w, rows, GL_RGBA16F, count = 2).use { sums ->
            for (strip in 0 until strips) {
                val top = strip * rows
                sums.open()
                glClearColor(0f, 0f, 0f, 0f)
                glClear(GL_COLOR_BUFFER_BIT)
                for ((i, picture) in series.pictures.withIndex()) {
                    val view = if (i == 0) first else next
                    look(picture, view, moved)
                    val movement =
                        if (i == 0) FloatArray(6)
                        // An exposure that does not line up would only blur the photo.
                        else
                            movements[i]
                                ?: (aligned.movement(still, moved) ?: LEFT_OUT).also {
                                    movements[i] = it
                                }
                    if (movement === LEFT_OUT) continue
                    collect.read()
                    collect.bind("first", first.id, 1)
                    collect.bind("next", view.id, 2)
                    collect.xy("pixel", 1f / views.w, 1f / views.h)
                    collect.vec("moveX", movement[0], movement[1], movement[2])
                    collect.vec("moveY", movement[3], movement[4], movement[5])
                    collect.f("limit", limit)
                    collect.f("spread", spread())
                    sums.open(top, size.h)
                    glEnable(GL_BLEND)
                    glBlendFunc(GL_ONE, GL_ONE)
                    collect.draw()
                    glDisable(GL_BLEND)
                    // Let the viewfinder draw in between.
                    glFinish()
                }
                merged.target()
                glEnable(GL_SCISSOR_TEST)
                glScissor(0, top, size.w, min(rows, size.h - top))
                finish.read()
                finish.bind("sums", sums.ids[0], 1)
                finish.bind("weights", sums.ids[1], 2)
                finish.f("top", top.toFloat())
                finish.draw()
                glDisable(GL_SCISSOR_TEST)
            }
        }
        return merged
    }

    /** Half a photo pixel, but enough to always reach a pixel of each color. */
    private fun spread() = max(.62f, .45f * series.upright.w / size.w)

    private fun look(picture: SensorSeries.Picture, view: Frame, to: LumaPicture) {
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, bytes)
        val type = GL_UNSIGNED_BYTE
        glTexSubImage2D(
            GL_TEXTURE_2D, 0, 0, 0, picture.stride, sensor.h, GL_RED_INTEGER, type, picture.data(),
        )
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4)
        values.open()
        unpack.use()
        unpack.bind("bytes", bytes)
        unpack.draw()
        view.target()
        viewer.read()
        viewer.draw()
        aligned.look(view, to)
    }

    private fun Program.read() {
        val area = series.area
        val black = series.layout.black
        use()
        bind("sensor", values.ids[0])
        vec("crop", series.crop.left * sensor.w, series.crop.top * sensor.h, area.w + 0f, area.h + 0f)
        f("turn", series.rotation.toFloat())
        xy("level", black.toFloat(), (series.layout.white - black).toFloat())
        vec("gain", gain[0], gain[1], gain[2])
    }

    override fun close() {
        glDeleteTextures(1, intArrayOf(bytes), 0)
        values.close()
        first.close()
        next.close()
    }

    private companion object {
        const val STRIP_PIXELS = 4e6f
        val LEFT_OUT = FloatArray(6)
    }
}
