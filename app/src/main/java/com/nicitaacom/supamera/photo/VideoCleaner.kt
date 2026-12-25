package com.nicitaacom.supamera.photo

import android.content.Context
import com.nicitaacom.supamera.Frame
import com.nicitaacom.supamera.shader

/**
 * Cleans a clip with its own past. Each frame is averaged with the clean frame before it, lined up
 * with the camera movement. Whatever moves on its own keeps only the new frame.
 */
internal class VideoCleaner(ctx: Context, w: Int, h: Int) {
    // An eighth of a 1080p frame. Photos are reduced as much, so the error in pixels is the same.
    private val blend = LinedUpBlend(ctx, w, h, longest = 270)
    private val copy = ctx.shader("copy")
    private var now = blend.view()
    private var before = blend.view()
    private var frames = 0
    private var limit = 0f

    /** Draws [fresh] into [into]. [past] is the clean frame before it, or null after a cut. */
    fun clean(fresh: Frame, past: Frame?, into: Frame) {
        // Light changes during a clip, and the noise changes with it.
        if (past == null || frames++ % CHECK_NOISE_EVERY == 0) {
            val noise = NoiseMeter.measure(fresh, copy).brightness
            limit = .010f + noise.coerceAtMost(.02f)
        }
        blend.look(fresh, now)
        val movement = past?.let { blend.movement(now, before) }
        if (past == null || movement == null) {
            into.target()
            copy.use()
            copy.bind("frame", fresh.id)
            copy.draw()
        } else blend.draw(into, fresh, fresh, past, movement, PAST_SHARE, limit)
        now = before.also { before = now }
    }

    private companion object {
        const val PAST_SHARE = .75f
        const val CHECK_NOISE_EVERY = 60
    }
}
