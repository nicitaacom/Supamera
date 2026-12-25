package com.nicitaacom.supamera

import kotlin.math.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class CameraMotionTest {
    private val w = 480
    private val h = 270

    // Rows of small blocks with even spacing look alike, as code on a screen does.
    private class Page(seed: Int) {
        private val random = Random(seed)
        private val cells = FloatArray(400 * 400) {
            if (random.nextFloat() < .55f) 60f + random.nextFloat() * 160f else 18f
        }

        fun at(x: Float, y: Float): Float {
            val row = floor(y / 8).toInt()
            val inside = y / 8 - row
            val edge = smooth(inside, .2f) * smooth(1 - inside, .4f)
            val column = floor(x / 4).toInt()
            val mix = x / 4 - column
            val ink = cell(column, row) * (1 - mix) + cell(column + 1, row) * mix
            return 18 + (ink - 18) * edge
        }

        private fun smooth(v: Float, end: Float) = (v / end).coerceIn(0f, 1f)

        private fun cell(x: Int, y: Int) = cells[(y + 200).mod(400) * 400 + (x + 200).mod(400)]
    }

    private fun picture(noise: Float, seed: Int, light: (Float, Float) -> Float): LumaPicture {
        val random = java.util.Random(seed.toLong())
        return LumaPicture(w, h).apply {
            for (y in 0 until h) for (x in 0 until w) {
                val v = light(x.toFloat(), y.toFloat()) + random.nextGaussian().toFloat() * noise
                fine[y * w + x] = v.coerceIn(0f, 255f).roundToInt().toFloat()
            }
            shrink()
        }
    }

    private fun check(x: Float, y: Float, roll: Float, noise: Float = 0f, hand: Boolean = false) {
        val page = Page(4)
        fun frame(t: Float) =
            picture(noise, 9 + t.toInt()) { px, py ->
                val u = px - w / 2f + .5f
                val v = py - h / 2f + .5f
                val c = cos(-roll * t)
                val s = sin(-roll * t)
                val inHand = hand && hypot(px - 150 - 25 * t, py - 120) < 45
                if (inHand) 130f else page.at(c * (u - x * t) - s * (v - y * t), s * (u - x * t) + c * (v - y * t))
            }
        val motion = CameraMotion(w, h)
        assertTrue("$x $y $roll", motion.estimate(frame(0f), frame(1f)))
        // Compare the movement at all corners in pixels of this small picture.
        for (u in listOf(-.45f, .45f)) for (v in listOf(-.45f, .45f)) {
            val m = motion.move
            val foundX = (m[0] + m[1] * u + m[2] * v) * w
            val foundY = (m[3] + m[4] * u + m[5] * v) * h
            assertEquals("x at $u $v", x - roll * v * h, foundX, .3f)
            assertEquals("y at $u $v", y + roll * u * w, foundY, .3f)
        }
    }

    @Test fun findsPanAcrossRepeatedRows() = check(2.3f, 1.2f, 0f)

    @Test fun findsPanLongerThanRowSpacing() = check(3.1f, 9.4f, 0f)

    @Test fun findsFastPan() = check(19f, 6f, 0f)

    @Test fun findsRoll() = check(1.5f, -1.2f, .01f)

    @Test fun findsPanInNoise() = check(4.2f, 2.4f, .003f, noise = 6f)

    @Test fun ignoresAMovingHand() = check(2.2f, 1.1f, 0f, hand = true)

    @Test
    fun rejectsUnrelatedPictures() {
        val a = Page(1)
        val b = Page(2)
        val motion = CameraMotion(w, h)
        assertFalse(motion.estimate(picture(0f, 1, a::at), picture(0f, 2, b::at)))
        assertTrue(motion.move.all { it == 0f })
    }

    @Test
    fun keepsABlankWallStill() {
        val motion = CameraMotion(w, h)
        motion.estimate(picture(5f, 1) { _, _ -> 40f }, picture(5f, 2) { _, _ -> 40f })
        assertTrue(motion.move.contentToString(), motion.move.all { abs(it) * w < 2f })
    }
}
