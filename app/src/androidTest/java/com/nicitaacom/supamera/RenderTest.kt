package com.nicitaacom.supamera

import android.content.Intent
import android.graphics.*
import android.media.*
import android.opengl.GLES30.*
import android.os.Bundle
import android.test.InstrumentationTestCase
import java.io.File
import kotlin.math.*

internal fun syntheticClip(
    input: File,
    rotation: Int = 0,
    rate: Int = 24,
    seconds: Int = 1,
    drawFrame: ((Int) -> Unit)? = null,
) {
    val enc = MediaCodec.createEncoderByType("video/avc")
    val fmt = MediaFormat.createVideoFormat("video/avc", 1280, 720)
    fmt.setInteger(
        MediaFormat.KEY_COLOR_FORMAT,
        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
    )
    fmt.setInteger(MediaFormat.KEY_BIT_RATE, 3_000_000)
    fmt.setInteger(MediaFormat.KEY_FRAME_RATE, rate)
    fmt.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
    val s = enc.createInputSurface()
    val mux = MediaMuxer(input.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    mux.setOrientationHint(rotation)
    var track = -1
    val info = MediaCodec.BufferInfo()
    fun drain(done: Boolean) {
        while (true) {
            val i = enc.dequeueOutputBuffer(info, if (done) 2_000_000 else 0)
            if (i == MediaCodec.INFO_TRY_AGAIN_LATER) return
            if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                track = mux.addTrack(enc.outputFormat)
                mux.start()
            }
            if (i >= 0) {
                if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0)
                    mux.writeSampleData(track, enc.getOutputBuffer(i)!!, info)
                enc.releaseOutputBuffer(i, false)
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
            }
        }
    }
    try {
        enc.start()
        Egl(s).use { egl ->
            repeat(rate * seconds) { i ->
                drain(false)
                screen(1280, 720)
                if (drawFrame != null) {
                    drawFrame(i)
                } else {
                    glDisable(GL_SCISSOR_TEST)
                    glClearColor(.05f, .15f, .35f, 1f)
                    glClear(GL_COLOR_BUFFER_BIT)
                    glEnable(GL_SCISSOR_TEST)
                    glScissor(80 + 16 * (i % rate), 300, 120, 120)
                    glClearColor(.9f, .8f, .3f, 1f)
                    glClear(GL_COLOR_BUFFER_BIT)
                    glDisable(GL_SCISSOR_TEST)
                }
                egl.swap(i * 1_000_000_000L / rate)
            }
            enc.signalEndOfInputStream()
            drain(true)
        }
        mux.stop()
    } finally {
        enc.release()
        mux.release()
        s.release()
    }
}

@Suppress("DEPRECATION")
class RenderTest : InstrumentationTestCase() {
    private val ctx
        get() = instrumentation.targetContext

    private fun report(s: String) =
        instrumentation.sendStatus(0, Bundle().apply { putString("report", s) })

