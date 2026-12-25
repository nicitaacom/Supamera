package com.nicitaacom.supamera.photo

import com.nicitaacom.supamera.STOCK
import java.util.Random
import kotlin.math.roundToInt
import org.junit.Assert.*
import org.junit.Test

class PhotoCleanerTest {
    private fun rows(w: Int, h: Int, noise: Float, light: Float): IntArray {
        val random = Random(3)
        return IntArray(w * h) {
            fun v() =
                ((light + random.nextGaussian().toFloat() * noise) * 1023)
                    .roundToInt()
                    .coerceIn(0, 1023)
            v() or (v() shl 10) or (v() shl 20)
        }
    }

    @Test
    fun measuresNoise() {
        val meter = NoiseMeter()
        meter.add(rows(1600, 18, .02f, .3f), 1600, 18)
        // Three independent colors average to about two thirds of their noise.
        assertEquals(.0133f, meter.result().brightness, .0015f)
    }

    @Test
    fun ignoresBlackAreas() {
        val meter = NoiseMeter()
        repeat(4) { meter.add(rows(1600, 18, 0f, 0f), 1600, 18) }
        meter.add(rows(1600, 18, .02f, .3f), 1600, 18)
        assertTrue(meter.result().brightness > .01f)
    }

    @Test
    fun takesMoreExposuresInTheDark() {
        assertEquals(listOf(1, 4, 6, 9), listOf(100, 400, 800, 3200).map(Shot::exposuresFor))
        assertTrue(PhotoCleaner.noiseLimit(100) < PhotoCleaner.noiseLimit(3200) / 5)
    }

    @Test
    fun smallPhotosKeepTheirShape() {
        assertEquals("1920x1440", PhotoSize(8160, 6120).within(PhotoSize.SMALL).toString())
        assertEquals(PhotoSize(1440, 1920), PhotoSize(2448, 3264).within(PhotoSize.SMALL))
        assertEquals(PhotoSize(800, 600), PhotoSize(800, 600).within(PhotoSize.SMALL))
        assertEquals(PhotoSize(8160, 6120), PhotoSize(8160, 6120).within(Int.MAX_VALUE))
    }

    @Test
    fun nightIsCleanedButKeepsItsOwnLight() {
        val night = STOCK.first { it.night }
        assertEquals(Treatment(clean = true, color = false), Treatment(true, night))
        assertEquals(Treatment(clean = true, color = false), Treatment(false, night))
        assertEquals(Treatment(clean = true, color = true), Treatment(true, STOCK.first()))
        assertEquals(Treatment(clean = false, color = false), Treatment(false, STOCK.first()))
    }
}
