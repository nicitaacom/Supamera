package com.nicitaacom.supamera

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.util.LruCache
import android.view.View
import kotlin.math.*
import kotlin.random.Random

val Context.calendarTheme: Season
    get() = (this as? MainActivity)?.decoration ?: season()

enum class Trim {
    TOP,
    DECK,
    RAIL,
    HEADING,
    FIELD,
    PLATE,
    SHUTTER,
    FILM,
    CONTROL,
    THUMB,
}

private data class Artwork(
    val theme: Season,
    val part: Trim,
    val variant: Int,
    val w: Int,
    val h: Int,
    val density: Float,
)

// Decorations belong to Android controls, never to the camera or encoder surfaces.
// Cache small transparent rasters by dimensions. There are no seasonal frame callbacks.
private val artCache =
    object : LruCache<Artwork, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: Artwork, value: Bitmap) = value.allocationByteCount
    }

private class TrimDrawable(
    private val theme: Season,
    private val part: Trim,
    private val variant: Int,
    private val density: Float,
) : Drawable() {
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var art: Bitmap? = null

    override fun getIntrinsicWidth() = if (part == Trim.THUMB) (density * 23).roundToInt() else -1

    override fun getIntrinsicHeight() = intrinsicWidth

    override fun onBoundsChange(bounds: Rect) {
        if (bounds.isEmpty) return
        val key = Artwork(theme, part, variant, bounds.width(), bounds.height(), density)
        art =
            artCache[key]
                ?: Bitmap.createBitmap(key.w, key.h, Bitmap.Config.ARGB_8888).also { bitmap ->
                    val canvas = Canvas(bitmap)
                    canvas.scale(density, density)
                    SeasonalPainter(canvas, key.w / density, key.h / density, variant)
                        .draw(theme, part)
                    artCache.put(key, bitmap)
                }
    }

    override fun draw(canvas: Canvas) {
        art?.let { canvas.drawBitmap(it, null, bounds, paint) }
    }

    override fun setAlpha(alpha: Int) {
        paint.alpha = alpha
    }

    override fun setColorFilter(filter: ColorFilter?) {
        paint.colorFilter = filter
    }

    @Deprecated("Deprecated in Android") override fun getOpacity() = PixelFormat.TRANSLUCENT
}

fun Context.trim(theme: Season, part: Trim, seed: Int = 0): Drawable? =
    if (theme == Season.STANDARD) null
    else TrimDrawable(theme, part, seed and 7, resources.displayMetrics.density)

fun View.decorate(theme: Season, part: Trim, seed: Int = 0) {
    val art = context.trim(theme, part, seed) ?: return
    foreground = foreground?.let { LayerDrawable(arrayOf(art, it)) } ?: art
}

internal data class SheetStyle(val fill: Int, val radius: Int, val edge: Int)

internal fun Season.sheetStyle() =
    when (this) {
        Season.STANDARD -> SheetStyle(PANEL, 24, 0x23ffffff)
        Season.NEW_YEAR -> SheetStyle(0xff102323.toInt(), 22, 0xff65899a.toInt())
        Season.HALLOWEEN -> SheetStyle(0xff21130e.toInt(), 17, 0xffdb752e.toInt())
    }

fun Season.surface() =
    when (this) {
        Season.STANDARD -> RAISED
        Season.NEW_YEAR -> 0xff1b3444.toInt()
        Season.HALLOWEEN -> 0xff402315.toInt()
    }

internal class SeasonalPainter(val c: Canvas, val w: Float, val h: Float, val seed: Int) {
    val p =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
    val rng = Random(471 + seed * 139)

    fun fill(color: Long) {
        p.style = Paint.Style.FILL
        p.color = color.toInt()
    }

    fun stroke(color: Long, weight: Float) {
        p.style = Paint.Style.STROKE
        p.strokeWidth = weight
        p.color = color.toInt()
    }

