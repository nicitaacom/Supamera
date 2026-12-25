@file:Suppress("DEPRECATION")

package com.nicitaacom.supamera

import android.Manifest.permission.*
import android.app.*
import android.content.*
import android.content.pm.*
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.*
import android.hardware.*
import android.net.Uri
import android.os.*
import android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS
import android.view.*
import android.widget.*
import com.nicitaacom.supamera.photo.PhotoDeveloper
import com.nicitaacom.supamera.photo.PhotoSize
import com.nicitaacom.supamera.photo.Shot
import com.nicitaacom.supamera.photo.Treatment
import java.io.File
import java.time.LocalDateTime
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executors
import kotlin.math.*

open class MainActivity : Activity(), CameraEngine.Listener, SensorEventListener {
    lateinit var prefs: Settings
    lateinit var camera: CameraEngine
    lateinit var lens: Lens
    var controls = Controls()
    val io = Executors.newSingleThreadExecutor()

    // Finishing a photo must not wait for gallery thumbnails or network requests,
    // or be rejected by an Activity whose worker was already shut down.
    private companion object {
        val photoSaver = Executors.newSingleThreadExecutor()
    }

    private var captureId = 0L
    val main = Handler(Looper.getMainLooper())
    val accent
        get() = prefs.accent.color()

    val video
        get() = controls.video

    val manual
        get() = controls.iso != 0 || controls.shutter != 0

    open val decoration: Season
        get() = season()

    var noFast = false

    fun route() = prefs.route(lens, noFast || manual || controls.focus >= 0)

    val displayDegrees
        get() = (display?.rotation ?: 0) * 90

    private val rotation
        get() = lens.rotation(displayDegrees)

    private var lastRotationCheck = 0L
    private var displayHz = 0f

    lateinit var finder: TextureView
    lateinit var overlay: FinderOverlay
    private lateinit var root: FrameLayout
    private lateinit var hud: FrameLayout
    private var thumb: ImageView? = null
    private var bar: TextView? = null
    private var isoText: TextView? = null
    private var shutterText: TextView? = null
    private var rail: ZoomRail? = null
    private var lock: Glyph? = null
    private var pauseButton: Glyph? = null
    private var preview: Preview? = null
    private var cameraSurface: SurfaceTexture? = null
    private var active = false
    private var interacted = false
    private var checkOnFocus = false
    private var watchingHorizon = false
    private var triedRecovery = false
    private var permissionAsked = false
    private var prepared = false
    private var recording = false
    private var switchingLens = false
    private var otherLens: Lens? = null
    private var lastPreviewSwitch = 0L
    private var paused = false
    private var pending = false
    private var startedAt = 0L
    private var capturedStamp: CaptureStamp? = null
    private var pauseAt = 0L
    private var recordDate = LocalDateTime.now()
    private var burstLeft = 0
    var timer = 0
    var burst = false
    private var countdown = 0
    private var timerTick: Runnable? = null
    private var outputBitsPerSecond = 0L
    var liveIso = 0
    var liveNs = 0L
    private var lastMeter = 0L
    private var wide = false
    private var errorView: View? = null
    private var savedGrade: Grade? = null
    private val eye = lazy(LazyThreadSafetyMode.NONE) { SceneEye() }
    private var scene: CompletableFuture<String?>? = null
    @Volatile private var refreshThumbnail: Uri? = null
    private var panelNow: Dialog? = null
    internal var viewer: Dialog? = null
        set(value) {
            field = value
            preview?.covered = value != null
        }

    var picker: ((Uri) -> Unit)? = null
    var runWhenActive: (() -> Unit)? = null

    private fun cancelCountdown() {
        timerTick?.let { main.removeCallbacks(it) }
        timerTick = null
        if (countdown > 0) bar?.visibility = View.GONE
        countdown = 0
    }

    fun sheet(title: String, fraction: Float = .89f, dim: Float = .32f): Sheet =
        Sheet(this, title, accent, fraction, dim).also {
            cancelCountdown()
            panelNow = it
        }

    fun toast(text: String) {
        Toast.makeText(applicationContext, text, Toast.LENGTH_SHORT).show()
    }

    private var adjusting: String? = null

    fun showAdjustmentGuides(key: String?) {
        adjusting = key
        updateGrade()
    }

    fun grade() = Grade(prefs.look, prefs.smart, prefs.lowLight, denoise = prefs.noise)

    fun updateGrade() {
        // Peaking used to paint #141414 and #F5F5F5 on the subject in
        // ordinary preview. Only display aids while using their own controls.
        val aid = if (!recording && !pending) adjusting else null
        preview?.grade =
            grade()
                .copy(
                    peaks = aid == "Focus" && prefs.peaks,
                    zebra = (aid == "Exposure" || aid == "ISO" || aid == "Shutter") && prefs.zebra,
                )
        preview?.histogram = prefs.histogram
        overlay.grid = prefs.grid
        overlay.horizon = prefs.horizon
        updateHorizon()
        overlay.histogram = prefs.histogram
        overlay.accent = accent
        overlay.invalidate()
    }

    fun setLook(l: Look) {
        applyLook(l)
        layoutHud()
    }

    private fun applyLook(l: Look) {
        prefs.look = l
        val next =
            controls.copy(iso = if (lens.manual) l.iso else 0, ev = l.ev, shutter = 0, autoBias = 0)
        if (next != controls) adjust(next)
        updateGrade()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.setDecorFitsSystemWindows(false)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        prefs = Settings(this)
        val mode = if (prefs.startup == "Last used") prefs.last else prefs.startup
        prefs.last = mode
        camera = CameraEngine(this, prefs, this)
        if (camera.lenses.isEmpty()) {
            toast("Camera unavailable")
            finish()
            return
        }
        lens = camera.lenses.firstOrNull { !it.front } ?: camera.lenses.first()
        controls =
            Controls(
                video = mode == "Video",
                iso = if (lens.manual) prefs.look.iso else 0,
                ev = prefs.look.ev,
            )
        root = FrameLayout(this).apply { setBackgroundColor(INK) }
        finder = TextureView(this)
        overlay = FinderOverlay(this)
        hud = FrameLayout(this)
        root.place(finder, MATCH, MATCH)
        root.place(overlay, MATCH, MATCH)
        root.place(hud, MATCH, MATCH)
        val frame =
            FrameLayout(this).apply {
                setBackgroundColor(INK)
                setOnApplyWindowInsetsListener { v, insets ->
                    val bars =
                        insets.getInsets(
                            WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
                        )
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                    insets
                }
            }
        frame.place(root, MATCH, MATCH)
        root.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob ->
            if (r - l != or - ol || b - t != ob - ot) layoutHud()
        }
        bindTouch()
        finder.surfaceTextureListener =
            object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(s: SurfaceTexture, w: Int, h: Int) {
                    startPreview(s, w, h)
                }

