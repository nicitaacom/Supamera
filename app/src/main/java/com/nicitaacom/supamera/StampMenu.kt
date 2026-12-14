package com.nicitaacom.supamera

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputFilter
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import java.time.LocalDateTime

fun MainActivity.stampControl(width: Int, theme: Season): View {
    val on = prefs.timestamp.enabled
    val tone = if (on) accent else DIM
    return row().apply {
        background =
            round(
                if (on) theme.surface()
                else if (theme == Season.NEW_YEAR && !prefs.minimal) 0xff102433.toInt()
                else if (theme == Season.HALLOWEEN && !prefs.minimal) 0xff2f190e.toInt()
                else 0xff19191d.toInt(),
                12,
                if (on) accent else 0x50ffffff,
            )
        if (width >= 80 || width < 60) add(Glyph(this@stampControl, "stamp", tone), 24, 30)
        if (width >= 60)
            add(label("Stamp", 12f, tone, true), WRAP, 32, gap = if (width >= 80) 4 else 0)
        action("Timestamp settings") { timestampMenu() }
        if (!prefs.minimal) decorate(theme, Trim.PLATE, 2)
        stateDescription = if (on) "On" else "Off"
    }
}

private fun Int.hex() = "#%06X".format(this and 0xffffff)

fun MainActivity.timestampMenu() {
    val d = sheet("Timestamp", .92f)
    var style = prefs.timestamp
    val preview = StampView(this, style)
    val sample =
        FrameLayout(this).apply {
            background =
                GradientDrawable(
                        GradientDrawable.Orientation.TL_BR,
                        intArrayOf(0xff425358.toInt(), 0xff1a2529.toInt(), 0xff181617.toInt()),
                    )
                    .apply { cornerRadius = dp(15).toFloat() }
            place(
                label("PREVIEW", 10.5f, 0xc0ffffff.toInt(), true).apply { letterSpacing = .14f },
                WRAP,
                24,
                Gravity.TOP or Gravity.LEFT,
                14,
                9,
            )
            addView(
                preview,
                FrameLayout.LayoutParams(MATCH, MATCH).apply {
                    setMargins(dp(12), 0, dp(12), dp(10))
                },
            )
        }
    d.body.add(sample, MATCH, 94, gap = 6)
    d.setOnDismissListener { layoutHud() }
    fun applyStyle(next: StampStyle) {
        style = next
        prefs.timestamp = next
        preview.style = next
    }
    d.toggle("Stamp photos and videos", style.enabled) { applyStyle(style.copy(enabled = it)) }
    d.note(
        "Prints the local capture time in the bottom right. The clock advances during video. RAW files stay unchanged."
    )
    d.section("Stamp color")
    val palette =
        listOf("FFFFFF", "FFB44D", "FE0E00", "F8F403", "60FF00", "02C9B3", "D042F3", "000000").map {
            it.color()
        }
    val swatches = row()
    val choices = mutableListOf<TextView>()
    lateinit var colorValue: TextView
    fun selectColor(next: Int) {
        applyStyle(style.copy(color = next))
        colorValue.text = next.hex()
        choices.forEachIndexed { index, tile ->
            tile.text = if (palette[index] == next) "✓" else ""
            tile.isSelected = palette[index] == next
        }
    }
    palette.forEach { color ->
        val tile =
            label(if (color == style.color) "✓" else "", 16f, contrast(color), true).apply {
                isSelected = color == style.color
                gravity = Gravity.CENTER
                background = round(color, 18, 0x55ffffff)
                action("Stamp color " + color.hex()) { selectColor(color) }
            }
        choices.add(tile)
        swatches.add(tile, 0, 34, 1f, if (choices.size > 1) 6 else 0)
    }
    d.body.add(swatches, MATCH, 46)
    colorValue =
        d.line("Custom color", style.color.hex()) {
            val hex = sheet("Stamp color")
            val field = hex.input(style.color.hex(), "#FFB44D")
            field.filters = arrayOf(InputFilter.LengthFilter(7))
            hex.note("Enter six digits in hexadecimal, for example #FFB44D.")
            hex.button("Apply color", true) {
                val value = field.text.toString().trim().removePrefix("#")
                if (!value.matches(Regex("[0-9a-fA-F]{6}"))) field.error = "Enter six color digits"
                else {
                    selectColor(Color.parseColor("#" + value))
                    hex.dismiss()
                }
            }
            hex.open()
        }
    d.section("Date and type")
    d.line("Date format", style.pattern) { value ->
        val formats = sheet("Date format")
        val now = LocalDateTime.now()
        fun choose(pattern: String) {
            applyStyle(style.copy(pattern = pattern))
            value.text = pattern
            formats.dismiss()
        }
        STAMP_FORMATS.forEach { pattern ->
            val example = style.copy(pattern = pattern).text(now)
            formats.line(example, if (pattern == style.pattern) "✓" else "") { choose(pattern) }
        }
        formats.button("Custom format") {
            val custom = sheet("Custom date format")
            val field = custom.input(style.pattern, STAMP_FORMATS.first())
            field.filters = arrayOf(InputFilter.LengthFilter(40))
            custom.note(
                "YYYY or YY for year, MM or MMM for month, DD for day. HH uses a 24-hour clock. Use hh with AP for AM or PM. Use mm for minutes and ss for seconds."
            )
            custom.button("Apply format", true) {
                val pattern = field.text.toString().trim()
                if (!validStampPattern(pattern))
                    field.error = "Include a date or time token such as DD or HH"
                else {
                    custom.dismiss()
                    choose(pattern)
                }
            }
            custom.open()
        }
        formats.open()
    }
    d.pick("Font", style.font, STAMP_FONTS) { applyStyle(style.copy(font = it)) }
    d.slider("Font size", style.size, 16, 84, { "$it px" }) { applyStyle(style.copy(size = it)) }
    d.note("Size is shown for 1080p. Text scales with the picture and shrinks to fit long dates.")
    d.open()
}
