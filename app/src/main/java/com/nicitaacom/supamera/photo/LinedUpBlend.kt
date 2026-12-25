package com.nicitaacom.supamera.photo

import android.content.Context
import com.nicitaacom.supamera.CameraMotion
import com.nicitaacom.supamera.Frame
import com.nicitaacom.supamera.LumaPicture
import com.nicitaacom.supamera.LumaReader
import com.nicitaacom.supamera.shader
import kotlin.math.abs

/**
 * Lines up two views of one scene and averages what they share. Used for photos and videos. The
 * movement is measured on a copy at most [longest] pixels wide or high.
 */
internal class LinedUpBlend(
    ctx: Context,
    private val w: Int,
    private val h: Int,
    longest: Int = 640,
) {
    private val blend = ctx.shader("merge")
    private val reader = LumaReader(ctx, w, h, longest)
    // Dark scenes have few edges. Count all of them, not just those that already match.
    private val camera = CameraMotion(reader.w, reader.h, trustedDifference = 24f)

    // Ignores a passing hand sooner.
    private val background by lazy { CameraMotion(reader.w, reader.h) }

    /**
     * The shift from [a] to [b] without turn or zoom, which a smear only imitates. Null if
     * [movement] may belong to a passing subject and not to the camera: a second search that
     * ignores subjects finds another shift, or a real turn would be larger than a reduced pixel.
     */
    fun shift(movement: FloatArray, a: LumaPicture, b: LumaPicture): FloatArray? {
        background.estimate(a, b)
        val other = background.likely
        fun fits(at: Int, size: Int) =
            abs(movement[at] - other[at]) * size < 1 &&
                (abs(movement[at + 1]) + abs(movement[at + 2])) / 2 * size < 1
        if (!fits(0, reader.w) || !fits(3, reader.h)) return null
        return floatArrayOf(movement[0], 0f, 0f, movement[3], 0f, 0f)
    }

    fun view() = LumaPicture(reader.w, reader.h)

    /** Reads [from] into [to] and returns how much detail it holds, see [LumaPicture.detail]. */
    fun look(from: Frame, to: LumaPicture): Float {
        reader.read(from, to)
        return to.detail().also { to.soften(times = 3) }
    }

    /** The movement from [a] to [b], as [CameraMotion.move]. Null if they do not line up. */
    fun movement(a: LumaPicture, b: LumaPicture): FloatArray? {
        // In the dark a good match can look weak. The shader still rejects what does not fit.
        if (camera.estimate(a, b)) return camera.move.copyOf()
        return camera.likely.copyOf().takeIf { m -> m.any { it != 0f } }
    }

    /**
     * Adds [share] of [next] to [merged] wherever it shows the same as [first]. If [first] is
     * smeared, [hold] up to 1 replaces it with [next] wherever the wider surroundings match.
     */
    fun draw(
        into: Frame,
        merged: Frame,
        first: Frame,
        next: Frame,
        movement: FloatArray,
        share: Float,
        limit: Float,
        hold: Float = 0f,
    ) {
        into.target()
        with(blend) {
            use()
            bind("merged", merged.id)
            bind("first", first.id, 1)
            bind("next", next.id, 2)
            xy("pixel", 1f / w, 1f / h)
            vec("moveX", movement[0], movement[1], movement[2])
            vec("moveY", movement[3], movement[4], movement[5])
            f("share", share)
            f("limit", limit)
            f("hold", hold)
            draw()
        }
    }
}
