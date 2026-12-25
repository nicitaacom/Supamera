package com.nicitaacom.supamera

import android.content.Context
import android.media.*
import android.os.*
import android.view.Surface
import com.nicitaacom.supamera.photo.VideoCleaner
import java.io.File
import java.io.FileDescriptor
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.*

data class Export(
    val format: Format,
    val codec: Codec,
    val bitrate: Int,
    val grade: Grade,
    val stability: Int = 0,
    val startUs: Long = 0,
    val endUs: Long = Long.MAX_VALUE,
    val aspect: Float = 0f,
    val resumesUs: List<Long> = emptyList(),
    val inputFps: Int = 30,
    val timestamp: CaptureStamp? = null,
    val aiColor: Boolean = false,
)

data class Measurement(val frames: Int, val durationUs: Long, val audioUs: Long) {
    val rate
        get() = frames * 1_000_000.0 / durationUs
}

fun measure(path: File): Measurement = path.inputStream().use { measure(it.fd) }

fun measure(fd: FileDescriptor): Measurement {
    val media = MediaExtractor()
    try {
        media.setDataSource(fd)
        var frames = 0
        var duration = 0L
        var audio = 0L
        for (i in 0 until media.trackCount) {
            val f = media.getTrackFormat(i)
            val mime = f.getString(MediaFormat.KEY_MIME)!!
            if (mime.startsWith("audio/")) audio = f.getLong(MediaFormat.KEY_DURATION)
            if (mime.startsWith("video/")) {
                media.selectTrack(i)
                duration = f.getLong(MediaFormat.KEY_DURATION)
                while (media.sampleTime >= 0) {
                    frames++
                    media.advance()
                }
            }
        }
        check(frames > 0 && duration > 0) { "Empty clip" }
        return Measurement(frames, duration, audio)
    } finally {
        media.release()
    }
}

private fun MediaExtractor.select(type: String): MediaFormat? {
    for (i in 0 until trackCount) {
        val f = getTrackFormat(i)
        if (f.getString(MediaFormat.KEY_MIME)!!.startsWith("$type/")) {
            selectTrack(i)
            return f
        }
    }
    return null
}

class Movie(private val ctx: Context) {
    fun render(input: File, output: File, job: Export, progress: (Int) -> Unit = {}): Measurement =
        ParcelFileDescriptor.open(
                output,
                ParcelFileDescriptor.MODE_READ_WRITE or
                    ParcelFileDescriptor.MODE_CREATE or
                    ParcelFileDescriptor.MODE_TRUNCATE,
            )
            .use { render(input, it.fileDescriptor, job, progress) }

