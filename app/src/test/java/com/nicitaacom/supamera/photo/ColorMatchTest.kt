package com.nicitaacom.supamera.photo

import java.util.Random
import kotlin.math.abs
import org.junit.Assert.*
import org.junit.Test

class ColorMatchTest {
    private val random = Random(3)

    private fun colors(value: (Int) -> Float) =
        Colors(SIZE, SIZE, FloatArray(SIZE * SIZE * 3, value))

    /** Applies the weights of the nearest cell, as color_match.glsl does without blending. */
    private fun paint(weights: FloatArray, seen: Colors, pixel: Int, color: Int): Float {
        val (r, g, b) = List(3) { seen.values[pixel * 3 + it] }
        val light = ((.299f * r + .587f * g + .114f * b) * 1.25f).coerceIn(0f, .999f)
        val column = pixel % SIZE * ColorMatch.ACROSS / SIZE
        val row = pixel / SIZE * ColorMatch.DOWN / SIZE
        val level = (light * ColorMatch.LEVELS).toInt()
        val at = ((level * ColorMatch.DOWN + row) * ColorMatch.ACROSS + column) * 12 + color * 4
        return weights[at] * r + weights[at + 1] * g + weights[at + 2] * b + weights[at + 3]
    }

    @Test
    fun learnsWhiteBalanceAndContrast() {
        val seen = colors { .1f + .6f * random.nextFloat() }
        val wanted = colors { seen.values[it] * listOf(1.3f, .9f, 1.1f)[it % 3] - .05f }
        val weights = ColorMatch.fit(seen, wanted)
        var error = 0f
        for (p in 0 until SIZE * SIZE) for (c in 0..2)
            error += abs(paint(weights, seen, p, c) - wanted.values[p * 3 + c])
        assertTrue("${error / seen.values.size}", error / seen.values.size < .01f)
    }

    @Test
    fun ignoresPointsOutsideThePhoto() {
        val seen = colors { .1f + .6f * random.nextFloat() }
        val wanted = colors { if (it / 3 % SIZE < SIZE / 4) Float.NaN else seen.values[it] }
        val weights = ColorMatch.fit(seen, wanted)
        assertTrue(weights.all { it.isFinite() })
        for (c in 0..2) assertEquals(seen.values[c], paint(weights, seen, 0, c), .02f)
    }

    // An arm in front of a grey wall. The sensor sees colors much weaker than the photo shows them.
    @Test
    fun keepsTheColorOfSmallThings() {
        fun arm(pixel: Int) = pixel % SIZE in 30..41 && pixel / SIZE in 20..60
        val skin = listOf(.06f, 0f, -.04f)
        val grey = FloatArray(SIZE * SIZE) { .15f + .2f * random.nextFloat() }
        fun picture(strength: Float) = colors {
            val color = if (arm(it / 3)) skin[it % 3] * strength else 0f
            grey[it / 3] + color + random.nextGaussian().toFloat() * .003f
        }
        val seen = picture(.4f)
        val weights = ColorMatch.fit(seen, picture(1f))
        val pixels = (0 until SIZE * SIZE).filter(::arm)
        fun warmth(value: (Int, Int) -> Float) = pixels.map { value(it, 0) - value(it, 2) }.average()
        val warm = warmth { p, c -> paint(weights, seen, p, c) }
        assertTrue("$warm of .1", warm > .08)
    }

    // A dark line in a grey room: all colors nearly equal, with a little noise on top.
    @Test
    fun keepsNoiseSmallInShadows() {
        fun noise() = random.nextGaussian().toFloat() * .004f
        val grey = FloatArray(SIZE * SIZE) { .1f + .1f * random.nextFloat() }
        val seen = colors { grey[it / 3] + noise() }
        val wanted = colors { grey[it / 3] * .8f + noise() }
        val weights = ColorMatch.fit(seen, wanted)
        for (at in weights.indices step 4) {
            val strength = (0..2).sumOf { weights[at + it].toDouble() * weights[at + it] }
            assertTrue("$strength", strength < 1.5)
        }
    }

    private companion object {
        const val SIZE = 96
    }
}
