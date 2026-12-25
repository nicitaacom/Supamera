package com.nicitaacom.supamera.photo

import android.graphics.*
import android.opengl.GLES30.glFinish
import android.os.Bundle
import android.os.SystemClock
import android.test.InstrumentationTestCase
import com.nicitaacom.supamera.Egl
import com.nicitaacom.supamera.Frame
import com.nicitaacom.supamera.shader
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.Random
import kotlin.math.*

@Suppress("DEPRECATION")
class PhotoCleanerPhoneTest : InstrumentationTestCase() {
    private val ctx
        get() = instrumentation.targetContext

    private fun report(s: String) =
        instrumentation.sendStatus(0, Bundle().apply { putString("report", s) })

    // A dark wall with posters and thin lines. A hand can cover a corner of it.
    private fun room(dx: Float = 0f, dy: Float = 0f, hand: Boolean = false): Bitmap {
        val picture = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val random = Random(5)
        canvas.drawColor(Color.rgb(44, 58, 78))
        canvas.translate(dx, dy)
        repeat(60) {
            fun tone() = 20 + random.nextInt(55)
            paint.color = Color.rgb(tone(), tone(), tone())
            val x = random.nextInt(W).toFloat()
            val y = random.nextInt(H).toFloat()
            canvas.drawRect(x, y, x + 60 + random.nextInt(240), y + 60 + random.nextInt(240), paint)
        }
        paint.color = Color.rgb(14, 16, 22)
        paint.strokeWidth = 5f
        for (i in 1..6) canvas.drawLine(W * i / 7f, 0f, W * (i - .5f) / 7f, H.toFloat(), paint)
        if (hand) {
            paint.color = Color.rgb(110, 84, 70)
            canvas.drawCircle(W * .75f, H * .75f, W * .12f, paint)
        }
        return picture
    }

    // Blotches of several sizes, like a small sensor in the dark.
    private fun Bitmap.withNoise(seed: Long): Bitmap {
        val random = Random(seed)
        val canvas = Canvas(this)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        fun v() = abs(random.nextGaussian() * 2.5).roundToInt()
        for (size in intArrayOf(2, 5, 9)) for (lighter in listOf(true, false)) {
            val w = width / size + 1
            val h = height / size + 1
            val spots =
                IntArray(w * h) {
                    if (lighter) Color.rgb(v(), v(), v()) else Color.argb(v() * 3, 0, 0, 0)
                }
            val layer = Bitmap.createBitmap(spots, w, h, Bitmap.Config.ARGB_8888)
            paint.xfermode =
                PorterDuffXfermode(if (lighter) PorterDuff.Mode.ADD else PorterDuff.Mode.SRC_OVER)
            canvas.drawBitmap(layer, null, Rect(0, 0, w * size, h * size), paint)
            layer.recycle()
        }
        return this
    }

    private fun Bitmap.compressed(): Bitmap {
        val bytes = ByteArrayOutputStream()
        compress(Bitmap.CompressFormat.JPEG, 97, bytes)
        recycle()
        return BitmapFactory.decodeByteArray(bytes.toByteArray(), 0, bytes.size())
    }

    // Average error. The artificial noise also darkens the picture and lowers its contrast evenly.
    // Averaging leaves that as it is, so take out the best matching brightness and contrast first.
    private fun error(a: Bitmap, b: Bitmap, area: Rect): Double {
        fun read(from: Bitmap) =
            IntArray(area.width() * area.height()).also {
                from.getPixels(it, 0, area.width(), area.left, area.top, area.width(), area.height())
            }
        val p = read(a)
        val q = read(b)
        val meanP = p.sumOf { Color.green(it) } / p.size.toDouble()
        val meanQ = q.sumOf { Color.green(it) } / q.size.toDouble()
        var both = 0.0
        var square = 0.0
        for (i in p.indices) {
            both += (Color.green(p[i]) - meanP) * (Color.green(q[i]) - meanQ)
            square += (Color.green(q[i]) - meanQ).pow(2)
        }
        val contrast = if (square > 0) both / square else 1.0
        var sum = 0.0
        for (i in p.indices)
            sum += (Color.green(p[i]) - meanP - contrast * (Color.green(q[i]) - meanQ)).pow(2)
        return sqrt(sum / p.size)
    }

    private fun clean(noisy: Bitmap, more: Sequence<Bitmap>): Bitmap {
        val start = SystemClock.elapsedRealtime()
        return PhotoCleaner(ctx).clean(noisy, more, 3200).also {
            report("Cleaned in ${SystemClock.elapsedRealtime() - start} ms")
        }
    }

