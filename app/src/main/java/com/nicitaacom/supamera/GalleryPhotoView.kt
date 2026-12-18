package com.nicitaacom.supamera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PointF
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.ImageView
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/** One finger on a photo that fits the screen. A drag can never turn back into a tap. */
internal class PhotoGesture(
    private val startX: Float,
    private val startY: Float,
    width: Int,
    private val slop: Int,
    private val swipeDistance: Int,
) {
    private val edge =
        when {
            startX < width * .2f -> -1
            startX > width * .8f -> 1
            else -> 0
        }
    val atEdge get() = edge != 0
    private var moved = false
    // Let a quick flick finish on release, or advance during a longer drag.
    private val commitDistance = min(width * .2f, 2f * swipeDistance)
    var offset = 0f
        private set

    fun move(x: Float, y: Float) {
        val dx = x - startX
        val dy = y - startY
        if (hypot(dx, dy) > slop) moved = true
        offset = if (moved && abs(dx) > abs(dy) * 1.5f) dx else 0f
    }

    val committed get() = offset != 0f && abs(offset) >= commitDistance

    fun finish(navigate: (Int, Boolean) -> Unit): Boolean {
        when {
            !moved && atEdge -> navigate(edge, false)
            committed || abs(offset) >= swipeDistance -> navigate(if (offset > 0) 1 else -1, true)
            else -> return false
        }
        return true
    }
}

internal class GalleryPhotoView(context: Context) : ImageView(context) {
    var navigate: ((step: Int, animate: Boolean) -> Unit)? = null
    var dragPhoto: ((distance: Float) -> Unit)? = null
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private val swipeDistance = context.dp(48)
    private var browse: PhotoGesture? = null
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
                        // Rapid edge taps should step through multiple photos.
                        if (browse?.atEdge == true || drawable == null) return false
                        doubleTap = PointF(e.x, e.y)
                        return true
                    }
                },
            )
            .apply { setIsLongpressEnabled(false) }

    init {
        scaleType = ScaleType.MATRIX
    }

    fun showPhoto(title: String, bitmap: Bitmap?) {
        contentDescription = title
        zoom = 1f
        centerX = .5f
        centerY = .5f
        setImageBitmap(bitmap)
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
        if (drawable == null && navigate == null) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN ->
                browse =
                    if (navigate != null && zoom == 1f)
                        PhotoGesture(e.x, e.y, width, slop, swipeDistance)
                    else null
            MotionEvent.ACTION_MOVE -> browse?.let { touch ->
                touch.move(e.x, e.y)
                dragPhoto?.invoke(touch.offset)
                if (touch.committed) {
                    // Finish once, even if the finger keeps moving before it lifts.
                    browse = null
                    navigate?.let { touch.finish(it) }
                }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL -> {
                if (browse != null) dragPhoto?.invoke(0f)
                browse = null
            }
        }
        // Apply simultaneous pan and zoom together so we only clamp to the edges once.
        gestures.onTouchEvent(e)
        if (drawable != null && e.pointerCount == 2) {
            // Track short pinches below the system scale detector's minimum span.
            val dx = e.getX(1) - e.x
            val dy = e.getY(1) - e.y
            val distance = hypot(dx, dy).coerceAtLeast(minSpan)
            if (e.actionMasked == MotionEvent.ACTION_MOVE && span > 0f)
                zoomAt(e.x + dx / 2, e.y + dy / 2, zoom * (distance / span))
            span = distance
        } else span = 0f
        if (doubleTap != null) {
            browse = null
            return performClick()
        }
        if (drag.x != 0f || drag.y != 0f) position(drag.x, drag.y)
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            browse?.let { touch ->
                touch.move(e.x, e.y)
                navigate?.let { if (!touch.finish(it)) dragPhoto?.invoke(0f) }
            }
            browse = null
        }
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
