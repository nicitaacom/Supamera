package com.nicitaacom.supamera.photo

import android.graphics.RectF
import android.media.Image
import android.os.SharedMemory
import java.io.Closeable
import java.nio.ByteBuffer
import kotlin.math.min

/** How a lens delivers sensor data: ten bits per pixel, in rows of red-green and green-blue. */
data class SensorLayout(val size: PhotoSize, val black: Int, val white: Int)

/**
 * Pictures straight from the sensor, before the phone smooths, colors or compresses them. [crop] is
 * the zoomed area from 0 to 1 and [rotation] the clockwise turn that makes the picture upright.
 */
class SensorSeries(val layout: SensorLayout, val crop: RectF, val rotation: Int) : Closeable {
    /** One picture outside the Java heap. A series can take 140 MB. */
    class Picture internal constructor(source: ByteBuffer, val stride: Int, rows: Int) : Closeable {
        private val memory = SharedMemory.create("sensor", stride * rows)
        private val bytes = memory.mapReadWrite()

        init {
            bytes.put(source)
        }

        fun data(): ByteBuffer = bytes.duplicate().apply { clear() }

        /** The value from 0 to 1023 at a pixel. Four pixels share a fifth byte of low bits. */
        fun at(x: Int, y: Int): Int {
            val group = y * stride + x / 4 * 5
            val high = bytes.get(group + x % 4).toInt() and 255
            return (high shl 2) or (bytes.get(group + 4).toInt() shr (x % 4 * 2) and 3)
        }

        override fun close() {
            SharedMemory.unmap(bytes)
            memory.close()
        }
    }

    val pictures = mutableListOf<Picture>()

    /** The visible area in pixels, before the turn. */
    val area =
        PhotoSize((layout.size.w * crop.width()).toInt(), (layout.size.h * crop.height()).toInt())

    /** The visible area in pixels, upright. */
    val upright = if (rotation % 180 == 0) area else PhotoSize(area.h, area.w)

    fun add(image: Image) = add(image.planes[0].buffer, image.planes[0].rowStride)

    fun add(bytes: ByteBuffer, stride: Int) {
        pictures += Picture(bytes, stride, layout.size.h)
    }

    /** Average light of red, green and blue in the first picture, from 0 to 1. */
    fun light(): FloatArray {
        val sums = DoubleArray(3)
        val counts = IntArray(3)
        val left = (layout.size.w * crop.left).toInt() / 2 * 2
        val top = (layout.size.h * crop.top).toInt() / 2 * 2
        val first = pictures.first()
        for (y in top until min(top + area.h, layout.size.h) - 1 step STEP)
            for (x in left until min(left + area.w, layout.size.w) - 1 step STEP)
                for (site in 0..3) {
                    val color = site / 2 + site % 2
                    sums[color] += first.at(x + site % 2, y + site / 2) - layout.black.toDouble()
                    counts[color]++
                }
        val range = layout.white - layout.black
        return FloatArray(3) { (sums[it] / counts[it] / range).toFloat().coerceAtLeast(1e-4f) }
    }

    override fun close() {
        pictures.forEach { it.close() }
        pictures.clear()
    }

    private companion object {
        const val STEP = 16
    }
}