    fun testDarkPhoto() {
        val truth = room()
        val noisy = room().withNoise(1)
        val more =
            (1..5).map { room(7f * it, -5f * it, hand = it > 2).withNoise(1L + it).compressed() }
        val single = clean(noisy, emptySequence())
        val merged = clean(noisy, more.asSequence())
        val wall = Rect(300, 300, 1500, 1500)
        val corner = Rect(1600, 2200, 2100, 2700)
        val before = error(noisy, truth, wall)
        val one = error(single, truth, wall)
        val six = error(merged, truth, wall)
        report("Noise %.2f, one exposure %.2f, six exposures %.2f".format(before, one, six))
        val cornerBefore = error(noisy, truth, corner)
        val cornerAfter = error(merged, truth, corner)
        report("Corner with a moving hand %.2f -> %.2f".format(cornerBefore, cornerAfter))
        assertTrue(one < before * .6)
        assertTrue(six < one)
        assertTrue(cornerAfter < cornerBefore)
        listOf(truth, noisy, single, merged).forEach { it.recycle() }
    }

    fun testLinesUpExposures() {
        val wall = room().withNoise(1)
        Egl(background = true).use {
            val merger = ExposureMerger(ctx, Frame(W, H).also { it.write(wall) }, .032f)
            for (i in 1..5) {
                val next = room(7f * i, -5f * i).withNoise(1L + i)
                assertTrue(merger.add(next))
                next.recycle()
                val x = merger.movement[0] * W
                val y = merger.movement[3] * H
                report("Moved %.2f %.2f, true %d %d".format(x, y, 7 * i, -5 * i))
                assertEquals(7f * i, x, 1f)
                assertEquals(-5f * i, y, 1f)
            }
        }
        wall.recycle()
    }

