package com.nicitaacom.supamera.photo

import android.content.Context
import android.graphics.Bitmap
import com.nicitaacom.supamera.Frame

/**
 * Averages exposures of the same moment. Noise is random and fades, the scene stays. Each exposure
 * is lined up with [first], because a hand never holds the phone completely still.
 */
internal class ExposureMerger(ctx: Context, private val first: Frame, private val limit: Float) {
    private val w = first.w
    private val h = first.h
    private val blend = LinedUpBlend(ctx, w, h)
    private val still = blend.view().also { blend.look(first, it) }
    private val moved = blend.view()
    private val next = Frame(w, h)
    private var spare: Frame? = null
    private var count = 1

    var merged = first
        private set

    /** Where the last exposure moved, as fractions of the picture. All zero if it was left out. */
    var movement = FloatArray(6)
        private set

    /** False when the exposure does not line up. It would only blur the photo. */
    fun add(picture: Bitmap): Boolean {
        if (picture.width != w || picture.height != h) return false
        next.write(picture)
        blend.look(next, moved)
        val found = blend.movement(still, moved)
        movement = found ?: FloatArray(6)
        if (found == null) return false
        val into = spare ?: Frame(w, h, deep = true)
        blend.draw(into, merged, first, next, found, 1f / ++count, limit)
        spare = merged.takeIf { it !== first }
        merged = into
        return true
    }
}
