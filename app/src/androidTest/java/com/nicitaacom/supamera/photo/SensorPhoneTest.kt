package com.nicitaacom.supamera.photo

import android.graphics.*
import android.media.ImageReader
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.test.InstrumentationTestCase
import com.nicitaacom.supamera.*
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.Random
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit.SECONDS
import kotlin.math.*

/** Develops sensor data: an artificial scene with a known result, then both real cameras. */
@Suppress("DEPRECATION")
class SensorPhoneTest : InstrumentationTestCase(), CameraEngine.Listener {
    private val events = LinkedBlockingQueue<Any>()
    private val ctx
        get() = instrumentation.targetContext

    override fun ready(lens: Lens) {
        events.offer("ready")
    }

    override fun status(iso: Int, ns: Long) {}

    override fun error(reason: String) {
        events.offer("error $reason")
    }

    override fun warning(reason: String) = report("Warning $reason")

    override fun started(route: Route) {}

    override fun movie(file: File, route: Route) {}

    override fun photo(shot: Shot) {
        events.offer(shot)
    }

    private fun report(s: String) =
        instrumentation.sendStatus(0, Bundle().apply { putString("report", s) })

    // Posters with small text. Offsets are in sensor pixels.
    private fun scene(dx: Float = 0f, dy: Float = 0f): Bitmap {
        val picture = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val random = Random(5)
        canvas.drawColor(Color.rgb(70, 78, 92))
        canvas.translate(dx, dy)
        repeat(50) {
            fun tone() = 25 + random.nextInt(130)
            paint.color = Color.rgb(tone(), tone(), tone())
            val x = random.nextInt(W).toFloat()
            val y = random.nextInt(H).toFloat()
            canvas.drawRect(x, y, x + 60 + random.nextInt(240), y + 60 + random.nextInt(240), paint)
        }
        paint.textSize = 26f
        paint.color = Color.rgb(200, 196, 190)
        for (line in 0..30)
            canvas.drawText("$line Small text on a dark wall 0123456789", 90f, 200f + 34 * line, paint)
        return picture
    }

    /** What a sensor with a green tint, dark corners and noise would record of [scene]. */
    private fun mosaic(scene: Bitmap, seed: Long): ByteBuffer {
        val random = Random(seed)
        val pixels = IntArray(W * H).also { scene.getPixels(it, 0, W, 0, 0, W, H) }
        val linear = FloatArray(256) { (it / 255f).pow(2.2f) }
        val noise = FloatArray(1 shl 16) { random.nextGaussian().toFloat() }
        val data = ByteBuffer.allocateDirect(STRIDE * H)
        val four = IntArray(4)
        for (y in 0 until H) for (x in 0 until W step 4) {
            for (i in 0..3) {
                val p = pixels[y * W + x + i]
                val site = (x + i) % 2 + y % 2
                val v = linear[p shr (16 - site * 8) and 255]
                val far = hypot((x + i) / (W + 0f) - .5f, y / (H + 0f) - .5f)
                val light = v * TINT[site] * (1 - .8f * far * far) * 260
                val grain = noise[random.nextInt(1 shl 16)] * sqrt(6 + light * .5f)
                four[i] = (64 + light + grain).roundToInt().coerceIn(0, 1023)
            }
            for (i in 0..3) data.put((four[i] shr 2).toByte())
            data.put((0..3).sumOf { four[it] and 3 shl it * 2 }.toByte())
        }
        data.rewind()
        return data
    }

    private fun Bitmap.bytes(): ByteArray {
        val out = ByteArrayOutputStream()
        compress(Bitmap.CompressFormat.JPEG, 97, out)
        return out.toByteArray()
    }

    /** Root of the mean squared green error, and how much of the contrast of [truth] survived. */
    private fun compare(photo: Bitmap, truth: Bitmap, area: Rect): Pair<Double, Double> {
        fun read(from: Bitmap) =
            IntArray(area.width() * area.height()).also {
                from.getPixels(it, 0, area.width(), area.left, area.top, area.width(), area.height())
            }
        val p = read(photo).map { Color.green(it) }
        val q = read(truth).map { Color.green(it) }
        val a = p.average()
        val b = q.average()
        var both = 0.0
        var square = 0.0
        var error = 0.0
        for (i in p.indices) {
            both += (p[i] - a) * (q[i] - b)
            square += (q[i] - b).pow(2)
            error += (p[i] - q[i] + 0.0).pow(2)
        }
        return sqrt(error / p.size) to if (square > 0) both / square else 1.0
    }