    // Cleans twelve frames in a row and returns the last one.
    private fun filmed(view: (Int) -> Bitmap): Bitmap {
        val pixels = ByteBuffer.allocateDirect(SIDE * SIDE * 4)
        var spent = 0L
        Egl(background = true).use {
            val cleaner = VideoCleaner(ctx, SIDE, SIDE)
            val fresh = Frame(SIDE, SIDE)
            var past = Frame(SIDE, SIDE, deep = true)
            var clean = Frame(SIDE, SIDE, deep = true)
            for (i in 0..11) {
                val picture = view(i)
                fresh.write(picture)
                picture.recycle()
                val start = SystemClock.elapsedRealtime()
                cleaner.clean(fresh, past.takeIf { i > 0 }, clean)
                glFinish()
                spent += SystemClock.elapsedRealtime() - start
                past = clean.also { clean = past }
            }
            val copy = ctx.shader("copy")
            fresh.target()
            copy.use()
            copy.bind("frame", past.id)
            copy.draw()
            fresh.read(pixels)
        }
        report("${spent / 12} ms a frame")
        return Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).also {
            it.copyPixelsFromBuffer(pixels)
        }
    }

    // A pan with a hand that enters later. The last frame has to match a scene without noise.
    fun testCleansVideo() {
        fun view(i: Int) =
            room(7f * i, -5f * i, hand = i > 7).let { Bitmap.createBitmap(it, 700, 1400, SIDE, SIDE) }
        val truth = view(11)
        val last = view(11).withNoise(12)
        val out = filmed { view(it).withNoise(it + 1L) }
        val wall = Rect(60, 60, 700, 1300)
        val hand = Rect(900, 700, 1420, 1380)
        val before = error(last, truth, wall)
        val after = error(out, truth, wall)
        report("Video noise %.2f -> %.2f".format(before, after))
        val handBefore = error(last, truth, hand)
        val handAfter = error(out, truth, hand)
        report("Around the hand %.2f -> %.2f".format(handBefore, handAfter))
        assertTrue(after < before * .6)
        assertTrue(handAfter < handBefore)
        listOf(truth, last, out).forEach { it.recycle() }
    }

    // Small light text on a dark page, filmed with a slow uneven pan and no noise at all.
    private fun page(i: Int, hand: Boolean = false): Bitmap {
        val page = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(page)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 26f }
        canvas.drawColor(Color.rgb(32, 32, 34))
        paint.color = Color.rgb(205, 205, 205)
        for (line in 0..45)
            canvas.drawText(
                "$line What was the primary reason your team decided to cancel the plan?",
                40 + 3.3f * i,
                60 + 30f * line - 1.6f * i,
                paint,
            )
        paint.color = Color.rgb(190, 140, 115)
        if (hand) canvas.drawCircle(SIDE * .6f + 14 * i, SIDE * .7f, 160f, paint)
        return page
    }

    // The camera shakes diagonally while the exposure lasts.
    private fun Bitmap.shaken(): Bitmap {
        val out = copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        for (step in 1..14) {
            paint.alpha = 255 / (step + 1)
            val side = if (step % 2 == 0) step / 2 else -(step + 1) / 2
            canvas.drawBitmap(this, side * 1.4f, side * 1f, paint)
        }
        recycle()
        return out
    }

    // The tap on stop smears the last frames. They keep the detail from before the tap.
    fun testHoldsDetailThroughAShake() {
        val (before, after) = shake(hand = false)
        assertTrue(after < before * .5)
    }

    // A large moving hand can hide how the camera moved. Then the frame has to stay as filmed.
    fun testShakeWithAMovingHand() {
        val (before, after) = shake(hand = true)
        assertTrue(after < before * 1.1)
    }

    // Unlike [error], this counts lost contrast, which is what a smear does to text.
    private fun difference(a: Bitmap, b: Bitmap, area: Rect, x: Int, y: Int): Double {
        val w = area.width()
        val p = IntArray(w * area.height())
        val q = IntArray(p.size)
        a.getPixels(p, 0, w, area.left + x, area.top + y, w, area.height())
        b.getPixels(q, 0, w, area.left, area.top, w, area.height())
        var sum = 0.0
        for (i in p.indices) sum += (Color.green(p[i]) - Color.green(q[i])).toDouble().pow(2)
        return sqrt(sum / p.size)
    }

    // Error of the last frame as filmed, then after cleaning.
    private fun shake(hand: Boolean): Pair<Double, Double> {
        val area = Rect(120, 60, 1300, 1300)
        val truth = page(11, hand)
        val smeared = page(11, hand).shaken()
        val out = filmed { if (it > 8) page(it, hand).shaken() else page(it, hand) }
        // Allow the text to be one pixel off. Nobody sees that, unlike a smear.
        fun gap(from: Bitmap) =
            (-1..1).minOf { x -> (-1..1).minOf { y -> difference(from, truth, area, x, y) } }
        val before = gap(smeared)
        val after = gap(out)
        report("Shaken text %.2f -> %.2f".format(before, after))
        listOf(truth, smeared, out).forEach { it.recycle() }
        return before to after
    }

    // A blur that stays is what the camera sees. Holding old detail for longer would freeze it.
    fun testLetsGoOfOldDetail() {
        val area = Rect(120, 60, 1000, 1300)
        val smeared = page(11).shaken()
        val out = filmed { if (it > 1) page(it).shaken() else page(it) }
        val blank = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val contrast = error(smeared, blank, area)
        val change = error(out, smeared, area)
        report("Lasting blur contrast %.1f, changed by %.2f".format(contrast, change))
        assertTrue(change < contrast * .3)
        listOf(smeared, out, blank).forEach { it.recycle() }
    }

    fun testKeepsVideoText() {
        val truth = page(11)
        val out = filmed { page(it) }
        val area = Rect(120, 60, 1000, 1300)
        val blank = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888)
        val contrast = error(truth, blank, area)
        val change = error(out, truth, area)
        report("Text contrast %.1f, changed by %.2f".format(contrast, change))
        assertTrue(change < contrast * .15)
        listOf(truth, out, blank).forEach { it.recycle() }
    }

    fun testDevelopsASmallPhoto() {
        val exposures =
            (0..5).map {
                val bytes = ByteArrayOutputStream()
                val picture = room(3f * it, -2f * it).withNoise(it + 1L)
                picture.compress(Bitmap.CompressFormat.JPEG, 97, bytes)
                picture.recycle()
                bytes.toByteArray()
            }
        val start = SystemClock.elapsedRealtime()
        val photo =
            PhotoDeveloper(ctx)
                .develop(Shot(exposures, null, 3200), Treatment(true, true), PhotoSize.SMALL)
        val time = SystemClock.elapsedRealtime() - start
        val bytes = ByteArrayOutputStream()
        photo.compress(Bitmap.CompressFormat.JPEG, 96, bytes)
        val kb = exposures[0].size / 1024
        report("${photo.width}x${photo.height} in $time ms, $kb KB -> ${bytes.size() / 1024} KB")
        assertEquals(1440, photo.width)
        assertEquals(1920, photo.height)
        photo.recycle()
    }

    fun testKeepsBrightDetail() {
        val random = Random(8)
        val dots =
            IntArray(1024 * 1024) {
                val v = 90 + random.nextInt(80)
                Color.rgb(v, v, v / 2)
            }
        val leaves = Bitmap.createBitmap(dots, 1024, 1024, Bitmap.Config.ARGB_8888)
        val out = PhotoCleaner(ctx).clean(leaves, iso = 100)
        val change = error(out, leaves, Rect(0, 0, 1024, 1024))
        report("Fine bright detail of 23 changed by %.2f".format(change))
        assertTrue(change < 2)
        leaves.recycle()
        out.recycle()
    }

    private companion object {
        const val SIDE = 1440
        const val W = 2448
        const val H = 3264
    }
}
