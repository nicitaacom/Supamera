package com.nicitaacom.supamera

import android.media.*
import android.text.*
import android.view.*
import android.widget.*
import com.nicitaacom.supamera.photo.PhotoSize
import java.time.LocalDateTime
import kotlin.math.*

fun MainActivity.lensMenu() {
    val d = sheet("Camera lens")
    camera.lenses.forEach { l ->
        d.line(l.name, if (l.id == lens.id) "✓" else "") {
            d.dismiss()
            switchLens(l)
        }
    }
    d.open()
}

fun MainActivity.flashMenu() {
    val modes = if (video) listOf("Off", "Torch") else listOf("Off", "Torch", "Flash")
    sheet("").choose("Lighting", modes[controls.flash], modes) {
        adjust(controls.copy(flash = modes.indexOf(it)))
        layoutHud()
    }
}

fun MainActivity.timerMenu() {
    val d = sheet("Capture timer")
    val options = listOf("Off", "3 s", "5 s", "10 s")
    d.pick("Delay", if (timer == 0) "Off" else "$timer s", options) {
        timer = it.substringBefore(" ").toIntOrNull() ?: 0
        layoutHud()
    }
    if (!video)
        d.toggle("Burst · 3 photos", burst) {
            burst = it
            layoutHud()
        }
    d.open()
}

private fun MainActivity.captureNote(): String {
    val r = route()
    val p = r.plan
    val info =
        buildList {
                add("Auto uses the screen’s ${prefs.displayFps} Hz maximum.")
                if (p.output.fps > prefs.displayFps)
                    add(
                        "This screen cannot show every frame at normal speed. Use slower playback to see the extra frames."
                    )
                if (!r.codec.supports(p.output))
                    add("Offline export may exceed the phone’s real-time playback speed.")
            }
            .joinToString(" ")
    val size = (r.bitrate + prefs.audio * 1000) * 60.0 / 8e6
    return "Capture target   ${p.input.summary}\nSaved video   ${p.output.summary} · ${r.codec.title}\n${"%.1f".format(r.bitrate/1e6)} Mb/s  ·  about ${size.roundToInt()} MB/min\n\n${p.note} $info"
        .trim()
}

