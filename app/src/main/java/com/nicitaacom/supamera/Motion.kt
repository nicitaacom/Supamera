package com.nicitaacom.supamera

import android.content.Context
import kotlin.math.*

class Motion(context: Context, private val w: Int, private val h: Int) {
    private val shrink = context.shader("luma")
    private val warp = context.shader("interpolate")
    private val level = generateSequence(0) { it + 1 }.first { max(w, h) shr it <= 480 }
    private val small = Frame(max(w shr level, 8), max(h shr level, 8))
    private val pixels = direct(small.w * small.h * 4)
    private val camera = CameraMotion(small.w, small.h)
    private var before = LumaPicture(small.w, small.h)
    private var after = LumaPicture(small.w, small.h)
    private var known: Frame? = null
    private var knownEdits = 0
    private var trusted = false
    private val temp = Frame(w, h)
    private var offsetX = 0f
    private var offsetY = 0f
    private var prevX = 0f
    private var prevY = 0f

    fun reset() {
        offsetX = 0f
        offsetY = 0f
        prevX = 0f
        prevY = 0f
    }

    // Without a trusted movement the picture steps between real exposures.
    // Step the stabilizer with it, or it would slide a frozen picture.
    private fun phase(t: Float) = if (trusted) t else if (t < .5f) 0f else 1f

    fun offsetX(t: Float) = phase(t).let { prevX * (1 - it) + offsetX * it }

    fun offsetY(t: Float) = phase(t).let { prevY * (1 - it) + offsetY * it }

    fun estimate(a: Frame, b: Frame, stability: Int) {
        if (known === a && knownEdits == a.edits) {
            val spare = before
            before = after
            after = spare
        } else read(a, before)
        read(b, after)
        known = b
        knownEdits = b.edits
        trusted = camera.estimate(before, after)
        if (stability > 0) stabilize(stability)
    }

    private fun read(from: Frame, to: LumaPicture) {
        small.target()
        from.withMipmaps {
            shrink.use()
            shrink.bind("frame", from.id)
            shrink.f("level", level.toFloat())
            shrink.draw()
        }
        small.read(pixels)
        for (i in to.fine.indices) to.fine[i] = (pixels.get(i * 4).toInt() and 255).toFloat()
        to.shrink()
    }

    private fun stabilize(strength: Int) {
        // Follow the camera at the center. Ease back to center during a pan.
        val gain = if (strength == 1) .76f else .91f
        val bound = if (strength == 1) .032f else .065f
        prevX = offsetX
        prevY = offsetY
        val x = if (trusted) camera.move[0] else 0f
        val y = if (trusted) camera.move[3] else 0f
        offsetX = ((offsetX + x) * gain).coerceIn(-bound, bound)
        offsetY = ((offsetY + y) * gain).coerceIn(-bound, bound)
    }

    fun between(a: Frame, b: Frame, phase: Float): Int {
        if (phase <= .012f) return a.id
        if (phase >= .988f) return b.id
        if (!trusted) return if (phase < .5f) a.id else b.id
        val m = camera.move
        temp.target()
        with(warp) {
            use()
            bind("prevFrame", a.id)
            bind("nextFrame", b.id, 1)
            xy("pixel", 1f / w, 1f / h)
            vec("moveX", m[0], m[1], m[2])
            vec("moveY", m[3], m[4], m[5])
            f("t", phase)
            draw()
        }
        return temp.id
    }
}
