package com.nicitaacom.supamera

import org.junit.Assert.*
import org.junit.Test

class PhotoGestureTest {
    private fun gesture(from: Float, to: Float, dy: Float = 0f): Pair<Int, Boolean>? {
        val touch = PhotoGesture(from, 0f, width = 400, slop = 8, swipeDistance = 48)
        var result: Pair<Int, Boolean>? = null
        touch.move(to, dy)
        touch.finish { step, animate -> result = step to animate }
        return result
    }

    @Test
    fun onlyEdgeTapsChangePhotosInstantly() {
        assertEquals(1 to false, gesture(390f, 387f, 4f))
        assertEquals(-1 to false, gesture(10f, 10f))
        assertNull(gesture(200f, 200f))
    }

    @Test
    fun swipeDirectionWinsOverStartingEdge() {
        assertEquals(1 to true, gesture(10f, 160f, 20f))
        assertEquals(-1 to true, gesture(390f, 230f))
        assertEquals(1 to true, gesture(200f, 250f))
    }

    @Test
    fun tracksTheFingerBeforeCommittingInEitherDirection() {
        val touch = PhotoGesture(200f, 0f, width = 400, slop = 8, swipeDistance = 48)
        touch.move(204f, 0f)
        assertEquals(0f, touch.offset, .01f)
        touch.move(226f, 0f)
        assertEquals(26f, touch.offset, .01f)
        assertFalse(touch.committed)
        touch.move(130f, 2f)
        assertEquals(-70f, touch.offset, .01f)
        assertFalse(touch.committed)
        touch.move(120f, 2f)
        assertTrue(touch.committed)
        assertTrue(touch.finish { step, animate ->
            assertEquals(-1, step)
            assertTrue(animate)
        })
    }

    @Test
    fun ignoresShortVerticalAndReturningDrags() {
        assertNull(gesture(390f, 360f))
        assertNull(gesture(10f, 90f, 120f))
        val touch = PhotoGesture(10f, 0f, width = 400, slop = 8, swipeDistance = 48)
        touch.move(180f, 0f)
        touch.move(10f, 0f)
        touch.finish { _, _ -> fail("Drag ended on the starting edge") }
    }
}
