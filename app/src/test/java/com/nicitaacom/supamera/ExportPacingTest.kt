package com.nicitaacom.supamera

import org.junit.Assert.*
import org.junit.Test

class ExportPacingTest {
    @Test
    fun onlyYieldsWhilePreviewIsBehind() {
        val pace = ExportPacing()
        var now = 1000L
        fun frames(count: Int, ms: Long) {
            repeat(count) {
                now += ms
                pace.presented(now, 90f)
            }
        }
        frames(30, 11)
        assertEquals(0L, pace.delayMs(now, now - 1))
        frames(26, 18)
        val limited = pace.delayMs(now, now - 2)
        assertTrue(limited in 1..24)
        assertEquals(0L, pace.delayMs(now, now - 30))
        frames(330, 11)
        assertEquals(0L, pace.delayMs(now, now - 2))
        frames(50, 22)
        assertTrue(pace.delayMs(now, now - 1) > 0)
        assertEquals(0L, pace.delayMs(now + 300, now + 299))
        pace.reset()
        assertEquals(0L, pace.delayMs(now, now - 1))
    }

    @Test
    fun respectsLowerDisplayRates() {
        val pace = ExportPacing()
        repeat(90) { pace.presented(1000L + it * 16, 60f) }
        assertEquals(0L, pace.delayMs(2430, 2429))
    }
}
