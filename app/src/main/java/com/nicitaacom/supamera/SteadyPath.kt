package com.nicitaacom.supamera

import kotlin.math.*

/**
 * Turns the shaky path of a finished recording into a smooth one. Knowing the whole take means a
 * step can be balanced before it lands, instead of chasing it afterwards.
 *
 * [times] holds one timestamp per exposure. [steps] holds how far the picture moved since the
 * previous exposure: right and down as fractions of the picture, then roll in radians.
 */
internal class SteadyPath(
    private val times: LongArray,
    steps: List<FloatArray>,
    w: Int,
    h: Int,
    strength: Int,
) {
    private val shaky = Array(3) { axis -> FloatArray(times.size) }
    private val smooth: Array<FloatArray>

    /** Visible part of the picture. A steady shot keeps all of it. */
    val crop: Float

    var dx = 0f
        private set

    var dy = 0f
        private set

    var roll = 0f
        private set

    init {
        require(times.size == steps.size)
        for (axis in 0..2) {
            var sum = 0f
            for (i in times.indices) {
                sum += steps[i][axis]
                shaky[axis][i] = sum
            }
        }
        val seconds = if (times.isEmpty()) 0f else (times.last() - times.first()) / 1e6f
        val rate = if (seconds > 0) (times.size - 1) / seconds else 30f
        // A step takes about half a second. Average over more than one.
        val radius = max(1, (rate * .15f).roundToInt())
        val free = shaky.map { path -> path.copyOf().also { repeat(12) { _ -> blur(it, radius) } } }
        val need = max(reach(shaky[0], free[0]), reach(shaky[1], free[1]))
        val tall = max(w, h).toFloat() / min(w, h)
        val lean = reach(shaky[2], free[2]) * tall / 2
        val limit = if (strength == 1) .05f else .10f
        val margin = if (need + lean < .004f) 0f else min(limit, (need + lean) * 1.1f + .004f)
        crop = 1 - 2 * margin
        if (margin == 0f) smooth = shaky
        else {
            val half = crop / 2
            // Leave at least half of the spare border for shifting.
            val tilt = margin * .5f / (half * tall)
            val turned = FloatArray(times.size) { tilt }
            tighten(free[2], shaky[2], turned, radius)
            fun room(ratio: Float) =
                FloatArray(times.size) {
                    val angle = abs(shaky[2][it] - free[2][it])
                    max(0f, .498f - half * (cos(angle) + sin(angle) * ratio))
                }
            tighten(free[0], shaky[0], room(h.toFloat() / w), radius)
            tighten(free[1], shaky[1], room(w.toFloat() / h), radius)
            smooth = free.toTypedArray()
        }
    }

    // The border needed for all but the wildest moments.
    private fun reach(path: FloatArray, goal: FloatArray): Float {
        if (path.isEmpty()) return 0f
        val gaps = FloatArray(path.size) { abs(path[it] - goal[it]) }
        gaps.sort()
        return gaps[(gaps.size - 1) * 98 / 100]
    }

    // Smooth repeatedly, but never leave the room the border offers.
    private fun tighten(goal: FloatArray, path: FloatArray, room: FloatArray, radius: Int) {
        repeat(60) {
            blur(goal, radius)
            for (i in goal.indices) goal[i] =
                goal[i].coerceIn(path[i] - room[i], path[i] + room[i])
        }
    }

    private fun blur(path: FloatArray, radius: Int) {
        val sums = DoubleArray(path.size + 1)
        for (i in path.indices) sums[i + 1] = sums[i] + path[i]
        for (i in path.indices) {
            val from = max(0, i - radius)
            val to = min(path.size, i + radius + 1)
            path[i] = ((sums[to] - sums[from]) / (to - from)).toFloat()
        }
    }

    private fun index(time: Long): Int {
        val i = times.binarySearch(time)
        return if (i >= 0) i else (-i - 2).coerceIn(0, times.size - 1)
    }

    /**
     * Set [dx], [dy] and [roll] for a picture between two exposures. [shown] is the camera position
     * the picture really has. [t] is the moment it appears, so the smooth path never stutters.
     */
    fun place(from: Long, to: Long, shown: Float, t: Float) {
        if (times.isEmpty()) return
        val a = index(from)
        val b = index(to)
        fun gap(axis: Int): Float {
            val real = shaky[axis][a] + (shaky[axis][b] - shaky[axis][a]) * shown
            return real - (smooth[axis][a] + (smooth[axis][b] - smooth[axis][a]) * t)
        }
        if (crop == 1f) return
        dx = gap(0)
        dy = gap(1)
        roll = gap(2)
    }
}