fun MainActivity.formatMenu(clip: Boolean = video) {
    val p = prefs
    if (!clip) {
        val d = sheet("Photo quality")
        val full = PhotoSize(lens.jpeg.width, lens.jpeg.height)
        fun pixels() = "${full.within(p.longestSide)} pixels  ·  ${lens.name}"
        val size = d.note(pixels())
        d.toggle("Smaller photos", p.smallPhotos) {
            p.smallPhotos = it
            size.text = pixels()
        }
        d.note(
            "Fits photos within ${PhotoSize.SMALL} pixels to keep files small. Turn it off for the full size, for example to crop later."
        )
        d.slider("JPEG quality", p.quality, 65, 100, { "$it%" }) { p.quality = it }
        if (lens.raw)
            d.toggle("Also save RAW (DNG)", p.raw) {
                p.raw = it
                if (!video) openLens()
            }
        else d.note("This lens does not offer RAW capture.")
        if (lens.hdr)
            d.toggle("Camera HDR", p.hdr) {
                p.hdr = it
                adjust(controls)
            }
        d.note("HDR uses automatic exposure. Manual ISO or shutter overrides it.")
        d.open()
        return
    }
    val d = sheet("Video format")
    d.setOnDismissListener {
        if (video) camera.refreshInput()
        layoutHud()
    }
    d.tip(
        R.drawable.ring_light,
        "Good light matters most",
        "A ring light or a bright window in front of you improves a video more than any setting below. A stand keeps the phone still, so small text stays sharp.",
    )
    lateinit var info: TextView
    fun refresh() {
        info.text = captureNote()
    }
    d.pick("Resolution", "${p.height}p", HEIGHTS.map { "${it}p" }) {
        p.height = it.dropLast(1).toInt()
        refresh()
    }
    val auto = "Auto · ${p.displayFps} fps"
    val rates = (RATES + p.displayFps).distinct().sorted().map { "$it fps" }
    d.pick("Frame rate", if (p.autoFps) auto else "${p.fps} fps", listOf(auto) + rates) {
        if (it == auto) p.useDisplayFps() else p.fps = it.substringBefore(' ').toInt()
        refresh()
    }
    d.pick(
        "Prioritize",
        if (p.speed) "Frame rate" else "Resolution",
        listOf("Resolution", "Frame rate"),
    ) {
        p.speed = it == "Frame rate"
        noFast = false
        refresh()
    }
    d.pick(
        "Codec",
        p.codec,
        listOf("Auto") + Codec.entries.filter { it.formats.isNotEmpty() }.map { it.title },
    ) {
        p.codec = it
        refresh()
    }
    val stab = listOf("Off", "Light", "Walking")
    d.pick("Stabilization", stab[p.stability], stab) {
        p.stability = stab.indexOf(it)
        adjust(controls)
    }
    d.note(
        "Walking smooths out steps while the video renders. It crops up to 20% of a shaky picture and nothing from a still one. Rendering takes longer."
    )
    info =
        d.note(captureNote()).apply {
            setTextColor(accent)
            background = round(RAISED, 14)
            pad(14)
        }
    d.section("Storage")
    lateinit var bitrateControls: IntRange
    fun showBitrateControls(enabled: Boolean) {
        for (index in bitrateControls) {
            d.body.getChildAt(index).visibility = if (enabled) View.VISIBLE else View.GONE
        }
    }
    d.toggle("Reduce file size", p.compression) {
        p.compression = it
        showBitrateControls(it)
        refresh()
    }
    d.note(
        "Off uses the highest target bitrate. MP4 still uses a video codec. The percentage reduces the bitrate and actual file size varies."
    )
    val firstBitrateControl = d.body.childCount
    val levels = listOf("Maximum quality", "High", "Balanced", "Small", "Custom")
    val amounts = listOf(0, 35, 60, 80)
    fun level() =
        if (p.custom > 0 || p.percent !in amounts) "Custom" else levels[amounts.indexOf(p.percent)]
    val level =
        d.pick("Compression", level(), levels) {
            if (it != "Custom") {
                p.percent = amounts[levels.indexOf(it)]
                p.compression = true
                p.custom = 0
                d.dismiss()
                formatMenu(true)
            } else toast("Adjust the slider or enter a manual bitrate")
        }
    var fixed: TextView? = null
    d.slider("Bitrate reduction", p.percent, 0, 95, { "$it%" }) {
        p.percent = it
        p.custom = 0
        fixed?.text = "Auto"
        level.text = level()
        refresh()
    }
    fixed =
        d.line("Manual bitrate", if (p.custom > 0) "${p.custom} Mb/s" else "Auto") { v ->
            val edit = sheet("Manual bitrate")
            val n =
                edit.input(p.custom.toString(), "Mb/s").apply {
                    inputType = InputType.TYPE_CLASS_NUMBER
                }
            edit.note("Enter 0 for automatic bitrate. Values are capped by the encoder.")
            edit.button("Apply", true) {
                p.custom = (n.text.toString().toIntOrNull() ?: 0).coerceIn(0, 180)
                v.text = if (p.custom == 0) "Auto" else "${p.custom} Mb/s"
                level.text = level()
                edit.dismiss()
                refresh()
            }
            edit.open()
        }
    bitrateControls = firstBitrateControl until d.body.childCount
    showBitrateControls(p.compression)
    d.section("Sound")
    d.pick(
        "Audio quality",
        if (p.audio == 0) "Silent" else "${p.audio} kbps",
        listOf("Silent", "64 kbps", "128 kbps", "192 kbps", "256 kbps"),
    ) {
        p.audio = it.substringBefore(' ').toIntOrNull() ?: 0
        refresh()
    }
    val inputs =
        getSystemService(AudioManager::class.java)
            .getDevices(AudioManager.GET_DEVICES_INPUTS)
            .filter {
                it.type in
                    listOf(
                        AudioDeviceInfo.TYPE_BUILTIN_MIC,
                        AudioDeviceInfo.TYPE_USB_DEVICE,
                        AudioDeviceInfo.TYPE_USB_HEADSET,
                        AudioDeviceInfo.TYPE_WIRED_HEADSET,
                        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    )
            }
    val mics =
        mapOf("Auto" to "") +
            inputs.associate { "${it.productName} · ${it.id}" to it.id.toString() }
    d.pick(
        "Microphone",
        mics.entries.find { it.value == p.mic }?.key ?: "Auto",
        mics.keys.toList(),
    ) {
        p.mic = mics[it] ?: ""
    }
    d.open()
}

