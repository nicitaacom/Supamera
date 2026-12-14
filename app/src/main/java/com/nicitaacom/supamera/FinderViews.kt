package com.nicitaacom.supamera

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.view.*
import android.view.animation.LinearInterpolator
import kotlin.math.*

class StockTile(ctx: Context, val stock: Look, val accent: Int) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    private companion object {
        val palette =
            listOf(
                    "90a3b0/E5D6BF/334151",
                    "1D7671/FFD69F/13323E",
                    "A74728/F9C66D/451F22",
                    "B26069/FFD5BE/512636",
                    "5F4B89/FF9846/401D41",
                    "516283/FFB897/242534",
                    "236673/E5CA90/423634",
                    "233F6E/EF9490/202039",
                    "AC8162/F8E4B7/604942",
                    "103D53/FF6146/121C38",
                    "216462/DEEDBF/203C32",
                    "593495/FA89B6/302148",
                    "9D4D27/F6CB76/362020",
                    "33676A/D2BE86/523D30",
                    "154966/ECAF66/0E313B",
                    "686C75/EEEEED/1A1B1E",
                )
                .map { row -> row.split("/").map { it.color() } }
        val daylight = STOCK.filterNot { it.night }.map { it.name }
        val moonlight = listOf("060E26", "3B5E92", "08162F").map { it.color() }
        val face = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private val index =
        daylight.indexOf(stock.name).let {
            if (it < 0) abs(stock.name.hashCode() % palette.size) else it
        }
    private val colors = if (stock.night) moonlight else palette[index]
    private val bounds = RectF()
    private val clip = Path()
    private val layers = Array(3) { Path() }
    private lateinit var sky: LinearGradient
    private val title =
        stock.name
            .replace("Vision ", "")
            .replace("Portra 400", "Portra")
            .replace("Fuji 400H", "Fuji")
            .take(11)

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        val w = width.toFloat()
        val h = height.toFloat()
        val d = resources.displayMetrics.density
        bounds.set(3 * d, 3 * d, w - 3 * d, h - 3 * d)
        clip.rewind()
        clip.addRoundRect(bounds, 9 * d, 9 * d, Path.Direction.CW)
        sky = LinearGradient(0f, 0f, 0f, h * .63f, colors[0], colors[1], Shader.TileMode.CLAMP)
        for (j in layers.indices) {
            val path = layers[j]
            path.rewind()
            path.moveTo(0f, h)
            for (i in 0..18) {
                val y =
                    h *
                        (.41f +
                            j * .106f +
                            .08f * sin(i * .36f + j * 2 + index) +
                            .03f * cos(i * 1.6f + index))
                path.lineTo(i * w / 18, y)
            }
            path.lineTo(w, h)
            path.close()
        }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val d = resources.displayMetrics.density
        val r = 9 * d
        c.save()
        c.clipPath(clip)
        p.alpha = 255
        p.shader = sky
        c.drawRect(bounds, p)
        p.shader = null
        p.color = 0xeaffedcb.toInt()
        if (stock.night) {
            c.drawCircle(w * .7f, h * .32f, h * .103f, p)
            p.shader = sky
            c.drawCircle(w * .745f, h * .28f, h * .09f, p)
            p.shader = null
            p.color = 0xffdceeff.toInt()
            c.drawCircle(w * .28f, h * .29f, d, p)
            c.drawCircle(w * .46f, h * .22f, d * .72f, p)
            c.drawCircle(w * .54f, h * .36f, d * .68f, p)
        } else c.drawCircle(w * (.28f + .09f * (index % 6)), h * .38f, h * .115f, p)
        p.color = colors[2]
        for (j in layers.indices) {
            p.alpha = 90 + 80 * j
            c.drawPath(layers[j], p)
        }
        p.color = 0x62101216
        c.drawRect(0f, h * .63f, w, h, p)
        p.color = 0xa8ffffff.toInt()
        for (i in 0..5) c.drawRoundRect(
            w * (i + 1) / 7 - 1.6f * d,
            6 * d,
            w * (i + 1) / 7 + 1.6f * d,
            7.6f * d,
            .5f * d,
            .5f * d,
            p,
        )
        p.color = WHITE
        p.typeface = face
        p.textAlign = Paint.Align.CENTER
        p.textSize = 10.6f * d
        p.textSize *= min(1f, (w - 12 * d) / p.measureText(title))
        c.drawText(title, w / 2, h - 7 * d, p)
        c.restore()
        if (isSelected) {
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.8f * d
            p.color = accent
            c.drawRoundRect(d, d, w - d, h - d, r + d, r + d, p)
            p.style = Paint.Style.FILL
        }
    }
}

