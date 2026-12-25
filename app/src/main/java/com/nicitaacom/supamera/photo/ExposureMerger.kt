package com.nicitaacom.supamera.photo

import android.content.Context
import android.graphics.Bitmap
import com.nicitaacom.supamera.CameraMotion
import com.nicitaacom.supamera.Frame
import com.nicitaacom.supamera.LumaPicture
import com.nicitaacom.supamera.LumaReader
import com.nicitaacom.supamera.shader

/**
 * Averages exposures of the same moment. Noise is random and fades, the scene stays. Each exposure
 * is lined up with [first], because a hand never holds the phone completely still.
 */
internal class ExposureMerger(ctx: Context, private val first: Frame, private val limit: Float) {
    private val w = first.w
    private val h = first.h
    private val blend = ctx.shader("merge")
    private val reader = LumaReader(ctx, w, h, 640)
    // Dark scenes have few edges. Count all of them, not just those that already match.
    private val camera = CameraMotion(reader.w, reader.h, trustedDifference = 24f)
    private val still = LumaPicture(reader.w, reader.h).also { measure(first, it) }
    private val moved = LumaPicture(reader.w, reader.h)
    private val next = Frame(w, h)
    private var spare: Frame? = null
    private var count = 1

    var merged = first
        private set

    /** Where the last exposure moved, as [CameraMotion.move]. All zero if it was left out. */
    var movement = FloatArray(6)
        private set

    /** False when the exposure does not line up. It would only blur the photo. */
    fun add(picture: Bitmap): Boolean {
        if (picture.width != w || picture.height != h) return false
        next.write(picture)
        measure(next, moved)
        // In the dark a good match can look weak. The shader still rejects what does not fit.
        val sure = camera.estimate(still, moved)
        movement = (if (sure) camera.move else camera.likely).copyOf()
        if (!sure && movement.all { it == 0f }) return false
        val into = spare ?: Frame(w, h, deep = true)
        into.target()
        with(blend) {
            use()
            bind("merged", merged.id)
            bind("first", first.id, 1)
            bind("next", next.id, 2)
            xy("pixel", 1f / w, 1f / h)
            val m = movement
            vec("moveX", m[0], m[1], m[2])
            vec("moveY", m[3], m[4], m[5])
            f("share", 1f / ++count)
            f("limit", limit)
            draw()
        }
        spare = merged.takeIf { it !== first }
        merged = into
        return true
    }

    private fun measure(from: Frame, to: LumaPicture) {
        reader.read(from, to)
        to.soften(times = 3)
    }
}