    fun testRender() {
        val src = File.createTempFile("pattern", ".mp4", ctx.cacheDir)
        val dst = File.createTempFile("out", ".mp4", ctx.cacheDir)
        try {
            syntheticClip(src)
            for (f in
                listOf(
                    Format(720, 120),
                    Format(1080, 120),
                    Format(1440, 60),
                    Format(2160, 30),
                    Format(720, 60),
                )) {
                if (!Codec.HEVC.supports(f)) continue
                val grade = Grade(STOCK[0], false, false)
                val job = Export(f, Codec.HEVC, Codec.HEVC.limit(f, 10_000_000), grade)
                val result = Movie(ctx).render(src, dst, job)
                report("$f -> $result rate ${result.rate}")
                assertTrue(abs(result.frames - f.fps) <= 1)
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(dst.path)
                    assertEquals(
                        f.height,
                        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!
                            .toInt(),
                    )
                    val positions =
                        (0..4).map { frame ->
                            val bmp = r.getFrameAtIndex(frame)!!
                            try {
                                var mass = 0.0
                                var xsum = 0.0
                                for (x in 0 until bmp.width) {
                                    val v = max(0, Color.red(bmp.getPixel(x, bmp.height / 2)) - 35)
                                    mass += v
                                    xsum += v * x
                                }
                                (xsum / mass * 1280 / bmp.width * 10).roundToInt() / 10.0
                            } finally {
                                bmp.recycle()
                            }
                        }
                    report("Motion center $positions")
                    assertTrue(positions.last() > positions.first() + 5)
                    assertTrue(positions.distinct().size >= 3)
                } finally {
                    r.release()
                }
            }
        } finally {
            src.delete()
            dst.delete()
        }
    }

    fun testCadence() = checkCadence(Grade(STOCK.first(), false, false))

    fun testNightCadence() = checkCadence(Grade(STOCK.single { it.night }, true, true, denoise = 1))

    private fun checkCadence(grade: Grade) {
        val src = File.createTempFile("motion30", ".mp4", ctx.cacheDir)
        val dst = File.createTempFile("out", ".mp4", ctx.cacheDir)
        try {
            syntheticClip(src, rate = 30)
            for (enc in listOf(Codec.HEVC, Codec.AVC)) for (f in
                listOf(
                    Format(1080, 240),
                    Format(720, 240),
                    Format(1080, 120),
                    Format(1080, 90),
                    Format(1080, 30),
                    Format(1080, 24),
                )) {
                if (enc == Codec.AVC && f.fps != 240) continue
                if (!useRegularVideoSession && !enc.supports(f)) continue
                val job = Export(f, enc, enc.limit(f, 24_000_000), grade)
                val started = android.os.SystemClock.elapsedRealtime()
                report("Testing ${grade.look.name} $enc $f (advertised ${enc.supports(f)})")
                val result = Movie(ctx).render(src, dst, job)
                report(
                    "$f saved ${result.frames} frames at ${result.rate} fps in ${android.os.SystemClock.elapsedRealtime()-started} ms"
                )
                assertEquals(f.fps, result.frames)
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(dst.path)
                    val frames = r.getFramesAtIndex(0, 1 + max(1, f.fps / 30))
                    val positions =
                        frames.map { bmp ->
                            val row = IntArray(bmp.width)
                            bmp.getPixels(row, 0, bmp.width, 0, bmp.height / 2, bmp.width, 1)
                            var mass = 0.0
                            var xsum = 0.0
                            for (x in row.indices) {
                                val v = max(0, Color.red(row[x]) - 35)
                                mass += v
                                xsum += v * x
                            }
                            bmp.recycle()
                            (xsum / mass * 1280 / row.size * 10).roundToInt() / 10.0
                        }
                    report("Decoded x coordinates from first camera frame to next $positions")
                    assertEquals(1 + max(1, f.fps / 30), positions.size)
                    assertTrue(
                        "Duplicate or backward movement",
                        positions.zipWithNext { a, b -> b - a }.all { it > .1 },
                    )
                } finally {
                    r.release()
                }
            }
        } finally {
            src.delete()
            dst.delete()
        }
    }

    fun testPhoto() {
        val src = Bitmap.createBitmap(3072, 4080, Bitmap.Config.ARGB_8888)
        val c = Canvas(src)
        c.drawColor(Color.BLUE)
        c.drawRect(0f, 0f, 1000f, 1000f, Paint().apply { color = Color.RED })
        val out = renderPhoto(ctx, src, Grade(STOCK[0], false, false))
        assertEquals(Color.RED, out.getPixel(50, 50))
        assertEquals(Color.BLUE, out.getPixel(50, 3000))
        out.recycle()
        src.recycle()
    }

    fun testNewTakeSkipsOldRetries() {
        val directory = File(ctx.cacheDir, "jobs-${System.nanoTime()}")
        assertTrue(directory.mkdir())
        val failed = File(directory, "failed.mp4.job")
        val fresh = File(directory, "new.mp4.job")
        try {
            assertTrue(failed.createNewFile())
            assertTrue(fresh.createNewFile())
            assertEquals(listOf(fresh), RenderService.records(directory, fresh.name))
            assertEquals(setOf(failed, fresh), RenderService.records(directory).toSet())
            assertTrue(RenderService.records(directory, "../other.mp4.job").isEmpty())
            assertTrue(fresh.delete())
            assertTrue(RenderService.records(directory, fresh.name).isEmpty())
            assertEquals(listOf(failed), RenderService.records(directory))
        } finally {
            fresh.delete()
            failed.delete()
            directory.delete()
        }
    }

    fun testInterruptedExport() {
        val library = Library(ctx)
        val src = File.createTempFile("pattern", ".mp4", ctx.cacheDir)
        val job = Export(Format(720, 60), Codec.HEVC, 4_000_000, Grade(STOCK.first(), true, true))
        val where =
            Destination(
                "Supamera-retry-" + System.nanoTime(),
                "DCIM/Supamera/Videos/Life/",
                "({n})",
                false,
            )
        val task = RenderTask(src, job, where)
        val resolver = ctx.contentResolver
        fun outputs() = library.items().filter { it.title.startsWith(where.base) }
        fun pendingCount(): Int {
            val table =
                android.provider.MediaStore.Video.Media.getContentUri(
                    android.provider.MediaStore.VOLUME_EXTERNAL_PRIMARY
                )
            val columns = android.provider.MediaStore.MediaColumns.DISPLAY_NAME
            return checkNotNull(
                    resolver.query(
                        table,
                        arrayOf(columns),
                        "owner_package_name=? AND is_pending=1 AND $columns LIKE ?",
                        arrayOf(ctx.packageName, "%${where.base}%"),
                        null,
                    )
                )
                .use { it.count }
        }
        try {
            syntheticClip(src)
            task.persist()
            var interrupted = false
            try {
                library.saveVideo(task) { pc ->
                    if (pc > 20) {
                        assertTrue(outputs().isEmpty())
                        assertTrue(RenderTask.read(task.record).rowId > 0)
                        interrupted = true
                        throw InterruptedException()
                    }
                }
            } catch (_: InterruptedException) {}
            assertTrue(interrupted)
            assertTrue(task.source.exists())
            assertTrue(outputs().isEmpty())
            assertEquals(0, pendingCount())
            val saved = library.saveVideo(RenderTask.read(task.record)) {}
            assertEquals(60, saved.frames)
            val row = outputs().single().uri
            val persisted = RenderTask.read(task.record)
            assertEquals(android.content.ContentUris.parseId(row), persisted.rowId)
            val recovered =
                library.saveVideo(persisted) { fail("Already published, must not render twice") }
            assertEquals(saved.frames, recovered.frames)
            assertEquals(row, outputs().single().uri)
            assertEquals(0, pendingCount())
            report("Interrupted export retried, one published file, zero pending rows")
        } finally {
            outputs().forEach { resolver.delete(it.uri, null, null) }
            task.record.delete()
            src.delete()
        }
    }

    fun testDuplicateNames() {
        val lib = Library(ctx)
        val name = "Supamera-synthetic-" + System.nanoTime()
        val dest = Destination(name, "DCIM/Supamera/Photos/Food/", "({n})", false)
        val created = mutableListOf<android.net.Uri>()
        val img = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        img.eraseColor(Color.BLUE)
        fun save(d: Destination) {
            created.add(
                lib.write(d, "jpg") { check(img.compress(Bitmap.CompressFormat.JPEG, 90, it)) }
            )
        }
        try {
            repeat(4) { save(dest) }
            save(dest.copy(style = "#{n}", prefix = true))
            val items = lib.items().filter { it.uri in created }
            assertEquals(5, items.size)
            assertEquals(
                setOf(
                    "$name.jpg",
                    "$name (1).jpg",
                    "$name (2).jpg",
                    "$name (3).jpg",
                    "#1 $name.jpg",
                ),
                items.map { it.title }.toSet(),
            )
            assertEquals(created.last(), lib.items(1).single().uri)
            report("5 synthetic photos, unique prefix and suffix counters, latest first")
        } finally {
            created.forEach { ctx.contentResolver.delete(it, null, null) }
            img.recycle()
        }
    }

    fun testQueue() {
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, LabActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        val src = File.createTempFile("synthetic", ".mp4", ctx.filesDir)
        val grade = Grade(STOCK[1], true, true)
        val job = Export(Format(720, 60), Codec.HEVC, 6_000_000, grade, 1, 100_000, 800_000)
        val dest =
            Destination(
                "Supamera-test-" + System.nanoTime(),
                "DCIM/Supamera/Videos/Life/",
                "({n})",
                false,
            )
        val task = RenderTask(src, job, dest)
        try {
            syntheticClip(src)
            RenderService.enqueue(ctx, task)
            val limit = System.currentTimeMillis() + 18000
            while (task.record.exists() && System.currentTimeMillis() < limit) Thread.sleep(150)
            assertFalse(RenderService.message, task.record.exists())
            val item = Library(ctx).items().first { it.title == dest.base + ".mp4" }
            assertTrue(item.video)
            report(RenderService.message)
        } finally {
            Library(ctx)
                .items()
                .filter { it.title == dest.base + ".mp4" }
                .forEach { ctx.contentResolver.delete(it.uri, null, null) }
            task.record.delete()
            src.delete()
            a.finish()
        }
    }
}
