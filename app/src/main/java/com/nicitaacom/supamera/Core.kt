package com.nicitaacom.supamera

import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import kotlin.math.*

// Camera2 producers can pre-rotate or mirror a SurfaceTexture. Retain the producer's
// exact crop, but put its UV axes back into the sensor basis. Texture Y runs down
// from the first camera row, while OpenGL's screen Y runs up from the bottom.
fun normalizeCameraCrop(m: FloatArray) {
    val width = abs(m[0]) + abs(m[4])
    val height = abs(m[1]) + abs(m[5])
    m[12] += min(0f, m[0]) + min(0f, m[4])
    m[13] += max(0f, m[1]) + max(0f, m[5])
    m[0] = width
    m[4] = 0f
    m[1] = 0f
    m[5] = -height
}

val RATES = listOf(24, 25, 30, 48, 50, 60, 90, 120, 240)

fun fpsForDisplay(hz: Float) =
    if (hz.isFinite() && hz > 0f) hz.roundToInt().coerceIn(30, 240) else 60

val HEIGHTS = listOf(720, 1080, 1440, 2160)

// Camera2 may report sensor time since boot or already use the recorder clock.
fun recorderTimestamp(sensor: Long, monotonic: Long, elapsed: Long): Long {
    if (monotonic - sensor in 0..1_000_000_000L) return sensor
    val age = elapsed - sensor
    return if (age in 0..1_000_000_000L) monotonic - age else monotonic
}

// Keep the first lens's MP4 orientation hint for the entire take.
fun recordingRotation(lensRotation: Int, takeRotation: Int) =
    (lensRotation - takeRotation + 360) % 360

val COLORS = listOf("EECB8E", "FE0E00", "FE7903", "F8F403", "60FF00", "02C9B3", "D042F3")

enum class Season {
    STANDARD,
    HALLOWEEN,
    NEW_YEAR,
}

fun season(d: LocalDate = LocalDate.now()) =
    when {
        d.monthValue == 11 -> Season.HALLOWEEN
        d.monthValue == 12 || d.monthValue == 1 && d.dayOfMonth <= 14 -> Season.NEW_YEAR
        else -> Season.STANDARD
    }

const val DEFAULT_NAME = "YYYY-MM-DD_HH-mm-ss"

fun safePart(value: String): String =
    value
        .replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), "_")
        .trim { it.isWhitespace() || it == '.' }
        .take(72)
        .dropLastWhile { it.isHighSurrogate() }
        .ifEmpty { "Supamera" }

fun baseName(
    pattern: String,
    date: LocalDateTime,
    preset: String,
    fps: Int,
    resolution: String,
): String {
    val tokens =
        listOf("YYYY", "MM", "DD", "HH", "mm", "ss")
            .zip(
                listOf(
                        date.year,
                        date.monthValue,
                        date.dayOfMonth,
                        date.hour,
                        date.minute,
                        date.second,
                    )
                    .map { it.toString().padStart(2, '0') }
            )
            .toMap() +
            mapOf("{preset}" to preset, "{fps}" to fps.toString(), "{resolution}" to resolution)
    val regex = Regex(tokens.keys.joinToString("|") { Regex.escape(it) })
    var base =
        safePart(regex.replace(pattern.ifBlank { DEFAULT_NAME }) { tokens.getValue(it.value) })
    // Leave space for a multibyte duplicate marker and Android's pending-file prefix.
    while (base.toByteArray().size > 136) base =
        base.dropLast(1).dropLastWhile { it.isHighSurrogate() }
    return base.trimEnd(' ', '.')
}

fun numbered(base: String, ext: String, count: Int, style: String, before: Boolean): String {
    val tag = if (style.contains("{n}")) style.replace("{n}", count.toString()) else "$style$count"
    val name =
        when {
            count == 0 -> base
            before -> "${safePart(tag)} $base"
            else -> "$base ${safePart(tag)}"
        }
    return "$name.$ext"
}

data class Format(val height: Int, val fps: Int, val fast: Boolean = false) {
    val width
        get() = height * 16 / 9

    val summary
        get() = "${height}p · $fps fps"
}

