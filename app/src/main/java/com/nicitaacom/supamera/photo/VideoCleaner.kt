package com.nicitaacom.supamera.photo

import android.content.Context
import com.nicitaacom.supamera.Frame
import com.nicitaacom.supamera.shader

/**
 * Cleans a clip with its own past. Each frame is averaged with the clean frame before it, lined up
 * with the camera movement. Whatever moves on its own keeps only the new frame.
 *
 * A frame smeared by a short shake, such as the tap on stop, takes its detail from the sharp frame
 * before it. Steadying removes the shake but not the smear, which would pulse like water.
 */
internal class VideoCleaner(ctx: Context, w: Int, h: Int) {
    // An eighth of a 1080p frame. Photos are reduced as much, so the error in pixels is the same.
    private val blend = LinedUpBlend(ctx, w, h, longest = 270)
    private val copy = ctx.shader("copy")
    private var now = blend.view()
    private var before = blend.view()
    private var frames = 0
    private var limit = 0f
    private var sharpest = 0f // Detail in the clean frame before this one.
    private var held = 0

    /** Draws [fresh] into [into]. [past] is the clean frame before it, or null after a cut. */
    fun clean(fresh: Frame, past: Frame?, into: Frame) {
        // Light changes during a clip, and the noise changes with it.
        if (past == null || frames++ % CHECK_NOISE_EVERY == 0) {
            val noise = NoiseMeter.measure(fresh, copy).brightness
            limit = .010f + noise.coerceAtMost(.02f)
        }
        val detail = blend.look(fresh, now)
        val smear = if (past == null) 0f else smear(detail)
        // A smeared view does not line up with a sharp one. Make the older view just as soft.
        if (smear > 0) before.softenLike(now)
        val found = past?.let { blend.movement(now, before) }
        val shift = if (smear > 0 && found != null) blend.shift(found, now, before) else null
        val movement = shift ?: found
        val hold = if (shift != null) smear else 0f
        // A longer blur is real, such as a new focus or a fast pan. Let go of the old detail.
        held = if (hold > 0) held + 1 else 0
        val holds = held in 1..LONGEST_SHAKE
        sharpest = if (holds) detail + (sharpest - detail) * hold else detail
        if (past == null || movement == null) {
            into.target()
            copy.use()
            copy.bind("frame", fresh.id)
            copy.draw()
        } else {
            fun draw(old: Float) =
                blend.draw(into, fresh, fresh, past, movement, PAST_SHARE, limit, old)
            // Comparing wide areas needs reduced copies of both frames.
            if (holds) fresh.withMipmaps { past.withMipmaps { draw(hold) } } else draw(0f)
        }
        now = before.also { before = now }
    }

    // 0 if the frame is as sharp as the one before it, 1 if it lost 15% of the detail or more.
    private fun smear(detail: Float) =
        if (sharpest <= 0) 0f else ((.95f - detail / sharpest) / .10f).coerceIn(0f, 1f)

    private companion object {
        const val LONGEST_SHAKE = 8
        const val PAST_SHARE = .75f
        const val CHECK_NOISE_EVERY = 60
    }
}