    fun line(x: Float, y: Float, a: Float, b: Float, color: Long, width: Float = 1f) {
        stroke(color, width)
        c.drawLine(x, y, a, b, p)
    }

    fun dot(x: Float, y: Float, r: Float, color: Long) {
        fill(color)
        c.drawCircle(x, y, r, p)
    }

    fun box(x: Float, y: Float, a: Float, b: Float, color: Long, r: Float = 0f) {
        fill(color)
        c.drawRoundRect(x, y, a, b, r, r, p)
    }

    fun shape(color: Long, vararg points: Float) {
        val path = Path()
        path.moveTo(points[0], points[1])
        for (i in 2 until points.size step 2) path.lineTo(points[i], points[i + 1])
        path.close()
        fill(color)
        c.drawPath(path, p)
    }

    fun halo(x: Float, y: Float, r: Float, color: Long) {
        fill(0xffffffff)
        p.shader =
            RadialGradient(
                x,
                y,
                r,
                color.toInt(),
                (color and 0xffffffL).toInt(),
                Shader.TileMode.CLAMP,
            )
        c.drawCircle(x, y, r, p)
        p.shader = null
    }

    fun gradient(top: Long, bottom: Long) {
        fill(0xffffffff)
        p.shader = LinearGradient(0f, 0f, 0f, h, top.toInt(), bottom.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, p)
        p.shader = null
    }

    fun draw(theme: Season, part: Trim) {
        val winter = theme == Season.NEW_YEAR
        when (part) {
            Trim.DECK,
            Trim.RAIL,
            Trim.HEADING -> scene(theme, part)
            Trim.TOP -> if (winter) garland() else vines()
            Trim.SHUTTER -> if (winter) snowShutter()
            Trim.THUMB -> {
                val r = min(w, h) * .47f
                dot(w * .5f, h * .5f, r, if (winter) 0xffcbecf3 else 0xffffac58)
                if (winter) flake(w * .5f, h * .5f, r * .69f, 0xff235066)
                else pumpkin(w * .5f, h * .55f, r * .75f)
            }
            else -> if (winter) ice(part) else crypt(part)
        }
    }

    fun flake(x: Float, y: Float, r: Float, color: Long) {
        c.save()
        c.translate(x, y)
        repeat(6) {
            line(0f, 0f, 0f, -r, color, max(.55f, r * .15f))
            line(0f, -r * .55f, r * .29f, -r * .78f, color, max(.43f, r * .12f))
            line(0f, -r * .55f, -r * .29f, -r * .78f, color, max(.43f, r * .12f))
            c.rotate(60f)
        }
        c.restore()
    }

    private fun snowShutter() {
        c.save()
        val outline = Path().apply { addRoundRect(0f, 0f, w, h, 12f, 12f, Path.Direction.CW) }
        c.clipPath(outline)
        val drift =
            Path().apply {
                moveTo(0f, h)
                lineTo(0f, h - 9f)
                cubicTo(w * .25f, h + 1f, w * .53f, h - 7f, w * .69f, h - 4f)
                quadTo(w * .87f, h - 2f, w, h - 11f)
                lineTo(w, h)
                close()
            }
        fill(0xffd4ecfa)
        c.drawPath(drift, p)
        line(1f, 0f, w - 1f, 0f, 0xffc2e7fb, 4f)
        flake(w - 12f, 10f, 6f, 0xff73b3d3)
        flake(11f, h - 9f, 4.5f, 0xff85c4e6)
        dot(19f, h - 6f, 1.15f, 0xffabe0f5)
        dot(w - 21f, 7f, 1.3f, 0xffa4d5ef)
        c.restore()
    }