    fun testArtificialScene() {
        val truth = scene()
        val layout = SensorLayout(PhotoSize(W, H), 64, 1023)
        // The back camera shrinks its sensor picture to about half, the front one to about 3/4.
        for (size in listOf(PhotoSize(964, 723), PhotoSize(1504, 1128), PhotoSize(W, H))) {
            val series = SensorSeries(layout, RectF(0f, 0f, 1f, 1f), 0)
            for (i in 0..5) {
                val view = scene(3.3f * i, -2.4f * i)
                series.add(mosaic(view, i + 1L), STRIDE)
                view.recycle()
            }
            val start = SystemClock.elapsedRealtime()
            val photo = series.use { SensorDeveloper(ctx).develop(truth, it, size) }
            val time = SystemClock.elapsedRealtime() - start
            val wanted = truth.scaledTo(size)
            val k = size.w / W.toFloat()
            fun part(l: Int, t: Int, r: Int, b: Int) =
                Rect((l * k).toInt(), (t * k).toInt(), (r * k).toInt(), (b * k).toInt())
            val text = compare(photo, wanted, part(90, 180, 560, 1200))
            val wall = compare(photo, wanted, part(900, 200, 1900, 1400))
            report(
                "$size in $time ms, text error %.1f contrast %.2f, wall error %.1f"
                    .format(text.first, text.second, wall.first)
            )
            val (noise, _) = measure("$size", photo)
            val (none, _) = measure("Without noise", wanted)
            assertTrue("Text is blurred or too sharp", text.second in .85..1.1)
            assertTrue(wall.first < 8)
            // Less than one step of 255. Part of it is dither on purpose, against color bands.
            assertTrue("Grain is left", (noise - none) * 255 < .7)
            photo.recycle()
        }
    }

    /** Zoomed in twice and held in every other direction. */
    fun testTurnedAndZoomed() {
        val layout = SensorLayout(PhotoSize(W, H), 64, 1023)
        val middle = RectF(.25f, .25f, .75f, .75f)
        val shots = List(3) { i ->
            val view = scene(3.3f * i, -2.4f * i)
            mosaic(view, i + 1L).also { view.recycle() }
        }
        val visible = Bitmap.createBitmap(scene(), W / 4, H / 4, W / 2, H / 2)
        for (turn in listOf(90, 180, 270)) {
            val upright = Matrix().apply { postRotate(turn.toFloat()) }
            val truth = Bitmap.createBitmap(visible, 0, 0, W / 2, H / 2, upright, true)
            val size = PhotoSize(truth.width, truth.height)
            val series = SensorSeries(layout, middle, turn)
            for (shot in shots) series.add(shot.duplicate(), STRIDE)
            val photo = series.use { SensorDeveloper(ctx).develop(truth, it, size) }
            val (error, contrast) = compare(photo, truth, Rect(40, 40, size.w - 40, size.h - 40))
            report("Turned by $turn: error %.1f, contrast %.2f".format(error, contrast))
            assertTrue(contrast > .85)
            assertTrue(error < 12)
            photo.recycle()
        }
    }

    fun testRearCamera() = capture(front = false)

    fun testFrontCamera() = capture(front = true)

    // Takes one photo with sensor data and one without. Only numbers leave this test.
    private fun capture(front: Boolean) {
        // The camera stalls unless somebody reads the live picture.
        val screen = ImageReader.newInstance(640, 480, PixelFormat.RGBA_8888, 3)
        screen.setOnImageAvailableListener(
            { it.acquireLatestImage()?.close() },
            Handler(Looper.getMainLooper()),
        )
        val textures = LinkedBlockingQueue<SurfaceTexture>()
        val preview =
            Preview(ctx, screen.surface, { textures.offer(it) }, { _, _ -> }, { error(it) })
        preview.size = android.util.Size(640, 480)
        preview.start()
        val engine = CameraEngine(ctx, Settings(ctx), this)
        val lens = engine.lenses.first { it.front == front }
        try {
            engine.open(lens, textures.poll(5, SECONDS)!!, Controls(video = false))
            assertEquals("ready", events.poll(8, SECONDS))
            Thread.sleep(1200)
            shoot(engine, "Sensor")
            engine.withoutSensorForTest()
            assertEquals("ready", events.poll(8, SECONDS))
            Thread.sleep(1200)
            shoot(engine, "JPEG")
        } finally {
            engine.close { preview.close() }
            engine.destroy()
            Thread.sleep(700)
            screen.close()
        }
    }

