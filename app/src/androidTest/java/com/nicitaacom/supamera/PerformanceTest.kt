package com.nicitaacom.supamera

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.opengl.EGL14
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

    private fun ui(f: () -> Unit) = instrumentation.cameraUi(f)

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
        decorated: Boolean = false,
        beforePress: () -> Unit = {},
        duringTake: (PerformanceFixture) -> Unit = {},
    ) {
        val ctx = instrumentation.targetContext
        Settings(ctx).apply {
            startup = "Video"
            speed = fast
            height = res
            if (decorated) useDisplayFps() else fps = 60
            timestamp = StampStyle(enabled = decorated)
            peaks = decorated
            zebra = decorated
            histogram = decorated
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
            if (decorated)
                ui {
                    val p =
                        MainActivity::class
                            .java
                            .getDeclaredField("preview")
                            .apply { isAccessible = true }
                            .get(a) as Preview
                    assertFalse(p.grade.peaks || p.grade.zebra)
                    assertTrue(a.prefs.timestamp.enabled)
                    report(
                        "Theme ${a.decoration}, stamp on, histogram on, edge enhancement off supported ${a.lens.canDisableEdges}, recording guides hidden"
                    )
                }
            duringTake(a)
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
                assertTrue("Recording preview fell below 30 fps", run.size >= 77)
                val before = all.filter { it in press - 1500 until press }
                assertTrue(
                    "Stall before REC",
                    before.zipWithNext { l, r -> r - l }.all { it < 100 },
                )
                assertTrue("Stall during REC", run.zipWithNext { l, r -> r - l }.all { it < 100 })
                if ((a.display?.refreshRate ?: 0f) >= 89f)
                    assertTrue("Preview below 75 fps before REC", before.size >= 112)
                if (decorated && (a.display?.refreshRate ?: 0f) >= 89f)
                    assertTrue("90Hz recording preview dipped below 75 fps", run.size >= 199)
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
                if (useRegularVideoSession && a.savedRoute?.resumesUs?.isEmpty() == true) {
                    assertTrue(
                        "Unexpected source frame gap",
                        times.zipWithNext { l, r -> r - l }.all { it in 1..67 },
                    )
                }
            } finally {
                e.release()
            }
            if (decorated) {
                val route = checkNotNull(a.savedRoute)
                if (look.night) compareShadows(clip, a.grade())
                val out = File.createTempFile("private-stamped", ".mp4", ctx.cacheDir)
                try {
                    val result =
                        Movie(ctx)
                            .render(
                                clip,
                                out,
                                Export(
                                    route.plan.output,
                                    route.codec,
                                    route.bitrate,
                                    a.grade(),
                                    resumesUs = route.resumesUs,
                                    inputFps = route.plan.input.fps,
                                    timestamp = a.prefs.timestamp.capture(),
                                ),
                            )
                    report(
                        "Private stamped video ${result.frames} frames, ${result.rate} fps. A/V gap ${abs(result.durationUs-result.audioUs)} us"
                    )
                    assertTrue(abs(result.rate - route.plan.output.fps) < 1)
                    assertTrue(abs(result.durationUs - result.audioUs) < 70000L)
                } finally {
                    out.delete()
                }
            }
        } finally {
            if (a.clip == null) {
                a.camera.stop()
                val deadline = now() + 3000
                while (a.clip == null && now() < deadline) a.events.poll(100, TimeUnit.MILLISECONDS)
            }
            ui {
                a.prefs.speed = false
                a.prefs.height = 1080
                a.prefs.timestamp = StampStyle()
                a.prefs.peaks = false
                a.prefs.zebra = false
                a.prefs.histogram = false
                a.finish()
            }
            a.clip?.delete()
        }
    }

    // Measure both looks on the same exposure. Select locally smooth, dim
    // slopes from the input. Texture and illumination depend on the scene,
    // so the repeatable pass/fail comparison uses the chart in NightTest.
    private fun compareShadows(clip: File, grade: Grade) {
        val ctx = instrumentation.targetContext
        val reader = MediaMetadataRetriever()
        val source =
            try {
                reader.setDataSource(clip.path)
                reader.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST)!!
            } finally {
                reader.release()
            }
        val city =
            renderPhoto(
                ctx,
                source,
                grade.copy(look = STOCK.first { it.name == "City" }.copy(grain = 0)),
            )
        val night = renderPhoto(ctx, source, grade)
        try {
            fun Bitmap.light(x: Int, y: Int): Double {
                val c = getPixel(x, y)
                return .2126 * Color.red(c) + .7152 * Color.green(c) + .0722 * Color.blue(c)
            }
            fun Bitmap.residual(x: Int, y: Int): Double {
                val mean =
                    (light(x - 1, y) + light(x + 1, y) + light(x, y - 1) + light(x, y + 1)) * .25
                return abs(light(x, y) - mean)
            }
            var count = 0
            var citySum = 0.0
            var nightSum = 0.0
            for (y in 16 until source.height - 16 step 5) for (x in
                16 until source.width - 16 step 5) {
                if (source.light(x, y) !in 10.0..85.0) continue
                val across = abs(source.light(x + 14, y) - source.light(x - 14, y))
                val down = abs(source.light(x, y + 14) - source.light(x, y - 14))
                if (max(across, down) !in 12.0..85.0 || source.residual(x, y) > 24) continue
                count++
                citySum += city.residual(x, y)
                nightSum += night.residual(x, y)
            }
            if (count >= 100)
                report(
                    "Private frame local brightness deviation over $count samples, City (grain off) %.2f and Night %.2f"
                        .format(citySum / count, nightSum / count)
                )
            else report("Too few dim transition samples for a scene comparison")
        } finally {
            source.recycle()
            city.recycle()
            night.recycle()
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

    fun testFocusLockCadence() {
        val ctx = instrumentation.targetContext
        Settings(ctx).apply {
            startup = "Photo"
            height = 1080
            useDisplayFps()
            minimal = false
            lockTools = true
            look = STOCK.first()
        }
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, PerformanceFixture::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as PerformanceFixture
        fun expect(event: String) {
            assertEquals(a.lastWarning, event, a.events.poll(8, TimeUnit.SECONDS))
        }
        val presented = mutableListOf<Long>()
        val input = mutableListOf<Long>()
        val refresh = mutableSetOf<Int>()
        fun sample(name: String, lock: Boolean? = null) {
            ui {
                presented.clear()
                input.clear()
                refresh.clear()
            }
            val start = now()
            if (lock != null) {
                instrumentation.cameraTap(
                    a,
                    if (lock) "Lock focus and exposure" else "Unlock focus and exposure",
                )
                ui { assertEquals(lock, a.controls.locked) }
            }
            Thread.sleep((start + 2400 - now()).coerceAtLeast(0))
            ui {
                report("$name display $refresh Hz, shutter ${a.liveNs} ns")
                rates("$name screen", presented)
                rates("$name camera", input)
                if (a.lens.useMeasuredExposureLock) {
                    // The lock used to force a 90 ms shutter in dark scenes.
                    assertTrue("$name prolonged exposure", a.liveNs in 1..34_000_000L)
                    assertTrue("$name camera slowed down", input.size >= 58)
                    assertTrue("$name preview below 30 fps", presented.size >= 72)
                }
            }
        }
        var capturing = false
        try {
            expect("ready")
            ui {
                val feed =
                    MainActivity::class
                        .java
                        .getDeclaredField("cameraSurface")
                        .apply { isAccessible = true }
                        .get(a) as SurfaceTexture
                val old = a.finder.surfaceTextureListener!!
                a.finder.surfaceTextureListener =
                    object : TextureView.SurfaceTextureListener by old {
                        override fun onSurfaceTextureUpdated(s: SurfaceTexture) {
                            presented.add(now())
                            val timestamp = feed.timestamp / 1_000_000L
                            if (timestamp != input.lastOrNull()) input.add(timestamp)
                            refresh.add(a.display!!.refreshRate.roundToInt())
                            old.onSurfaceTextureUpdated(s)
                        }
                    }
                report("AF ${a.lens.af.toList()} range ${a.lens.videoRate} manual ${a.lens.manual}")
            }
            Thread.sleep(1000)
            sample("Photo lock", true)
            sample("Photo release", false)
            ui { a.mode(true) }
            expect("ready")
            Thread.sleep(900)
            sample("Video")
            sample("Video lock", true)
            sample("Video release", false)
            instrumentation.cameraTap(a, "Record")
            capturing = true
            expect("started")
            Thread.sleep(600)
            sample("REC lock", true)
            sample("REC release", false)
            instrumentation.cameraTap(a, "Stop recording")
            expect("saved")
            capturing = false
            val clip = checkNotNull(a.clip)
            val result = measure(clip)
            report("Capture $result")
            if (a.lens.useMeasuredExposureLock) assertTrue(result.rate >= 28)
        } finally {
            a.prefs.startup = "Video"
            if (capturing && a.clip == null) {
                a.camera.stop()
                a.events.poll(3, TimeUnit.SECONDS)
            }
            ui { a.finish() }
            a.clip?.delete()
        }
    }

    fun testViewfinderRates() = viewfinderRates("City")

    fun testNightViewfinderRates() = viewfinderRates("Night")

    private fun viewfinderRates(name: String) {
        val ctx = instrumentation.targetContext
        Settings(ctx).apply {
            startup = "Photo"
            height = 1080
            fps = 60
            look = STOCK.first { it.name == name }
            peaks = true
            zebra = true
        }
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, PerformanceFixture::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as PerformanceFixture
        val frames = mutableListOf<Long>()
        try {
            assertEquals("ready", a.events.poll(8, TimeUnit.SECONDS))
            ui {
                val p = a.prefs
                p.useDisplayFps()
                assertEquals(p.displayFps, p.fps)
                assertTrue(Settings(ctx).autoFps)
                report("Auto target ${p.fps} fps")
                if (useRegularVideoSession) {
                    for (n in listOf(30, 90, 120, 240)) {
                        p.fps = n
                        val plan = a.route().plan
                        report("Selected $n fps → $plan")
                        assertEquals(n, plan.output.fps)
                        assertEquals(30, plan.input.fps)
                        assertEquals(n, Settings(ctx).fps)
                    }
                }
                p.useDisplayFps()
            }
            ui {
                val lens = a.lens
                val stream =
                    lens.c[
                            android.hardware.camera2.CameraCharacteristics
                                .SCALER_STREAM_CONFIGURATION_MAP]!!
                val sizes =
                    listOf(false, true).map { v ->
                        val s = lens.preview(v)
                        "$s min frame ns " +
                            stream.getOutputMinFrameDuration(SurfaceTexture::class.java, s)
                    }
                report(
                    "AE ranges ${lens.rates}, streams $sizes, screen ${a.display?.refreshRate}, available ${a.display?.supportedModes?.map{ it.refreshRate }}"
                )
                val old = a.finder.surfaceTextureListener!!
                a.finder.surfaceTextureListener =
                    object : TextureView.SurfaceTextureListener by old {
                        override fun onSurfaceTextureUpdated(s: SurfaceTexture) {
                            frames.add(now())
                            old.onSurfaceTextureUpdated(s)
                        }
                    }
            }
            fun sample(title: String) {
                Thread.sleep(1500)
                val screenStart = a.display?.refreshRate ?: 60f
                val start = now()
                Thread.sleep(2600)
                ui {
                    val f = frames.filter { it in start until start + 2600 }
                    report(
                        "Active display ${a.display?.refreshRate}Hz, default ${a.prefs.displayFps}fps"
                    )
                    rates("$name $title", f)
                    val current =
                        MainActivity::class
                            .java
                            .getDeclaredField("preview")
                            .apply { isAccessible = true }
                            .get(a) as Preview
                    assertEquals(name, current.grade.look.name)
                    assertFalse(
                        "Guide leaked into normal $title",
                        current.grade.peaks || current.grade.zebra,
                    )
                    if (useRegularVideoSession) {
                        val hz = min(screenStart, a.display?.refreshRate ?: 60f)
                        assertTrue(
                            "$title preview too slow for $hz Hz: ${f.size} updates in 2.6 s",
                            f.size >= max(77f, hz * 2.6f * .8f),
                        )
                        assertTrue(
                            "Stall in $title",
                            f.zipWithNext { l, r -> r - l }.all { it < 100 },
                        )
                    }
                }
            }
            sample("Photo")
            ui { a.mode(true) }
            assertEquals("ready", a.events.poll(8, TimeUnit.SECONDS))
            sample("Video")
        } finally {
            ui {
                a.prefs.startup = "Video"
                a.prefs.peaks = false
                a.prefs.zebra = false
                a.prefs.look = STOCK.first()
                a.finish()
            }
        }
    }

    fun testNatural() = runTake(STOCK.first())

    fun testFilm() = runTake(STOCK[2])

    fun testWithStamp() = runTake(STOCK[2], fast = true, decorated = true)

    fun testNight() = runTake(STOCK.single { it.night }, decorated = true)

    fun testPauseControls() {
        runTake(
            STOCK.first(),
            decorated = true,
            duringTake = { a ->
                Thread.sleep(800)
                lateinit var stop: View
                fun button(label: String): View {
                    val root = a.finder.parent as ViewGroup
                    val hud = root.getChildAt(root.childCount - 1) as ViewGroup
                    return (0 until hud.childCount)
                        .map { hud.getChildAt(it) }
                        .first { it.contentDescription == label }
                }
                ui {
                    stop = button("Stop recording")
                    button("Pause recording").performClick()
                }
                Thread.sleep(500)
                ui {
                    assertSame("Pause rebuilt STOP", stop, button("Stop recording"))
                    button("Resume recording").performClick()
                }
                Thread.sleep(500)
                ui {
                    assertSame("Resume rebuilt STOP", stop, button("Stop recording"))
                    assertTrue(button("Pause recording").isEnabled)
                }
            },
        )
    }

    fun testTakeDuringExport() = takeDuringExport(STOCK[2], 60)

    fun testNightDuringExport() = takeDuringExport(STOCK.single { it.night }, 90)

    private fun takeDuringExport(look: Look, fps: Int) {
        val ctx = instrumentation.targetContext
        val from = File.createTempFile("pattern", ".mp4", ctx.cacheDir)
        val to = File.createTempFile("export", ".mp4", ctx.cacheDir)
        val ready = CountDownLatch(1)
        val progress = AtomicInteger(-1)
        val job =
            Export(Format(1080, fps), Codec.HEVC, 8_000_000, Grade(look, true, true, denoise = 1))
        val export = FutureTask {
            Movie(ctx).render(from, to, job) { percent ->
                if (progress.get() < 0) {
                    val d = EGL14.eglGetCurrentDisplay()
                    val priority = IntArray(1)
                    if (
                        EGL14.eglQueryString(d, EGL14.EGL_EXTENSIONS)
                            ?.contains("EGL_IMG_context_priority") == true &&
                            EGL14.eglQueryContext(
                                d,
                                EGL14.eglGetCurrentContext(),
                                EGL_CONTEXT_PRIORITY_LEVEL_IMG,
                                priority,
                                0,
                            )
                    ) {
                        report(
                            "Low GPU priority for export: ${priority[0] == EGL_CONTEXT_PRIORITY_LOW_IMG}"
                        )
                    }
                }
                progress.set(percent)
                if (percent >= 5) ready.countDown()
            }
        }
        try {
            syntheticClip(from, seconds = 4)
            runTake(
                look,
                fast = true,
                beforePress = {
                    Thread(export).start()
                    assertTrue("Background export did not start", ready.await(8, TimeUnit.SECONDS))
                    // Include sustained GPU contention in the preview measurement.
                    val deadline = now() + 1350
                    while (progress.get() < 65 && now() < deadline) Thread.sleep(10)
                    report("Synthetic export reached ${progress.get()}% before REC")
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
            assertEquals(fps * 4, result.frames)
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
