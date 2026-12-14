package com.nicitaacom.supamera

import android.content.Intent
import android.graphics.SurfaceTexture
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Bundle
import android.os.SystemClock
import android.test.InstrumentationTestCase
import android.view.*
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.*

@Suppress("DEPRECATION")
class PerformanceTest : InstrumentationTestCase() {
    private fun report(s: String) =
        instrumentation.sendStatus(0, Bundle().apply { putString("report", s) })

    private fun ui(f: () -> Unit) = instrumentation.runOnMainSync(f)

    private fun now() = SystemClock.elapsedRealtimeNanos() / 1_000_000L

    private fun rates(title: String, frames: List<Long>) {
        val gaps = frames.zipWithNext { a, b -> b - a }.sorted()
        if (gaps.size < 2) {
            report("$title no frames")
            return
        }
        val hz = gaps.size * 1000.0 / gaps.sum()
        report(
            "$title count=${frames.size} rate=${"%.1f".format(hz)} fps p95=${gaps[(gaps.size*.95).toInt()]} max=${gaps.last()} ms >67ms=${gaps.count{it>67}}"
        )
    }

    private fun runTake(
        look: Look,
        fast: Boolean = false,
        res: Int = 1080,
        beforePress: () -> Unit = {},
        duringTake: () -> Unit = {},
    ) {
        val ctx = instrumentation.targetContext
        Settings(ctx).apply {
            startup = "Video"
            speed = fast
            height = res
            fps = 60
        }
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, PerformanceFixture::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as PerformanceFixture
        val frames = mutableListOf<Long>()
        fun expect(s: String) {
            assertEquals(s, a.events.poll(10, TimeUnit.SECONDS))
        }
        fun tap(name: String) {
            val hud =
                (a.finder.parent as ViewGroup).let { it.getChildAt(it.childCount - 1) as ViewGroup }
            (0 until hud.childCount)
                .map { hud.getChildAt(it) }
                .first { it.contentDescription == name }
                .performClick()
        }
        try {
            expect("ready")
            ui {
                report("Route ${a.route().plan}")
                a.setLook(look)
                val old = a.finder.surfaceTextureListener!!
                a.finder.surfaceTextureListener =
                    object : TextureView.SurfaceTextureListener by old {
                        override fun onSurfaceTextureUpdated(s: SurfaceTexture) {
                            frames.add(now())
                            old.onSurfaceTextureUpdated(s)
                        }
                    }
            }
            Thread.sleep(2100)
            beforePress()
            var press = 0L
            ui {
                press = now()
                tap("Record")
            }
            expect("started")
            val start = now()
            duringTake()
            Thread.sleep((start + 3200 - now()).coerceAtLeast(0))
            val stop = now()
            ui { tap("Stop recording") }
            expect("saved")
            Thread.sleep(500)
            var all = emptyList<Long>()
            ui { all = frames.toList() }
            report("${look.name} REC callback=${start-press} ms")
            rates("preview", all.filter { it in press - 1500 until press })
            rates("transition", all.filter { it in press - 150..start + 750 })
            rates("recording", all.filter { it in start + 550..stop })
            if (useRegularVideoSession) {
                assertFalse(a.route().plan.input.fast)
                val run = all.filter { it in start + 550..stop }
                assertTrue("Recording preview fell below 25 fps", run.size >= 66)
                assertTrue(
                    "Viewfinder stalled during REC",
                    all.filter { it in press - 150..start + 750 }
                        .zipWithNext { l, r -> r - l }
                        .all { it < 150 },
                )
            }
            val clip = a.clip!!
            val e = MediaExtractor()
            try {
                e.setDataSource(clip.path)
                val video =
                    (0 until e.trackCount).first {
                        e.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/")
                    }
                e.selectTrack(video)
                val times = mutableListOf<Long>()
                while (e.sampleTime >= 0) {
                    times += e.sampleTime / 1000
                    e.advance()
                }
                rates("encoded", times)
                assertTrue(times.size >= 60)
            } finally {
                e.release()
            }
        } finally {
            ui {
                a.prefs.speed = false
                a.prefs.height = 1080
                a.finish()
            }
            a.clip?.delete()
        }
    }