fun MainActivity.settingsMenu() {
    val d = sheet("Settings")
    val p = prefs
    d.section("Camera")
    d.pick("Open in", p.startup, listOf("Video", "Photo", "Last used")) { p.startup = it }
    d.line("Video & audio", "${route().plan.output.summary}") {
        d.dismiss()
        formatMenu(true)
    }
    d.line("Photo quality", if (p.smallPhotos) "Small" else "Full size") {
        d.dismiss()
        formatMenu(false)
    }
    d.line("Timestamp", if (p.timestamp.enabled) "On" else "Off") {
        d.dismiss()
        timestampMenu()
    }
    d.line("Files & folders") {
        d.dismiss()
        namingMenu()
    }
    d.line("Lens", lens.name) {
        d.dismiss()
        lensMenu()
    }
    d.line("AI camera", if (p.aiScene || p.aiColor) "On" else "Off") {
        d.dismiss()
        director()
    }
    d.line("Looks & effects", p.look.name) {
        d.dismiss()
        lookMenu()
    }
    d.section("Gallery")
    d.toggle("Skip delete confirmation", p.skipDeleteConfirmation) {
        p.skipDeleteConfirmation = it
    }
    d.note(
        "When on, Delete moves photos and videos straight to Trash. Restore them from Gallery → Trash."
    )
    d.section("Image")
    d.toggle("Adaptive contrast & metering", p.smart) {
        p.smart = it
        adjust(controls.copy(autoBias = 0))
        updateGrade()
    }
    d.note(
        "Watches highlights and shadows to protect bright snow, white text and backlit faces. Exposure lock stops automatic changes."
    )
    d.toggle("Lift dark shades", p.lowLight) {
        p.lowLight = it
        updateGrade()
    }
    val noise = listOf("Off", "Fast", "High quality")
    val supported =
        lens.c[
                android.hardware.camera2.CameraCharacteristics
                    .NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES]
            ?.toList()
            .orEmpty()
    if (supported.isNotEmpty())
        d.pick("Noise reduction", noise[p.noise], noise.filterIndexed { i, _ -> i in supported }) {
            p.noise = noise.indexOf(it)
            adjust(controls)
            updateGrade()
        }
    d.section("Appearance")
    val colors = row()
    COLORS.forEach { hex ->
        val v = label(if (p.accent == hex) "✓" else "", 18f, contrast(hex.color()), true)
        v.gravity = Gravity.CENTER
        v.background = round(hex.color(), 22)
        v.action("Accent $hex") {
            p.accent = hex
            d.dismiss()
            layoutHud()
            settingsMenu()
        }
        colors.add(v, 0, 38, 1f, 5)
    }
    d.body.add(colors, MATCH, 50)
    d.toggle("Minimalist mode", p.minimal) {
        p.minimal = it
        layoutHud()
    }
    d.line("Viewfinder controls") {
        d.dismiss()
        viewfinderMenu()
    }
    d.section("Guides")
    d.toggle("Grid", p.grid) {
        p.grid = it
        updateGrade()
    }
    d.toggle("Horizon", p.horizon) {
        p.horizon = it
        updateGrade()
    }
    d.toggle("Focus peaking while adjusting", p.peaks) {
        p.peaks = it
        updateGrade()
    }
    d.toggle("Stripes while adjusting exposure", p.zebra) {
        p.zebra = it
        updateGrade()
    }
    d.toggle("Histogram", p.histogram) {
        p.histogram = it
        updateGrade()
    }
    d.note(
        "Peaking appears only in Focus. Stripes appear only in Exposure, ISO or Shutter. Guides stay out of saved files."
    )
    if (packageName == SUPAMERA_PACKAGE) updateControls(d)
    d.open()
}

