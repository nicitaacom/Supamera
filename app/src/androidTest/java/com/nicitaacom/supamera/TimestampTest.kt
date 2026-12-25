package com.nicitaacom.supamera

import android.graphics.*
import android.media.MediaMetadataRetriever
import android.os.Bundle
import android.test.InstrumentationTestCase
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.time.Instant
import java.time.ZoneId
import kotlin.math.*

@Suppress("DEPRECATION")
class TimestampTest : InstrumentationTestCase() {
    private val ctx
        get() = instrumentation.targetContext

    private fun report(s: String) =
        instrumentation.sendStatus(0, Bundle().apply { putString("report", s) })

    private val stamp =
        CaptureStamp(
            StampStyle(true, Color.GREEN, "DD.MM.YYYY HH:mm:ss", "Monospace", 48),
            Instant.parse("2026-12-31T23:59:59.600Z").toEpochMilli(),
            ZoneId.of("UTC"),
        )

    // Compare the decoded text to an upright, independently drawn reference.
    // The clips use a blue field and a moving yellow block. Green identifies the ink.
    private fun checkText(image: Bitmap, timeMs: Long, clock: CaptureStamp = stamp): Int {
        val w = image.width
        val h = image.height
        val expected = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        clock.copy(startMs = clock.wallMs(timeMs), jumps = emptyList()).printOn(expected)
        var found = 0
        var match = 0
        var total = 0
        val row = IntArray(w)
        val ref = IntArray(w)
        for (y in 0 until h) {
            image.getPixels(row, 0, w, 0, y, w, 1)
            expected.getPixels(ref, 0, w, 0, y, w, 1)
            for (x in row.indices) {
                val pixel = row[x]
                val green =
                    Color.green(pixel) > 135 &&
                        Color.green(pixel) - max(Color.red(pixel), Color.blue(pixel)) > 50
                val desired = Color.alpha(ref[x]) > 140 && Color.green(ref[x]) > 160
                if (green) found++
                if (desired) total++
                if (green && desired) match++
            }
        }
        expected.recycle()
        report(
            "$w × $h  ${clock.textAt(timeMs)}   matched $match / $total text pixels, detected $found"
        )
        assertTrue(
            "Stamp misplaced or rotated",
            total > 150 && match > .74 * total && match > .72 * found,
        )
        return found
    }

    fun testVideos() {
        val source = File.createTempFile("stamp-pattern", ".mp4", ctx.cacheDir)
        val target = File.createTempFile("stamp-out", ".mp4", ctx.cacheDir)
        val job =
            Export(
                Format(720, 60),
                Codec.HEVC,
                6_000_000,
                Grade(STOCK.first(), false, false),
                timestamp = stamp,
            )
        val task =
            RenderTask(source, job, Destination("test", "DCIM/Supamera/Videos/", "({n})", false))
        try {
            for (angle in listOf(0, 90, 180, 270)) {
                syntheticClip(source, angle)
                val style = if (angle == 270) stamp.resumed(325, 15000) else stamp
                task.copy(job = job.copy(timestamp = style)).persist()
                val reloaded = RenderTask.read(task.record)
                assertEquals(style, reloaded.job.timestamp)
                val measurement = Movie(ctx).render(source, target, reloaded.job)
                assertEquals(60, measurement.frames)
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(target.path)
                    for (t in listOf(150L, 850L)) {
                        val pic =
                            checkNotNull(
                                r.getFrameAtTime(t * 1000L, MediaMetadataRetriever.OPTION_CLOSEST)
                            )
                        try {
                            checkText(pic, t, style)
                        } finally {
                            pic.recycle()
                        }
                    }
                } finally {
                    r.release()
                }
            }
        } finally {
            task.record.delete()
            source.delete()
            target.delete()
        }
    }

    fun testJpeg() {
        val base = Bitmap.createBitmap(720, 1280, Bitmap.Config.ARGB_8888)
        base.eraseColor(0xff191930.toInt())
        val data = ByteArrayOutputStream()
        base.compress(Bitmap.CompressFormat.JPEG, 95, data)
        base.recycle()
        val dest =
            Destination(
                "stamp-pattern-" + System.nanoTime(),
                "DCIM/Supamera/Photos/Natural/",
                "({n})",
                false,
            )
        val style = stamp.copy(style = stamp.style.copy(font = "Serif", size = 62))
        val uri =
            Library(ctx)
                .savePhoto(
                    decodePhoto(ImageDecoder.createSource(ByteBuffer.wrap(data.toByteArray()))),
                    Grade(STOCK.first(), false, false),
                    dest,
                    96,
                    timestamp = style,
                )
        try {
            val result = decodePhoto(ImageDecoder.createSource(ctx.contentResolver, uri))
            try {
                checkText(result, 0, style)
            } finally {
                result.recycle()
            }
        } finally {
            ctx.contentResolver.delete(uri, null, null)
        }
    }
}
