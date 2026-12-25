package com.nicitaacom.supamera

import android.graphics.*
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.os.SystemClock
import android.test.InstrumentationTestCase
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.*

@Suppress("DEPRECATION")
class AiCameraPhoneTest : InstrumentationTestCase() {
    private val ctx
        get() = instrumentation.targetContext

    private fun report(s: String) =
        instrumentation.sendStatus(0, Bundle().apply { putString("report", s) })

    // A dull landscape: grey sky, muted hills and a faded wall.
    private fun dullPicture(w: Int, h: Int): Bitmap {
        val picture = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val top = Color.rgb(120, 128, 136)
        val low = Color.rgb(96, 92, 88)
        paint.shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, low, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        paint.shader = null
        paint.color = Color.rgb(74, 86, 70)
        canvas.drawOval(-w * .2f, h * .6f, w * .8f, h * 1.4f, paint)
        paint.color = Color.rgb(118, 84, 72)
        canvas.drawRect(w * .6f, h * .45f, w * .85f, h * .8f, paint)
        return picture
    }

    private fun spread(b: Bitmap): Double {
        val values =
            List(32 * 32) {
                val x = (it % 32 * 2 + 1) * b.width / 64
                val y = (it / 32 * 2 + 1) * b.height / 64
                val p = b.getPixel(x, y)
                .2126 * Color.red(p) + .7152 * Color.green(p) + .0722 * Color.blue(p)
            }
        val mean = values.average()
        return sqrt(values.sumOf { (it - mean).pow(2) } / values.size)
    }

    private fun parts(color: Int) = listOf(Color.red(color), Color.green(color), Color.blue(color))

    fun testPhotoColors() {
        val input = dullPicture(3072, 4080)
        try {
            val start = SystemClock.elapsedRealtime()
            val table = AiColor.forPhoto(ctx, input)
            val chosen = SystemClock.elapsedRealtime()
            val out = enhancePhoto(ctx, input, table)
            val done = SystemClock.elapsedRealtime()
            report("3072 x 4080: model ${chosen - start} ms, filter ${done - chosen} ms")
            report("Contrast %.1f -> %.1f".format(spread(input), spread(out)))
            assertTrue(spread(out) > spread(input))
            // The GPU must read the table with red, green and blue in the right order.
            for ((x, y) in listOf(2200 to 2500, 1000 to 3600, 1500 to 300)) {
                val at = parts(input.getPixel(x, y)).map { (it * 32 / 255f).roundToInt() }
                val cell = ((at[2] * 33 + at[1]) * 33 + at[0]) * 3
                parts(out.getPixel(x, y)).forEachIndexed { i, v ->
                    assertEquals((table[cell + i].toInt() and 255).toFloat(), v.toFloat(), 14f)
                }
            }
            out.recycle()
        } finally {
            input.recycle()
        }
    }

    fun testVideoColors() {
        val source = File.createTempFile("ai-in-", ".mp4", ctx.filesDir)
        val result = File.createTempFile("ai-out-", ".mp4", ctx.filesDir)
        try {
            syntheticClip(source, rate = 30, seconds = 3)
            val table = checkNotNull(AiColor.forVideo(ctx, source, 0, 3_000_000))
            assertEquals(33 * 33 * 33 * 3, table.size)
            val format = Format(1080, 60)
            val rate = Codec.HEVC.limit(format, 20_000_000)
            fun corner(ai: Boolean): Int {
                val grade = Grade(STOCK[0], false, false)
                val start = SystemClock.elapsedRealtime()
                Movie(ctx)
                    .render(source, result, Export(format, Codec.HEVC, rate, grade, aiColor = ai))
                report("3 s clip, AI $ai: ${SystemClock.elapsedRealtime() - start} ms")
                val media = MediaMetadataRetriever()
                try {
                    media.setDataSource(result.path)
                    return media.getFrameAtTime(1_000_000)!!.getPixel(40, 40)
                } finally {
                    media.release()
                }
            }
            val before = parts(corner(false))
            val after = parts(corner(true))
            report("Background $before -> $after")
            assertTrue(before.zip(after).sumOf { (a, b) -> abs(a - b) } > 12)
        } finally {
            source.delete()
            result.delete()
        }
    }

    /** Optional: copy JPEG samples to the private files folder "scenes" to see their looks. */
    fun testSampleScenes() {
        val samples = File(ctx.filesDir, "scenes").listFiles() ?: return
        val eye = SceneEye()
        try {
            for (sample in samples.sorted()) {
                val picture = BitmapFactory.decodeFile(sample.path)
                report("${sample.name}: ${eye.see(picture).get(20, TimeUnit.SECONDS)}")
                picture.recycle()
            }
        } finally {
            eye.close()
        }
    }

    fun testSceneModelRunsOffline() {
        val eye = SceneEye()
        val dark = Bitmap.createBitmap(270, 480, Bitmap.Config.ARGB_8888)
        dark.eraseColor(Color.rgb(9, 9, 12))
        val dull = dullPicture(270, 480)
        try {
            val start = SystemClock.elapsedRealtime()
            // A failed model also answers null, so ask about a scene that has an answer.
            assertEquals("Night", eye.see(dark).get(20, TimeUnit.SECONDS))
            val first = SystemClock.elapsedRealtime()
            val look = eye.see(dull).get(20, TimeUnit.SECONDS)
            val next = SystemClock.elapsedRealtime()
            report("Scene: first ${first - start} ms, next ${next - first} ms, look $look")
        } finally {
            eye.close()
            dark.recycle()
            dull.recycle()
        }
    }
}
