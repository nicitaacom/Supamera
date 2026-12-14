package com.nicitaacom.supamera

import android.content.Context
import android.graphics.*
import android.opengl.GLES30.*
import android.opengl.GLUtils
import android.view.View
import java.time.LocalDateTime
import kotlin.math.*

// Measure once per text change. Size is specified at a 1080-pixel short edge,
// so portrait, landscape, JPEG and video use the same relative type size.
class StampInk(private val style: StampStyle) {
    private val paint =
        Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            typeface =
                when (this@StampInk.style.font) {
                    "Serif" -> Typeface.SERIF
                    "Sans" -> Typeface.SANS_SERIF
                    "Bold" -> Typeface.DEFAULT_BOLD
                    "Condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
                    else -> Typeface.MONOSPACE
                }
            color = this@StampInk.style.color
            textAlign = Paint.Align.RIGHT
        }
    private var label = ""
    var width = 0
        private set

    var height = 0
        private set

    private var pad = 0f

    fun layout(value: String, shortEdge: Int, available: Int) {
        label = value
        paint.textSize = style.size.coerceIn(16, 84) * shortEdge / 1080f
        val span = paint.measureText(value) + paint.textSize * .5f
        if (span > available - 4) paint.textSize *= max(1, available - 4) / span
        pad = ceil(paint.textSize * .18f) + 1f
        width = ceil(paint.measureText(value) + 2 * pad).toInt().coerceAtLeast(1)
        height = ceil(paint.descent() - paint.ascent() + 2 * pad).toInt().coerceAtLeast(1)
        paint.setShadowLayer(
            max(1f, paint.textSize * .075f),
            0f,
            paint.textSize * .04f,
            if (Color.luminance(style.color) < .14f) 0xcaffffff.toInt() else 0xe0000000.toInt(),
        )
    }

    fun draw(canvas: Canvas, right: Int, bottom: Int) {
        canvas.drawText(label, right - pad, bottom - pad - paint.descent(), paint)
    }
}

fun stampMargin(shortEdge: Int) = max(2, (shortEdge * .025f).roundToInt())

fun CaptureStamp.printOn(bitmap: Bitmap) {
    val edge = min(bitmap.width, bitmap.height)
    val margin = stampMargin(edge)
    val ink = StampInk(style)
    ink.layout(textAt(0), edge, bitmap.width - 2 * margin)
    ink.draw(Canvas(bitmap), bitmap.width - margin, bitmap.height - margin)
}

// Only the small text area is blended after grading. The encoded frame may have
// a rotation hint. Its bottom right must be computed in playback coordinates.
class MovieStamp(private val stamp: CaptureStamp, val w: Int, val h: Int, private val angle: Int) {
    private val program =
        Program(
            """#version 300 es
precision highp float;
uniform sampler2D ink;
uniform float angle;
in vec2 uv;
out vec4 color;
void main(){
    vec2 p=vec2(uv.x,1.-uv.y);
    if(angle==90.) p=vec2(1.-p.y,p.x);
    else if(angle==180.) p=1.-p;
    else if(angle==270.) p=vec2(p.y,1.-p.x);
    color=texture(ink,p);
}"""
        )
    private val id = texture()
    private val ink = StampInk(stamp.style)
    private val edge = min(w, h)
    private val margin = stampMargin(edge)
    private val swap = angle % 180 != 0
    private var second = Long.MIN_VALUE
    private var label = ""
    private var raster: Bitmap? = null

    private fun update(positionMs: Long) {
        val now = stamp.wallMs(positionMs) / 1000L
        if (now == second) return
        second = now
        val value = stamp.textAt(positionMs)
        if (value == label) return
        label = value
        ink.layout(value, edge, (if (swap) h else w) - 2 * margin)
        val old = raster
        val reuse = old != null && old.width == ink.width && old.height == ink.height
        val image =
            if (reuse) checkNotNull(old)
            else {
                old?.recycle()
                Bitmap.createBitmap(ink.width, ink.height, Bitmap.Config.ARGB_8888).also {
                    raster = it
                }
            }
        image.eraseColor(Color.TRANSPARENT)
        ink.draw(Canvas(image), ink.width, ink.height)
        glActiveTexture(GL_TEXTURE0)
        glBindTexture(GL_TEXTURE_2D, id)
        if (reuse) GLUtils.texSubImage2D(GL_TEXTURE_2D, 0, 0, 0, image)
        else GLUtils.texImage2D(GL_TEXTURE_2D, 0, image, 0)
    }

    fun draw(positionMs: Long) {
        update(positionMs)
        val tw = if (swap) ink.height else ink.width
        val th = if (swap) ink.width else ink.height
        val x = if (angle == 0 || angle == 90) w - margin - tw else margin
        val y = if (angle == 90 || angle == 180) h - margin - th else margin
        glViewport(x, y, tw, th)
        glEnable(GL_BLEND)
        glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)
        program.use()
        program.bind("ink", id)
        program.f("angle", angle.toFloat())
        program.draw()
        glDisable(GL_BLEND)
        glViewport(0, 0, w, h)
    }
}

// A viewfinder clock never samples the camera. It updates at most once a second.
class StampView(ctx: Context, initial: StampStyle, private val reference: Int = 0) : View(ctx) {
    var style = initial
        set(value) {
            field = value
            ink = StampInk(value)
            refresh(force = true)
        }

    private var ink = StampInk(initial)
    private val tick = Runnable { refresh() }
    private var previous = ""

    private fun refresh(force: Boolean = false) {
        removeCallbacks(tick)
        if (!isShown || width == 0) return
        val now = System.currentTimeMillis()
        val value = style.text(LocalDateTime.now())
        if (force || previous != value) {
            ink.layout(value, if (reference > 0) reference else width, width)
            previous = value
            invalidate()
        }
        val period = if (style.pattern.contains("ss")) 1000L else 60_000L
        postDelayed(tick, period + 10 - now % period)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = refresh(force = true)

    override fun onVisibilityAggregated(visible: Boolean) {
        super.onVisibilityAggregated(visible)
        if (visible) refresh(force = true) else removeCallbacks(tick)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) = ink.draw(canvas, width, height)
}