data class Plan(val input: Format, val output: Format, val requested: Format) {
    val note
        get() =
            buildList {
                    if (input.fast)
                        add("High-speed camera. Exposure and focus use automatic settings.")
                    if (input.fps < output.fps)
                        add(
                            "Motion interpolation smooths camera movement. Subjects moving on their own keep the camera's frame rate."
                        )
                    if (input.fps > output.fps) add("Extra frames are removed at normal speed.")
                    if (input.height > output.height)
                        add("Films in ${input.height}p, then shrinks for a sharper picture.")
                    if (input.height < output.height)
                        add("Upscaling cannot recover missing sensor detail.")
                    if (output != requested)
                        add("The encoder limits this combination to ${output.summary}.")
                    if (output.fps > 60 || output.height > 1080)
                        add("Longer rendering and higher battery use likely.")
                }
                .joinToString(" ")
}

/** When a rate above the screen's own pays off, and what the camera itself delivers. */
fun frameRateNote(screenHz: Int, plan: Plan): String {
    val fastest = RATES.max()
    val screen =
        if (screenHz < fastest)
            "This phone's screen shows up to $screenHz fps, so a higher rate looks the same here. It can look smoother on a faster screen, such as a $fastest Hz PC monitor."
        else "This phone's screen shows every rate in the list."
    val camera =
        if (plan.input.fps < plan.output.fps)
            " The camera films ${plan.input.fps} fps. Supamera calculates the frames in between."
        else ""
    return screen + camera
}

// Constrained sessions can have discrete rates only, e.g. 120 but no 60.
fun choosePlan(
    sources: List<Format>,
    outputs: List<Format>,
    desired: Format,
    speedFirst: Boolean,
): Plan {
    require(sources.isNotEmpty() && outputs.isNotEmpty())
    fun rank(v: Format, target: Format): Long {
        val fps = min(v.fps, target.fps)
        val height = min(v.height, target.height)
        return (if (speedFirst) fps * 10000L + height else height * 1000L + fps) * 100000L -
            abs(v.fps - target.fps) * 100L -
            abs(v.height - target.height) -
            if (v.fast) 1 else 0
    }
    val valid =
        outputs.filter { it.height <= desired.height && it.fps <= desired.fps }.ifEmpty { outputs }
    val out = valid.maxBy { rank(it, desired) }
    // A 24 or 25 fps delivery rate must not throttle the live viewfinder.
    val capture = out.copy(fps = max(30, out.fps))
    val match = sources.maxBy { rank(it, capture) }
    // Film with more pixels than the video keeps. Shrinking averages them, which makes small
    // text sharper and noise weaker.
    val src =
        if (match.fast) match
        else sources.filter { !it.fast && it.fps == match.fps }.maxBy { it.height }
    return Plan(src, out, desired)
}

fun targetBitrate(format: Format, percent: Int, customMbps: Int, efficient: Boolean): Int {
    if (customMbps > 0) return customMbps.coerceIn(1, 180) * 1_000_000
    val pixels = format.height * format.width
    val base = pixels * 12.0 * (format.fps / 30.0).pow(0.65) * if (efficient) .72 else 1.0
    return (base * (1 - percent.coerceIn(0, 95) / 100.0))
        .roundToInt()
        .coerceIn(900_000, 180_000_000)
}

// Free space already excludes the growing camera file. Leave room for one
// encoded output including audio, variable bitrate peaks and a final second.
fun recordingReserve(seconds: Long, bitsPerSecond: Long): Long =
    80_000_000L + (seconds.coerceAtLeast(0) + 1) * bitsPerSecond * 12 / 80

// A paused camera can leave a hole in the presentation timestamps at resume.
// Close only gaps that coincide with an explicit pause and retain a full frame
// interval at the cut. Unrelated slow frames and imported videos keep their timing.
class PauseTimeline(
    private val resumes: List<Long>,
    inputFps: Int,
    videoEndUs: Long,
    audioEndUs: Long,
) {
    private val interval = 1_000_000L / inputFps.coerceIn(1, 240)
    private var next = 0
    private val budget =
        if (audioEndUs > 0) (videoEndUs - audioEndUs).coerceAtLeast(0) else Long.MAX_VALUE
    var removedUs = 0L
        private set

    fun atCut(previousUs: Long, currentUs: Long): Boolean {
        if (previousUs < 0 || next >= resumes.size) return false
        while (next < resumes.size && previousUs > resumes[next] + 180_000) next++
        if (next >= resumes.size || currentUs < resumes[next] - 120_000) return false
        val gap = currentUs - previousUs
        if (gap < max(100_000L, interval * 3)) return false
        val remaining = resumes.size - next
        next++
        removedUs += min(gap - interval, (budget - removedUs) / remaining)
        return true
    }
}

