@file:Suppress("DEPRECATION")

package com.nicitaacom.supamera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.hardware.camera2.*
import android.hardware.camera2.CameraCharacteristics as C
import android.hardware.camera2.CaptureRequest as Rq
import android.hardware.camera2.params.MeteringRectangle
import android.media.*
import android.os.*
import android.util.Range
import android.view.Surface
import com.nicitaacom.supamera.photo.SensorReader
import com.nicitaacom.supamera.photo.Shot
import java.io.File
import kotlin.math.*

class CameraEngine(val context: Context, val prefs: Settings, val listener: Listener) {
    interface Listener {
        fun ready(lens: Lens)

        fun status(iso: Int, ns: Long)

        fun error(reason: String)

        fun warning(reason: String) {}

        fun disconnected(reason: String) = error(reason)

        fun started(route: Route)

        fun recordingLensChanged(lens: Lens, controls: Controls) {}

        fun movie(file: File, route: Route)

        fun shutter() {}

        /** The photo needs several exposures. The phone should not move until they are done. */
        fun holdStill() {}

        fun photo(shot: Shot)
    }

    private val worker = HandlerThread("Camera2", Process.THREAD_PRIORITY_DISPLAY).apply { start() }
    private val h = Handler(worker.looper)
    private val ui = Handler(Looper.getMainLooper())
    private val manager = context.getSystemService(CameraManager::class.java)
    val lenses =
        manager.cameraIdList.mapNotNull { id ->
            runCatching { Lens(id, manager.getCameraCharacteristics(id)) }.getOrNull()
        }
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var preview: Surface? = null
    private var texture: SurfaceTexture? = null
    private var jpeg: ImageReader? = null
    private var raw: ImageReader? = null
    private var sensor: SensorReader? = null
    /** Lenses that list sensor data but do not deliver it. */
    private val withoutSensor = HashSet<String>()
    private var rec: MediaRecorder? = null
    private var target: Surface? = null
    private var persistent: Surface? = null
    private var preparedInput: Format? = null
    private var canReuse = true
    private var recording = false
    private var paused = false
    private var startedUs = 0L
    private var pauseUs = 0L
    private val resumes = mutableListOf<Long>()

    private fun nowUs() = SystemClock.elapsedRealtimeNanos() / 1000

    private var file: File? = null
    private var route: Route? = null
    private lateinit var lens: Lens
    private var opts = Controls()
    private var iso = 100
    private var ns = 10_000_000L
    private var heldIso = 0
    private var heldNs = 0L
    private var lastStatus = 0L
    private var epoch = 0
    private var opening: Int? = null
    private var connectAfterClose = false
    private var generation = 0
    private var focusToken = 0
    private var captureToken = 0
    private var shutterToken = 0
    private var photoRotation = 0
    private val exposures = ArrayList<ByteArray>()
    private var wanted = 1
    private var pendingRaw: Image? = null
    private var photoResult: TotalCaptureResult? = null
    private var still = false

    private fun report(s: String) {
        ui.post { listener.error(s) }
    }

    private fun warn(s: String) {
        ui.post { listener.warning(s) }
    }

    private fun stopSession() {
        generation++
        runCatching { session?.stopRepeating() }
        runCatching { session?.close() }
        session = null
    }

    private fun clearReaders() {
        captureToken++
        still = false
        pendingRaw?.close()
        pendingRaw = null
        exposures.clear()
        photoResult = null
        jpeg?.close()
        raw?.close()
        sensor?.close()
        jpeg = null
        raw = null
        sensor = null
    }

    private fun closeDevice() {
        connectAfterClose = false
        epoch++
        focusToken++
        if (rec != null) finishMovie(false)
        stopSession()
        releaseInput()
        device?.close()
        device = null
        clearReaders()
        preview?.release()
        preview = null
        texture = null
    }

    fun close(after: () -> Unit = {}) {
        h.post {
            closeDevice()
            after()
        }
    }

    fun destroy() {
        h.post {
            closeDevice()
            worker.quitSafely()
        }
    }

