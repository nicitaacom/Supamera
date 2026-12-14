package com.nicitaacom.supamera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PointF
import android.view.GestureDetector
import android.view.MotionEvent
import android.widget.ImageView
import kotlin.math.hypot
import kotlin.math.min

internal class GalleryPhotoView(context: Context) : ImageView(context) {
    private val transform = Matrix()
    private var zoom = 1f

    // Keep the same point in view across rotation and Original/Enhanced preview swaps.
    private var centerX = .5f
    private var centerY = .5f
    private val drag = PointF()
    private var doubleTap: PointF? = null
    private var span = 0f
    private val minSpan = context.dp(24).toFloat()

    private val gestures =
        GestureDetector(
                context,
                object : GestureDetector.SimpleOnGestureListener() {
                    override fun onDown(e: MotionEvent) = true

                    override fun onScroll(
                        start: MotionEvent?,
                        e: MotionEvent,
                        dx: Float,
                        dy: Float,
                    ): Boolean {
                        drag.set(dx, dy)
                        return true
                    }

                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        doubleTap = PointF(e.x, e.y)
                        return true
                    }
                },
            )
            .apply { setIsLongpressEnabled(false) }

    init {
        scaleType = ScaleType.MATRIX
    }

    override fun setImageBitmap(bm: Bitmap?) {
        super.setImageBitmap(bm)
        isClickable = bm != null
        position()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        position()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (drawable == null) return false
        // Apply simultaneous pan and zoom together so we only clamp to the edges once.
        gestures.onTouchEvent(e)
        if (e.pointerCount == 2) {
            // Track short pinches below the system scale detector's minimum span.
            val dx = e.getX(1) - e.x
            val dy = e.getY(1) - e.y
            val distance = hypot(dx, dy).coerceAtLeast(minSpan)
            if (e.actionMasked == MotionEvent.ACTION_MOVE && span > 0f)
                zoomAt(e.x + dx / 2, e.y + dy / 2, zoom * (distance / span))
            span = distance
        } else span = 0f
        if (doubleTap != null) return performClick()
        if (drag.x != 0f || drag.y != 0f) position(drag.x, drag.y)
        return true
    }

    override fun performClick(): Boolean {
        if (drawable == null) return false
        super.performClick()
        val tap = doubleTap
        doubleTap = null
        zoomAt(tap?.x ?: width / 2f, tap?.y ?: height / 2f, if (zoom > 1f) 1f else 2f)
        return true
    }

    private fun zoomAt(x: Float, y: Float, target: Float) {
        val next = target.coerceIn(1f, 6f)
        val ratio = next / zoom
        zoom = next
        position(
            drag.x * ratio + (x - width / 2f) * (ratio - 1),
            drag.y * ratio + (y - height / 2f) * (ratio - 1),
        )
    }

    private fun position(dx: Float = 0f, dy: Float = 0f) {
        drag.set(0f, 0f)
        val photo = drawable ?: return
        if (width == 0 || height == 0) return
        val w = photo.intrinsicWidth.toFloat()
        val h = photo.intrinsicHeight.toFloat()
        val scale = min(width / w, height / h) * zoom
        val scaledW = w * scale
        val scaledH = h * scale
        // Center any axis that fits. Otherwise stop when the photo edge reaches the view.
        val halfX = min(.5f, width / (2 * scaledW))
        val halfY = min(.5f, height / (2 * scaledH))
        centerX = (centerX + dx / scaledW).coerceIn(halfX, 1 - halfX)
        centerY = (centerY + dy / scaledH).coerceIn(halfY, 1 - halfY)
        transform.setScale(scale, scale)
        transform.postTranslate(width / 2f - centerX * scaledW, height / 2f - centerY * scaledH)
        imageMatrix = transform
    }
}
