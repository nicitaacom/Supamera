package com.nicitaacom.supamera

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.opengl.GLES30.*
import com.nicitaacom.supamera.photo.PhotoSize
import com.nicitaacom.supamera.photo.scaledTo
import java.io.File
import java.nio.ByteBuffer

/** Runs [ColorModel] on photos and clips. Everything stays on the phone. */
internal object AiColor {
    @Volatile private var model: ColorModel? = null

    @Synchronized
    private fun model(ctx: Context): ColorModel =
        model
            ?: ColorModel(
                    ByteBuffer.wrap(ctx.assets.open("color_model.bin").use { it.readBytes() })
                )
                .also { model = it }

    private fun planes(source: Bitmap): FloatArray {
        val n = ColorModel.INPUT
        val small = source.scaledTo(PhotoSize(n, n))
        val pixels = IntArray(n * n)
        small.getPixels(pixels, 0, n, 0, 0, n, n)
        if (small !== source) small.recycle()
        return FloatArray(3 * n * n) {
            (pixels[it % (n * n)] shr (16 - 8 * (it / (n * n))) and 255) / 255f
        }
    }

    fun forPhoto(ctx: Context, photo: Bitmap): ByteArray =
        model(ctx).run { table(mix(planes(photo))) }

    /** One table for the whole clip keeps colors from flickering between frames. */
    fun forVideo(ctx: Context, input: File, startUs: Long, endUs: Long): ByteArray? {
        val media = MediaMetadataRetriever()
        try {
            media.setDataSource(input.path)
            val total = FloatArray(3)
            var count = 0
            for (i in 0 until 5) {
                val frame =
                    media.getScaledFrameAtTime(
                        startUs + (endUs - startUs) * (2 * i + 1) / 10,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        512,
                        512,
                    ) ?: continue
                val copy = frame.copy(Bitmap.Config.ARGB_8888, false)
                if (copy !== frame) frame.recycle()
                val mix = model(ctx).mix(planes(copy))
                copy.recycle()
                for (k in 0..2) total[k] += mix[k]
                count++
            }
            if (count == 0) return null
            return model(ctx).table(FloatArray(3) { total[it] / count })
        } finally {
            media.release()
        }
    }

    /** Put the table into the bound 3D texture. Without one, a single unused cell. */
    fun upload(table: ByteArray?) {
        val side = if (table == null) 1 else ColorModel.SIDE
        val bytes = table ?: ByteArray(3)
        glPixelStorei(GL_UNPACK_ALIGNMENT, 1)
        glTexImage3D(
            GL_TEXTURE_3D,
            0,
            GL_RGB8,
            side,
            side,
            side,
            0,
            GL_RGB,
            GL_UNSIGNED_BYTE,
            direct(bytes.size).apply {
                put(bytes)
                flip()
            },
        )
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4)
    }
}
