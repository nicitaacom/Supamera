package com.nicitaacom.supamera.photo

import kotlin.math.*

/** A small picture with three values per pixel, row by row. */
internal class Colors(val w: Int, val h: Int, val values: FloatArray)

/**
 * Learns how the phone turned sensor data into a photo: white balance, contrast, darker corners.
 * The picture is split into areas and brightness levels. Each gets twelve weights that mix red,
 * green, blue and a constant into the colors of the photo.
 */
internal object ColorMatch {
    const val ACROSS = 8
    const val DOWN = 8
    const val LEVELS = 12
    private const val CELLS = ACROSS * DOWN * LEVELS

    /** The brightness level from 0 to 1, the same as in color_match.glsl. */
    private fun level(r: Float, g: Float, b: Float) =
        min((.299f * r + .587f * g + .114f * b) * 1.25f, 1f)

    /**
     * Twelve weights for each cell: across, then down, then brightness. [seen] has the sensor
     * colors and [wanted] the photo at the same points. Points outside the photo hold a NaN.
     */
    fun fit(seen: Colors, wanted: Colors): FloatArray {
        val whole = Sums(1)
        val levels = Sums(LEVELS)
        val cells = Sums(CELLS)
        val point = FloatArray(4).also { it[3] = 1f }
        for (y in 0 until seen.h) for (x in 0 until seen.w) {
            val i = (y * seen.w + x) * 3
            if (wanted.values[i].isNaN()) continue
            for (c in 0..2) point[c] = seen.values[i + c]
            val l = level(point[0], point[1], point[2]) * LEVELS - .5f
            val u = (x + .5f) / seen.w * ACROSS - .5f
            val v = (y + .5f) / seen.h * DOWN - .5f
            whole.add(0, 1f, point, wanted.values, i)
            near(l, LEVELS) { level, a ->
                levels.add(level, a, point, wanted.values, i)
                near(v, DOWN) { row, b ->
                    near(u, ACROSS) { column, c ->
                        val cell = (level * DOWN + row) * ACROSS + column
                        cells.add(cell, a * b * c, point, wanted.values, i)
                    }
                }
            }
        }
        // An area without enough points leans on its brightness level, and that on the whole photo.
        val general = whole.solve(FloatArray(12) { if (it % 5 == 0) 1f else 0f }, 0, 1f)
        val byLevel = FloatArray(LEVELS * 12)
        for (level in 0 until LEVELS)
            levels.solve(general, level, 8f).copyInto(byLevel, level * 12)
        val result = FloatArray(CELLS * 12)
        for (cell in 0 until CELLS) {
            val level = cell / (ACROSS * DOWN)
            val usual = byLevel.copyOfRange(level * 12, level * 12 + 12)
            cells.solve(usual, cell, 4f).copyInto(result, cell * 12)
        }
        return result
    }

    private inline fun near(at: Float, size: Int, use: (Int, Float) -> Unit) {
        val low = floor(at).toInt()
        val part = at - low
        use(low.coerceIn(0, size - 1), 1 - part)
        use((low + 1).coerceIn(0, size - 1), part)
    }

    /** Least squares for many groups of points at once. */
    private class Sums(groups: Int) {
        private val square = DoubleArray(groups * 16)
        private val cross = DoubleArray(groups * 12)

        fun add(group: Int, weight: Float, point: FloatArray, wanted: FloatArray, at: Int) {
            for (a in 0..3) {
                val w = weight * point[a]
                for (b in 0..3) square[group * 16 + a * 4 + b] += (w * point[b]).toDouble()
                for (c in 0..2) cross[group * 12 + c * 4 + a] += (w * wanted[at + c]).toDouble()
            }
        }

        /** The weights of a [group]. [usual] counts as much as about [trust] points. */
        fun solve(usual: FloatArray, group: Int, trust: Float): FloatArray {
            // Red, green and blue rise and fall together in shadows. Free weights would then play
            // them off against each other and blow up noise. Too much force would wash out colors.
            val hold = doubleArrayOf(trust * .05, trust * .05, trust * .05, trust * .05)
            val result = FloatArray(12)
            for (c in 0..2) {
                val m = Array(4) { a -> DoubleArray(5) { b -> if (b < 4) square[group * 16 + a * 4 + b] else 0.0 } }
                for (a in 0..3) {
                    m[a][a] += hold[a]
                    m[a][4] = cross[group * 12 + c * 4 + a] + hold[a] * usual[c * 4 + a]
                }
                eliminate(m)
                for (a in 0..3) result[c * 4 + a] = m[a][4].toFloat()
            }
            return result
        }

        private fun eliminate(m: Array<DoubleArray>) {
            for (a in 0..3) {
                val best = (a..3).maxBy { abs(m[it][a]) }
                m[a] = m[best].also { m[best] = m[a] }
                val pivot = m[a][a]
                for (b in a..4) m[a][b] /= pivot
                for (row in 0..3) if (row != a) {
                    val part = m[row][a]
                    for (b in a..4) m[row][b] -= part * m[a][b]
                }
            }
        }
    }
}
