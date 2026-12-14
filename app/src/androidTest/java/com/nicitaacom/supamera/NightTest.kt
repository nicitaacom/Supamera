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

    private fun preview(input: Bitmap, grade: Grade, before: Bitmap? = null): Bitmap {
        Egl().use {
            External(cameraInput = true).use { camera ->
                camera.st.setDefaultBufferSize(w, h)
                val surface = Surface(camera.st)
                try {
                    val film = Film(instrumentation.targetContext, true)
                    fun draw(bmp: Bitmap, destination: Frame, previous: Int) {
                        val canvas = surface.lockCanvas(null)
                        canvas.drawBitmap(bmp, 0f, 0f, null)
                        surface.unlockCanvasAndPost(canvas)
                        camera.acquire()
                        destination.target()
                        film.drawPreview(camera, w, h, grade, 0f, 0, false, previous = previous)
                    }
                    Frame(w, h).use { frame ->
                        if (before == null) draw(input, frame, 0)
                        else
                            Frame(w, h).use { history ->
                                draw(before, history, 0)
                                draw(input, frame, history.id)
                            }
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

    // A lamp with a soft falloff and a hard right edge. Each column has a
    // constant signal, fine grain and larger patches of correlated color noise.
    private fun falloff(seed: Int): Bitmap {
        val rng = Random(seed)
        val red = IntArray(w * h) { rng.nextInt(-11, 12) }
        val blue = IntArray(w * h) { rng.nextInt(-11, 12) }
        val coarse = IntArray(w * h) { rng.nextInt(-6, 7) }
        fun channel(x: Int) = x.coerceIn(0, 255)
        return Bitmap.createBitmap(
            IntArray(w * h) {
                val x = it % w
                val y = it / w
                val block = (y / 3) * w + (x / 3)
                val level =
                    when {
                        x >= 300 -> 24
                        x >= 284 -> 236
                        else -> 7 + x * x / 400
                    }
                val l = level + rng.nextInt(-15, 16) + coarse[(y / 2) * w + x / 2]
                Color.rgb(channel(l + red[block]), channel(l), channel(l + blue[block]))
            },
            w,
            h,
            Bitmap.Config.ARGB_8888,
        )
    }

    private data class Noise(val luma: Double, val chroma: Double) {
        override fun toString() = "%.2f/%.2f".format(luma, chroma)
    }

    private fun noise(image: Bitmap, band: IntRange): Noise {
        var energy = 0.0
        var color = 0.0
        for (x in band) {
            var sum = 0.0
            var u = 0.0
            var v = 0.0
            for (y in 0 until h) {
                val pixel = image.getPixel(x, y)
                val g = Color.green(pixel)
                val r = Color.red(pixel) - g
                val b = Color.blue(pixel) - g
                val value = g + .2126 * r + .0722 * b
                sum += value
                u += r
                v += b
                energy += value * value
                color += (r * r + b * b).toDouble()
            }
            energy -= sum * sum / h
            color -= (u * u + v * v) / h
        }
        return Noise(sqrt(energy / band.count() / h), sqrt(color / band.count() / h / 2))
    }

    fun testLampFalloff() {
        val input = falloff(7)
        val city = STOCK.single { it.name == "City" }
        val bands = listOf(30..94, 100..211, 214..270, 300..317)
        fun test(look: Look, denoise: Int, photo: Boolean = false): List<Noise> {
            val grade = Grade(look, true, true, denoise = denoise)
            val image =
                if (photo) renderPhoto(instrumentation.targetContext, input, grade)
                else preview(input, grade)
            val values = bands.map { noise(image, it) }
            instrumentation.sendStatus(
                0,
                Bundle().apply {
                    putString("report", "${look.name} NR $denoise grain ${look.grain} Y/C: $values")
                },
            )
            return values
        }
        val cityStock = test(city, 1)
        val cityClean = test(city.copy(grain = 0), 1)
        val fast = test(night, 1)
        val high = test(night, 2)
        val photo = test(night, 1, photo = true)
        for (values in listOf(fast, high, photo)) for (i in bands.indices) {
            val luma = minOf(cityStock[i].luma, cityClean[i].luma)
            val chroma = minOf(cityStock[i].chroma, cityClean[i].chroma)
            assertTrue(
                "Brightness noise at ${bands[i]}: ${values[i]} vs $luma",
                values[i].luma < .75 * luma,
            )
            assertTrue(
                "Color noise at ${bands[i]}: ${values[i]} vs $chroma",
                values[i].chroma < .85 * chroma,
            )
        }
    }

    fun testNightHistory() {
        val first = falloff(4).copy(Bitmap.Config.ARGB_8888, true)
        val second = falloff(9).copy(Bitmap.Config.ARGB_8888, true)
        for (y in 0 until h) for (x in 32..47) {
            first.setPixel(x, y, Color.WHITE)
            second.setPixel(x + 32, y, Color.WHITE)
        }
        val fast = Grade(night, true, true, denoise = 1)
        val still = preview(second, fast)
        val moving = preview(second, fast, first)
        val band = 90..175
        assertTrue(noise(moving, band).luma < .90 * noise(still, band).luma)
        for (y in 0 until h) for (x in 32..47) {
            assertEquals("Trail behind light", still.getPixel(x, y), moving.getPixel(x, y))
            assertEquals(
                "Dimmed moving light",
                still.getPixel(x + 32, y),
                moving.getPixel(x + 32, y),
            )
        }
        val off = fast.copy(denoise = 0)
        assertTrue(preview(second, off).sameAs(preview(second, off, first)))
    }

    fun testIsolatedSpecklesAndLines() {
        val source = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        source.eraseColor(Color.rgb(25, 25, 25))
        val grey = Color.rgb(68, 68, 68)
        source.setPixel(40, 64, grey)
        source.setPixel(80, 64, Color.WHITE)
        for (y in 0 until h) source.setPixel(120, y, grey)
        val photo =
            renderPhoto(
                instrumentation.targetContext,
                source,
                Grade(night, true, true, denoise = 1),
            )
        fun green(x: Int) = Color.green(photo.getPixel(x, 64))
        assertTrue(green(40) < green(10) + 16)
        assertTrue(green(80) > 230)
        assertTrue(green(120) > green(10) + 40)
        assertTrue(abs(green(119) - green(10)) < 3)
    }

    fun testVideoFalloff() {
        val ctx = instrumentation.targetContext
        val source = File.createTempFile("night-chart", ".mp4", ctx.cacheDir)
        val output = File.createTempFile("night-export", ".mp4", ctx.cacheDir)
        // A static section of wall under a lamp with fresh noise every frame
        // and a bright vertical line moving across a dark section of wall.
        val lamp by lazy {
            Program(
                """#version 300 es
            precision highp float;
            uniform float frame;
            out vec4 color;
            float rand(vec2 p) {
                vec3 a=fract(vec3(p,frame)*vec3(.1031,.1030,.0973));
                a+=dot(a,a.yzx+33.33);
                return fract((a.x+a.y)*a.z)-.5;
            }
            void main() {
                vec2 p=gl_FragCoord.xy;
                float l=18.+.00014*p.x*p.x;
                vec2 block=floor(p/3.);
                if(p.x<530.) l+=24.*rand(p)+14.*rand(block);
                vec3 c=vec3(l)+vec3(16.*rand(block+13.),0.,16.*rand(block-17.));
                if(p.x>=530.) c=vec3(32.);
                if(abs(p.x-(640.+frame*18.))<6.) c=vec3(245.);
                color=vec4(c/255.,1.);
            }"""
            )
        }
        fun flicker(look: Look): Double {
            val grade = Grade(look, true, true, denoise = 1)
            val job = Export(Format(720, 60), Codec.AVC, 8_000_000, grade)
            val result = Movie(ctx).render(source, output, job)
            assertEquals(60, result.frames)
            val reader = MediaMetadataRetriever()
            return try {
                reader.setDataSource(output.path)
                var previous: Bitmap? = null
                var energy = 0.0
                var count = 0
                // Compare native exposures, skipping the interpolated frames.
                for (i in 4..9) {
                    val frame = reader.getFrameAtIndex(2 * i)!!
                    val old = previous
                    if (old != null) {
                        for (y in 510 until 690 step 2) for (x in 90 until 500 step 2) {
                            val d =
                                Color.green(frame.getPixel(x, y)) - Color.green(old.getPixel(x, y))
                            energy += (d * d).toDouble()
                            count++
                        }
                        old.recycle()
                    }
                    val x = 640 + 18 * i
                    assertTrue(
                        "Moving line missing at $x",
                        Color.green(frame.getPixel(x, 360)) > 180,
                    )
                    assertTrue(
                        "Light left a trail at ${x-18}",
                        Color.green(frame.getPixel(x - 18, 360)) < 75,
                    )
                    previous = frame
                }
                previous?.recycle()
                sqrt(energy / count)
            } finally {
                reader.release()
            }
        }
        try {
            syntheticClip(source, rate = 30) { i ->
                lamp.use()
                lamp.f("frame", i.toFloat())
                lamp.draw()
            }
            val city = flicker(STOCK.single { it.name == "City" })
            val filtered = flicker(night)
            instrumentation.sendStatus(
                0,
                Bundle().apply {
                    putString(
                        "report",
                        "Decoded 60 fps lamp flicker, City %.2f and Night %.2f"
                            .format(city, filtered),
                    )
                },
            )
            assertTrue("Night flicker $filtered vs City $city", filtered < .8 * city)
        } finally {
            source.delete()
            output.delete()
        }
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