    // The engine works on its own thread only.
    private fun CameraEngine.withoutSensorForTest() {
        val field = CameraEngine::class.java.getDeclaredField("h").apply { isAccessible = true }
        (field.get(this) as Handler).post { doWithoutSensor() }
    }

    private fun shoot(engine: CameraEngine, name: String) {
        val start = SystemClock.elapsedRealtime()
        engine.take(90, merge = true)
        val shot = events.poll(9, SECONDS)
        assertTrue("$shot", shot is Shot)
        shot as Shot
        val taken = SystemClock.elapsedRealtime() - start
        val count = shot.sensor?.pictures?.size ?: 0
        report("$name: ${shot.exposures.size} photos, $count sensor pictures at ISO ${shot.iso} in $taken ms")
        val phone = decodePhoto(ImageDecoder.createSource(ByteBuffer.wrap(shot.exposures.first())))
        val size = PhotoSize(phone.width, phone.height).within(PhotoSize.SMALL)
        val (noise, color) = measure("Phone photo", phone.scaledTo(size))
        val sensor = shot.sensor
        val begin = SystemClock.elapsedRealtime()
        val photo =
            if (sensor != null) sensor.use { SensorDeveloper(ctx).develop(phone, it, size) }
            else PhotoDeveloper(ctx).develop(shot, Treatment(true, false), PhotoSize.SMALL)
        report("Developed ${photo.width}x${photo.height} in ${SystemClock.elapsedRealtime() - begin} ms")
        val (noiseLeft, colorLeft) = measure("$name result", photo)
        assertTrue("Noise grew", noiseLeft <= noise)
        assertTrue("Colors faded", colorLeft > color * .75 - 2)
        report("$name size ${photo.bytes().size / 1024} KB")
    }

    /** Reports detail, light, noise in calm areas and the strongest colors. Returns the last two. */
    private fun measure(name: String, photo: Bitmap): Pair<Float, Double> {
        Egl(background = true).use {
            val frame = Frame(photo.width, photo.height).also { it.write(photo) }
            val noise = NoiseMeter.measure(frame, ctx.shader("copy"))
            val w = photo.width
            val h = photo.height
            val p = IntArray(w * h).also { photo.getPixels(it, 0, w, 0, 0, w, h) }
            val blocks = ArrayList<Double>()
            var light = 0.0
            for (y in 0 until h - 16 step 16) for (x in 0 until w - 16 step 16) {
                var sum = 0.0
                for (j in 0..15) for (i in 0..15) {
                    val at = (y + j) * w + x + i
                    sum += abs(Color.green(p[at]) - Color.green(p[at + 1]))
                    light += Color.green(p[at])
                }
                blocks += sum / 256
            }
            blocks.sort()
            val busy = blocks[blocks.size * 98 / 100]
            // Average away the noise first. It would count as color.
            val tiny = photo.scaledTo(PhotoSize(w / 24, h / 24))
            val t = IntArray(tiny.width * tiny.height)
            tiny.getPixels(t, 0, tiny.width, 0, 0, tiny.width, tiny.height)
            val color = t.map { abs(Color.red(it) - Color.blue(it)) }.sorted().takeLast(t.size / 10)
            report(
                "$name: noise %.2f, color noise %.2f, busiest detail %.2f, light %.1f, strongest color %.1f"
                    .format(
                        noise.brightness * 255, noise.color * 255, busy,
                        light / blocks.size / 256, color.average(),
                    )
            )
            return noise.brightness to color.average()
        }
    }

    private companion object {
        const val W = 2048
        const val H = 1536
        const val STRIDE = W / 4 * 5
        val TINT = floatArrayOf(.5f, 1f, .65f)
    }
}
