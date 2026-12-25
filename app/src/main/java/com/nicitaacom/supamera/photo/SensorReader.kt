package com.nicitaacom.supamera.photo

import android.graphics.ImageFormat
import android.graphics.RectF
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import java.io.Closeable

/** Takes a series of sensor pictures while the camera runs. Everything happens on [handler]. */
class SensorReader(private val layout: SensorLayout, private val handler: Handler) : Closeable {
    private val reader =
        ImageReader.newInstance(layout.size.w, layout.size.h, ImageFormat.RAW10, 3)
    private var series: SensorSeries? = null
    private var missing = 0
    private var requested = false
    private var done: ((Boolean) -> Unit)? = null
    private val giveUp = Runnable { finish(false) }

    val surface
        get() = reader.surface

    init {
        val listener =
            ImageReader.OnImageAvailableListener { r ->
                r.acquireNextImage()?.use { image ->
                    if (done != null) series?.add(image)
                    missing--
                    next()
                }
            }
        reader.setOnImageAvailableListener(listener, handler)
    }

    /**
     * Calls [shutter] when the first exposure starts, and [then] once the camera is completely
     * finished with the series. A photo requested any earlier can confuse the camera: on the SHARK 9
     * the rear lens never sends it and the front lens shuts down. [then] gets false if it failed.
     */
    fun capture(
        session: CameraCaptureSession,
        request: CaptureRequest,
        count: Int,
        crop: RectF,
        rotation: Int,
        shutter: () -> Unit,
        then: (Boolean) -> Unit,
    ) {
        series?.close()
        series = SensorSeries(layout, crop, rotation)
        missing = count
        requested = true
        done = then
        val progress =
            object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureStarted(
                    s: CameraCaptureSession,
                    r: CaptureRequest,
                    timestamp: Long,
                    frameNumber: Long,
                ) = shutter()

                override fun onCaptureFailed(
                    s: CameraCaptureSession,
                    r: CaptureRequest,
                    failure: CaptureFailure,
                ) {
                    missing--
                }

                override fun onCaptureSequenceCompleted(
                    s: CameraCaptureSession,
                    sequenceId: Int,
                    frameNumber: Long,
                ) {
                    requested = false
                    next()
                }

                override fun onCaptureSequenceAborted(s: CameraCaptureSession, sequenceId: Int) =
                    finish(false)
            }
        session.captureBurst(List(count) { request }, progress, handler)
        handler.postDelayed(giveUp, 4000)
    }

    private fun next() {
        if (missing <= 0 && !requested) finish(series?.pictures?.isNotEmpty() == true)
    }

    private fun finish(success: Boolean) {
        handler.removeCallbacks(giveUp)
        val then = done ?: return
        done = null
        if (!success) take()?.close()
        then(success)
    }

    /** The finished series, or null. The caller closes it. */
    fun take(): SensorSeries? = series.also { series = null }

    override fun close() {
        handler.removeCallbacks(giveUp)
        done = null
        take()?.close()
        reader.close()
    }
}