    fun testReturnToCamera() {
        val ctx = instrumentation.targetContext
        Settings(ctx).apply {
            startup = "Video"
            height = 1080
            fps = 60
        }
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, PerformanceFixture::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as PerformanceFixture
        fun event(name: String) = assertEquals(name, a.events.poll(8, TimeUnit.SECONDS))
        fun recordControl(): View {
            val root = a.finder.parent as ViewGroup
            val hud = root.getChildAt(root.childCount - 1) as ViewGroup
            return (0 until hud.childCount)
                .map { hud.getChildAt(it) }
                .first { it.contentDescription == "Record" }
        }
        try {
            event("ready")
            Thread.sleep(500)
            ui { recordControl().performClick() }
            event("started")
            Thread.sleep(1400)
            val cover =
                instrumentation.startActivitySync(
                    Intent(ctx, LabActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            try {
                event("saved")
                val result = measure(checkNotNull(a.clip))
                assertTrue(result.frames >= 24)
                assertFalse(RenderService.capturing)
                report("Leaving during REC stopped and retained ${result.frames} private frames")
            } finally {
                ui { cover.finish() }
            }
            event("ready")
            Thread.sleep(600)
            ui {
                assertTrue(recordControl().isEnabled)
                a.mode(false)
            }
            event("ready")
            ui { a.mode(true) }
            event("ready")
            ui { assertTrue(recordControl().isEnabled) }
            report("Resumed camera and switched video → photo → video")
            val field =
                MainActivity::class.java.getDeclaredField("preview").apply { isAccessible = true }
            val old = field.get(a) as Preview
            val stopped = CountDownLatch(1)
            a.camera.close { stopped.countDown() }
            assertTrue(stopped.await(3, TimeUnit.SECONDS))
            ui {
                old.active = false
                a.openLens()
            }
            event("ready")
            assertNotSame(old, field.get(a))
            assertTrue((field.get(a) as Preview).active)
            report("Rebuilt a failed preview without relaunching the activity")
        } finally {
            ui { a.finish() }
            a.clip?.delete()
        }
    }

    fun testNatural() = runTake(STOCK.first())

    fun testFilm() = runTake(STOCK[2])

    fun testTakeDuringExport() {
        val ctx = instrumentation.targetContext
        val from = File.createTempFile("pattern", ".mp4", ctx.cacheDir)
        val to = File.createTempFile("export", ".mp4", ctx.cacheDir)
        val ready = CountDownLatch(1)
        val progress = AtomicInteger(-1)
        val job = Export(Format(1080, 60), Codec.HEVC, 8_000_000, Grade(STOCK[2], true, true))
        val export = FutureTask {
            Movie(ctx).render(from, to, job) { percent ->
                progress.set(percent)
                if (percent >= 5) ready.countDown()
            }
        }
        try {
            syntheticClip(from)
            runTake(
                STOCK[2],
                fast = true,
                beforePress = {
                    Thread(export).start()
                    assertTrue("Background export did not start", ready.await(8, TimeUnit.SECONDS))
                },
                duringTake = {
                    Thread.sleep(400)
                    val paused = progress.get()
                    Thread.sleep(1200)
                    assertFalse("Export finished before the test", export.isDone)
                    assertEquals(paused, progress.get())
                    report("Background export paused at $paused%")
                },
            )
            val result = export.get(16, TimeUnit.SECONDS)
            report("Resumed export finished at ${result.rate} fps")
            assertEquals(60, result.frames)
        } finally {
            export.cancel(true)
            from.delete()
            to.delete()
        }
    }

    fun testSpeedPriority() {
        runTake(STOCK.first(), true)
        runTake(STOCK.first(), true, 720)
    }
}