                override fun onSurfaceTextureSizeChanged(s: SurfaceTexture, w: Int, h: Int) {
                    preview?.size = android.util.Size(w, h)
                }

                override fun onSurfaceTextureUpdated(s: SurfaceTexture) {
                    // A 180° change need not resize the view or cause a configuration callback.
                    // Read the settled display angle on the UI thread after a preview frame.
                    val now = SystemClock.uptimeMillis()
                    if (active && now - lastRotationCheck >= 100) {
                        lastRotationCheck = now
                        preview?.rotation = rotation
                        displayHz = display?.refreshRate ?: 0f
                    }
                    if (active && displayHz > 0) RenderService.pacing.presented(now, displayHz)
                }

                override fun onSurfaceTextureDestroyed(s: SurfaceTexture): Boolean {
                    val p = preview
                    p?.active = false
                    preview = null
                    cameraSurface = null
                    if (isDestroyed) {
                        p?.close()
                        s.release()
                    } else
                        camera.close {
                            p?.close()
                            s.release()
                        }
                    return false
                }
            }
        setContentView(frame)
    }

    private fun startPreview(s: SurfaceTexture, w: Int, h: Int) {
        lateinit var p: Preview
        p =
            Preview(
                this@MainActivity,
                Surface(s),
                {
                    cameraSurface = it
                    openLens()
                },
                ::meter,
                { why ->
                    if (preview === p && !isDestroyed) {
                        prepared = false
                        cameraSurface = null
                        camera.close()
                        error("Preview unavailable. $why")
                    }
                },
            )
        preview = p
        p.covered = viewer != null
        p.screenHz = prefs.displayFps
        p.size = android.util.Size(w, h)
        p.rotation = rotation
        p.mirror = lens.front
        updateGrade()
        p.start()
    }

    private fun permitted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    override fun onResume() {
        super.onResume()
        if (!::lens.isInitialized) return
        active = true
        interacted = false
        // Ask only for a faster same-resolution display mode while the camera is visible.
        display?.let { screen ->
            val fastest = screen.fastestMode()
            if (window.attributes.preferredDisplayModeId != fastest.modeId)
                window.attributes =
                    window.attributes.apply {
                        preferredDisplayModeId = fastest.modeId
                        preferredRefreshRate = fastest.refreshRate
                    }
        }
        RenderService.notifyUi = { s, done ->
            if (done) {
                toast(s)
                refreshThumb()
                if (!recording && countdown == 0 && !pending) bar?.visibility = View.GONE
            } else if (!recording && countdown == 0 && !pending) message(s)
        }
        updateHorizon()
        if (!permitted(CAMERA) && !permissionAsked) {
            permissionAsked = true
            requestPermissions(arrayOf(CAMERA, RECORD_AUDIO), 17)
        } else openLens()
        runWhenActive?.invoke()
        runWhenActive = null
        if (!RenderService.busy && !triedRecovery) {
            triedRecovery = true
            if (RenderService.pending(this).isNotEmpty())
                runCatching { RenderService.enqueue(this) }
        }
        refreshThumb()
        if (root.width > 0) layoutHud()
        // Settings can return before the camera window receives focus again.
        if (packageName != SUPAMERA_PACKAGE || !prefs.autoUpdate || panelNow?.isShowing == true)
            return
        checkOnFocus = true
        if (hasWindowFocus()) checkForUpdate()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) checkForUpdate()
    }

    private fun checkForUpdate() {
        if (!active || !checkOnFocus) return
        checkOnFocus = false
        AppUpdates.checkAutomatically(this)
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        interacted = true
    }

    // Replacing the APK stops the process. Once the user starts using the camera,
    // keep the verified download for another opening instead of interrupting them.
    internal fun canInstallUpdate(request: Sheet? = null): Boolean {
        if (!active || isFinishing || isDestroyed || viewer != null || RenderService.busy)
            return false
        if (recording || pending || countdown > 0) return false
        if (request != null) return panelNow === request && request.isShowing
        return hasWindowFocus() && !interacted && prefs.autoUpdate && panelNow?.isShowing != true
    }

    override fun onRequestPermissionsResult(
        code: Int,
        permissions: Array<out String>,
        results: IntArray,
    ) {
        super.onRequestPermissionsResult(code, permissions, results)
        if (code == 17 && !permitted(CAMERA)) permissionNotice()
        if (code == 18 && permitted(RECORD_AUDIO)) toast("Microphone ready")
    }

    private fun permissionNotice() {
        errorView?.let { root.removeView(it) }
        val v =
            chip("Allow camera access", contrast(accent), accent, 15f) {
                startActivity(
                    Intent(ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
        errorView = v
        root.place(v, WRAP, 50)
    }

    override fun onPause() {
        active = false
        checkOnFocus = false
        if (::overlay.isInitialized) overlay.stopShutter()
        RenderService.pacing.reset()
        if (::camera.isInitialized) {
            prepared = false
            cancelCountdown()
            main.removeCallbacks(clock)
            main.removeCallbacks(resetFocus)
            if (!controls.locked && controls.tapX >= 0) resetFocus.run()
            burstLeft = 0
            captureId++
            if (recording || pending && video) {
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            }
            recording = false
            switchingLens = false
            paused = false
            pending = false
            camera.close()
            RenderService.notifyUi = null
            updateHorizon()
        }
        super.onPause()
    }

    override fun onDestroy() {
        if (packageName == SUPAMERA_PACKAGE) AppUpdates.detach(this)
        viewer?.dismiss()
        super.onDestroy()
        preview?.let { p ->
            preview = null
            camera.close { p.close() }
        }
        camera.destroy()
        if (eye.isInitialized()) eye.value.close()
        io.shutdown()
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        root.post { layoutHud() }
    }

    private fun updateHorizon() {
        val needed = active && prefs.horizon
        if (needed == watchingHorizon) return
        val sensors = getSystemService(SensorManager::class.java)
        if (!needed) {
            sensors.unregisterListener(this)
            watchingHorizon = false
            return
        }
        val sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        watchingHorizon = sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(e: SensorEvent) {
        if (!watchingHorizon) return
        val angle = Math.toDegrees(atan2(e.values[0], e.values[1]).toDouble()).toFloat()
        val tilt = (angle + 405) % 90 - 45
        if (abs(tilt - overlay.tilt) < .2f) return
        overlay.tilt = tilt
        overlay.invalidate()
    }

    open fun openLens() {
        if (!active || recording || pending) return
        if (!permitted(CAMERA)) {
            if (permissionAsked) permissionNotice()
            return
        }
        errorView?.let { root.removeView(it) }
        errorView = null
        val current = preview
        if (current != null && !current.active) {
            val surface = finder.surfaceTexture ?: return
            preview = null
            current.close {
                if (!isDestroyed && preview == null && finder.surfaceTexture === surface) {
                    startPreview(surface, finder.width, finder.height)
                }
            }
            return
        }
        val st = cameraSurface ?: return
        preview?.rotation = rotation
        preview?.mirror = lens.front
        prepared = false
        camera.open(lens, st, controls)
    }

    fun switchLens(l: Lens) {
        if (recording || pending) return
        cancelCountdown()
        main.removeCallbacks(resetFocus)
        overlay.focusX = -1f
        if (lens.front != l.front) otherLens = lens
        lens = l
        noFast = false
        controls = Controls(video = video)
        layoutHud()
        openLens()
    }

    private fun oppositeLens() =
        otherLens?.takeIf { it.front != lens.front }
            ?: camera.lenses.firstOrNull { it.front != lens.front }

    private fun switchFacing() {
        if (!active || switchingLens || pending) return
        val next = oppositeLens()
        if (next == null) {
            toast("No other camera available")
            return
        }
        if (!recording) {
            // Frontal reacts to the first click before REC. A second tap on the
            // replacement button must not immediately switch back.
            val now = SystemClock.uptimeMillis()
            if (video && now - lastPreviewSwitch <= ViewConfiguration.getDoubleTapTimeout()) return
            lastPreviewSwitch = now
            switchLens(next)
            return
        }
        otherLens = lens
        switchingLens = true
        prepared = false
        main.removeCallbacks(resetFocus)
        overlay.focusX = -1f
        overlay.invalidate()
        camera.switchRecordingLens(next, displayDegrees)
        showTimer()
    }

    override fun recordingLensChanged(lens: Lens, controls: Controls) {
        if (!active || !recording) return
        switchingLens = false
        prepared = true
        this.lens = lens
        this.controls = controls
        layoutHud()
    }

    fun mode(v: Boolean) {
        if (v == video || recording || pending) return
        cancelCountdown()
        overlay.stopShutter()
        main.removeCallbacks(resetFocus)
        overlay.focusX = -1f
        controls = controls.copy(video = v, flash = 0, locked = false, tapX = -1f, tapY = -1f)
        prefs.last = if (v) "Video" else "Photo"
        layoutHud()
        openLens()
    }

    private fun bindTouch() {
        val scale =
            ScaleGestureDetector(
                    this,
                    object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                        override fun onScale(d: ScaleGestureDetector): Boolean {
                            zoom(controls.zoom * d.scaleFactor)
                            return true
                        }
                    },
                )
                .apply { isQuickScaleEnabled = false }
        val tap =
            GestureDetector(
                this,
                object : GestureDetector.SimpleOnGestureListener() {
                    private var pendingFocus = false

                    override fun onDown(e: MotionEvent) = true

                    override fun onSingleTapUp(e: MotionEvent): Boolean {
                        pendingFocus = video
                        return video || focus(e)
                    }

                    override fun onSingleTapConfirmed(e: MotionEvent): Boolean =
                        pendingFocus && video && focus(e)

                    override fun onDoubleTap(e: MotionEvent): Boolean {
                        pendingFocus = false
                        if (!video) return false
                        switchFacing()
                        return true
                    }

                    private fun focus(e: MotionEvent): Boolean {
                        if (switchingLens || pending || !active) return false
                        finder.performClick()
                        val x = (e.x / finder.width).let { if (lens.front) 1f - it else it }
                        val y = e.y / finder.height
                        val point =
                            when (rotation) {
                                90 -> y to 1 - x
                                180 -> 1 - x to 1 - y
                                270 -> 1 - y to x
                                else -> x to y
                            }
                        overlay.focusX = e.x
                        overlay.focusY = e.y
                        overlay.invalidate()
                        controls =
                            controls.copy(
                                tapX = point.first,
                                tapY = point.second,
                                focus = -1f,
                                locked = false,
                            )
                        camera.adjust(controls, true)
                        updateLock()
                        main.removeCallbacks(resetFocus)
                        main.postDelayed(resetFocus, 3000)
                        return true
                    }

                    override fun onLongPress(e: MotionEvent) {
                        if (focus(e)) toggleLock()
                    }
                },
            )
        finder.setOnTouchListener { _, e ->
            scale.onTouchEvent(e)
            tap.onTouchEvent(e)
            true
        }
    }

    private val resetFocus = Runnable {
        if (!controls.locked) {
            controls = controls.copy(tapX = -1f, tapY = -1f)
            overlay.focusX = -1f
            overlay.invalidate()
        }
    }

    fun adjust(o: Controls) {
        controls = o
        camera.adjust(o)
    }

    private fun toggleLock() {
        if (switchingLens) return
        val locked = !controls.locked
        adjust(
            if (locked) controls.copy(locked = true)
            else controls.copy(locked = false, tapX = -1f, tapY = -1f)
        )
        if (!locked) resetFocus.run()
        updateLock()
        // The padlock already shows the result. Keep the recording controls clear.
        if (lock == null)
            toast(if (locked) "Focus and exposure locked" else "Auto focus and exposure")
    }

    private fun updateLock() {
        lock?.apply {
            name = if (controls.locked) "lock" else "unlock"
            tone = if (controls.locked) accent else WHITE
            contentDescription =
                if (controls.locked) "Unlock focus and exposure" else "Lock focus and exposure"
            stateDescription = if (controls.locked) "Locked" else "Automatic"
            invalidate()
        }
    }

    private fun zoom(z: Float) {
        if (switchingLens) return
        val value = z.coerceIn(1f, lens.zoom)
        adjust(controls.copy(zoom = value))
        rail?.apply {
            zoom = value
            invalidate()
        }
    }

    private fun meter(bins: IntArray, clipped: Int) {
        if (overlay.histogram) {
            overlay.bins = bins
            overlay.invalidate()
        }
        val now = SystemClock.uptimeMillis()
        if (!prepared || now - lastMeter < 800 || controls.locked || manual || !prefs.smart) return
        lastMeter = now
        var dark = 0
        var white = 0
        for (i in 0 until 10) dark += bins[i]
        for (i in bins.size - 7 until bins.size) white += bins[i]
        val bias =
            when {
                clipped > 240 -> -7
                clipped > 50 || white > 1200 -> -4
                white > 340 && dark > 500 -> -2
                dark > 2450 && white < 30 && prefs.lowLight -> 4
                else -> 0
            }
        if (bias != controls.autoBias) {
            val next = controls.autoBias + (bias - controls.autoBias).coerceIn(-2, 2)
            adjust(controls.copy(autoBias = next))
        }
    }

    override fun ready(lens: Lens) {
        if (active && lens.id == this.lens.id) prepared = true
    }

    override fun warning(reason: String) {
        if (active) toast(reason)
    }

    override fun disconnected(reason: String) {
        prepared = false
        error(reason)
    }

    override fun error(reason: String) {
        if (recording) camera.stop()
        if (reason.startsWith("High-speed")) noFast = true
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        main.removeCallbacks(clock)
        pending = false
        recording = false
        switchingLens = false
        burstLeft = 0
        cancelCountdown()
        if (active) {
            layoutHud()
            toast(reason)
            if (!prepared && permitted(CAMERA)) {
                message("Tap to retry camera")
                bar?.action {
                    openLens()
                    bar?.visibility = View.GONE
                }
            }
        }
    }

    override fun status(iso: Int, ns: Long) {
        liveIso = iso
        liveNs = ns
        isoText?.apply {
            val current = "ISO  $iso"
            if (text != current) text = current
        }
        shutterText?.apply {
            val current = "1/${(1e9/max(ns,1L)).roundToInt()}"
            if (text != current) text = current
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        // A second tap during recorder setup must not open a sheet over the STOP control.
        if (pending && video && !recording && event.actionMasked == MotionEvent.ACTION_DOWN)
            return true
        return super.dispatchTouchEvent(event)
    }

    private fun capture() {
        if (pending) return
        if (recording) {
            pending = true
            camera.stop()
            return
        }
        if (countdown > 0) {
            cancelCountdown()
            return
        }
        if (!prepared) {
            openLens()
            return
        }
        if (video && prefs.audio > 0 && !permitted(RECORD_AUDIO)) {
            val d = sheet("Microphone")
            d.note("Allow microphone access for audio, or record a silent video.")
            d.button("Allow microphone", true) {
                d.dismiss()
                requestPermissions(arrayOf(RECORD_AUDIO), 18)
            }
            d.button("Record without audio") {
                d.dismiss()
                trigger(false)
            }
            d.open()
            return
        }
        trigger(prefs.audio > 0)
    }

    private fun trigger(sound: Boolean) {
        cancelCountdown()
        countdown = timer
        fun go() {
            timerTick = null
            if (!active) return
            if (countdown > 0) {
                message(countdown.toString())
                val next = Runnable {
                    countdown--
                    go()
                }
                timerTick = next
                main.postDelayed(next, 1000)
                return
            }
            if (!prepared || pending || recording) {
                bar?.visibility = View.GONE
                return
            }
            if (filesDir.usableSpace < 90_000_000L) {
                toast("Free some storage before capturing")
                return
            }
            pending = true
            captureId++
            recordDate = LocalDateTime.now()
            savedGrade = grade()
            recognizeScene()
            capturedStamp = prefs.timestamp.capture()
            message(if (video) "Starting…" else "Capturing…")
            if (video) {
                updateGrade()
                val angle = rotation
                requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
                camera.start(route(), angle, sound)
            } else {
                burstLeft = if (burst) 3 else 1
                val clean = savedGrade?.let { treatment(it.look).clean } == true
                camera.take(rotation, merge = clean && !burst)
            }
        }
        go()
    }

    // Look at the viewfinder once per capture. A film the user picked always wins.
    private fun recognizeScene() {
        scene = null
        val look = savedGrade?.look ?: return
        if (!prefs.aiScene || look.name != prefs.stocks.first().name || !grade().neutral) return
        val answer =
            runCatching {
                    val scale = 480f / max(finder.width, finder.height)
                    val view =
                        finder.getBitmap(
                            (finder.width * scale).roundToInt(),
                            (finder.height * scale).roundToInt(),
                        )
                    view?.let { eye.value.see(it) }
                }
                .getOrNull() ?: return
        scene = answer
        answer.thenAccept { name ->
            if (name != null && name != STOCK.first().name)
                main.post { if (active && scene === answer) toast("AI look: $name") }
        }
    }

    // The scene's look, or the selected film when nothing was recognized.
    private fun withScene(g: Grade, name: String?): Grade {
        val index = STOCK.indexOfFirst { it.name == name }
        val look =
            if (index < 0) g.look
            else softened(STOCK[index]).copy(name = prefs.stocks[index].name)
        // The color model sets exposure itself. A second lift would wash out the picture.
        return if (treatment(look).color) g.copy(look = look, smart = false, low = false)
        else g.copy(look = look)
    }

    private fun treatment(look: Look) = Treatment(prefs.aiColor, look)

    override fun started(route: Route) {
        pending = false
        if (!active) {
            camera.stop()
            return
        }
        recording = true
        switchingLens = false
        paused = false
        outputBitsPerSecond = route.bitrate.toLong() + prefs.audio * 1000L
        startedAt = SystemClock.elapsedRealtime()
        capturedStamp = capturedStamp?.copy(startMs = System.currentTimeMillis())
        layoutHud()
        clock.run()
    }

    private fun showTimer(): Long {
        val elapsed = ((if (paused) pauseAt else SystemClock.elapsedRealtime()) - startedAt) / 1000
        val detail =
            when {
                switchingLens -> "  ·  Switching…"
                lens.front -> "  ·  Front"
                else -> ""
            }
        message(
            (if (paused) "Ⅱ   " else "●   ") +
                "%02d:%02d".format(elapsed / 60, elapsed % 60) +
                detail
        )
        return elapsed
    }

    private val clock =
        object : Runnable {
            override fun run() {
                if (!recording || paused) return
                val elapsed = showTimer()
                if (
                    !pending &&
                        filesDir.usableSpace < recordingReserve(elapsed, outputBitsPerSecond)
                ) {
                    toast("Recording stopped to leave room for the finished video")
                    capture()
                } else {
                    val sinceStart = SystemClock.elapsedRealtime() - startedAt
                    main.postDelayed(this, 1000 - sinceStart % 1000)
                }
            }
        }

    private fun pause() {
        if (pending || switchingLens) return
        pending = true
        camera.pause(!paused) result@{ ok ->
            if (!recording || !active) return@result
            pending = false
            if (ok) {
                val now = SystemClock.elapsedRealtime()
                paused = !paused
                if (paused) pauseAt = now
                else {
                    capturedStamp = capturedStamp?.resumed(pauseAt - startedAt, now - pauseAt)
                    startedAt += now - pauseAt
                }
                pauseButton?.apply {
                    name = if (paused) "play" else "pause"
                    contentDescription = if (paused) "Resume recording" else "Pause recording"
                    invalidate()
                }
                main.removeCallbacks(clock)
                if (paused) showTimer() else clock.run()
            } else toast("Pause unavailable")
        }
    }

    override fun movie(file: File, route: Route) {
        pending = false
        recording = false
        switchingLens = false
        main.removeCallbacks(clock)
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
        val seen = scene?.let { answer -> runCatching { answer.getNow(null) }.getOrNull() }
        val grade = withScene(savedGrade ?: grade(), seen)
        val out = route.plan.output
        val job =
            Export(
                out,
                route.codec,
                route.bitrate,
                grade.copy(sharpen = if (out.height > route.plan.input.height) .34f else 0f),
                if (lens.stab && prefs.stability == 1) 0 else prefs.stability,
                resumesUs = route.resumesUs,
                inputFps = route.plan.input.fps,
                timestamp = capturedStamp,
                aiColor = treatment(grade.look).color,
            )
        val dest = prefs.destination(true, grade.look, out.fps, "${out.height}p", recordDate)
        if (!isDestroyed && active) {
            layoutHud()
            message("Preparing video…")
        }
        try {
            RenderService.enqueue(applicationContext, RenderTask(file, job, dest))
        } catch (e: Exception) {
            if (active) toast("Recording retained. Open Gallery to resume.")
        }
    }

    override fun shutter() {
        if (active && pending && !video) overlay.snap()
    }

    override fun holdStill() {
        if (active && pending && !video) message("Hold still…")
    }

    override fun photo(shot: Shot) {
        if (active && pending && shot.exposures.size > 1) message("You can move. Cleaning up…")
        val raw = shot.raw
        val base = savedGrade ?: grade()
        val answer = scene
        val longest = prefs.longestSide
        val resolution = "${PhotoSize(lens.jpeg.width, lens.jpeg.height).within(longest)}"
        val date = recordDate
        val lib = Library(applicationContext)
        val quality = prefs.quality
        val id = captureId
        val timestamp = capturedStamp
        photoSaver.execute {
            val g = withScene(base, answer?.orNull())
            val dest = prefs.destination(false, g.look, 0, resolution, date)
            val result = runCatching {
                lib.savePhoto(
                    PhotoDeveloper(applicationContext).develop(shot, treatment(g.look), longest),
                    g,
                    dest,
                    quality,
                    timestamp = timestamp,
                )
            }
            val rawSaved =
                raw == null ||
                    runCatching {
                            lib.write(dest, "dng") { out ->
                                raw.inputStream().use { it.copyTo(out) }
                            }
                            raw.delete()
                        }
                        .isSuccess
            main.post {
                if (captureId != id || isDestroyed) {
                    if (active && result.isSuccess) refreshThumb()
                    return@post
                }
                if (result.isSuccess && --burstLeft > 0 && active) {
                    recordDate = LocalDateTime.now()
                    capturedStamp = capturedStamp?.copy(startMs = System.currentTimeMillis())
                    camera.take(rotation)
                } else {
                    pending = false
                    if (active) {
                        bar?.visibility = View.GONE
                        refreshThumb()
                        if (result.isFailure)
                            toast("Could not save photo. Check available storage.")
                        else if (!rawSaved) toast("JPEG saved. RAW export failed.")
                    }
                }
            }
        }
    }

    private fun message(text: String) {
        bar?.apply {
            if (this.text != text) this.text = text
            visibility = View.VISIBLE
        }
    }

    open fun refreshThumb() {
        if (io.isShutdown || !active) return
        io.execute {
            runCatching {
                val uri = Library(this).items(1).firstOrNull()?.uri
                if (uri == refreshThumbnail) return@execute
                val bmp =
                    uri?.let {
                        runCatching {
                                contentResolver.loadThumbnail(it, android.util.Size(120, 120), null)
                            }
                            .getOrNull()
                    }
                main.post {
                    if (!active || thumb == null) return@post
                    refreshThumbnail = if (bmp != null) uri else null
                    thumb?.apply {
                        if (bmp != null) setImageBitmap(bmp) else setImageDrawable(GalleryIcon())
                        tag = refreshThumbnail
                        pad(0)
                    }
                }
            }
        }
    }

    fun pickFile(types: Array<String>, result: (Uri) -> Unit) {
        picker = result
        startActivityForResult(
            Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, types)
            },
            39,
        )
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 39) {
            val callback = picker
            picker = null
            if (resultCode == RESULT_OK)
                data?.data?.let { uri -> runWhenActive = { callback?.invoke(uri) } }
        }
    }

    fun layoutHud() {
        if (!::hud.isInitialized || root.width == 0 || isDestroyed) return
        wide = root.width > root.height
        val w = root.width
        val h = root.height
        val ratio = if (video) 16f / 9 else lens.jpeg.width.toFloat() / lens.jpeg.height
        val aspect = if (rotation % 180 == 90) 1 / ratio else ratio
        val aw = if (wide) w - dp(110) else w
        val ah = if (wide) h else h - dp(82)
        val fw = min(aw, (ah * aspect).roundToInt()).coerceAtLeast(1)
        val fh = min(ah, (fw / aspect).roundToInt()).coerceAtLeast(1)
        val left = (aw - fw) / 2
        val offsetY = (ah - fh) / 2
        for (v in listOf(finder, overlay)) {
            val old = v.layoutParams as? FrameLayout.LayoutParams
            if (
                old?.width == fw &&
                    old.height == fh &&
                    old.leftMargin == left &&
                    old.topMargin == offsetY
            )
                continue
            v.layoutParams =
                FrameLayout.LayoutParams(fw, fh).apply {
                    leftMargin = left
                    topMargin = offsetY
                }
        }
        preview?.rotation = rotation
        preview?.mirror = lens.front
        updateGrade()
        hud.removeAllViews()
        rail = null
        lock = null
        pauseButton = null
        isoText = null
        shutterText = null
        val top = Gravity.TOP or Gravity.LEFT
        val right = Gravity.RIGHT or Gravity.CENTER_VERTICAL
        val bottom = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        val simple = prefs.minimal
        val pro = !simple && !recording
        val films = pro && prefs.showFilms
        val quick = pro && prefs.quick && prefs.manualTools
        val base = if (wide) 126 else 114
        val strip = if (films) 66 else 0
        val toolbar = row()
        val end = if (wide) base + strip else 0
        val theme = decoration
        val decorated = theme != Season.STANDARD && !simple && !recording
        val winter = decorated && theme == Season.NEW_YEAR
        val tint =
            when (theme) {
                Season.HALLOWEEN -> 0xf0602609.toInt()
                Season.NEW_YEAR -> 0xee0c202a.toInt()
                else -> 0xe30b0b0e.toInt()
            }
        val gradient =
            View(this).apply {
                background =
                    GradientDrawable(
                        GradientDrawable.Orientation.TOP_BOTTOM,
                        intArrayOf(tint, 0x000b0b0e),
                    )
            }
        hud.place(gradient, MATCH, 90, top)
        if (decorated) {
            val rim = View(this).apply { background = trim(theme, Trim.TOP) }
            hud.place(rim, MATCH, 20, top)
            (rim.layoutParams as FrameLayout.LayoutParams).rightMargin = dp(end)
        }
        val logo =
            ImageView(this).apply {
                setImageResource(R.drawable.mark)
                action("Camera lenses") { if (!recording) lensMenu() }
            }
        if (!wide || recording) toolbar.add(logo, 52, 52)
        if (decorated && w > dp(342))
            toolbar.add(
                Glyph(
                    this,
                    if (theme == Season.NEW_YEAR) "snow" else "pumpkin",
                    if (theme == Season.NEW_YEAR) 0xffb5e3ff.toInt() else COLORS[2].color(),
                ),
                24,
                30,
            )
        fun modeButtons(): LinearLayout {
            val modes = row()
            if (winter && !wide) {
                modes.background = round(0xff0a1a29.toInt(), 18, 0x384f96ba)
                modes.pad(3, 0)
            }
            for (v in listOf(false, true)) {
                val active = v == video
                val text = if (v) "VIDEO" else "PHOTO"
                modes.add(
                    label(text, 11f, if (active) accent else DIM, true).apply {
                        letterSpacing = .11f
                        gravity = Gravity.CENTER
                        action(text) { mode(v) }
                        if (active) background = round(accent and 0x22ffffff, 20)
                    },
                    if (wide) 63
                    else if (winter)
                        min(
                            69,
                            ((w / resources.displayMetrics.density - 155) / 2)
                                .toInt()
                                .coerceAtLeast(48),
                        )
                    else 72,
                    28,
                )
            }
            return modes
        }
        if (wide && !recording) toolbar.add(modeButtons(), WRAP, 32, gap = 5)
        toolbar.space()
        fun formatTitle() =
            if (video) route().plan.output.let { "${it.height}p  ·  ${it.fps} fps  ˅" }
            else "${(lens.jpeg.width*lens.jpeg.height/1e6).roundToInt()} MP  ·  JPG  ˅"
        var formatChip: TextView? = null
        if (!recording) {
            if (lens.flash && prefs.showFlash)
                toolbar.add(
                    glyph(
                        if (controls.flash == 0) "off" else "flash",
                        "Flash",
                        if (controls.flash != 0) accent else WHITE,
                    ) {
                        flashMenu()
                    },
                    40,
                    44,
                )
            toolbar.add(
                chip(formatTitle(), WHITE, 0x70191a1e, 12f) { formatMenu() }
                    .apply {
                        formatChip = this
                        background =
                            round(if (decorated) theme.surface() else 0x70191a1e, 10, 0x5cffffff)
                        if (decorated) decorate(theme, Trim.PLATE, 5)
                    },
                WRAP,
                32,
                gap = 3,
            )
            toolbar.space()
            if (!simple && prefs.showTimer && (if (wide) w > dp(620) else w > dp(336)))
                toolbar.add(
                    glyph(
                        "timer",
                        "Timer and burst",
                        if (timer > 0 || !video && burst) accent else WHITE,
                    ) {
                        timerMenu()
                    },
                    40,
                    44,
                )
            toolbar.add(glyph("settings", "Settings") { settingsMenu() }, 46, 46)
        }
        toolbar.pad(5, 0)
        hud.place(toolbar, MATCH, 54, top, 0, if (decorated) 7 else 0)
        (toolbar.layoutParams as FrameLayout.LayoutParams).rightMargin = dp(end)
        val shade =
            View(this).apply {
                background =
                    GradientDrawable(
                        if (wide) GradientDrawable.Orientation.RIGHT_LEFT
                        else GradientDrawable.Orientation.BOTTOM_TOP,
                        intArrayOf(INK, INK, 0xaf090a0d.toInt(), 0x00000000),
                    )
            }
        hud.place(
            shade,
            if (wide) base + strip + 64 else MATCH,
            if (wide) MATCH else base + strip + 72,
            if (wide) right else bottom,
        )
        if (decorated) {
            val scene =
                View(this).apply { background = trim(theme, if (wide) Trim.RAIL else Trim.DECK) }
            if (wide) hud.place(scene, base, MATCH, right)
            else hud.place(scene, MATCH, base, bottom)
        }
        val ink = if (recording) capturedStamp?.style else prefs.timestamp
        if (ink?.enabled == true) {
            // Reserve the visible corner above the controls. The saved frame uses its full corner.
            val margin = stampMargin(min(fw, fh))
            val rightInset =
                max(
                    w - (aw + fw) / 2 + margin,
                    dp(if (wide) end + if (recording) 12 else 58 else 12),
                )
            val bottomInset =
                max(
                    h - (ah + fh) / 2 + margin,
                    dp(
                        when {
                            wide && recording -> 80
                            wide -> if (quick) 58 else 18
                            else -> base + strip + (if (quick) 94 else if (simple) 6 else 54)
                        }
                    ),
                )
            val leftInset = if (wide && pro) 192 else 12
            val space =
                (w - rightInset - max(dp(leftInset), (aw - fw) / 2 + margin)).coerceAtLeast(1)
            val label = StampView(this, ink, min(fw, fh))
            hud.addView(
                label,
                FrameLayout.LayoutParams(space, dp(58), Gravity.BOTTOM or Gravity.RIGHT).apply {
                    rightMargin = rightInset
                    bottomMargin = bottomInset
                },
            )
        }
        val exposure = if (quick) quickRow(if (wide) 10 else base + strip + 3, end, theme) else null
        if (!simple && prefs.showZoom && lens.zoom > 1.01f) {
            rail =
                ZoomRail(this, lens.zoom, ::zoom).apply {
                    zoom = controls.zoom
                    accent = this@MainActivity.accent
                    contentDescription = "Zoom"
                }
            hud.place(rail!!, 47, if (wide) 126 else 168, right, end + 2)
            if (!wide) rail!!.translationY = -dp(72).toFloat()
        }
        val inset = 12
        val captureWidth = 104
        val captureHeight = 54
        val pauseWidth = 52
        val pauseInset = inset + captureWidth + 10
        val switchInset = pauseInset + pauseWidth + 10
        val switchWidth = 108
        val recordSwitch = recording && oppositeLens() != null
        val stackSwitch = w < dp(switchInset + switchWidth + inset)
        val lockInset =
            if (recordSwitch && !stackSwitch) switchInset + switchWidth + 10 else switchInset + 6
        val inlineLock = wide && recording && w >= dp(lockInset + 48)
        if (!simple && prefs.lockTools) {
            lock =
                glyph("unlock", "Lock focus and exposure") { toggleLock() }
                    .apply { background = round(SHADE, 24) }
            updateLock()
            hud.place(
                lock!!,
                40,
                40,
                Gravity.RIGHT or Gravity.BOTTOM,
                if (inlineLock) lockInset else if (recording) inset else end + 8,
                if (inlineLock) 19
                else if (wide && recording) 80
                else if (wide) 54 else base + strip + (if (quick) 49 else 8),
            )
        }
        if (pro) {
            val name =
                chip(getString(R.string.look_title, prefs.look.name), WHITE, SHADE, 14f) {
                    lookMenu()
                }
            if (films) {
                val stripView =
                    filmStrip(wide, if (wide) h else w, theme) { look ->
                        if (recording || pending) return@filmStrip false
                        // Keep the scroll view alive throughout a drag. Rebuilding the HUD
                        // here would cancel the fling and discard the user's position.
                        val wasManual = manual
                        applyLook(look)
                        if (video && wasManual != manual) {
                            formatChip?.apply {
                                text = formatTitle()
                                contentDescription = text
                            }
                        }
                        name.text = getString(R.string.look_title, look.name)
                        name.contentDescription = name.text
                        exposure?.text = getString(R.string.exposure_value, controls.ev / 10f)
                        exposure?.setTextColor(if (controls.ev != 0) accent else WHITE)
                        isoText?.setTextColor(if (controls.iso != 0) accent else WHITE)
                        shutterText?.setTextColor(WHITE)
                        true
                    }
                if (wide) hud.place(stripView, 70, MATCH, Gravity.RIGHT, base)
                else hud.place(stripView, MATCH, 66, Gravity.BOTTOM, 0, base)
            }
            name.maxWidth = dp(170)
            name.maxLines = 1
            hud.place(
                name,
                WRAP,
                35,
                Gravity.LEFT or Gravity.BOTTOM,
                13,
                if (wide) 55 else base + strip + (if (quick) 50 else 10),
            )
        }
        bar =
            label("", 14f, WHITE, true).apply {
                background = round(if (recording) 0xd9ac191d.toInt() else 0xc018181b.toInt(), 30)
                pad(14, 8)
                gravity = Gravity.CENTER
                visibility = View.GONE
            }
        hud.place(
            bar!!,
            WRAP,
            WRAP,
            Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            0,
            if (recording) 11 else 60,
        )
        if (!recording && RenderService.busy)
            message(RenderService.message.ifEmpty { "Rendering…" })
        if (recording && (paused || main.hasCallbacks(clock))) showTimer()
        if (countdown > 0) message(countdown.toString())
        // Anchor the entire hit target to the safe bottom-right corner. Changing the
        // controls, film strip, or recording state must never move it under the thumb.
        val corner = Gravity.BOTTOM or Gravity.RIGHT
        val captureView = captureButton(video, recording) { capture() }
        if (winter && !video) captureView.decorate(theme, Trim.SHUTTER)
        if (decorated && video) {
            captureView.background =
                round(
                    if (theme == Season.NEW_YEAR) 0xff682034.toInt() else 0xff893608.toInt(),
                    12,
                    0xffe6c19a.toInt(),
                )
            captureView.decorate(theme, Trim.PLATE, 4)
        }
        hud.place(captureView, captureWidth, captureHeight, corner, inset, inset)

        if (recording) {
            val pauseView =
                glyph(
                        if (paused) "play" else "pause",
                        if (paused) "Resume recording" else "Pause recording",
                    ) {
                        pause()
                    }
                    .apply { background = round(SHADE, 12, 0x55ffffff) }
            pauseButton = pauseView
            hud.place(pauseView, pauseWidth, captureHeight, corner, pauseInset, inset)
            if (recordSwitch) {
                val control = frontalToggle(true, lens.front, accent, RAISED, duringTake = true)
                control.action(getString(R.string.frontal)) {
                    switchFacing()
                    control.isChecked = lens.front
                    control.isEnabled = !switchingLens
                }
                if (stackSwitch)
                    hud.place(
                        control,
                        switchWidth,
                        captureHeight,
                        bottom,
                        inset,
                        inset + captureHeight + 10,
                    )
                else hud.place(control, switchWidth, captureHeight, corner, switchInset, inset)
            }
            return
        }

        val stampWidth =
            if (wide || winter && w >= dp(304)) captureWidth
            else min(88, (w / resources.displayMetrics.density / 2 - 86).toInt().coerceAtLeast(42))
        hud.place(stampControl(stampWidth, theme), stampWidth, 38, corner, inset, 73)

        val deck = row(wide)
        val sideList = winter && wide && h >= dp(275)
        if (sideList) {
            deck.background = round(0xf3183041.toInt(), 14, 0x456aa8c2)
            deck.pad(1)
        } else deck.pad(if (wide) 0 else inset, if (wide) inset else 0)
        fun tool(view: View, title: String, width: Int = 44) {
            if (sideList) {
                if (deck.childCount > 0)
                    deck.add(View(this).apply { setBackgroundColor(0x244583a2) }, 80, 1)
                if (view is ToggleButton) {
                    deck.add(view, MATCH, 0, 1f)
                    return
                }
                val entry = row()
                entry.gravity = Gravity.CENTER_VERTICAL or Gravity.LEFT
                entry.add(view, 32, 32, gap = 6)
                entry.add(label(title, 12f, WHITE, true), 0, WRAP, 1f, 5)
                entry.action(view.contentDescription.toString()) { view.performClick() }
                if (view.isLongClickable) entry.setOnLongClickListener { view.performLongClick() }
                view.isClickable = false
                view.isLongClickable = false
                view.isFocusable = false
                view.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                deck.add(entry, MATCH, 0, 1f)
            } else {
                if (deck.childCount > 0) deck.space()
                if (winter && view is Glyph)
                    view.background = round(0xff162e3e.toInt(), 13, 0x4c77abbe)
                deck.add(view, width, 44)
            }
        }
        val image = ImageView(this)
        image.background = round(if (decorated) theme.surface() else RAISED, 13, 0x49ffffff)
        image.clipToOutline = true
        image.scaleType = ImageView.ScaleType.CENTER_CROP
        image.action("Gallery") { gallery() }
        if (decorated && !sideList) image.decorate(theme, Trim.CONTROL)
        val old = thumb
        if (old?.drawable != null && old.tag != null) {
            image.setImageDrawable(old.drawable)
            image.tag = old.tag
        } else image.setImageDrawable(GalleryIcon())
        thumb = image
        tool(image, "Gallery")
        if (pro && prefs.manualTools && (if (wide) h > dp(316) else w > dp(326))) {
            tool(glyph("tune", "Film adjustments") { lookMenu() }, "Looks")
            tool(glyph("spark", "AI camera", accent) { director() }, "AI")
        }
        val frontalSurface =
            when {
                sideList -> null
                decorated -> theme.surface()
                else -> RAISED
            }
        val frontal = frontalToggle(wide, lens.front, accent, frontalSurface)
        val frontalLabel = getString(R.string.frontal)
        frontal.action(frontalLabel) {
            switchFacing()
            frontal.isChecked = lens.front
        }
        frontal.isEnabled = oppositeLens() != null
        frontal.setOnLongClickListener {
            lensMenu()
            true
        }
        tool(frontal, frontalLabel, if (wide) 98 else if (w >= dp(350)) 64 else 50)
        if (wide) {
            hud.place(
                deck,
                captureWidth,
                MATCH,
                Gravity.RIGHT or Gravity.TOP,
                inset,
                if (sideList) 42 else 0,
            )
            (deck.layoutParams as FrameLayout.LayoutParams).bottomMargin =
                dp(if (sideList) 119 else 115)
        } else {
            hud.place(deck, MATCH, captureHeight, Gravity.BOTTOM or Gravity.LEFT, 0, inset)
            (deck.layoutParams as FrameLayout.LayoutParams).rightMargin = dp(captureWidth + inset)
            if (winter) hud.place(modeButtons(), WRAP, 34, corner, inset + stampWidth + 10, 75)
            else hud.place(modeButtons(), WRAP, 32, bottom, 0, captureHeight + inset + 9)
        }
    }

    private fun quickRow(offset: Int, end: Int, theme: Season): TextView {
        val r =
            row().apply {
                background = round(if (theme == Season.STANDARD) SHADE else theme.surface(), 14)
                decorate(theme, Trim.PLATE, 6)
                pad(4, 0)
            }
        fun part(s: String, key: String, highlight: Boolean = false): TextView {
            val v =
                label(s, 11.5f, if (highlight) accent else WHITE, true).apply {
                    gravity = Gravity.CENTER
                    action(key) { manualMenu(key) }
                }
            r.add(v, 0, 36, if (key == "ISO") 1.2f else 1f)
            return v
        }
        isoText = part("ISO  Auto", "ISO", controls.iso != 0)
        shutterText = part("1/—", "Shutter", controls.shutter != 0)
        val exposure =
            part(
                getString(R.string.exposure_value, controls.ev / 10f),
                "Exposure",
                controls.ev != 0,
            )
        part(if (controls.wb == 1) "AWB" else "WB", "White balance", controls.wb != 1)
        part(
            if (controls.focus >= 0) "MF" else if (lens.diopter > 0) "AF-C" else "Fixed",
            "Focus",
            controls.focus >= 0,
        )
        if (liveNs > 0) status(liveIso, liveNs)
        hud.place(r, MATCH, 36, Gravity.BOTTOM or Gravity.LEFT, 12, offset)
        (r.layoutParams as FrameLayout.LayoutParams).rightMargin = dp(12 + end)
        return exposure
    }
}

private class GalleryIcon : Drawable() {
    override fun draw(c: Canvas) {
        val p =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 1.5f
                color = WHITE
            }
        c.save()
        c.scale(bounds.width() / 44f, bounds.height() / 44f)
        c.drawRoundRect(11f, 12f, 33f, 32f, 4f, 4f, p)
        c.drawCircle(17f, 18f, 2f, p)
        c.drawPath(
            Path().apply {
                moveTo(12f, 28f)
                lineTo(18f, 23f)
                lineTo(22f, 26f)
                lineTo(27f, 20f)
                lineTo(32f, 25f)
            },
            p,
        )
        c.restore()
    }

    override fun setAlpha(alpha: Int) {}

    override fun setColorFilter(filter: ColorFilter?) {}

    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
