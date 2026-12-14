package com.nicitaacom.supamera

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.test.InstrumentationTestCase
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.*

@Suppress("DEPRECATION")
class OrientationTest : InstrumentationTestCase() {
    private fun report(s: String) =
        instrumentation.sendStatus(0, Bundle().apply { putString("report", s) })

    private fun ui(f: () -> Unit) = instrumentation.runOnMainSync(f)

    private fun field(o: Any, name: String, clazz: Class<*> = o.javaClass): Any =
        clazz.getDeclaredField(name).apply { isAccessible = true }.get(o)!!

    private val orientations =
        listOf(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT to 0,
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE to 90,
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE to 270,
            ActivityInfo.SCREEN_ORIENTATION_REVERSE_PORTRAIT to 180,
        )

    // Compare normalized luminance inside the instrumentation process, never save bitmaps.
    private fun compare(preview: Bitmap, decoded: Bitmap): String {
        val n = 32
        fun luma(image: Bitmap, x: Int, y: Int): Double {
            val p =
                image.getPixel(
                    (2 * x + 1) * image.width / (2 * n),
                    (2 * y + 1) * image.height / (2 * n),
                )
            return .299 * Color.red(p) + .587 * Color.green(p) + .114 * Color.blue(p)
        }
        fun samples(image: Bitmap): DoubleArray {
            val a = DoubleArray(n * n) { luma(image, it % n, it / n) }
            val mean = a.average()
            val std = sqrt(a.sumOf { (it - mean).pow(2) } / a.size)
            if (std < 4) return doubleArrayOf()
            return DoubleArray(a.size) { (a[it] - mean) / std }
        }
        val a = samples(preview)
        val b = samples(decoded)
        if (a.isEmpty() || b.isEmpty()) return "low contrast"
        val corr =
            (0..3).map { turns ->
                a.indices.sumOf { i ->
                    var x = i % n
                    var y = i / n
                    repeat(turns) {
                        val old = x
                        x = n - y - 1
                        y = old
                    }
                    a[i] * b[y * n + x]
                } / a.size
            }
        return "best match ${90*corr.indexOf(corr.max())} deg, agreement ${"%.2f".format(corr.first())}"
    }

    fun testViewfinder() = checkAngles(false)

    fun testPrivateTakes() = checkAngles(true)

    private fun checkAngles(record: Boolean) {
        val ctx = instrumentation.targetContext
        Settings(ctx).apply {
            startup = "Video"
            height = 1080
            fps = 60
            speed = false
            look = STOCK.first()
        }
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, OrientationFixture::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as OrientationFixture
        fun expect(label: String) {
            assertEquals(label, a.events.poll(8, TimeUnit.SECONDS))
        }
        val target = File.createTempFile("upright-", ".mp4", ctx.cacheDir)
        try {
            expect("ready")
            val route = a.prefs.route(a.lens, true)
            for ((orientation, degrees) in orientations) {
                ui { a.requestedOrientation = orientation }
                Thread.sleep(950)
                val desired = (a.lens.angle + 360 - degrees) % 360
                ui {
                    val p = field(a, "preview", MainActivity::class.java) as Preview
                    val m = field(field(p, "source"), "matrix") as FloatArray
                    report(
                        "Screen ${a.displayDegrees} lens ${a.lens.angle} GL ${p.rotation} size ${p.size} normalized ${listOf(m[0],m[4],m[12],m[1],m[5],m[13])}"
                    )
                    assertEquals(degrees, a.displayDegrees)
                    assertEquals(desired, p.rotation)
                    assertTrue(m[0] > .9f && m[5] < -.9f && m[1] == 0f && m[4] == 0f)
                    val ratio = p.size.width.toDouble() / p.size.height
                    assertEquals(if (desired % 180 == 0) 16.0 / 9 else 9.0 / 16, ratio, .003)
                }
                if (!record) continue
                a.camera.start(route, a.lens.rotation(a.displayDegrees), false)
                expect("started")
                Thread.sleep(810)
                lateinit var screenshot: Bitmap
                ui { screenshot = checkNotNull(a.finder.getBitmap(256, 256)) }
                Thread.sleep(460)
                a.camera.stop()
                expect("saved")
                expect("ready")
                val input = checkNotNull(a.clip)
                val result =
                    Movie(ctx)
                        .render(
                            input,
                            target,
                            Export(route.plan.output, route.codec, route.bitrate, a.grade()),
                        )
                val meta = MediaMetadataRetriever()
                try {
                    meta.setDataSource(target.path)
                    val rotation =
                        meta.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    val image =
                        checkNotNull(
                            meta.getFrameAtTime(
                                result.durationUs / 2,
                                MediaMetadataRetriever.OPTION_CLOSEST,
                            )
                        )
                    val agreement = compare(screenshot, image)
                    report(
                        "Display $degrees file rotation $rotation decoded ${image.width}x${image.height} at ${result.rate} fps. Preview $agreement"
                    )
                    val vertical = desired % 180 == 90
                    assertEquals(if (vertical) 1080 else 1920, image.width)
                    assertEquals(if (vertical) 1920 else 1080, image.height)
                    image.recycle()
                } finally {
                    meta.release()
                    input.delete()
                    screenshot.recycle()
                }
            }
        } finally {
            a.clip?.delete()
            target.delete()
            ui { a.finish() }
        }
    }
}