internal fun MainActivity.updateControls(d: Sheet) {
    d.section("Updates")
    d.toggle("Auto-update over Wi-Fi", prefs.autoUpdate) { prefs.autoUpdate = it }
    d.note("Check GitHub once a day when Supamera opens. Android may ask you to confirm.")
    d.button(getString(R.string.check_for_updates), true) {
        d.dismiss()
        AppUpdates.checkNow(this)
    }
}

private fun MainActivity.viewfinderMenu() {
    val d = sheet("Viewfinder controls")
    val p = prefs
    d.toggle("Film strip", p.showFilms) {
        p.showFilms = it
        layoutHud()
    }
    d.toggle("Manual controls", p.manualTools) {
        p.manualTools = it
        layoutHud()
    }
    d.toggle("Exposure shortcuts", p.quick) {
        p.quick = it
        layoutHud()
    }
    d.toggle("Focus and exposure lock", p.lockTools) {
        p.lockTools = it
        layoutHud()
    }
    d.toggle("Zoom rail", p.showZoom) {
        p.showZoom = it
        layoutHud()
    }
    d.toggle("Flash button", p.showFlash) {
        p.showFlash = it
        layoutHud()
    }
    d.toggle("Timer and burst", p.showTimer) {
        p.showTimer = it
        layoutHud()
    }
    d.note("Pinch to zoom. Tap to focus, or hold to lock focus and exposure.")
    d.open()
}

fun MainActivity.namingMenu() {
    val p = prefs
    val d = sheet("Files & folders")
    d.section("Filename")
    val template = d.input(p.template, DEFAULT_NAME)
    d.note("YYYY  MM  DD  HH  mm  ss\n{preset}   {fps}   {resolution}")
    d.section("Duplicates")
    val dup = d.input(p.duplicate, "({n})")
    d.note("Use {n} for the counter. Try ({n}) or #{n}.")
    val demo = d.note("").apply { setTextColor(accent) }
    fun update() {
        val f = route().plan.output
        val base =
            baseName(
                template.text.toString(),
                LocalDateTime.now(),
                p.look.name,
                f.fps,
                "${f.height}p",
            )
        val path = "DCIM/Supamera/Videos/" + if (p.folders) "${safePart(p.look.name)}/" else ""
        demo.text = path + "\n" + numbered(base, "mp4", 1, dup.text.toString(), p.prefix)
    }
    val listener =
        object : TextWatcher {
            override fun afterTextChanged(e: Editable?) {
                update()
            }

            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}

            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        }
    template.addTextChangedListener(listener)
    dup.addTextChangedListener(listener)
    update()
    // Switches apply at once, as in every other menu. Save is for the text fields.
    d.toggle("Put counter first", p.prefix) {
        p.prefix = it
        update()
    }
    d.toggle("Subfolders by preset", p.folders) {
        p.folders = it
        update()
    }
    d.note("Photos and videos always have separate folders under DCIM/Supamera.")
    d.button("Save", true) {
        p.template = template.text.toString().trim().ifEmpty { DEFAULT_NAME }
        p.duplicate = dup.text.toString().trim().take(24).ifEmpty { "({n})" }
        d.dismiss()
    }
    d.open()
}

