package com.nicitaacom.supamera

import android.app.Instrumentation
import android.graphics.PointF
import android.graphics.Rect
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import java.util.concurrent.FutureTask

// Propagate assertions back to the test thread so private recordings are always cleaned up.
fun Instrumentation.cameraUi(block: () -> Unit) {
    val task = FutureTask(block)
    runOnMainSync(task)
    task.get()
}

// Use the full input path. Calling the target view directly hides overlap and hit-test bugs.
fun Instrumentation.cameraTap(
    a: MainActivity,
    label: String? = null,
    twice: Boolean = false,
    fractionX: Float = .5f,
    fractionY: Float = .5f,
): PointF {
    val bounds = Rect()
    cameraUi {
        check(a.hasWindowFocus()) { "Camera test window is not focused" }
        val view =
            if (label == null) a.finder
            else {
                val matches = arrayListOf<View>()
                (a.finder.parent as View).findViewsWithText(
                    matches,
                    label,
                    View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION,
                )
                matches.singleOrNull { it.contentDescription == label && it.isClickable }
                    ?: error("No unique camera control for $label")
            }
        check(view.isShown && view.width > 0 && view.height > 0)
        val offset = IntArray(2)
        view.getLocationOnScreen(offset)
        bounds.set(offset[0], offset[1], offset[0] + view.width, offset[1] + view.height)
    }
    val point =
        PointF(bounds.left + bounds.width() * fractionX, bounds.top + bounds.height() * fractionY)
    repeat(if (twice) 2 else 1) { tap ->
        if (tap != 0) Thread.sleep(90)
        val down = SystemClock.uptimeMillis()
        for (action in intArrayOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
            if (action == MotionEvent.ACTION_UP) Thread.sleep(42)
            val event =
                MotionEvent.obtain(
                    down,
                    SystemClock.uptimeMillis(),
                    action,
                    point.x + tap * 4f,
                    point.y,
                    0,
                )
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            try {
                sendPointerSync(event)
            } finally {
                event.recycle()
            }
        }
    }
    // View.post can defer the click until the following UI frame.
    Thread.sleep(60)
    waitForIdleSync()
    return point
}
