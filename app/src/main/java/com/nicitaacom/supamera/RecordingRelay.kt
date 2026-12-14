package com.nicitaacom.supamera

import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.os.Handler
import android.os.SystemClock
import android.view.Surface
import java.io.Closeable
import kotlin.math.*

// Only a take that switches cameras needs this pass. The original recorder keeps its
// dimensions, orientation, audio source and clock. Feed it ungraded sensor frames so
// the normal background render still applies the look and timestamp exactly once.
internal class RecordingRelay(
    sink: Surface,
    private val format: Format,
    private val handler: Handler,
    private val failure: () -> Unit,
) : Closeable {
    private val egl = Egl(sink)
    private var input: External? = null
    private var output: Surface? = null
    val surface
        get() = checkNotNull(output)

    private var lastNs = 0L

    fun attach(lens: Lens, rotation: Int) {
        releaseCamera()
        val map = lens.c[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]!!
        val sizes = map.getOutputSizes(SurfaceTexture::class.java).toList()
        val size =
            sizes
                .filter { it.width <= format.width }
                .ifEmpty { sizes }
                .minBy {
                    abs(it.width.toDouble() / it.height - 16.0 / 9) * 100000 +
                        abs(it.width - format.width)
                }
        val ratio =
            if (rotation % 180 == 0) size.width.toFloat() / size.height
            else size.height.toFloat() / size.width
        val dst = format.width.toFloat() / format.height
        val sx = min(1f, dst / ratio)
        val sy = min(1f, ratio / dst)
        val source = External(cameraInput = true)
        input = source
        source.st.setDefaultBufferSize(size.width, size.height)
        output = Surface(source.st)
        source.st.setOnFrameAvailableListener(
            {
                if (source !== input) return@setOnFrameAvailableListener
                try {
                    source.acquire()
                    // Camera timestamps may include deep sleep. The recorder's SURFACE input
                    // uses the monotonic clock, even after a direct Camera2 connection.
                    val ns =
                        recorderTimestamp(
                            source.st.timestamp,
                            System.nanoTime(),
                            SystemClock.elapsedRealtimeNanos(),
                        )
                    if (ns <= lastNs) return@setOnFrameAvailableListener
                    screen(format.width, format.height)
                    source.draw(rotation, false, sx, sy)
                    egl.swap(ns)
                    lastNs = ns
                } catch (_: Exception) {
                    failure()
                }
            },
            handler,
        )
    }

    private fun releaseCamera() {
        output?.release()
        output = null
        input?.st?.setOnFrameAvailableListener(null)
        input?.close()
        input = null
    }

    override fun close() {
        releaseCamera()
        egl.close()
    }
}
