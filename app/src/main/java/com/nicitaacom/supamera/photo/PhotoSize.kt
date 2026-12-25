package com.nicitaacom.supamera.photo

import android.graphics.Bitmap
import kotlin.math.*

/** Pixels of a photo. */
data class PhotoSize(val w: Int, val h: Int) {
    /** The same shape with at most [longest] pixels on the long side. Never enlarges. */
    fun within(longest: Int): PhotoSize {
        val scale = longest / max(w, h).toFloat()
        if (scale >= 1) return this
        return PhotoSize((w * scale).roundToInt(), (h * scale).roundToInt())
    }

    override fun toString() = "${w}x$h"

    companion object {
        /** Full HD on the long side: sharp on a phone or a monitor and about 1 MB. */
        const val SMALL = 1920
    }
}

/** A smaller copy, or this picture if the size already fits. */
internal fun Bitmap.scaledTo(size: PhotoSize): Bitmap {
    var picture = this
    // Halve large photos step by step. One jump would skip most of the pixels.
    while (min(picture.width / size.w, picture.height / size.h) >= 2)
        picture = picture.step(PhotoSize(picture.width / 2, picture.height / 2), this)
    return picture.step(size, this)
}

private fun Bitmap.step(size: PhotoSize, keep: Bitmap): Bitmap {
    val next = Bitmap.createScaledBitmap(this, size.w, size.h, true)
    if (this !== keep && this !== next) recycle()
    return next
}