    fun render(
        input: File,
        output: FileDescriptor,
        job: Export,
        progress: (Int) -> Unit = {},
    ): Measurement {
        // Learn the whole path first. Without it the clip still exports, only shaky.
        val steady =
            if (job.stability > 0)
                steadyPath(input, job) { progress((it * STEADY_SHARE).toInt()) }
            else null
        val done = if (steady == null) 0 else STEADY_SHARE
        val mux = MediaMuxer(output, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val video = MediaExtractor()
        val audio = MediaExtractor()
        var encoder: MediaCodec? = null
        var decoder: MediaCodec? = null
        var sink: Surface? = null
        var source: Surface? = null
        var egl: Egl? = null
        var external: External? = null
        val signals = HandlerThread("DecodeEvents").apply { start() }
        try {
            video.setDataSource(input.path)
            audio.setDataSource(input.path)
            val inputFmt = requireNotNull(video.select("video")) { "No video track" }
            val audioFmt = audio.select("audio")
            val rotation = inputFmt.getInteger(MediaFormat.KEY_ROTATION, 0)
            inputFmt.setInteger(MediaFormat.KEY_ROTATION, 0)
            mux.setOrientationHint(rotation)
            val filmedW = inputFmt.getInteger(MediaFormat.KEY_WIDTH)
            val filmedH = inputFmt.getInteger(MediaFormat.KEY_HEIGHT)
            // Shrink a larger recording once, before any other step. Steady clips lose a
            // border later, so they keep that many more pixels.
            val needed = job.format.width / (steady?.crop ?: 1f)
            val shrink = min(1f, needed / max(filmedW, filmedH))
            val w = (filmedW * shrink / 2).roundToInt() * 2
            val h = (filmedH * shrink / 2).roundToInt() * 2
            // MediaRecorder may start the audio track before the sensor delivers a frame.
            // Shift both tracks by the same amount so export does not freeze on frame one.
            val begin = max(job.startUs, video.sampleTime.coerceAtLeast(0L))
            val end = min(job.endUs, inputFmt.getLong(MediaFormat.KEY_DURATION))
            var duration = end - begin
            // A clip that offers no sample frames still exports with its film look.
            val colors =
                if (job.aiColor)
                    runCatching { AiColor.forVideo(ctx, input, begin, end) }.getOrNull()
                else null
            val timeline =
                PauseTimeline(
                    job.resumesUs,
                    job.inputFps,
                    end,
                    audioFmt?.getLong(MediaFormat.KEY_DURATION, 0L) ?: 0L,
                )
            require(duration > 0)
            if (job.startUs > 0) video.seekTo(begin, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            if (audioFmt != null && begin > 0) {
                audio.seekTo(begin, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                while (audio.sampleTime in 0 until begin) audio.advance()
            }
            val includeAudio = audioFmt != null && audio.sampleTime in begin until end
            val fps = job.format.fps
            val ratio =
                if (job.aspect > 0f) {
                    if (rotation % 180 == 0) job.aspect else 1 / job.aspect
                } else w.toFloat() / h
            val side = job.format.width
            fun align(v: Float) = max(16, (v / 8).roundToInt() * 8)
            val ow = if (ratio >= 1) side else align(side * ratio)
            val oh = if (ratio >= 1) align(side / ratio) else side
            val sx = min(1f, ratio * h / w)
            val sy = min(1f, w / (ratio * h))
            val outputFmt =
                MediaFormat.createVideoFormat(job.codec.mime, ow, oh).apply {
                    setInteger(
                        MediaFormat.KEY_COLOR_FORMAT,
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
                    )
                    setInteger(MediaFormat.KEY_BIT_RATE, job.bitrate)
                    setInteger(MediaFormat.KEY_FRAME_RATE, fps)
                    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
                    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
                    setInteger(MediaFormat.KEY_PRIORITY, 1)
                }
            val enc = MediaCodec.createEncoderByType(job.codec.mime)
            encoder = enc
            enc.configure(outputFmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            sink = enc.createInputSurface()
            enc.start()
            val display = Egl(sink, background = true)
            egl = display
            val stream = External()
            external = stream
            val permits = Semaphore(0)
            stream.st.setOnFrameAvailableListener({ permits.release() }, Handler(signals.looper))
            source = Surface(stream.st)
            val dec = MediaCodec.createDecoderByType(inputFmt.getString(MediaFormat.KEY_MIME)!!)
            decoder = dec
            dec.configure(inputFmt, source, null, 0)
            dec.start()
            val motion by lazy(LazyThreadSafetyMode.NONE) { Motion(ctx, w, h) }
            val film = Film(ctx, learned = colors)
            // Clean each decoded exposure once, before estimating motion. At
            // 90 fps this avoids filtering three versions of each 30 fps frame.
            val look = job.grade.look
            val nightInput =
                if (look.night && job.grade.denoise > 0 && look.intensity > 0)
                    Film(ctx, live = true, denoiseOnly = true)
                else null
            // Steadying needs it too. A held picture makes every smeared frame stand out.
            val cleans = job.aiColor || nightInput != null || steady != null
            val cleaner = if (cleans) VideoCleaner(ctx, w, h) else null
            // Finer steps keep the average of many frames smooth in dark walls.
            var a = Frame(w, h, deep = cleaner != null)
            var b = Frame(w, h, deep = cleaner != null)
            val fresh = if (cleaner == null) null else Frame(w, h)
            val outputGrade =
                if (nightInput == null) job.grade else job.grade.copy(denoise = 0, sharpen = 0f)
            val timestamp = job.timestamp?.let { MovieStamp(it, ow, oh, rotation) }
            val outInfo = MediaCodec.BufferInfo()
            val inInfo = MediaCodec.BufferInfo()
            val soundInfo = MediaCodec.BufferInfo()
            val audioBuf = direct(512 * 1024)
            var vTrack = -1
            var aTrack = -1
            var encoded = 0
            var written = -1L
            fun audioTo(time: Long) {
                if (aTrack < 0) return
                while (audio.sampleTime in 0 until min(end, begin + time)) {
                    if (audio.sampleTime >= begin) {
                        audioBuf.clear()
                        val size = audio.readSampleData(audioBuf, 0)
                        if (size < 0) break
                        soundInfo.set(
                            0,
                            size,
                            audio.sampleTime - begin,
                            MediaCodec.BUFFER_FLAG_KEY_FRAME,
                        )
                        mux.writeSampleData(aTrack, audioBuf, soundInfo)
                    }
                    audio.advance()
                }
            }
            fun drain(final: Boolean = false) {
                var idle = 0
                while (true) {
                    val idx = enc.dequeueOutputBuffer(outInfo, if (final) 10000L else 0L)
                    when {
                        idx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                            if (!final) return
                            check(++idle < 1200) { "Encoder timed out" }
                        }
                        idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            vTrack = mux.addTrack(enc.outputFormat)
                            if (includeAudio) aTrack = mux.addTrack(checkNotNull(audioFmt))
                            mux.start()
                        }
                        idx >= 0 -> {
                            idle = 0
                            if (
                                outInfo.size > 0 &&
                                    outInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0
                            ) {
                                check(outInfo.presentationTimeUs > written) {
                                    "Encoder changed frame order"
                                }
                                mux.writeSampleData(vTrack, enc.getOutputBuffer(idx)!!, outInfo)
                                written = outInfo.presentationTimeUs
                                audioTo(written)
                                encoded++
                            }
                            enc.releaseOutputBuffer(idx, false)
                            if (outInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                        }
                    }
                }
            }
            var tick = 0L
            var lastFrameMs = 0L
            fun time() = tick * 1_000_000L / fps
            var lastProgress = -1
            val crop = steady?.crop ?: 1f
            fun emit(id: Int) {
                if (Thread.interrupted()) throw InterruptedException()
                while (RenderService.capturing) Thread.sleep(60)
                drain()
                val us = time()
                screen(ow, oh)
                film.draw(
                    id,
                    w,
                    h,
                    outputGrade,
                    us / 1e6f,
                    sx * crop,
                    sy * crop,
                    steady?.dx ?: 0f,
                    steady?.dy ?: 0f,
                    steady?.roll ?: 0f,
                )
                // The recording clock starts before the first picture. Pause jumps
                // already include the wall time lost at each resume. Adding the
                // encoder's discarded gap here would count part of a pause twice.
                timestamp?.draw((begin + us) / 1000L)
                display.swap(us * 1000)
                tick++
                val percent = done + (us * (100 - done) / duration).toInt()
                if (percent != lastProgress) {
                    lastProgress = percent
                    progress(percent)
                }
                if (time() < duration) {
                    val wait = RenderService.pacing.delayMs(SystemClock.uptimeMillis(), lastFrameMs)
                    if (wait > 0) Thread.sleep(wait)
                    lastFrameMs = SystemClock.uptimeMillis()
                }
            }
            var inputEnded = false
            var sourcePrev = -1L
            var prev = -1L
            var stalled = SystemClock.elapsedRealtime()
            while (true) {
                if (Thread.interrupted()) throw InterruptedException()
                // Yield GPU time to a new take. Keep the existing export's timestamps intact.
                if (RenderService.capturing) {
                    while (RenderService.capturing) Thread.sleep(60)
                    stalled = SystemClock.elapsedRealtime()
                }
                if (!inputEnded) {
                    val idx = dec.dequeueInputBuffer(1200)
                    if (idx >= 0) {
                        val sample = video.sampleTime
                        val n =
                            if (sample < 0) -1
                            else video.readSampleData(dec.getInputBuffer(idx)!!, 0)
                        if (n < 0) {
                            dec.queueInputBuffer(idx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEnded = true
                        } else {
                            dec.queueInputBuffer(idx, 0, n, sample, 0)
                            video.advance()
                        }
                    }
                }
                val idx = dec.dequeueOutputBuffer(inInfo, 2500)
                if (idx < 0) {
                    check(SystemClock.elapsedRealtime() - stalled < 15000) { "Decoder timed out" }
                    continue
                }
                val sourceTime = inInfo.presentationTimeUs
                val show =
                    inInfo.size > 0 &&
                        sourceTime >= begin &&
                        sourceTime < end &&
                        sourceTime > sourcePrev
                dec.releaseOutputBuffer(idx, show)
                if (show) {
                    // A lens switch leaves a real gap while audio continues. Keep that
                    // time, but never estimate motion between two different cameras.
                    val cut =
                        timeline.atCut(sourcePrev, sourceTime) ||
                            (sourcePrev >= 0 && sourceTime - sourcePrev >= 250_000)
                    val from = sourcePrev
                    sourcePrev = sourceTime
                    val ts = sourceTime - timeline.removedUs
                    duration = end - begin - timeline.removedUs
                    check(permits.tryAcquire(4, TimeUnit.SECONDS)) { "Video texture timed out" }
                    val decoded = fresh ?: b
                    if (nightInput == null) stream.copy(decoded)
                    else {
                        stream.acquire()
                        decoded.target()
                        nightInput.drawPreview(
                            stream,
                            w,
                            h,
                            job.grade,
                            0f,
                            0,
                            false,
                        )
                    }
                    val follows = !cut && prev >= 0 && ts - prev in 1..80_000L
                    cleaner?.clean(decoded, a.takeIf { follows }, b)
                    if (prev >= 0) {
                        val first = time() + begin
                        if (first < ts) {
                            val need =
                                first > prev + 500 && first < ts - 500 ||
                                    first + 1_000_000L / fps < ts - 500
                            if (need && !cut) motion.estimate(a, b)
                            while (time() + begin < ts && time() < duration) {
                                val t =
                                    ((time() + begin - prev).toFloat() / (ts - prev)).coerceIn(
                                        0f,
                                        1f,
                                    )
                                val id =
                                    if (need && !cut) motion.between(a, b, t)
                                    else if (t < .5f) a.id else b.id
                                val shown =
                                    if (need && !cut) motion.phase(t) else if (t < .5f) 0f else 1f
                                // Hold the smooth path still while a cut holds the picture.
                                steady?.place(from, sourceTime, shown, if (cut) shown else t)
                                emit(id)
                            }
                        }
                    }
                    val swap = a
                    a = b
                    b = swap
                    prev = ts
                }
                stalled = SystemClock.elapsedRealtime()
                if (inInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0 || sourceTime >= end)
                    break
            }
            check(prev >= 0) { "No frames decoded" }
            steady?.place(sourcePrev, sourcePrev, 1f, 1f)
            while (time() < duration) emit(a.id)
            enc.signalEndOfInputStream()
            drain(true)
            check(encoded.toLong() == tick) { "Encoder dropped frames ($encoded / $tick)" }
            audioTo(duration)
            mux.stop()
            progress(100)
        } finally {
            runCatching { decoder?.release() }
            source?.release()
            external?.close()
            runCatching { egl?.close() }
            sink?.release()
            runCatching { encoder?.release() }
            runCatching { mux.release() }
            video.release()
            audio.release()
            signals.quitSafely()
        }
        val result = measure(output)
        check(abs(result.rate - job.format.fps) < max(1.0, job.format.fps * .04)) {
            "Incorrect playback rate"
        }
        return result
    }

    private fun steadyPath(input: File, job: Export, progress: (Float) -> Unit) =
        try {
            PathReader.read(ctx, input, job, progress)
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("Supamera", "Could not read the camera path", e)
            null
        }

    private companion object {
        const val STEADY_SHARE = 40
    }
}
