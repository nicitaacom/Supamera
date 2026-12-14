package com.nicitaacom.supamera

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

val STAMP_FORMATS =
    listOf(
        "DD.MM.YYYY HH:mm:ss",
        "DD.MM.YYYY",
        "YYYY-MM-DD",
        "YYYY-MM-DD HH:mm:ss",
        "DD MMM YYYY",
        "MM/DD/YYYY",
        "MM/DD/YY hh:mm AP",
        "HH:mm:ss",
    )
val STAMP_FONTS = listOf("Monospace", "Sans", "Condensed", "Serif", "Bold")
private val stampToken = Regex("YYYY|yyyy|YY|yy|MMM|MM|DD|dd|HH|hh|mm|ss|AP")

fun validStampPattern(s: String) =
    s.isNotBlank() &&
        s.length <= 40 &&
        stampToken.containsMatchIn(s) &&
        s.none { it.isISOControl() }

data class StampStyle(
    val enabled: Boolean = false,
    val color: Int = 0xffffb44d.toInt(),
    val pattern: String = STAMP_FORMATS.first(),
    val font: String = STAMP_FONTS.first(),
    val size: Int = 40,
) {
    fun text(date: LocalDateTime): String {
        fun pair(n: Int) = n.toString().padStart(2, '0')
        return stampToken.replace(pattern) {
            when (it.value) {
                "YYYY",
                "yyyy" -> date.year.toString().padStart(4, '0')
                "YY",
                "yy" -> pair(date.year % 100)
                "MMM" -> date.month.getDisplayName(TextStyle.SHORT, Locale.ENGLISH)
                "MM" -> pair(date.monthValue)
                "DD",
                "dd" -> pair(date.dayOfMonth)
                "HH" -> pair(date.hour)
                "hh" -> pair((date.hour + 11) % 12 + 1)
                "mm" -> pair(date.minute)
                "ss" -> pair(date.second)
                else -> if (date.hour < 12) "AM" else "PM"
            }
        }
    }

    fun capture() =
        if (enabled) CaptureStamp(this, System.currentTimeMillis(), ZoneId.systemDefault())
        else null
}

// The clip owns its clock and style. Rendering later, changing settings or moving
// to another time zone must not change the date printed on an earlier take.
data class ClockJump(val atMs: Long, val skippedMs: Long)

data class CaptureStamp(
    val style: StampStyle,
    val startMs: Long,
    val zone: ZoneId,
    val jumps: List<ClockJump> = emptyList(),
) {
    fun resumed(atMs: Long, pauseMs: Long) =
        copy(jumps = jumps + ClockJump(atMs, (jumps.lastOrNull()?.skippedMs ?: 0L) + pauseMs))

    fun wallMs(positionMs: Long): Long {
        if (jumps.isEmpty()) return startMs + positionMs
        val i = jumps.binarySearchBy(positionMs) { it.atMs }
        val index = if (i < 0) -i - 2 else i
        return startMs + positionMs + (jumps.getOrNull(index)?.skippedMs ?: 0L)
    }

    fun textAt(ms: Long) =
        style.text(Instant.ofEpochMilli(wallMs(ms)).atZone(zone).toLocalDateTime())
}
