package com.nicitaacom.supamera

import kotlin.math.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class SteadyPathTest {
    private val rate = 30
    private val times = LongArray(rate * 12) { it * 1_000_000L / rate }

    private fun steps(position: (Float) -> FloatArray): List<FloatArray> {
        val places = times.map { position(it / 1e6f) }
        return places.indices.map { i ->
            FloatArray(3) { if (i == 0) 0f else places[i][it] - places[i - 1][it] }
        }
    }

    // What the viewer sees after the correction: the camera path minus the shift that hides it.
    private fun seen(path: SteadyPath, camera: (Float) -> Float, axis: Int) =
        times.map {
            path.place(it, it, 0f, 0f)
            camera(it / 1e6f) - camera(0f) - if (axis == 0) path.dx else path.dy
        }

    private fun wobble(values: List<Float>) =
        sqrt(values.drop(30).dropLast(30).windowed(3).map { (it[0] - 2 * it[1] + it[2]).pow(2) }.average())

    @Test
    fun walkingBecomesSmoothInsideTheBorder() {
        val rng = Random(4)
        val noise = FloatArray(times.size) { rng.nextFloat() * .004f }
        fun side(t: Float) = .05f * sin(2 * PI.toFloat() * t) + noise[(t * rate).roundToInt()]
        fun lift(t: Float) = .03f * sin(4 * PI.toFloat() * t) + .1f * t
        val path =
            SteadyPath(
                times,
                steps { floatArrayOf(side(it), lift(it), .03f * sin(2 * PI.toFloat() * it)) },
                1920,
                1080,
                2,
            )
        assertTrue(path.crop in .8f..<.95f)
        assertTrue(wobble(seen(path, ::side, 0)) < wobble(times.map { side(it / 1e6f) }) * .4)
        assertTrue(wobble(seen(path, ::lift, 1)) < wobble(times.map { lift(it / 1e6f) }) * .4)
        // Every corner of every frame must stay inside the recorded picture.
        for (t in times) {
            path.place(t, t, 0f, 0f)
            for (x in listOf(-.5f, .5f)) for (y in listOf(-.5f, .5f)) {
                val a = x * path.crop * 1920
                val b = y * path.crop * 1080
                val px = cos(path.roll) * a - sin(path.roll) * b
                val py = sin(path.roll) * a + cos(path.roll) * b
                assertTrue(abs(px / 1920 + path.dx) <= .5f)
                assertTrue(abs(py / 1080 + path.dy) <= .5f)
            }
        }
    }

    @Test
    fun stillShotKeepsTheWholePicture() {
        val path = SteadyPath(times, steps { FloatArray(3) }, 1920, 1080, 2)
        path.place(times[40], times[41], .5f, .5f)
        assertEquals(1f, path.crop, 0f)
        assertEquals(0f, path.dx, 0f)
        assertEquals(0f, path.roll, 0f)
    }

    @Test
    fun slowPanStaysAPan() {
        fun pan(t: Float) = .08f * t
        val path = SteadyPath(times, steps { floatArrayOf(pan(it), 0f, 0f) }, 1920, 1080, 2)
        val end = seen(path, ::pan, 0)
        assertEquals(pan(12f), end.last() - end.first(), .12f)
    }

    @Test
    fun emptyAndSingleFrameClipsAreSafe() {
        SteadyPath(LongArray(0), emptyList(), 1920, 1080, 2).place(0, 0, 0f, 0f)
        val one = SteadyPath(longArrayOf(5), listOf(FloatArray(3)), 1920, 1080, 2)
        one.place(5, 5, 1f, 1f)
        assertEquals(1f, one.crop, 0f)
    }
}
