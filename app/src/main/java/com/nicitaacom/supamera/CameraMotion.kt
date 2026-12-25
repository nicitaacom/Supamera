package com.nicitaacom.supamera

import kotlin.math.*

/** Brightness of one exposure at a reduced size, plus a copy at half that size. */
class LumaPicture(val w: Int, val h: Int) {
    val fine = FloatArray(w * h)
    val coarse = FloatArray((w / 2) * (h / 2))

    /** How much fine detail the picture holds. Drops when the camera shook during the exposure. */
    fun detail(): Float {
        var sum = 0.0
        for (y in 0 until h - 1) for (x in 0 until w - 1) {
            val i = y * w + x
            val across = fine[i + 1] - fine[i]
            val down = fine[i + w] - fine[i]
            sum += across * across + down * down
        }
        return (sum / ((w - 1) * (h - 1))).toFloat()
    }

    /** Blur away grain, which would otherwise pull the match toward a wrong position. */
    fun soften(times: Int) {
        val line = FloatArray(max(w, h))
        fun blur(start: Int, step: Int, count: Int) {
            for (i in 0 until count) line[i] = fine[start + i * step]
            for (i in 0 until count) {
                val sides = line[max(0, i - 1)] + line[min(count - 1, i + 1)]
                fine[start + i * step] = line[i] / 2 + sides / 4
            }
        }
        repeat(times) {
            for (y in 0 until h) blur(y * w, 1, w)
            for (x in 0 until w) blur(x, w, h)
        }
        shrink()
    }

    /** Blur until no more detail is left than in [other]. */
    fun softenLike(other: LumaPicture) {
        val goal = other.detail()
        var tries = 0
        while (detail() > goal && tries++ < 12) soften(times = 1)
    }

    fun shrink() {
        val cw = w / 2
        for (y in 0 until h / 2) for (x in 0 until cw) {
            val i = y * 2 * w + x * 2
            coarse[y * cw + x] = (fine[i] + fine[i + 1] + fine[i + w] + fine[i + w + 1]) / 4
        }
    }
}

/**
 * Finds one smooth camera movement between two exposures: shift, roll, zoom and skew. Small blocks of
 * repeated lettering or keys match their neighbors by mistake and tear the picture apart when each
 * block moves separately. The whole picture has a single good match.
 */
