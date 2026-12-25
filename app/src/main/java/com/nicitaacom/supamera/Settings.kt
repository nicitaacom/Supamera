package com.nicitaacom.supamera

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display
import com.nicitaacom.supamera.photo.PhotoSize
import kotlin.reflect.KProperty
import org.json.JSONArray
import org.json.JSONObject

fun Look.pack() =
    JSONArray(
        listOf(
            name,
            warmth,
            tint,
            contrast,
            saturation,
            shadows,
            highlights,
            grain,
            vignette,
            bloom,
            halo,
            leak,
            scratches,
            gate,
            fade,
            intensity,
            lut,
            teal,
            vhs,
            size,
            iso,
            ev,
            blur,
            night,
        )
    )

fun JSONArray.look() =
    Look(
        getString(0),
        getInt(1),
        getInt(2),
        getInt(3),
        getInt(4),
        getInt(5),
        getInt(6),
        getInt(7),
        getInt(8),
        getInt(9),
        getInt(10),
        getInt(11),
        getInt(12),
        getInt(13),
        getInt(14),
        getInt(15),
        getString(16),
        getInt(17),
        getInt(18),
        getInt(19),
        getInt(20),
        getInt(21),
        optInt(22, 0),
        optBoolean(23, false),
    )

fun StampStyle.pack() = JSONArray(listOf(enabled, color, pattern, font, size))

fun JSONArray.stampStyle() =
    StampStyle(
        getBoolean(0),
        getInt(1) or 0xff000000.toInt(),
        getString(2).takeIf(::validStampPattern) ?: STAMP_FORMATS.first(),
        getString(3).takeIf { it in STAMP_FONTS } ?: STAMP_FONTS.first(),
        getInt(4).coerceIn(16, 84),
    )

fun Display.fastestMode(): Display.Mode {
    val now = mode
    return supportedModes
        .filter { it.physicalWidth == now.physicalWidth && it.physicalHeight == now.physicalHeight }
        .maxByOrNull { it.refreshRate } ?: now
}

class Settings(context: Context) {
    private val store = context.getSharedPreferences("camera", 0)

    private inner class Setting<T>(val initial: T) {
        @Suppress("UNCHECKED_CAST")
        operator fun getValue(owner: Settings, p: KProperty<*>): T =
            when (initial) {
                is Boolean -> store.getBoolean(p.name, initial)
                is Int -> store.getInt(p.name, initial)
                else -> store.getString(p.name, initial as String)
            }
                as T

        operator fun setValue(owner: Settings, p: KProperty<*>, value: T) {
            val edit = store.edit()
            when (value) {
                is Boolean -> edit.putBoolean(p.name, value)
                is Int -> edit.putInt(p.name, value)
                else -> edit.putString(p.name, value as String)
            }
            edit.apply()
        }
    }

    private var stampValues by Setting("")
    var timestamp: StampStyle =
        stampValues
            .takeIf { it.isNotBlank() }
            ?.let { runCatching { JSONArray(it).stampStyle() }.getOrNull() } ?: StampStyle()
        set(value) {
            field = value
            stampValues = value.pack().toString()
        }

    var startup by Setting("Video")
    var autoUpdate by Setting(true)
    var last by Setting("Video")
    var accent by Setting(COLORS.first())
    var minimal by Setting(false)
    var height by Setting(1080)
    // Do not write a preference until the user actually chooses a rate.
    val displayFps =
        fpsForDisplay(
            ((context as? android.app.Activity)?.display
                    ?: context
                        .getSystemService(DisplayManager::class.java)
                        .getDisplay(Display.DEFAULT_DISPLAY))
                ?.fastestMode()
                ?.refreshRate ?: 60f
        )
    var fps by Setting(displayFps)
    val autoFps
        get() = !store.contains("fps")

    fun useDisplayFps() {
        store.edit().remove("fps").apply()
    }

    var speed by Setting(false)
    var compression by Setting(false)
    var aiScene by Setting(true)
    var aiColor by Setting(true)
    var percent by Setting(60)
    var custom by Setting(0)
    var codec by Setting("Auto")
    var stability by Setting(2)
    var audio by Setting(128)
    var mic by Setting("")
    var template by Setting(DEFAULT_NAME)
    var duplicate by Setting("({n})")
    var prefix by Setting(false)
    var folders by Setting(true)
    var skipDeleteConfirmation by Setting(false)
    var smart by Setting(true)
    var grid by Setting(false)
    var horizon by Setting(false)
    var zebra by Setting(false)
    var peaks by Setting(false)
    var histogram by Setting(false)
    var lowLight by Setting(true)
    var noise by Setting(1)
    var hdr by Setting(false)
    var raw by Setting(false)
    var quality by Setting(96)
    var smallPhotos by Setting(true)
    val longestSide
        get() = if (smallPhotos) PhotoSize.SMALL else Int.MAX_VALUE

    var quick by Setting(true)
    var lockTools by Setting(true)
    var showFilms by Setting(true)
    var showZoom by Setting(true)
    var showFlash by Setting(true)
    var showTimer by Setting(true)
    var manualTools by Setting(true)
    private var selected by Setting(STOCK.first().pack().toString())
    private var customLooks by Setting("{}")
    var look: Look = runCatching { JSONArray(selected).look() }.getOrDefault(STOCK.first())
        set(value) {
            field = value
            selected = value.pack().toString()
        }

    val stocks
        get() = availableStocks(JSONObject(customLooks).keys().asSequence().toSet())

    val looks
        get() =
            JSONObject(customLooks).let { db ->
                val names = db.keys().asSequence().toSet()
                availableStocks(names) + names.map { db.getJSONArray(it).look() }
            }

    fun save(grade: Look) {
        customLooks = JSONObject(customLooks).put(grade.name, grade.pack()).toString()
        look = grade
    }

    fun forget(name: String) {
        customLooks = JSONObject(customLooks).apply { remove(name) }.toString()
        if (look.name == name) look = STOCK[0]
    }

    fun target() = Format(height, fps)

    fun bitrate(f: Format, efficient: Boolean) =
        targetBitrate(f, if (compression) percent else 0, if (compression) custom else 0, efficient)
}

data class Controls(
    val video: Boolean = true,
    val zoom: Float = 1f,
    val iso: Int = 0,
    val shutter: Int = 0,
    val ev: Int = 0,
    val autoBias: Int = 0,
    val focus: Float = -1f,
    val locked: Boolean = false,
    val wb: Int = 1,
    val flash: Int = 0,
    val tapX: Float = -1f,
    val tapY: Float = -1f,
)