fun MainActivity.manualMenu(key: String) {
    val d = sheet(key, .42f, 0f)
    fun reset() {
        adjust(controls.copy(iso = 0, shutter = 0, autoBias = 0, locked = false))
        layoutHud()
        d.dismiss()
    }
    when (key) {
        "ISO",
        "Shutter" -> {
            if (lens.manual) {
                d.button("Auto exposure") { reset() }
                d.note(
                    "Manual exposure locks both ISO and shutter. The other value starts at the current reading."
                )
                if (key == "ISO") {
                    val range = lens.sensitivity!!
                    val current =
                        (controls.iso.takeIf { it > 0 } ?: liveIso).coerceIn(
                            range.lower,
                            range.upper,
                        )
                    fun iso(n: Int) =
                        (range.lower * (range.upper.toDouble() / range.lower).pow(n / 1000.0))
                            .roundToInt()
                    val value =
                        (ln(current.toDouble() / range.lower) /
                                ln(range.upper.toDouble() / range.lower) * 1000)
                            .toInt()
                    d.slider("Sensitivity", value, 0, 1000, { "ISO ${iso(it)}" }) {
                        adjust(
                            controls.copy(
                                iso = iso(it),
                                shutter =
                                    controls.shutter.takeIf { v -> v > 0 }
                                        ?: (1e9 / max(liveNs, 1L)).roundToInt().coerceIn(5, 10000),
                            )
                        )
                    }
                } else {
                    val speeds =
                        listOf(
                                5,
                                8,
                                10,
                                15,
                                20,
                                24,
                                25,
                                30,
                                40,
                                48,
                                50,
                                60,
                                80,
                                100,
                                120,
                                125,
                                160,
                                200,
                                250,
                                320,
                                500,
                                800,
                                1000,
                                2000,
                                4000,
                                8000,
                            )
                            .filter { !video || it >= min(30, prefs.fps) }
                    val selected =
                        controls.shutter.takeIf { it > 0 } ?: (1e9 / max(liveNs, 1L)).roundToInt()
                    d.slider(
                        "Shutter speed",
                        speeds.indices.minBy { abs(speeds[it] - selected) },
                        0,
                        speeds.lastIndex,
                        { "1/${speeds[it]} s" },
                    ) {
                        adjust(
                            controls.copy(
                                shutter = speeds[it],
                                iso = controls.iso.takeIf { v -> v > 0 } ?: max(50, liveIso),
                            )
                        )
                    }
                }
            } else d.note("This lens uses automatic exposure.")
        }
        "Exposure" -> {
            if (manual) d.button("Switch to auto exposure") { reset() }
            val min = ((lens.ev?.lower ?: 0) * lens.step * 10).roundToInt()
            val max = ((lens.ev?.upper ?: 0) * lens.step * 10).roundToInt()
            d.slider(
                "Exposure compensation",
                controls.ev,
                min,
                max,
                { "%.1f EV".format(it / 10f) },
            ) {
                adjust(controls.copy(ev = it, autoBias = 0, iso = 0, shutter = 0, locked = false))
            }
            d.button("Reset") {
                adjust(controls.copy(ev = 0, autoBias = 0))
                d.dismiss()
            }
        }
        "Focus" -> {
            if (lens.diopter <= 0f) d.note("This lens has a fixed focus distance.")
            else {
                d.button("Continuous autofocus") {
                    adjust(controls.copy(focus = -1f, locked = false, tapX = -1f, tapY = -1f))
                    d.dismiss()
                }
                d.slider(
                    "Focus distance",
                    max(0, (controls.focus / lens.diopter * 1000).toInt()),
                    0,
                    1000,
                    { if (it == 0) "∞" else "%.2f m".format(1000f / it / lens.diopter) },
                ) {
                    adjust(controls.copy(focus = it * lens.diopter / 1000f, locked = false))
                }
            }
        }
        "White balance" -> {
            val list =
                listOf(
                    "Off",
                    "Automatic",
                    "Tungsten",
                    "Fluorescent",
                    "Warm white",
                    "Daylight",
                    "Cloudy",
                    "Twilight",
                    "Shade",
                )
            val modes =
                lens.c[android.hardware.camera2.CameraCharacteristics.CONTROL_AWB_AVAILABLE_MODES]
                    ?: intArrayOf(1)
            d.pick(
                "Light source",
                list[controls.wb],
                list.filterIndexed { i, _ -> i in modes && i != 0 },
            ) {
                adjust(controls.copy(wb = list.indexOf(it)))
            }
            d.slider("Temperature", prefs.look.warmth, -100, 100) {
                prefs.look = prefs.look.copy(warmth = it)
                updateGrade()
            }
        }
    }
    d.setOnShowListener { showAdjustmentGuides(key) }
    d.setOnDismissListener {
        showAdjustmentGuides(null)
        layoutHud()
    }
    d.open()
}