data class Look(
    val name: String = "Natural",
    val warmth: Int = 0,
    val tint: Int = 0,
    val contrast: Int = 0,
    val saturation: Int = 0,
    val shadows: Int = 0,
    val highlights: Int = 0,
    val grain: Int = 0,
    val vignette: Int = 0,
    val bloom: Int = 0,
    val halo: Int = 0,
    val leak: Int = 0,
    val scratches: Int = 0,
    val gate: Int = 0,
    val fade: Int = 0,
    val intensity: Int = 100,
    val lut: String = "",
    val teal: Int = 0,
    val vhs: Int = 0,
    val size: Int = 30,
    val iso: Int = 0,
    val ev: Int = 0,
    val blur: Int = 0,
    val night: Boolean = false,
)

val STOCK =
    listOf(
        Look(),
        Look("Life", 5, 0, 9, 7, 10, 14, 7, 11, 5, 4),
        Look("Food", 12, 2, 14, 19, 10, 17, 3, 7, 8, 7),
        Look("Skin", 9, 6, -6, -5, 13, 22, 6, 9, 12, 7, fade = 4),
        Look("Sunset", 25, 9, 12, 18, 3, 25, 7, 15, 12, 17, teal = 16),
        Look("City", -9, 3, 20, 2, 12, 12, 10, 18, 10, 14, teal = 35),
        Look("Night", shadows = 74, highlights = 36, night = true),
        Look("Vision 250D", 6, -6, 9, 4, 12, 18, 19, 12, 8, 12, fade = 7, teal = 14),
        Look("Vision 500T", -17, 5, 16, -4, 14, 12, 24, 17, 13, 28, teal = 27),
        Look("Portra 400", 13, 5, -8, -7, 14, 24, 16, 8, 14, 10, fade = 8),
        Look("Cine 800T", -23, 3, 20, 13, 10, 12, 21, 21, 21, 55, teal = 32),
        Look("Fuji 400H", -4, -12, 4, 7, 12, 15, 12, 8, 6, 8, fade = 8),
        Look("VHS '89", -7, 7, -14, -14, 7, 6, 29, 25, 17, 7, gate = 1, fade = 14, vhs = 70),
        Look("Super 8", 22, 2, 20, -7, 10, 20, 42, 38, 19, 20, 17, 35, 2, 13, size = 70),
        Look("16 mm", 7, 1, 16, -6, 12, 9, 28, 27, 9, 13, 4, 14, 1, 9),
        Look("Teal & gold", 9, 0, 20, 13, 6, 14, 5, 9, 6, 7, teal = 72),
        Look("Silver", 0, 0, 23, -100, 9, 8, 27, 21, 9, 8, fade = 6),
    )

// A new built-in look may share a name with an older saved profile.
// Only disambiguate the built-in so existing filenames and folders stay the same.
fun availableStocks(profiles: Set<String>): List<Look> {
    if (profiles.isEmpty()) return STOCK
    return STOCK.map { stock ->
        if (stock.name !in profiles) stock
        else {
            var label = "${stock.name} (app)"
            var suffix = 2
            while (label in profiles) label = "${stock.name} (app ${suffix++})"
            stock.copy(name = label)
        }
    }
}

fun suggest(text: String): Look {
    val t = text.lowercase(Locale.ROOT)
    fun has(vararg words: String) = words.any(t::contains)
    val chosen =
        when {
            has("black and white", "monochrome") -> "Silver"
            has("night", "low light", "low-light", "dim light", "in the dark") -> "Night"
            has("food", "cooking", "cake", "dish", "meal", "coffee") -> "Food"
            has("sunset", "dusk", "golden", "sunrise") -> "Sunset"
            has("face", "portrait", "skin", "people", "person", "model") -> "Skin"
            has("dark") -> "Night"
            has("neon", "club") -> "Cine 800T"
            has("city", "street", "building") -> "City"
            has("retro", "vintage") -> "Super 8"
            has("snow", "white", "text") -> "Natural"
            else -> "Life"
        }
    val base = STOCK.first { it.name == chosen }
    return when {
        base.night -> base
        has("snow", "white", "text", "bright") -> base.copy(highlights = 45, contrast = 13, ev = -4)
        has("dark", "night", "dim") -> base.copy(shadows = 38, grain = 4, ev = 3)
        else -> base
    }
}
