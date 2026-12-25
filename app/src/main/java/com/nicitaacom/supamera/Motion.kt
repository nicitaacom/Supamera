package com.nicitaacom.supamera

import android.content.Context

class Motion(context: Context, private val w: Int, private val h: Int) {
    private val warp = context.shader("interpolate")
    private val reader = LumaReader(context, w, h, 480)
    private val camera = CameraMotion(reader.w, reader.h)
    private var before = LumaPicture(reader.w, reader.h)
    private var after = LumaPicture(reader.w, reader.h)
    private var known: Frame? = null
    private var knownEdits = 0
    private var trusted = false
    private val temp = Frame(w, h)

    /** The moment [between] really shows. Without a trusted movement it steps between exposures. */
    fun phase(t: Float) = if (trusted) t else if (t < .5f) 0f else 1f

    fun estimate(a: Frame, b: Frame) {
        if (known === a && knownEdits == a.edits) {
            val spare = before
            before = after
            after = spare
        } else reader.read(a, before)
        reader.read(b, after)
        known = b
        knownEdits = b.edits
        trusted = camera.estimate(before, after)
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