    fun open(which: Lens, surface: SurfaceTexture, settings: Controls) {
        h.post {
            closeDevice()
            lens = which
            canReuse = true
            opts = settings
            texture = surface
            preview = Surface(surface)
            connect()
        }
    }

    // STOP can arrive between openCamera and onOpened. Wait until that camera
    // can be closed before opening another on phones with a single camera slot.
    private fun currentCamera(camera: CameraDevice, version: Int): Boolean {
        val pending = opening == version
        if (pending) opening = null
        if (version == epoch) return true
        camera.close()
        if (pending && connectAfterClose) {
            connectAfterClose = false
            connect()
        }
        return false
    }

    @SuppressLint("MissingPermission")
    private fun connect() {
        if (opening != null) {
            connectAfterClose = true
            return
        }
        val version = epoch
        opening = version
        try {
            setSize()
            manager.openCamera(
                lens.id,
                object : CameraDevice.StateCallback() {
                    override fun onOpened(camera: CameraDevice) {
                        if (!currentCamera(camera, version)) return
                        device = camera
                        if (change != null) configure() else makePreview()
                    }

                    override fun onDisconnected(camera: CameraDevice) =
                        lost(camera, "Camera disconnected")

                    override fun onError(camera: CameraDevice, error: Int) =
                        lost(camera, "Camera unavailable ($error)")

                    fun lost(camera: CameraDevice, message: String) {
                        if (!currentCamera(camera, version)) return
                        camera.close()
                        if (change != null) recoverLens()
                        else {
                            closeDevice()
                            ui.post { listener.disconnected(message) }
                        }
                    }
                },
                h,
            )
        } catch (e: Exception) {
            opening = null
            if (change != null) recoverLens()
            else report("Could not open this lens. ${e.message.orEmpty().take(80)}")
        }
    }

    private data class LensChange(
        val from: Lens,
        val controls: Controls,
        val display: Int,
        val direct: Boolean,
    )

    private var change: LensChange? = null
    private var relay: RecordingRelay? = null
    private var takeRotation = 0

    fun switchRecordingLens(which: Lens, display: Int) {
        h.post {
            if (!recording || change != null || which.id == lens.id) return@post
            change = LensChange(lens, opts, display, relay == null)
            val next =
                Controls(
                    ev = opts.ev,
                    wb = opts.wb,
                    iso = if (which.manual) opts.iso else 0,
                    shutter = if (which.manual) opts.shutter else 0,
                )
            reconnect(which, next)
        }
    }

    private fun detachLens() {
        epoch++
        focusToken++
        stopSession()
        device?.close()
        device = null
    }

    private fun reconnect(next: Lens, settings: Controls) {
        val swap = checkNotNull(change)
        detachLens()
        lens = next
        opts = settings
        val version = epoch
        try {
            if (next.id == swap.from.id && swap.direct) {
                // A device can reject a second texture stream. Restore the exact
                // recorder connection used before the failed switch in that case.
                relay?.close()
                relay = null
            } else {
                val bridge =
                    relay
                        ?: RecordingRelay(
                                checkNotNull(target),
                                route!!.plan.input,
                                h,
                                ::relayFailed,
                            )
                            .also { relay = it }
                bridge.attach(next, recordingRotation(next.rotation(swap.display), takeRotation))
            }
            connect()
            h.postDelayed({ if (version == epoch && change === swap) recoverLens() }, 4000)
        } catch (_: Exception) {
            recoverLens()
        }
    }

    private fun relayFailed() {
        if (!recording) return
        if (change != null) recoverLens()
        else {
            finishMovie(true)
            warn("Camera feed stopped. Saving the recording.")
        }
    }

    private fun recoverLens() {
        val swap = change ?: return
        if (lens.id != swap.from.id) {
            warn("Could not switch cameras. Returning to the previous lens.")
            reconnect(swap.from, swap.controls)
        } else {
            finishMovie(true)
            warn("Could not resume the camera. Saving the recording.")
        }
    }

    private fun setSize() {
        val fast = route?.plan?.input?.takeIf { it.fast && relay == null }
        val normal = lens.preview(opts.video)
        texture!!.setDefaultBufferSize(fast?.width ?: normal.width, fast?.height ?: normal.height)
    }

    private fun newRecorder() =
        if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else MediaRecorder()

