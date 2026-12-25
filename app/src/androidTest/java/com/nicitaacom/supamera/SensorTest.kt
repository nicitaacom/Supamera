package com.nicitaacom.supamera

import android.content.Intent
import android.graphics.SurfaceTexture
import android.media.*
import android.os.Bundle
import android.test.InstrumentationTestCase
import android.view.*
import com.nicitaacom.supamera.photo.Shot
import java.io.File
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@Suppress("DEPRECATION")
class SensorTest : InstrumentationTestCase(), CameraEngine.Listener {
    private val events = LinkedBlockingQueue<String>()
    private lateinit var texture: SurfaceTexture
    private lateinit var result: File
    private var resumesUs = emptyList<Long>()
    private var bytes = 0
    private lateinit var image: ByteArray

    override fun ready(lens: Lens) {
        events.offer("ready")
    }

    override fun status(iso: Int, ns: Long) {}

    override fun error(reason: String) {
        events.offer("error $reason")
    }

    override fun started(route: Route) {
        events.offer("started")
    }

    override fun movie(file: File, route: Route) {
        result = file
        resumesUs = route.resumesUs
        events.offer("saved")
    }

    override fun shutter() {
        events.offer("shutter")
    }

    override fun photo(shot: Shot) {
        image = shot.exposures.first()
        bytes = image.size
        report("Exposures ${shot.exposures.size} at ISO ${shot.iso}")
        shot.raw?.delete()
        events.offer("photo")
    }

    private fun report(s: String) =
        instrumentation.sendStatus(0, Bundle().apply { putString("report", s) })

    private fun expect(name: String) {
        val s = events.poll(12, TimeUnit.SECONDS)
        assertEquals(name, s)
    }

    fun testFast() = runCamera(true)

    fun testTwoPauses() = runCamera(false, 2)

    fun testRegular() = runCamera(false)

    private fun runCamera(fast: Boolean, pauses: Int = 1) {
        val ctx = instrumentation.targetContext
        val activity =
            instrumentation.startActivitySync(
                Intent(ctx, LabActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        val prefs = Settings(ctx)
        val engine = CameraEngine(ctx, prefs, this)
        val lens = engine.lenses.first { !it.front }
        val route = prefs.route(lens, !fast)
        report("Selected $route")
        lateinit var p: Preview
        instrumentation.runOnMainSync {
            val view = TextureView(activity)
            view.surfaceTextureListener =
                object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) {
                        p =
                            Preview(
                                ctx,
                                Surface(s),
                                {
                                    texture = it
                                    events.offer("gl")
                                },
                                { _, _ -> },
                                { error(it) },
                            )
                        p.rotation = 90
                        p.size = android.util.Size(w, h)
                        p.start()
                    }

                    override fun onSurfaceTextureDestroyed(s: SurfaceTexture) = true

                    override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {}

                    override fun onSurfaceTextureUpdated(s: SurfaceTexture) {}
                }
            activity.setContentView(view)
        }
        try {
            expect("gl")
            engine.open(lens, texture, Controls())
            expect("ready")
            Thread.sleep(500)
            engine.start(route, 90, true)
            expect("started")
            if (!fast) {
                repeat(pauses) {
                    Thread.sleep(1200)
                    engine.pause(true) { events.offer(if (it) "paused" else "pause failed") }
                    expect("paused")
                    Thread.sleep(500)
                    engine.pause(false) { events.offer(if (it) "resumed" else "resume failed") }
                    expect("resumed")
                }
                Thread.sleep(1200)
            } else Thread.sleep(2200)
            engine.stop()
            expect("saved")
            expect("ready")
            var videoStart = 0L
            val ext = MediaExtractor()
            try {
                ext.setDataSource(result.path)
                assertEquals(2, ext.trackCount)
                for (i in 0 until ext.trackCount) {
                    val f = ext.getTrackFormat(i)
                    ext.selectTrack(i)
                    var frames = 0
                    val first = ext.sampleTime
                    var prev = first
                    var gap = 0L
                    while (ext.sampleTime >= 0) {
                        frames++
                        if (ext.sampleTime - prev > 45_000)
                            report("Timestamp discontinuity $prev to ${ext.sampleTime}")
                        gap = maxOf(gap, ext.sampleTime - prev)
                        prev = ext.sampleTime
                        ext.advance()
                    }
                    if (f.getString(MediaFormat.KEY_MIME)!!.startsWith("video")) {
                        videoStart = first
                        report("Native fps ${(frames-1)*1_000_000.0/(prev-first)}")
                    }
                    report(
                        "Timing ${f.getString(MediaFormat.KEY_MIME)} first=$first last=$prev largest gap=$gap"
                    )
                    val us = f.getLong(MediaFormat.KEY_DURATION)
                    report(
                        "${f.getString(MediaFormat.KEY_MIME)} $frames samples ${us/1000} ms ${frames*1_000_000.0/us} Hz"
                    )
                    assertTrue(frames > 5)
                    ext.unselectTrack(i)
                    ext.seekTo(0, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                }
            } finally {
                ext.release()
            }
            if (!fast) {
                report("Resume markers $resumesUs")
                if (useRegularVideoSession) assertEquals(pauses, resumesUs.size)
                val target = File.createTempFile("export", ".mp4", ctx.cacheDir)
                try {
                    val original = measure(result)
                    val start = System.currentTimeMillis()
                    val out =
                        Movie(ctx)
                            .render(
                                result,
                                target,
                                Export(
                                    route.plan.output,
                                    route.codec,
                                    route.bitrate,
                                    Grade(STOCK[2], true, true),
                                    1,
                                    resumesUs = resumesUs,
                                    inputFps = route.plan.input.fps,
                                ),
                            )
                    report(
                        "Export $original to $out at ${out.rate} fps in ${System.currentTimeMillis()-start} ms"
                    )
                    if (useRegularVideoSession) {
                        val difference = kotlin.math.abs(out.durationUs - out.audioUs)
                        report("Audio/video end difference $difference us")
                        assertTrue(
                            "Audio and video ends differ by $difference us",
                            difference < 70_000,
                        )
                        assertTrue(
                            out.durationUs >=
                                original.frames * 1_000_000L / route.plan.input.fps - 40_000L
                        )
                        assertTrue(out.audioUs >= original.audioUs - videoStart - 45_000L)
                    } else
                        assertTrue(
                            kotlin.math.abs(out.durationUs - (original.durationUs - videoStart)) <
                                20_000
                        )
                } finally {
                    target.delete()
                }
                if (pauses > 1) return
                engine.open(lens, texture, Controls(video = false))
                expect("ready")
                Thread.sleep(450)
                engine.take(90, merge = true)
                expect("shutter")
                expect("photo")
                report("Photo bytes $bytes")
                assertTrue(bytes > 1000)
                val bmp =
                    decodePhoto(
                        android.graphics.ImageDecoder.createSource(java.nio.ByteBuffer.wrap(image))
                    )
                val dest = renderPhoto(ctx, bmp, Grade(STOCK[2].copy(blur = 25), true, true))
                report("Photo after grade ${dest.width} x ${dest.height}")
                assertTrue(dest.height > dest.width)
                bmp.recycle()
                dest.recycle()
            }
        } finally {
            engine.close { if (this::texture.isInitialized) p.close() }
            engine.destroy()
            if (this::result.isInitialized) result.delete()
            activity.finish()
        }
    }
}
