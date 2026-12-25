package com.nicitaacom.supamera.photo

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.util.Log
import com.nicitaacom.supamera.AiColor
import com.nicitaacom.supamera.Look
import com.nicitaacom.supamera.decodePhoto
import com.nicitaacom.supamera.enhancePhoto
import java.nio.ByteBuffer

/** Which improvements a capture gets. Night brings its own light, so it is only cleaned. */
data class Treatment(val clean: Boolean, val color: Boolean) {
    constructor(enabled: Boolean, look: Look) : this(enabled || look.night, enabled && !look.night)
}

/** The one place that turns what the camera saw into a finished picture, before its film look. */
internal class PhotoDeveloper(private val ctx: Context) {
    private val cleaner = PhotoCleaner(ctx)

    /**
     * A step that fails is skipped. The photo itself must never be lost. The result has at most
     * [longest] pixels on its long side.
     */
    fun develop(shot: Shot, treatment: Treatment, longest: Int = Int.MAX_VALUE): Bitmap {
        var photo = decode(shot.exposures.first())
        val size = PhotoSize(photo.width, photo.height).within(longest)
        val fromSensor = shot.sensor?.use { develop(photo, it, size) }
        if (fromSensor != null) {
            photo.recycle()
            photo = fromSensor
        } else {
            if (treatment.clean) {
                // Decode one at a time. Six full-size pictures would not fit into memory.
                val more = shot.exposures.drop(1).asSequence().map(::decode)
                photo = photo.replacedBy { cleaner.clean(it, more, shot.iso) }
            }
            // Clean first. Shrinking then averages what is left of the noise.
            photo = photo.replacedBy { it.scaledTo(size) }
        }
        if (treatment.color) photo = photo.replacedBy { color(it) }
        return photo
    }

    /** Improve a finished photo from the gallery. Leaves [photo] unchanged. */
    fun improve(photo: Bitmap, cancelled: () -> Boolean): Bitmap {
        val clean = cleaner.clean(photo, cancelled = cancelled)
        try {
            return color(clean, cancelled)
        } finally {
            clean.recycle()
        }
    }

    /** Null if the sensor data does not match the photo. The photo itself is then the best there is. */
    private fun develop(photo: Bitmap, series: SensorSeries, size: PhotoSize) =
        runCatching { SensorDeveloper(ctx).develop(photo, series, size) }
            .onFailure { Log.w("Supamera", "Sensor data not used", it) }
            .getOrNull()

    private fun color(photo: Bitmap, cancelled: () -> Boolean = { false }) =
        enhancePhoto(ctx, photo, AiColor.forPhoto(ctx, photo), cancelled)

    private fun decode(jpeg: ByteArray) =
        decodePhoto(ImageDecoder.createSource(ByteBuffer.wrap(jpeg)))

    private fun Bitmap.replacedBy(step: (Bitmap) -> Bitmap): Bitmap {
        val next = runCatching { step(this) }.getOrNull() ?: return this
        if (next !== this) recycle()
        return next
    }
}