class FinderOverlay(ctx: Context) : View(ctx) {
    var grid = false
    var horizon = false
    var histogram = false
    var bins = IntArray(64)
    var tilt = 0f
    var accent = WHITE
    var focusX = -1f
    var focusY = -1f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iris = ShutterIris()
    private val shutter =
        ValueAnimator.ofFloat(0f, 1f).apply {
            duration = ShutterIris.DURATION_MS
            interpolator = LinearInterpolator()
            addUpdateListener { invalidate() }
        }

    fun snap() {
        stopShutter()
        if (ValueAnimator.areAnimatorsEnabled()) shutter.start()
    }

    fun stopShutter() {
        if (shutter.isStarted) shutter.end()
    }

    override fun onDetachedFromWindow() {
        stopShutter()
        super.onDetachedFromWindow()
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val d = resources.displayMetrics.density
        p.style = Paint.Style.STROKE
        p.strokeWidth = .65f * d
        p.color = 0x80ffffff.toInt()
        if (grid)
            for (i in 1..2) {
                c.drawLine(i * w / 3, 0f, i * w / 3, h, p)
                c.drawLine(0f, i * h / 3, w, i * h / 3, p)
            }
        if (horizon) {
            c.save()
            c.translate(w / 2, h / 2)
            p.strokeWidth = 1.4f * d
            p.color = WHITE
            c.drawLine(-54 * d, 0f, -34 * d, 0f, p)
            c.drawLine(34 * d, 0f, 54 * d, 0f, p)
            c.rotate(tilt)
            p.color = if (abs(tilt) < 1.5f) 0xff62ffa6.toInt() else accent
            c.drawLine(-28 * d, 0f, 28 * d, 0f, p)
            c.restore()
        }
        if (histogram) {
            val x = d * 12
            val y = if (w > h) h * .38f else h * .24f
            p.style = Paint.Style.FILL
            p.color = SHADE
            c.drawRoundRect(x, y, x + 98 * d, y + 47 * d, 7 * d, 7 * d, p)
            val max = max(bins.maxOrNull() ?: 1, 1)
            p.color = WHITE
            bins.forEachIndexed { i, n ->
                val u = x + (4 + i * 1.4f) * d
                c.drawRect(
                    u,
                    y + (43 - 39 * sqrt(n.toFloat() / max)) * d,
                    u + 1.35f * d,
                    y + 43 * d,
                    p,
                )
            }
        }
        if (focusX >= 0) {
            c.save()
            c.translate(focusX, focusY)
            p.color = accent
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1.7f * d
            repeat(4) {
                c.drawLine(-27 * d, -27 * d, -13 * d, -27 * d, p)
                c.drawLine(-27 * d, -27 * d, -27 * d, -13 * d, p)
                c.rotate(90f)
            }
            c.restore()
        }
        if (shutter.isRunning) iris.draw(c, w, h, d, accent, shutter.animatedFraction)
    }
}

class ZoomRail(ctx: Context, val maximum: Float, val change: (Float) -> Unit) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var zoom = 1f
    var accent = WHITE

    override fun onDraw(c: Canvas) {
        val x = width * .5f
        val d = resources.displayMetrics.density
        val y = height - 14 * d - (height - 28 * d) * ln(zoom) / ln(maximum)
        p.color = 0x99ffffff.toInt()
        p.strokeWidth = d
        p.setShadowLayer(2f, 0f, 0f, Color.BLACK)
        c.drawLine(x, 14 * d, x, height - 14 * d, p)
        for (i in 0..16) {
            val len = if (i % 4 == 0) 4 * d else 2 * d
            val yy = 14 * d + (height - 28 * d) * i / 16
            c.drawLine(x - len, yy, x + len, yy, p)
        }
        p.clearShadowLayer()
        p.color = SHADE
        c.drawRoundRect(2 * d, y - 11 * d, width - 2 * d, y + 11 * d, 14 * d, 14 * d, p)
        p.color = accent
        p.textSize = 11 * d
        p.textAlign = Paint.Align.CENTER
        p.typeface = Typeface.DEFAULT_BOLD
        c.drawText("%.1f×".format(zoom), x, y + 4 * d, p)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) performClick()
        if (
            e.actionMasked == MotionEvent.ACTION_MOVE || e.actionMasked == MotionEvent.ACTION_DOWN
        ) {
            val d = resources.displayMetrics.density
            val z = maximum.pow(((height - 14 * d - e.y) / (height - 28 * d)).coerceIn(0f, 1f))
            change(z)
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }
}
