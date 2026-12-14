package com.nicitaacom.supamera

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES30.*
import android.os.*
import android.view.Choreographer
import android.view.Surface
import java.nio.ByteBuffer
import kotlin.math.*

class Preview(
    private val context: Context,
    private val window: Surface,
    private val ready: (SurfaceTexture) -> Unit,
    private val stats: (IntArray, Int) -> Unit,
    private val failure: (String) -> Unit,
) {
    private val worker =
        HandlerThread("Viewfinder", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val queue = Handler(worker.looper)
    private val ui = Handler(Looper.getMainLooper())
    private var egl: Egl? = null
    private var source: External? = null
    private lateinit var film: Film
    private lateinit var meter: Frame
    private val pack = IntArray(1)
    private var fence = 0L
    private val bytes = 80 * 48 * 4
    @Volatile var screenHz = 0
    private var smooth: LiveMotion? = null
    private var vsync: Choreographer? = null
    private var scheduled = false
    private var simple = false
    private val refresh =
        Choreographer.FrameCallback { timeNs ->
            scheduled = false
            val live = smooth
            if (active && !covered && live != null && live.hasWork) {
                try {
                    val s = size
                    live.present(s.width, s.height, timeNs, screenHz.coerceAtLeast(30))
                    egl!!.swap()
                    if (live.hasWork) schedule()
                } catch (_: Exception) {
                    directPreview()
                }
            }
        }

    private fun schedule() {
        if (scheduled) return
        scheduled = true
        vsync!!.postFrameCallback(refresh)
    }

    private fun directPreview() {
        simple = true
        smooth?.close()
        smooth = null
        vsync?.removeFrameCallback(refresh)
        scheduled = false
    }

    @Volatile var histogram = false
    private var lastMeter = 0L
    private var start = 0L
    private var lastTimestamp = 0L
    @Volatile var rotation = 0
    @Volatile var mirror = false
    @Volatile var grade = Grade(STOCK[0], true, true)
    @Volatile var size = android.util.Size(1, 1)
    @Volatile var active = true
    @Volatile var covered = false

    fun start() {
        queue.post {
            try {
                egl = Egl(window)
                film = Film(context, live = true)
                meter = Frame(80, 48)
                glGenBuffers(1, pack, 0)
                glBindBuffer(GL_PIXEL_PACK_BUFFER, pack[0])
                glBufferData(GL_PIXEL_PACK_BUFFER, bytes, null, GL_STREAM_READ)
                glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
                val src = External(cameraInput = true)
                source = src
                src.st.setOnFrameAvailableListener(
                    {
                        if (active)
                            try {
                                draw(src)
                            } catch (e: Exception) {
                                active = false
                                ui.post { failure(e.message ?: "Preview stopped") }
                            }
                    },
                    queue,
                )
                ui.post { if (active) ready(src.st) }
            } catch (e: Exception) {
                active = false
                ui.post { failure(e.message ?: "OpenGL unavailable") }
            }
        }
    }

    private fun draw(src: External) {
        val s = size
        val angle = rotation
        val flip = mirror
        val settings = grade
        src.acquire()
        // Keep draining camera buffers without shading an invisible viewfinder.
        if (covered) {
            smooth?.reset()
            return
        }
        val timestamp = src.st.timestamp
        // Several callbacks may be queued even though updateTexImage already
        // selected the newest camera buffer. Never interpolate a duplicate.
        if (timestamp > 0L && timestamp == lastTimestamp) return
        lastTimestamp = timestamp
        val now = SystemClock.uptimeMillis()
        if (start == 0L) start = now
        collectMeter()
        if (
            fence == 0L &&
                (settings.smart || histogram) &&
                now - lastMeter > if (histogram) 250 else 650
        ) {
            lastMeter = now
            // Sample the original feed without rendering another full-resolution image.
            src.drawTo(meter, angle, flip)
            glBindBuffer(GL_PIXEL_PACK_BUFFER, pack[0])
            glReadPixels(0, 0, meter.w, meter.h, GL_RGBA, GL_UNSIGNED_BYTE, 0)
            glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
            fence = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0)
        }
        if (screenHz >= 50 && !simple && s.width > 1 && s.height > 1) {
            try {
                val live =
                    smooth
                        ?: LiveMotion(context).also {
                            smooth = it
                            vsync = Choreographer.getInstance()
                        }
                val previous = live.stage(s.width, s.height, angle, flip, settings, timestamp)
                film.drawPreview(
                    src,
                    s.width,
                    s.height,
                    settings,
                    (now - start) / 1000f,
                    angle,
                    flip,
                    motionInput = true,
                    previous = previous,
                )
                live.prepare()
                glFlush()
                schedule()
                return
            } catch (_: Exception) {
                // Older graphics drivers may not support the additional pass.
                directPreview()
            }
        }
        if (smooth?.hasWork == true) smooth?.reset()
        screen(s.width, s.height)
        film.drawPreview(src, s.width, s.height, settings, (now - start) / 1000f, angle, flip)
        egl!!.swap()
    }

    // Read only once the GPU has finished. Blocking here used to cost a display
    // frame each time the exposure meter sampled the preview.
    private fun collectMeter() {
        if (fence == 0L || glClientWaitSync(fence, 0, 0L) == GL_TIMEOUT_EXPIRED) return
        glDeleteSync(fence)
        fence = 0L
        glBindBuffer(GL_PIXEL_PACK_BUFFER, pack[0])
        val buffer =
            glMapBufferRange(GL_PIXEL_PACK_BUFFER, 0, bytes, GL_MAP_READ_BIT) as? ByteBuffer
        try {
            if (buffer == null) return
            val bins = IntArray(64)
            var clipped = 0
            repeat(meter.w * meter.h) {
                val r = buffer.get().toInt() and 255
                val g = buffer.get().toInt() and 255
                val b = buffer.get().toInt() and 255
                buffer.get()
                bins[(54 * r + 183 * g + 19 * b) shr 10]++
                if (minOf(r, g, b) > 242) clipped++
            }
            ui.post { if (active) stats(bins, clipped) }
        } finally {
            if (buffer != null) glUnmapBuffer(GL_PIXEL_PACK_BUFFER)
            glBindBuffer(GL_PIXEL_PACK_BUFFER, 0)
        }
    }

    fun close(after: (() -> Unit)? = null) {
        active = false
        queue.post {
            directPreview()
            source?.close()
            egl?.close()
            window.release()
            worker.quitSafely()
            if (after != null) ui.post(after)
        }
    }
}
