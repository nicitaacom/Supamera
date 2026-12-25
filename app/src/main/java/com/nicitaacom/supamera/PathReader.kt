package com.nicitaacom.supamera

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.*
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import java.io.File
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.*

/** Copies the brightness of a frame to the CPU at a reduced size. */
internal class LumaReader(context: Context, w: Int, h: Int, longest: Int) {
    private val shrink = context.shader("luma")
    private val level = generateSequence(0) { it + 1 }.first { max(w, h) shr it <= longest }
    private val small = Frame(max(w shr level, 8), max(h shr level, 8))
    private val pixels = direct(small.w * small.h * 4)
    val w = small.w
    val h = small.h

    fun read(from: Frame, to: LumaPicture) {
        small.target()
        from.withMipmaps {
            shrink.use()
            shrink.bind("frame", from.id)
            shrink.f("level", level.toFloat())
            shrink.draw()
        }
        small.read(pixels)
        for (i in to.fine.indices) to.fine[i] = (pixels.get(i * 4).toInt() and 255).toFloat()
        to.shrink()
    }
}

/** Plays a recording once, without showing it, to learn how the camera moved. */
internal object PathReader {
    fun read(ctx: Context, input: File, job: Export, progress: (Float) -> Unit): SteadyPath {
        val video = MediaExtractor()
        var decoder: MediaCodec? = null
        var surface: Surface? = null
        var stream: External? = null
        var egl: Egl? = null
        val signals = HandlerThread("PathEvents").apply { start() }
        try {
            video.setDataSource(input.path)
            val track =
                (0 until video.trackCount).first {
                    video.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video")
                }
            video.selectTrack(track)
            val format = video.getTrackFormat(track)
            format.setInteger(MediaFormat.KEY_ROTATION, 0)
            val w = format.getInteger(MediaFormat.KEY_WIDTH)
            val h = format.getInteger(MediaFormat.KEY_HEIGHT)
            val begin = max(job.startUs, video.sampleTime.coerceAtLeast(0L))
            val end = min(job.endUs, format.getLong(MediaFormat.KEY_DURATION))
            if (job.startUs > 0) video.seekTo(begin, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            egl = Egl(background = true)
            val external = External()
            stream = external
            val ready = Semaphore(0)
            external.st.setOnFrameAvailableListener(
                { _: SurfaceTexture -> ready.release() },
                Handler(signals.looper),
            )
            surface = Surface(external.st)
            val dec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
            decoder = dec
            dec.configure(format, surface, null, 0)
            dec.start()
            val frame = Frame(w, h)
            val reader = LumaReader(ctx, w, h, 240)
            val camera = CameraMotion(reader.w, reader.h)
            var before = LumaPicture(reader.w, reader.h)
            var after = LumaPicture(reader.w, reader.h)
            val times = ArrayList<Long>()
            val steps = ArrayList<FloatArray>()
            val info = MediaCodec.BufferInfo()
            var inputEnded = false
            var moved = SystemClock.elapsedRealtime()
            while (true) {
                if (Thread.interrupted()) throw InterruptedException()
                while (RenderService.capturing) {
                    Thread.sleep(60)
                    moved = SystemClock.elapsedRealtime()
                }
                if (!inputEnded) {
                    val slot = dec.dequeueInputBuffer(1200)
                    if (slot >= 0) {
                        val time = video.sampleTime
                        val size =
                            if (time < 0) -1 else video.readSampleData(dec.getInputBuffer(slot)!!, 0)
                        if (size < 0) {
                            val done = MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            dec.queueInputBuffer(slot, 0, 0, 0, done)
                            inputEnded = true
                        } else {
                            dec.queueInputBuffer(slot, 0, size, time, 0)
                            video.advance()
                        }
                    }
                }
                val slot = dec.dequeueOutputBuffer(info, 2500)
                if (slot < 0) {
                    check(SystemClock.elapsedRealtime() - moved < 15000) { "Decoder timed out" }
                    continue
                }
                moved = SystemClock.elapsedRealtime()
                val time = info.presentationTimeUs
                val last = times.lastOrNull() ?: -1L
                val show = info.size > 0 && time in begin until end && time > last
                dec.releaseOutputBuffer(slot, show)
                if (show) {
                    check(ready.tryAcquire(4, TimeUnit.SECONDS)) { "Video texture timed out" }
                    external.copy(frame)
                    reader.read(frame, after)
                    val step = FloatArray(3)
                    // A pause or a lens switch jumps to a new picture. That is not a shake.
                    val cut = last < 0 || time - last >= 250_000 || job.resumedAt(last, time)
                    if (!cut) {
                        camera.estimate(before, after)
                        camera.likely.let {
                            step[0] = it[0]
                            step[1] = it[3]
                            step[2] = (it[4] * h / w - it[2] * w / h) / 2
                        }
                    }
                    times.add(time)
                    steps.add(step)
                    val spare = before
                    before = after
                    after = spare
                    progress((time - begin).toFloat() / (end - begin))
                }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || time >= end) break
            }
            return SteadyPath(times.toLongArray(), steps, w, h, job.stability)
        } finally {
            runCatching { decoder?.release() }
            surface?.release()
            runCatching { stream?.close() }
            runCatching { egl?.close() }
            video.release()
            signals.quitSafely()
        }
    }

    private fun Export.resumedAt(from: Long, to: Long) =
        to - from >= 100_000 && resumesUs.any { it in from - 180_000..to + 120_000 }
}