class CameraMotion(
    private val w: Int,
    private val h: Int,
    /** Brightness differences below this always count. Larger ones may be a passing subject. */
    private val trustedDifference: Float = 4f,
) {
    /** Horizontal, then vertical movement as fractions of the picture: center, across, down. */
    val move = FloatArray(6)
    /** Like [move], but kept when the match is too weak for drawing new frames. Zero if unknown. */
    val likely = FloatArray(6)
    private val reach = min(12, min(w, h) / 6)
    private val side = reach * 2 + 1
    private val costs = FloatArray(side * side)
    private val normal = Array(7) { DoubleArray(8) }
    private val row = DoubleArray(7)
    private var tolerance = 0f

    /** False when no single movement explains the change. Then only show real exposures. */
    fun estimate(a: LumaPicture, b: LumaPicture): Boolean {
        val cw = w / 2
        val ch = h / 2
        search(a.coarse, b.coarse, cw, ch)
        val best = FloatArray(6)
        var bestError = Float.MAX_VALUE
        repeat(4) {
            var cell = 0
            for (i in costs.indices) if (costs[i] < costs[cell]) cell = i
            val x = cell % side
            val y = cell / side
            for (j in max(0, y - 1)..min(side - 1, y + 1)) for (i in
                max(0, x - 1)..min(side - 1, x + 1)) costs[j * side + i] = Float.MAX_VALUE
            move.fill(0f)
            move[0] = (x - reach).toFloat() / cw
            move[3] = (y - reach).toFloat() / ch
            tolerance = 0f
            repeat(5) { step -> refine(a.coarse, b.coarse, cw, ch, step < 2) }
            val e = error(a.coarse, b.coarse, cw, ch)
            if (e < bestError) {
                bestError = e
                move.copyInto(best)
            }
        }
        best.copyInto(move)
        tolerance = 0f
        repeat(4) { refine(a.fine, b.fine, w, h, false) }
        val matched = error(a.fine, b.fine, w, h)
        val found = move.copyOf()
        move.fill(0f)
        val still = error(a.fine, b.fine, w, h)
        // Noise hides the benefit of a tiny shift, and a tiny shift is harmless.
        val tiny =
            abs(found[0]) + (abs(found[1]) + abs(found[2])) / 2 < 1f / w &&
                abs(found[3]) + (abs(found[4]) + abs(found[5])) / 2 < 1f / h
        // Blurred steps match less well. The direction still helps to hold the picture steady.
        if (matched <= still * .9f) found.copyInto(likely) else likely.fill(0f)
        val trusted = matched <= still * if (tiny) 1f else .6f
        if (trusted) found.copyInto(move)
        return trusted
    }

    // Compare whole-pixel shifts on the small picture. Keep every score, because the
    // next text row can look almost as good as the true position at this size.
    private fun search(a: FloatArray, b: FloatArray, w: Int, h: Int) {
        for (dy in -reach..reach) for (dx in -reach..reach) {
            var sum = 0f
            var count = 0
            for (y in max(0, -dy) until h - max(0, dy) step 2) {
                val from = y * w
                val to = (y + dy) * w + dx
                for (x in max(0, -dx) until w - max(0, dx) step 2) {
                    sum += abs(a[from + x] - b[to + x])
                    count++
                }
            }
            costs[(dy + reach) * side + dx + reach] =
                sum / count + .01f * sqrt((dx * dx + dy * dy).toFloat())
        }
    }

    // Visit a staggered quarter of the pixels. Pass the brightness difference, the
    // average slope of both pictures and the position relative to the center.
    private inline fun compare(
        a: FloatArray,
        b: FloatArray,
        w: Int,
        h: Int,
        visit: (diff: Float, gx: Float, gy: Float, u: Float, v: Float) -> Unit,
    ) {
        for (y in 1 until h - 1) {
            val v = (y + .5f) / h - .5f
            for (x in 1 + y * 2 % 5 until w - 1 step 4) {
                val u = (x + .5f) / w - .5f
                val dx = (move[0] + move[1] * u + move[2] * v) * w / 2
                val dy = (move[3] + move[4] * u + move[5] * v) * h / 2
                val ax = x - dx
                val ay = y - dy
                val bx = x + dx
                val by = y + dy
                if (
                    min(ax, bx) >= 1 &&
                        min(ay, by) >= 1 &&
                        max(ax, bx) < w - 2 &&
                        max(ay, by) < h - 2
                ) {
                    val p = (ay + .5f).toInt() * w + (ax + .5f).toInt()
                    val q = (by + .5f).toInt() * w + (bx + .5f).toInt()
                    visit(
                        sample(b, w, bx, by) - sample(a, w, ax, ay),
                        (a[p + 1] - a[p - 1] + b[q + 1] - b[q - 1]) / 4,
                        (a[p + w] - a[p - w] + b[q + w] - b[q - w]) / 4,
                        u,
                        v,
                    )
                }
            }
        }
    }

    private fun sample(p: FloatArray, w: Int, x: Float, y: Float): Float {
        val column = x.toInt()
        val line = y.toInt()
        val i = line * w + column
        val top = p[i] + (p[i + 1] - p[i]) * (x - column)
        val bottom = p[i + w] + (p[i + w + 1] - p[i + w]) * (x - column)
        return top + (bottom - top) * (y - line)
    }

    private fun error(a: FloatArray, b: FloatArray, w: Int, h: Int): Float {
        var sum = 0f
        var count = 0
        compare(a, b, w, h) { diff, _, _, _, _ ->
            sum += min(40f, abs(diff))
            count++
        }
        // At least half the picture has to overlap for the comparison to mean anything.
        return if (count > w * h / 8) sum / count else Float.MAX_VALUE
    }

    // One Gauss-Newton step. Pixels that disagree with the camera, such as a
    // passing hand, count for little. The last column absorbs flicker.
    private fun refine(a: FloatArray, b: FloatArray, w: Int, h: Int, shiftOnly: Boolean) {
        var square = 0f
        var total = 0f
        var count = 0
        if (tolerance == 0f) {
            compare(a, b, w, h) { diff, _, _, _, _ ->
                square += diff * diff
                total += abs(diff)
            }
            tolerance = max(trustedDifference, 2 * square / max(total, 1f))
            square = 0f
            total = 0f
        }
        val scale = tolerance
        for (line in normal) line.fill(0.0)
        compare(a, b, w, h) { diff, slopeX, slopeY, u, v ->
            square += diff * diff
            total += abs(diff)
            count++
            val r = diff / scale
            val falloff = 1 / (1 + r * r)
            val weight = (falloff * falloff).toDouble()
            val gx = slopeX * w
            val gy = slopeY * h
            row[0] = gx.toDouble()
            row[1] = (gx * u).toDouble()
            row[2] = (gx * v).toDouble()
            row[3] = gy.toDouble()
            row[4] = (gy * u).toDouble()
            row[5] = (gy * v).toDouble()
            row[6] = 1.0
            for (i in 0..6) {
                val k = row[i] * weight
                val line = normal[i]
                for (j in i..6) line[j] += k * row[j]
                line[7] += k * diff
            }
        }
        // Tighten the limit for the next step from this one's leftovers.
        tolerance = max(trustedDifference, 2 * square / max(total, 1f))
        if (count < 64) return
        for (i in 1..6) for (j in 0 until i) normal[i][j] = normal[j][i]
        // Resist the rotation that noise suggests on a blank wall.
        val stiff = if (shiftOnly) 1e7 else 10.0
        for (i in 0..5) normal[i][i] += count * if (i % 3 == 0) 1.0 else stiff
        normal[6][6] += count * 1e-5
        if (!solve()) return
        for (i in 0..5) move[i] -= normal[i][7].toFloat()
    }

    private fun solve(): Boolean {
        for (i in 0..6) {
            var pivot = i
            for (j in i + 1..6) if (abs(normal[j][i]) > abs(normal[pivot][i])) pivot = j
            val line = normal[pivot]
            normal[pivot] = normal[i]
            normal[i] = line
            if (abs(line[i]) < 1e-12) return false
            for (j in 0..6) {
                if (j == i) continue
                val k = normal[j][i] / line[i]
                for (c in i..7) normal[j][c] -= k * line[c]
            }
        }
        for (i in 0..6) normal[i][7] /= normal[i][i]
        return true
    }
}
