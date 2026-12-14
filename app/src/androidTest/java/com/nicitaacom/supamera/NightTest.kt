package com.nicitaacom.supamera

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.test.InstrumentationTestCase
import android.view.Surface
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.random.Random

@Suppress("DEPRECATION")
class NightTest : InstrumentationTestCase() {
    private val night = STOCK.single { it.night }
    private val w = 320
    private val h = 128

    fun testSavedLook() {
        val saved = night.copy(name = "After dark", intensity = 81)
        assertEquals(saved, saved.pack().look())
        val legacy = Look("Night", contrast = 12)
        assertEquals(legacy, legacy.pack().apply { remove(23) }.look())
    }

    fun testSavedVideo() {
        val ctx = instrumentation.targetContext
        val source = File.createTempFile("night-chart", ".mp4", ctx.cacheDir)
        val output = File.createTempFile("night-export", ".mp4", ctx.cacheDir)
        fun firstFrame(file: File): Bitmap {
            val reader = MediaMetadataRetriever()
            return try {
                reader.setDataSource(file.path)
                reader.getFrameAtIndex(0)!!
            } finally {
                reader.release()
            }
        }
        try {
            syntheticClip(source, rate = 30)
            val style = Grade(night, true, true, denoise = 1)
            val job = Export(Format(720, 60), Codec.AVC, 6_000_000, style)
            val task = RenderTask(source, job, Destination("test", "Night", "", false))
            val restored =
                try {
                    task.persist()
                    RenderTask.read(task.record).job
                } finally {
                    task.record.delete()
                }
            assertEquals(style, restored.grade)
            val result = Movie(ctx).render(source, output, restored)
            assertEquals(60, result.frames)
            val original = firstFrame(source)
            val photo = renderPhoto(ctx, original, style)
            val video = firstFrame(output)
            // Dark blue background and a moving yellow light. Allow for two YUV conversions.
            val before = Color.blue(original.getPixel(800, 360))
            val after = Color.blue(video.getPixel(800, 360))
            assertTrue("Dark blue patch $before → $after", after > before + 18)
            for (x in listOf(140, 800)) {
                for (shift in listOf(0, 8, 16)) {
                    val a = (photo.getPixel(x, 360) shr shift) and 255
                    val b = (video.getPixel(x, 360) shr shift) and 255
                    assertTrue("Photo and video at $x: $a vs $b", abs(a - b) <= 12)
                }
            }
        } finally {
            source.delete()
            output.delete()
        }
    }

    private fun chart(): Bitmap {
        val random = Random(42)
        fun grey(n: Int) = Color.rgb(n, n, n)
        val pixels =
            IntArray(w * h) {
                when (it % w) {
                    in 0..31 -> Color.BLACK
                    in 32..63 -> Color.rgb(6, 9, 5)
                    in 64..95 -> grey(16)
                    in 96..159 -> grey(32 + random.nextInt(-8, 9))
                    in 160..191 -> Color.rgb(75, 40, 25)
                    in 192..223 -> Color.rgb(26, 61, 225)
                    in 224..255 -> grey(224)
                    in 256..287 -> grey(245)
                    in 288..303 -> Color.WHITE
                    else -> grey(16)
                }
            }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun preview(input: Bitmap, grade: Grade): Bitmap {
        Egl().use {
            External(cameraInput = true).use { camera ->
                camera.st.setDefaultBufferSize(w, h)
                val surface = Surface(camera.st)
                try {
                    val canvas = surface.lockCanvas(null)
                    canvas.drawBitmap(input, 0f, 0f, null)
                    surface.unlockCanvasAndPost(canvas)
                    camera.acquire()
                    Frame(w, h).use { frame ->
                        frame.target()
                        Film(instrumentation.targetContext, true)
                            .drawPreview(camera, w, h, grade, 0f, 0, false)
                        val data = direct(w * h * 4)
                        frame.read(data)
                        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
                            copyPixelsFromBuffer(data)
                        }
                    }
                } finally {
                    surface.release()
                }
            }
        }
    }

    private fun patch(image: Bitmap): Pair<Double, Double> {
        val values = IntArray(56 * h) { Color.green(image.getPixel(100 + it % 56, it / 56)) }
        val mean = values.average()
        return mean to sqrt(values.sumOf { (it - mean) * (it - mean) } / values.size)
    }

    fun testShadowsAndLights() {
        val ctx = instrumentation.targetContext
        val input = chart()
        val grade = Grade(night, true, true, denoise = 1)
        val saved = renderPhoto(ctx, input, grade)
        val live = preview(input, grade)
        val (base, _) = patch(renderPhoto(ctx, input, grade.copy(look = Look())))
        val (_, noisy) = patch(renderPhoto(ctx, input, grade.copy(denoise = 0)))
        val (level, clean) = patch(saved)
        instrumentation.sendStatus(
            0,
            Bundle().apply {
                putString(
                    "report",
                    "Shadow level %.1f → %.1f, Night noise (Off → Fast) %.2f → %.2f"
                        .format(base, level, noisy, clean),
                )
            },
        )
        assertTrue(level > base + 14)
        assertTrue(clean < noisy * .65)
        assertEquals(level, patch(live).first, 2.0)
        fun green(x: Int) = Color.green(saved.getPixel(x, 64))
        assertEquals(0, green(16))
        assertTrue(green(48) in 9 until green(80))
        val shadow = saved.getPixel(48, 64)
        assertTrue(abs(Color.red(shadow) - green(48)) <= 2)
        assertTrue(abs(Color.blue(shadow) - green(48)) <= 2)
        assertTrue(green(80) > 16 && green(80) < level)
        assertTrue(green(240) < green(272) && green(272) < green(296))
        assertTrue(green(296) in 230..254)
        assertEquals(green(296), green(303))
        assertEquals(green(80), green(304))
        val skin = saved.getPixel(176, 64)
        assertTrue(Color.red(skin) > 75)
        assertTrue(abs(Color.red(skin) - 3 * Color.blue(skin)) <= 2)
        val neon = saved.getPixel(208, 64)
        assertTrue(Color.blue(neon) in 200..240)
        assertEquals(26.0 / 225, Color.red(neon).toDouble() / Color.blue(neon), .01)
        val off = renderPhoto(ctx, input, grade.copy(look = night.copy(intensity = 0)))
        for (x in listOf(16, 48, 80, 176, 208, 240, 272, 296, 303, 304)) {
            assertEquals(input.getPixel(x, 64), off.getPixel(x, 64))
            val pixel = live.getPixel(x, 64)
            for (shift in listOf(0, 8, 16)) {
                val a = (pixel shr shift) and 255
                val b = (saved.getPixel(x, 64) shr shift) and 255
                assertTrue("Preview mismatch at $x: $a vs $b", abs(a - b) <= 2)
            }
        }
    }
}