    private fun ice(part: Trim) {
        val tile = part == Trim.FILM
        val field = part == Trim.FIELD
        val inset = if (tile) 3f else 1f
        val r = if (tile) 8f else if (part == Trim.CONTROL) min(h, w) * .29f else 11f
        val rim = RectF(inset, inset, w - inset, h - inset)
        stroke(0x9ca4ddeb, .8f)
        c.drawRoundRect(rim, r, r, p)
        val start = inset + r * .66f
        // Leave film names and compact controls clear. Each tile collects
        // a different amount of frost near a single corner.
        if (tile && seed % 3 == 0) return
        val end =
            if (tile || part == Trim.CONTROL || part == Trim.PLATE && w <= 106)
                min(w - start, start + 13f + (seed % 4) * 4)
            else w - start
        if (end <= start) return
        val cap = Path().apply { moveTo(start - 2f, inset + 1f) }
        var x = start - 2f
        while (x < end) {
            val next = min(x + 3 + rng.nextFloat() * 8, end)
            cap.quadTo((x + next) * .5f, inset - 2.1f, next, inset + rng.nextFloat() * .8f)
            x = next
        }
        while (x > start) {
            val next = max(start, x - 2 - rng.nextFloat() * 8)
            cap.quadTo(
                (x + next) * .5f,
                inset + 2 + rng.nextFloat() * 3.2f,
                next,
                inset + 1 + rng.nextFloat() * 1.5f,
            )
            x = next
        }
        cap.close()
        fill(0xecdfedf2)
        c.drawPath(cap, p)
        repeat((w / 28).toInt().coerceIn(2, 8)) {
            val at = start + (end - start) * rng.nextFloat()
            val depth = inset + 3 + rng.nextFloat() * (if (field) 6f else 4f)
            shape(0xb78dd2ee, at - 1.6f, inset + 1, at + 1.6f, inset + 1, at - .25f, depth)
            line(at - .7f, inset + 1, at - .3f, depth - 1, 0xeeeeffff, .65f)
        }
        if (tile || part == Trim.CONTROL || part == Trim.PLATE && w <= 106) return
        // Thin crystals in the unoccupied corner of larger controls.
        c.save()
        if (seed % 2 == 1) {
            c.translate(w, 0f)
            c.scale(-1f, 1f)
        }
        c.translate(inset + 3f, h - inset - 4f)
        repeat(4) {
            val length = 4f + rng.nextFloat() * (if (tile) 6 else 9)
            val a = it * .39f + .17f
            val dx = cos(a)
            val dy = -sin(a)
            line(0f, 0f, dx * length, dy * length, 0xadd0eefc, .7f)
            for (j in 2..4) {
                val u = length * j / 6f
                line(
                    dx * u,
                    dy * u,
                    dx * (u + 1) + dy * 1.6f,
                    dy * (u + 1) - dx * 1.6f,
                    0x91abedff,
                    .55f,
                )
            }
        }
        c.restore()
        if (field && w > 125) scarf(w - 33, 2f)
    }

    private fun crypt(part: Trim) {
        val s = if (part == Trim.FILM) 3f else 1f
        val path =
            Path().apply {
                moveTo(s + 9f, s + 1)
                lineTo(w * .37f, s + 2)
                lineTo(w * .5f, s)
                lineTo(w - s - 8, s + 1)
                lineTo(w - s - 2, s + 8)
                lineTo(w - s, h - s - 10)
                lineTo(w - s - 7, h - s - 1)
                lineTo(w * .56f, h - s - 2)
                lineTo(w * .53f, h - s)
                lineTo(s + 8, h - s - 1)
                lineTo(s, h - s - 7)
                lineTo(s + 2, s + 8)
                close()
            }
        stroke(0xff1d0e08, 3f)
        c.drawPath(path, p)
        stroke(0xffe77a25, 1.3f)
        c.drawPath(path, p)
        line(s + 9, s + 1, w * .36f, s + 2, 0xffffc478, 1.25f)
        line(w - s - 12, h - s - 1, w - s - 7, h - s - 1, 0xffffad4e, 1.6f)
        web(s + 4, s + 3, if (part == Trim.FILM) 12f else 17f)
        if (part == Trim.FIELD && w > 125) pumpkin(w - 19, h * .53f, 10f)
    }
}