    private fun MediaRecorder.videoInput(r: Route) {
        val f = r.plan.input
        setVideoSource(MediaRecorder.VideoSource.SURFACE)
        setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        setVideoSize(f.width, f.height)
        setVideoFrameRate(f.fps)
        setVideoEncodingBitRate(
            r.inputCodec.limit(f, targetBitrate(f, 0, 0, r.inputCodec != Codec.AVC))
                // This file is temporary, but a long 4K take must still fit on the phone.
                .coerceAtMost(60_000_000)
        )
        setVideoEncoder(r.inputCodec.encoder)
    }

    private fun releaseInput() {
        persistent?.release()
        persistent = null
        preparedInput = null
    }

    // Configure the recording stream alongside preview. No frames are sent to it until
    // Record is pressed. Preparing its buffer dimensions requires no microphone access.
    private fun prepareInput(r: Route) {
        if (!canReuse || r.plan.input.fast || preparedInput == r.plan.input) return
        releaseInput()
        try {
            val surface = MediaCodec.createPersistentInputSurface()
            persistent = surface
            val scratch = File.createTempFile("size-", ".mp4", context.cacheDir)
            try {
                val m = newRecorder()
                try {
                    m.videoInput(r)
                    m.setInputSurface(surface)
                    m.setOutputFile(scratch)
                    m.prepare()
                    preparedInput = r.plan.input
                } finally {
                    m.release()
                }
            } finally {
                scratch.delete()
            }
        } catch (_: Exception) {
            releaseInput()
            canReuse = false
        }
    }

    fun refreshInput() {
        h.post {
            if (
                device != null &&
                    rec == null &&
                    opts.video &&
                    canReuse &&
                    preparedInput != prefs.route(lens, true).plan.input
            )
                makePreview()
        }
    }

    private fun makePreview(withRaw: Boolean = prefs.raw) {
        if (device == null) return
        stopSession()
        clearReaders()
        try {
            setSize()
            if (opts.video) prepareInput(prefs.route(lens, true))
            if (!opts.video) {
                val size = lens.jpeg
                jpeg =
                    ImageReader.newInstance(size.width, size.height, ImageFormat.JPEG, 2).also {
                        it.setOnImageAvailableListener(
                            { reader ->
                                reader.acquireNextImage()?.use { image ->
                                    if (still) {
                                        val b = image.planes[0].buffer
                                        exposures += ByteArray(b.remaining()).also { b.get(it) }
                                        deliverPhoto()
                                    }
                                }
                            },
                            h,
                        )
                    }
                if (withRaw)
                    lens.dng?.let { sz ->
                        raw =
                            ImageReader.newInstance(sz.width, sz.height, ImageFormat.RAW_SENSOR, 2)
                                .also {
                                    it.setOnImageAvailableListener(
                                        { r ->
                                            val image = r.acquireNextImage()
                                            if (still) {
                                                pendingRaw?.close()
                                                pendingRaw = image
                                                deliverPhoto()
                                            } else image?.close()
                                        },
                                        h,
                                    )
                                }
                    }
                if (raw == null && lens.id !in withoutSensor)
                    sensor = lens.sensor?.let { SensorReader(it, h) }
            }
            configure()
        } catch (e: Exception) {
            report("Preview failed. ${e.message.orEmpty().take(80)}")
        }
    }

    /** Merge normal photos from now on. */
    internal fun doWithoutSensor() {
        withoutSensor += lens.id
        makePreview()
    }

    private fun configure() {
        val d = device ?: return
        val version = ++generation
        val outputs =
            listOfNotNull(
                preview,
                relay?.surface ?: target ?: persistent,
                jpeg?.surface,
                raw?.surface,
                sensor?.surface,
            )
        val cb =
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (version != generation) {
                        s.close()
                        return
                    }
                    session = s
                    try {
                        repeatRequest()
                        // Switching replaces only the camera session. The recorder is already
                        // running.
                        if (change != null) return
                        val r = route
                        if (rec != null && r != null) {
                            rec!!.start()
                            startedUs = nowUs()
                            recording = true
                            ui.post { listener.started(r) }
                        } else {
                            val current = lens
                            ui.post { listener.ready(current) }
                        }
                    } catch (e: Exception) {
                        failed(e.message.orEmpty())
                    }
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    s.close()
                    failed("Unsupported camera stream")
                }

