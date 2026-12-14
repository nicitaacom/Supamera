package com.nicitaacom.supamera

import android.content.Intent
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Bundle
import android.os.SystemClock
import android.test.InstrumentationTestCase
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.math.abs

@Suppress("DEPRECATION")
class SwitchLensTest : InstrumentationTestCase() {
    private fun ui(f: () -> Unit) = instrumentation.cameraUi(f)

    private fun report(s: String) =
        instrumentation.sendStatus(0, Bundle().apply { putString("report", s) })

    fun testRoundTrip() = record(false)

    fun testStopDuringHandoff() = record(true)

    private fun record(stopDuringSwitch: Boolean) {
        val ctx = instrumentation.targetContext
        Settings(ctx).apply {
            startup = "Video"
            height = 1080
            useDisplayFps()
            audio = 128
        }
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, PerformanceFixture::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as PerformanceFixture
        fun expect(event: String) {
            val actual = a.events.poll(8, TimeUnit.SECONDS)
            assertEquals(a.lastWarning, event, actual)
        }
        val out = File.createTempFile("switch", ".mp4", ctx.cacheDir)
        try {
            expect("ready")
            val rear = a.lens
            if (a.camera.lenses.none { it.front } || rear.front) return
            val rotation = rear.rotation(a.displayDegrees)
            Thread.sleep(650)
            if (!stopDuringSwitch) {
                for (front in listOf(true, false)) {
                    instrumentation.cameraTap(a, if (front) null else "Frontal", twice = true)
                    ui { assertEquals("Double-tap before REC", front, a.lens.front) }
                    expect("ready")
                    Thread.sleep(350)
                }
            }
            instrumentation.cameraTap(a, "Record")
            expect("started")
            val start = SystemClock.elapsedRealtime()
            Thread.sleep(340)
            instrumentation.cameraTap(a)
            Thread.sleep(540)
            ui { assertTrue("Single tap must still focus during REC", a.controls.tapX >= 0f) }
            if (stopDuringSwitch) {
                instrumentation.cameraTap(a, twice = true)
                instrumentation.cameraTap(a, "Stop recording")
                val next = a.events.poll(6, TimeUnit.SECONDS)
                if (next == "front") expect("saved") else assertEquals("saved", next)
                assertTrue(measure(checkNotNull(a.clip)).frames > 10)
                expect("ready")
                return
            }
            instrumentation.cameraTap(a, "Frontal")
            Thread.sleep(400)
            ui { assertFalse("A stray tap changed camera", a.lens.front) }
            assertTrue(a.events.isEmpty())
            for (event in listOf("front", "rear")) {
                val before = SystemClock.elapsedRealtime()
                instrumentation.cameraTap(
                    a,
                    if (event == "front") "Frontal" else null,
                    twice = true,
                )
                expect(event)
                report(
                    "$event at ${SystemClock.elapsedRealtime()-start} ms, switch ${SystemClock.elapsedRealtime()-before} ms, sensor ${a.lens.angle}°, warning ${a.lastWarning}"
                )
                ui {
                    assertEquals(event == "front", a.lens.front)
                    assertFalse(a.controls.locked)
                    assertEquals(-1f, a.controls.tapX)
                }
                Thread.sleep(1050)
            }
            val elapsed = SystemClock.elapsedRealtime() - start
            instrumentation.cameraTap(a, "Stop recording")
            expect("saved")
            val route = checkNotNull(a.savedRoute)
            val file = checkNotNull(a.clip)
            val m = measure(file)
            report("Source $elapsed ms $m")
            val ex = MediaExtractor()
            try {
                ex.setDataSource(file.path)
                assertEquals(2, ex.trackCount)
                val video =
                    (0 until ex.trackCount).single {
                        ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video")
                    }
                assertEquals(
                    rotation,
                    ex.getTrackFormat(video).getInteger(MediaFormat.KEY_ROTATION, 0),
                )
                ex.selectTrack(video)
                val times = mutableListOf<Long>()
                while (ex.sampleTime >= 0) {
                    times.add(ex.sampleTime)
                    ex.advance()
                }
                report("Camera gaps (ms) ${times.zipWithNext{l,r -> (r-l)/1000}.filter{it>55}}")
                assertTrue(times.zipWithNext().all { (l, r) -> r > l })
                assertTrue("Missing lens frames", times.size >= 70)
            } finally {
                ex.release()
            }
            assertTrue(abs(m.durationUs / 1000 - elapsed) < 400)
            assertTrue(abs(m.durationUs - m.audioUs) < 150000)
            val final =
                Movie(ctx)
                    .render(
                        file,
                        out,
                        Export(
                            route.plan.output,
                            route.codec,
                            route.bitrate,
                            a.grade(),
                            resumesUs = route.resumesUs,
                        ),
                    )
            report("Rendered $final")
            assertTrue(abs(final.durationUs - final.audioUs) < 90000)
            assertTrue(abs(final.rate - route.plan.output.fps) < 1)
        } finally {
            if (a.clip == null) {
                a.camera.stop()
                val deadline = SystemClock.uptimeMillis() + 2000
                while (a.clip == null && SystemClock.uptimeMillis() < deadline) a.events.poll(
                    100,
                    TimeUnit.MILLISECONDS,
                )
            }
            ui { a.finish() }
            a.clip?.delete()
            out.delete()
        }
    }
}