                fun failed(message: String) {
                    if (version != generation) return
                    when {
                        change != null -> recoverLens()
                        rec != null -> failMovie(message)
                        persistent != null -> {
                            canReuse = false
                            releaseInput()
                            makePreview()
                        }
                        sensor != null -> doWithoutSensor()
                        raw != null -> {
                            makePreview(false)
                            warn("RAW unavailable with this lens. Using JPEG.")
                        }
                        else -> report("This combination is unavailable. $message")
                    }
                }
            }
        try {
            if (relay == null && route?.plan?.input?.fast == true)
                d.createConstrainedHighSpeedCaptureSession(outputs, cb, h)
            else d.createCaptureSession(outputs, cb, h)
        } catch (e: Exception) {
            cb.failed(e.message.orEmpty())
        }
    }

    private val results =
        object : CameraCaptureSession.CaptureCallback() {
            override fun onCaptureCompleted(
                s: CameraCaptureSession,
                r: Rq,
                result: TotalCaptureResult,
            ) {
                if (s !== session) return
                if (change != null) {
                    change = null
                    val current = lens
                    val settings = opts
                    ui.post { listener.recordingLensChanged(current, settings) }
                }
                iso = result[CaptureResult.SENSOR_SENSITIVITY] ?: iso
                ns = result[CaptureResult.SENSOR_EXPOSURE_TIME] ?: ns
                if (SystemClock.elapsedRealtime() - lastStatus > 350) {
                    lastStatus = SystemClock.elapsedRealtime()
                    val a = iso
                    val b = ns
                    ui.post { listener.status(a, b) }
                }
            }
        }

    /** A photo goes to the JPEG reader unless [into] names another place. */
    private fun request(photo: Boolean = false, into: Surface? = null): Rq.Builder {
        val format = route?.plan?.input?.takeIf { relay == null }
        val template =
            when {
                photo -> CameraDevice.TEMPLATE_STILL_CAPTURE
                format != null || opts.video -> CameraDevice.TEMPLATE_RECORD
                else -> CameraDevice.TEMPLATE_PREVIEW
            }
        val b = device!!.createCaptureRequest(template)
        with(b) {
            if (photo) {
                addTarget(into ?: jpeg!!.surface)
                raw?.let { addTarget(it.surface) }
                set(Rq.JPEG_ORIENTATION, photoRotation)
                set(Rq.JPEG_QUALITY, 100.toByte())
            } else {
                addTarget(preview!!)
                if (!paused) (relay?.surface ?: target)?.let { addTarget(it) }
            }
            val c = lens.c
            val o = opts
            set(Rq.SCALER_CROP_REGION, lens.crop(o.zoom))
            if (lens.flash)
                set(
                    Rq.FLASH_MODE,
                    when {
                        o.flash == 1 -> Rq.FLASH_MODE_TORCH
                        o.flash == 2 && photo -> Rq.FLASH_MODE_SINGLE
                        else -> Rq.FLASH_MODE_OFF
                    },
                )
            if (format != null) {
                val range =
                    if (format.fast) Range(format.fps, format.fps)
                    else lens.rates.filter { it.upper == format.fps }.maxByOrNull { it.lower }
                if (range != null) set(Rq.CONTROL_AE_TARGET_FPS_RANGE, range)
                if (format.fast) return b
            } else if (!photo) {
                // The default photo request on the SHARK 9 drops to 10 fps.
                // Keep both viewfinders at the fastest supported regular cadence.
                val range = if (o.video) lens.videoRate else lens.photoRate
                if (range != null) set(Rq.CONTROL_AE_TARGET_FPS_RANGE, range)
            }
            // On the SHARK 9 CONTROL_AE_LOCK can replace a 30 ms exposure with
            // 90 ms even with a fixed 30 fps target. Hold the measured values.
            val hold = o.locked && lens.useMeasuredExposureLock && heldNs > 0L
            val manual = hold || lens.manual && (o.iso > 0 || o.shutter > 0)
            if (!manual && !o.video && prefs.hdr && lens.hdr) {
                set(Rq.CONTROL_MODE, Rq.CONTROL_MODE_USE_SCENE_MODE)
                set(Rq.CONTROL_SCENE_MODE, Rq.CONTROL_SCENE_MODE_HDR)
            }
            if (manual) {
                set(Rq.CONTROL_AE_MODE, Rq.CONTROL_AE_MODE_OFF)
                val previewRate = if (o.video) lens.videoRate else lens.photoRate
                val limit =
                    if (photo) 200_000_000L
                    else 1_000_000_000L / (format?.fps ?: previewRate?.upper ?: 30)
                val exp =
                    if (o.shutter > 0) 1_000_000_000L / o.shutter else if (hold) heldNs else ns
                val chosenIso = o.iso.takeIf { it > 0 } ?: if (hold) heldIso else iso
                // Compensate for a short live preview of a longer manual photo exposure.
                val previewIso =
                    if (!o.video && !photo && exp > limit)
                        (chosenIso * (min(exp, 200_000_000L).toDouble() / limit)).roundToInt()
                    else chosenIso
                set(
                    Rq.SENSOR_EXPOSURE_TIME,
                    c[C.SENSOR_INFO_EXPOSURE_TIME_RANGE]?.clamp(min(exp, limit)) ?: min(exp, limit),
                )
                set(Rq.SENSOR_SENSITIVITY, lens.sensitivity?.clamp(previewIso) ?: chosenIso)
                set(Rq.SENSOR_FRAME_DURATION, limit.coerceAtMost(max(33_333_333L, exp)))
            } else {
                if (c[C.CONTROL_AE_LOCK_AVAILABLE] == true) set(Rq.CONTROL_AE_LOCK, o.locked)
                lens.ev?.let {
                    set(
                        Rq.CONTROL_AE_EXPOSURE_COMPENSATION,
                        it.clamp(((o.ev + o.autoBias) / 10f / lens.step).roundToInt()),
                    )
                }
            }
            if (o.wb in (c[C.CONTROL_AWB_AVAILABLE_MODES] ?: intArrayOf()))
                set(Rq.CONTROL_AWB_MODE, o.wb)
            if (o.focus >= 0 && lens.diopter > 0 && 0 in lens.af) {
                set(Rq.CONTROL_AF_MODE, 0)
                set(Rq.LENS_FOCUS_DISTANCE, o.focus.coerceIn(0f, lens.diopter))
            } else {
                val af =
                    if (o.video) Rq.CONTROL_AF_MODE_CONTINUOUS_VIDEO
                    else Rq.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                set(
                    Rq.CONTROL_AF_MODE,
                    when {
                        // A lock freezes continuous AF in place. Only selecting
                        // a subject needs a new one-shot focus scan.
                        o.tapX >= 0 && Rq.CONTROL_AF_MODE_AUTO in lens.af -> Rq.CONTROL_AF_MODE_AUTO
                        af in lens.af -> af
                        Rq.CONTROL_AF_MODE_AUTO in lens.af -> Rq.CONTROL_AF_MODE_AUTO
                        else -> lens.af.last()
                    },
                )
            }
            if (o.tapX >= 0) {
                val crop = lens.crop(o.zoom)
                val ratio = if (o.video) 16f / 9 else lens.jpeg.width.toFloat() / lens.jpeg.height
                val w = min(crop.width(), (crop.height() * ratio).toInt())
                val height = min(crop.height(), (w / ratio).toInt())
                val x = (crop.centerX() + (o.tapX - .5f) * w).toInt()
                val y = (crop.centerY() + (o.tapY - .5f) * height).toInt()
                val radius = max(4, height / 14)
                val box =
                    Rect(x - radius, y - radius, x + radius, y + radius).apply {
                        if (!intersect(crop)) set(crop)
                    }
                val region = arrayOf(MeteringRectangle(box, 1000))
                if ((c[C.CONTROL_MAX_REGIONS_AE] ?: 0) > 0) set(Rq.CONTROL_AE_REGIONS, region)
                if ((c[C.CONTROL_MAX_REGIONS_AF] ?: 0) > 0) set(Rq.CONTROL_AF_REGIONS, region)
            }
            // Fast keeps the viewfinder smooth. A still has time for the best filter.
            val filters = c[C.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES] ?: intArrayOf()
            val best = Rq.NOISE_REDUCTION_MODE_HIGH_QUALITY
            val noise = if (photo && prefs.noise > 0 && best in filters) best else prefs.noise
            if (noise in filters) set(Rq.NOISE_REDUCTION_MODE, noise)
            // Let the renderer control edge contrast. Vendor sharpening can
            // outline plates and text even with a completely neutral look.
            if (lens.canDisableEdges) set(Rq.EDGE_MODE, Rq.EDGE_MODE_OFF)
            if (lens.stab && o.video)
                set(Rq.CONTROL_VIDEO_STABILIZATION_MODE, if (prefs.stability > 0) 1 else 0)
        }
        return b
    }

    private fun repeatRequest() {
        val s = session ?: return
        val r = request().build()
        if (s is CameraConstrainedHighSpeedCaptureSession)
            s.setRepeatingBurst(s.createHighSpeedRequestList(r), results, h)
        else s.setRepeatingRequest(r, results, h)
    }

    fun adjust(next: Controls, trigger: Boolean = false) {
        h.post {
            if (change != null) return@post
            val previous = opts
            val wasLocked = previous.locked
            if (next.locked && !wasLocked && lens.useMeasuredExposureLock) {
                heldNs = ns
                heldIso = iso
            }
            opts = next
            if (session == null || device == null) return@post
            try {
                if (relay == null && route?.plan?.input?.fast == true) {
                    repeatRequest()
                    return@post
                }
                if (trigger || wasLocked != next.locked) {
                    val token = ++focusToken
                    if (
                        Rq.CONTROL_AF_MODE_AUTO in lens.af &&
                            next.focus < 0 &&
                            (trigger || !next.locked || next.tapX < 0)
                    ) {
                        val b = request()
                        b.set(
                            Rq.CONTROL_AF_TRIGGER,
                            if (trigger || next.locked) Rq.CONTROL_AF_TRIGGER_START
                            else Rq.CONTROL_AF_TRIGGER_CANCEL,
                        )
                        session?.capture(b.build(), null, h)
                    }
                    if (trigger)
                        h.postDelayed(
                            {
                                if (token == focusToken && !opts.locked && session != null) {
                                    opts = opts.copy(tapX = -1f, tapY = -1f)
                                    runCatching { repeatRequest() }
                                }
                            },
                            3000,
                        )
                }
                repeatRequest()
            } catch (e: Exception) {
                // A failed adjustment must not tear down the recording UI or its stop button.
                opts = previous
                runCatching { repeatRequest() }
                warn("Control unavailable on this lens")
            }
        }
    }

    /** With [merge], a dark scene gets several exposures instead of one. */
    fun take(rotation: Int, merge: Boolean = false) {
        h.post {
            if (still || session == null || jpeg == null) {
                report("Camera is busy")
                return@post
            }
            photoRotation = rotation
            pendingRaw?.close()
            pendingRaw = null
            exposures.clear()
            photoResult = null
            still = true
            val token = ++captureToken
            // A flash lights the scene. RAW needs its one matching exposure.
            val single = !merge || raw != null || opts.flash != 0
            val count = if (single) 1 else Shot.exposuresFor(iso)
            if (count > 1) ui.post { listener.holdStill() }
            val reader = sensor?.takeIf { count > 1 && lens.id !in withoutSensor }
            if (reader == null) takePhotos(count, token)
            else takeSeries(reader, count, token)
        }
    }

    /** Sensor data first, then one normal photo for its colors. */
    private fun takeSeries(reader: SensorReader, count: Int, token: Int) {
        val crop = lens.crop(opts.zoom)
        val w = lens.active.width().toFloat()
        val height = lens.active.height().toFloat()
        val area = RectF(crop.left / w, crop.top / height, crop.right / w, crop.bottom / height)
        fun current() = still && token == captureToken
        try {
            reader.capture(
                session!!,
                request(true, reader.surface).build(),
                count,
                area,
                photoRotation,
                { if (current()) notifyShutter() },
            ) { success ->
                if (!success) withoutSensor += lens.id
                if (current()) takePhotos(if (success) 1 else count, token)
            }
        } catch (e: Exception) {
            withoutSensor += lens.id
            takePhotos(count, token)
        }
    }

    private fun takePhotos(count: Int, token: Int) {
        wanted = count
        try {
            val exposure = request(true).build()
            session!!.captureBurst(
                List(count) { exposure },
                object : CameraCaptureSession.CaptureCallback() {
                    override fun onCaptureStarted(
                        s: CameraCaptureSession,
                        r: Rq,
                        timestamp: Long,
                        frameNumber: Long,
                    ) {
                        if (token == captureToken && s === session && still) notifyShutter()
                    }

                    override fun onCaptureCompleted(
                        s: CameraCaptureSession,
                        r: Rq,
                        result: TotalCaptureResult,
                    ) {
                        if (token == captureToken && s === session && still) {
                            photoResult = result
                            deliverPhoto()
                        }
                    }

                    override fun onCaptureFailed(
                        s: CameraCaptureSession,
                        r: Rq,
                        f: CaptureFailure,
                    ) {
                        if (token != captureToken || s !== session || !still) return
                        if (--wanted > 0) deliverPhoto()
                        else {
                            still = false
                            report("Image capture failed")
                        }
                    }
                },
                h,
            )
            h.postDelayed(
                {
                    if (still && captureToken == token) {
                        if (exposures.isNotEmpty()) deliverPhoto(true)
                        else {
                            still = false
                            report("Image capture timed out")
                        }
                    }
                },
                6000,
            )
        } catch (e: Exception) {
            still = false
            report("Photo unavailable")
        }
    }

    private fun notifyShutter() {
        if (shutterToken == captureToken) return
        shutterToken = captureToken
        ui.post { listener.shutter() }
    }

    private fun deliverPhoto(timeout: Boolean = false) {
        if (!still || exposures.isEmpty()) return
        val rawMissing = raw != null && (pendingRaw == null || photoResult == null)
        if (!timeout && (rawMissing || exposures.size < wanted)) return
        // The JPEG reader and capture callbacks can reach the camera thread in either order.
        notifyShutter()
        still = false
        val pictures = exposures.toList()
        exposures.clear()
        val result = photoResult
        photoResult = null
        val img = pendingRaw
        pendingRaw = null
        val dng =
            img?.use { image ->
                runCatching {
                        val path = File.createTempFile("photo", ".dng", context.cacheDir)
                        DngCreator(lens.c, result!!).use { creator ->
                            creator.setOrientation(intArrayOf(1, 6, 3, 8)[photoRotation / 90])
                            path.outputStream().use { creator.writeImage(it, image) }
                        }
                        path
                    }
                    .getOrNull()
            }
        if (raw != null && dng == null) warn("RAW unavailable. Saving JPEG.")
        val sensitivity = result?.get(CaptureResult.SENSOR_SENSITIVITY) ?: iso
        val shot = Shot(pictures, dng, sensitivity, sensor?.take())
        ui.post { listener.photo(shot) }
    }

    fun start(r: Route, rotation: Int, audio: Boolean) {
        h.post {
            if (device == null || rec != null || session == null) {
                report("Camera is busy")
                return@post
            }
            val reuse = persistent != null && preparedInput == r.plan.input
            if (!reuse) {
                stopSession()
                releaseInput()
            }
            route = r
            takeRotation = rotation
            resumes.clear()
            RenderService.capturing = true
            try {
                if (!reuse) setSize()
                val path = File.createTempFile("take-", ".mp4", context.filesDir)
                file = path
                val m = newRecorder()
                rec = m
                if (audio) m.setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
                m.videoInput(r)
                if (reuse) m.setInputSurface(persistent!!)
                if (audio) {
                    m.setAudioEncodingBitRate(prefs.audio * 1000)
                    m.setAudioSamplingRate(48000)
                    m.setAudioChannels(1)
                    m.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    context
                        .getSystemService(AudioManager::class.java)
                        .getDevices(AudioManager.GET_DEVICES_INPUTS)
                        .find { it.id.toString() == prefs.mic }
                        ?.let { m.setPreferredDevice(it) }
                }
                m.setOrientationHint(rotation)
                m.setOutputFile(path)
                m.setOnErrorListener { sender, _, _ ->
                    h.post { if (sender === rec) failMovie("Recorder stopped") }
                }
                m.setOnInfoListener { sender, what, _ ->
                    if (what == MediaRecorder.MEDIA_RECORDER_INFO_MAX_FILESIZE_REACHED)
                        h.post { if (sender === rec) finishMovie(true) }
                }
                m.prepare()
                if (reuse) {
                    target = persistent
                    repeatRequest()
                    m.start()
                    startedUs = nowUs()
                    recording = true
                    ui.post { listener.started(r) }
                } else {
                    target = m.surface
                    configure()
                }
            } catch (e: Exception) {
                if (reuse && !recording) {
                    // A vendor can accept the preconfigured stream but reject it on start.
                    stopSession()
                    canReuse = false
                    runCatching { rec?.release() }
                    rec = null
                    file?.delete()
                    file = null
                    target = null
                    route = null
                    releaseInput()
                    RenderService.capturing = false
                    makePreview()
                    report("Fast start unavailable. Tap REC again for standard capture.")
                } else failMovie(e.message.orEmpty())
            }
        }
    }

    private fun failMovie(msg: String) {
        val wasFast = route?.plan?.input?.fast == true
        if (rec == null) {
            file?.delete()
            file = null
            route = null
            RenderService.capturing = false
            makePreview()
        } else finishMovie(true)
        report(
            if (wasFast) "High-speed capture failed. Tap record again for interpolation."
            else "Recording failed. ${msg.take(80)}"
        )
    }

    fun pause(paused: Boolean, done: (Boolean) -> Unit) {
        h.post {
            val now = nowUs()
            val m = rec
            if (
                m == null ||
                    !recording ||
                    runCatching { if (paused) m.pause() else m.resume() }.isFailure
            ) {
                ui.post { done(false) }
                return@post
            }
            if (useRegularVideoSession) {
                if (paused) pauseUs = now
                else {
                    resumes.add((pauseUs - startedUs).coerceAtLeast(0L))
                    startedUs += now - pauseUs
                }
                // On the SHARK 9 the live camera runs ahead of the paused microphone.
                // Keep the preview moving but stop feeding the paused video encoder.
                this.paused = paused
                if (runCatching { repeatRequest() }.isFailure) {
                    this.paused = false
                    if (!paused) {
                        ui.post { done(false) }
                        failMovie("Could not resume video")
                        return@post
                    }
                }
            }
            ui.post { done(true) }
        }
    }

    fun stop() {
        h.post { finishMovie(true) }
    }

    private fun finishMovie(reopen: Boolean) {
        val m = rec ?: return
        val out = file!!
        val r = route!!.copy(resumesUs = resumes.toList())
        val wasRecording = recording
        val interrupted = change
        change = null
        if (interrupted != null) {
            detachLens()
            lens = interrupted.from
            opts = interrupted.controls
        }
        paused = false
        val previous = target
        target = null
        route = null
        // Resume preview-only requests before draining the recorder.
        val reuse =
            reopen &&
                relay == null &&
                previous != null &&
                previous === persistent &&
                session != null &&
                runCatching { repeatRequest() }.isSuccess
        if (!reuse) stopSession()
        relay?.close()
        relay = null
        val ok = wasRecording && runCatching { m.stop() }.isSuccess
        recording = false
        runCatching { m.release() }
        if (previous !== persistent) previous?.release()
        if (!reuse) releaseInput()
        rec = null
        file = null
        RenderService.capturing = false
        if (ok && out.length() > 0) ui.post { listener.movie(out, r) }
        else {
            out.delete()
            if (reopen && wasRecording) report("No frames saved. Try a longer clip or lower rate.")
        }
        if (reuse) {
            val current = lens
            ui.post { listener.ready(current) }
        } else if (reopen) {
            if (interrupted != null) connect() else makePreview()
        }
    }
}
