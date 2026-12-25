package com.nicitaacom.supamera

import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.StateListAnimator
import android.app.*
import android.content.*
import android.content.res.ColorStateList
import android.graphics.*
import android.graphics.drawable.*
import android.text.InputType
import android.view.*
import android.view.animation.OvershootInterpolator
import android.widget.*
import kotlin.math.*

const val INK = 0xff0b0b0e.toInt()
const val PANEL = 0xff18191d.toInt()
const val RAISED = 0xff28292e.toInt()
const val DIM = 0xffa5a6ae.toInt()
const val WHITE = 0xfff8f8fa.toInt()
const val RED = 0xffff3e3a.toInt()
const val SHADE = 0x9b101114.toInt()
const val MATCH = -1
const val WRAP = -2

fun Context.dp(n: Int) = if (n < 0) n else (resources.displayMetrics.density * n).roundToInt()

fun String.color() = Color.parseColor("#$this")

fun Context.round(tone: Int = RAISED, r: Int = 14, stroke: Int = 0) =
    GradientDrawable().apply {
        cornerRadius = dp(r).toFloat()
        setColor(tone)
        if (stroke != 0) setStroke(dp(1), stroke)
    }

fun View.pad(x: Int, y: Int = x) =
    setPadding(context.dp(x), context.dp(y), context.dp(x), context.dp(y))

fun View.action(label: String = "", click: () -> Unit) {
    if (label.isNotBlank()) contentDescription = label
    isFocusable = true
    setOnClickListener { click() }
}

fun Context.label(s: String, sp: Float = 14f, tone: Int = WHITE, strong: Boolean = false) =
    TextView(this).apply {
        text = s
        textSize = sp
        setTextColor(tone)
        gravity = Gravity.CENTER_VERTICAL
        if (strong) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
    }

fun Context.row(vertical: Boolean = false) =
    LinearLayout(this).apply {
        orientation = if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
    }

fun LinearLayout.add(v: View, w: Int = WRAP, h: Int = WRAP, weight: Float = 0f, gap: Int = 0) {
    addView(
        v,
        LinearLayout.LayoutParams(context.dp(w), context.dp(h), weight).apply {
            if (orientation == LinearLayout.VERTICAL) topMargin = context.dp(gap)
            else leftMargin = context.dp(gap)
        },
    )
}

fun LinearLayout.space() = add(View(context), 0, 0, 1f)

fun FrameLayout.place(
    view: View,
    w: Int,
    h: Int,
    gravity: Int = Gravity.CENTER,
    x: Int = 0,
    y: Int = 0,
) {
    addView(
        view,
        FrameLayout.LayoutParams(context.dp(w), context.dp(h), gravity).apply {
            if (gravity and Gravity.HORIZONTAL_GRAVITY_MASK == Gravity.RIGHT)
                rightMargin = context.dp(x)
            else leftMargin = context.dp(x)
            if (gravity and Gravity.VERTICAL_GRAVITY_MASK == Gravity.BOTTOM)
                bottomMargin = context.dp(y)
            else topMargin = context.dp(y)
        },
    )
}

fun Context.chip(
    s: String,
    tone: Int = WHITE,
    bg: Int = SHADE,
    size: Float = 13f,
    click: () -> Unit,
) =
    label(s, size, tone, true).apply {
        gravity = Gravity.CENTER
        pad(12, 5)
        background = round(bg, 40)
        action(s, click)
    }

fun Context.glyph(name: String, desc: String, tone: Int = WHITE, click: () -> Unit) =
    Glyph(this, name, tone).apply { action(desc, click) }

fun Context.frontalToggle(
    wide: Boolean,
    front: Boolean,
    accent: Int,
    surface: Int?,
    duringTake: Boolean = false,
): ToggleButton {
    val menuRow = surface == null
    val ink = if (front) contrast(accent) else WHITE
    val trackColor = if (menuRow && front) accent else ink and 0x45ffffff
    val track = round(trackColor, 7).apply { setSize(dp(24), dp(14)) }
    val thumb = round(ink, 5).apply { setSize(dp(10), dp(10)) }
    val indicator =
        LayerDrawable(arrayOf(track, thumb)).apply {
            setLayerGravity(1, Gravity.CENTER_VERTICAL or if (front) Gravity.END else Gravity.START)
            setLayerInset(1, dp(2), 0, dp(2), 0)
        }
    return ToggleButton(this, null, 0).apply {
        val title = getString(R.string.frontal)
        textOn =
            if (duringTake) {
                val hint = getString(R.string.double_tap)
                android.text.SpannableString("$title\n$hint").apply {
                    setSpan(android.text.style.RelativeSizeSpan(.78f), title.length + 1, length, 0)
                }
            } else title
        textOff = textOn
        text = textOn
        isChecked = front
        isAllCaps = false
        gravity = if (menuRow) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        includeFontPadding = false
        isSingleLine = !duringTake
        if (duringTake) {
            maxLines = 2
            requireDoubleTap()
        }
        setAutoSizeTextTypeUniformWithConfiguration(
            9,
            if (duringTake) 14 else 12,
            1,
            android.util.TypedValue.COMPLEX_UNIT_SP,
        )
        setTextColor(if (menuRow && front) accent else ink)
        background =
            surface?.let { round(if (front) accent else it, 13, if (front) accent else 0x38ffffff) }
        if (wide) {
            setCompoundDrawablesWithIntrinsicBounds(indicator, null, null, null)
            // Match the icon center and label baseline of Gallery, Looks and Profiles.
            compoundDrawablePadding = dp(if (menuRow) 9 else 6)
            pad(if (menuRow) 10 else 9, 0)
        } else {
            setCompoundDrawablesWithIntrinsicBounds(null, indicator, null, null)
            compoundDrawablePadding = dp(2)
            pad(2, 6)
        }
    }
}

// Touch requires two taps to avoid a lens change from a stray thumb during REC.
// The detector calls performClick in onDoubleTap. Keyboard and accessibility
// actions use ToggleButton's native click directly, covered by LayoutTest.
@android.annotation.SuppressLint("ClickableViewAccessibility")
private fun ToggleButton.requireDoubleTap() {
    val gesture =
        GestureDetector(
            context,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent) = true

                override fun onDoubleTap(e: MotionEvent) = performClick()
            },
        )
    setOnTouchListener { _, event ->
        gesture.onTouchEvent(event)
        true
    }
}

class Glyph(ctx: Context, var name: String, var tone: Int = WHITE) : View(ctx) {
    private val q = Path()
    private val p =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }

    override fun onDraw(c: Canvas) {
        val s = min(min(width, height) * .58f, context.dp(26).toFloat()) / 24f
        c.translate(width * .5f - 12 * s, height * .5f - 12 * s)
        c.scale(s, s)
        p.style = Paint.Style.STROKE
        p.color = tone
        p.strokeWidth = 1.65f
        fun line(x: Number, y: Number, u: Number, v: Number) =
            c.drawLine(x.toFloat(), y.toFloat(), u.toFloat(), v.toFloat(), p)
        fun circle(x: Int, y: Int, r: Float) = c.drawCircle(x.toFloat(), y.toFloat(), r, p)
        fun path(vararg a: Number) {
            q.rewind()
            q.moveTo(a[0].toFloat(), a[1].toFloat())
            for (i in 2 until a.size step 2) q.lineTo(a[i].toFloat(), a[i + 1].toFloat())
            c.drawPath(q, p)
        }
        when (name) {
            "settings" -> {
                q.rewind()
                for (i in 0..32) {
                    val d = if ((i % 4) in 1..2) 10f else 8.15f
                    val a = i * Math.PI / 16
                    val x = 12 + (cos(a) * d).toFloat()
                    val y = 12 + (sin(a) * d).toFloat()
                    if (i == 0) q.moveTo(x, y) else q.lineTo(x, y)
                }
                q.close()
                c.drawPath(q, p)
                circle(12, 12, 3.3f)
            }
            "gallery" -> {
                c.drawRoundRect(2.5f, 3f, 21.5f, 21f, 4f, 4f, p)
                circle(8, 8, 1.8f)
                path(3, 17, 8, 13, 12, 16, 17, 10, 21, 14)
            }
            "trash" -> {
                path(5, 6, 6.4, 21, 17.6, 21, 19, 6)
                line(3, 6, 21, 6)
                path(9, 6, 9.5, 3, 14.5, 3, 15, 6)
                line(10, 10, 10, 17)
                line(14, 10, 14, 17)
            }
            "tune" ->
                for (i in 0..2) {
                    val y = 5 + i * 7
                    val x = if (i == 1) 15 else 9
                    line(3, y, x - 3, y)
                    line(x + 3, y, 21, y)
                    circle(x, y, 2.4f)
                }
            "spark" -> {
                path(
                    10,
                    4,
                    12.4,
                    11,
                    19,
                    13.5,
                    12.4,
                    16,
                    10,
                    22,
                    7.5,
                    16,
                    1.5,
                    13.5,
                    7.5,
                    11,
                    10,
                    4,
                )
                path(19, 1, 20, 4, 23, 5, 20, 6, 19, 9, 18, 6, 15, 5, 18, 4, 19, 1)
            }
            "stamp" -> {
                c.drawRoundRect(3f, 5f, 21f, 21f, 3f, 3f, p)
                line(7, 3, 7, 7)
                line(17, 3, 17, 7)
                line(3, 10, 21, 10)
                line(8, 15.5, 10.5, 18)
                line(10.5, 18, 16, 13)
            }
            "timer" -> {
                circle(12, 14, 8f)
                line(9, 2, 15, 2)
                line(12, 6, 12, 2)
                line(12, 14, 15, 10)
                line(19, 7, 21, 5)
            }
            "flash",
            "off" -> {
                if (name == "flash") {
                    p.style = Paint.Style.FILL
                    path(14, 1, 5, 14, 11, 14, 10, 23, 20, 9, 13, 9, 14, 1)
                } else {
                    path(9, 8, 14, 1, 13, 9, 19, 9, 16, 13)
                    path(13, 18, 10, 23, 11, 14, 5, 14, 6, 12)
                    line(3, 3, 21, 21)
                }
            }
            "lock",
            "unlock" -> {
                c.drawRoundRect(5f, 10f, 19f, 21f, 3f, 3f, p)
                c.drawArc(8f, 2f, 16f, 10f, 180f, 180f, false, p)
                line(8, 6, 8, 10)
                if (name == "lock") line(16, 6, 16, 10)
                line(12, 15, 12, 17)
            }
            "close" -> {
                line(5, 5, 19, 19)
                line(5, 19, 19, 5)
            }
            "pause" -> {
                p.strokeWidth = 4f
                line(8, 5, 8, 19)
                line(16, 5, 16, 19)
            }
            "play" -> {
                p.style = Paint.Style.FILL
                path(6, 3, 21, 12, 6, 21, 6, 3)
            }
            "add" -> {
                line(4, 12, 20, 12)
                line(12, 4, 12, 20)
            }
            "snow" -> {
                repeat(3) {
                    line(12, 2, 12, 22)
                    path(9, 4, 12, 7, 15, 4)
                    path(9, 20, 12, 17, 15, 20)
                    c.rotate(60f, 12f, 12f)
                }
            }
            "pumpkin" -> {
                c.drawOval(2f, 7f, 22f, 21f, p)
                c.drawOval(7f, 7f, 17f, 21f, p)
                path(12, 7, 12, 4, 16, 2)
            }
        }
    }
}

private fun photoButtonPress(button: View): StateListAnimator {
    fun scale(to: Float, ms: Long) =
        ObjectAnimator.ofPropertyValuesHolder(
                button,
                PropertyValuesHolder.ofFloat(View.SCALE_X, to),
                PropertyValuesHolder.ofFloat(View.SCALE_Y, to),
            )
            .apply { duration = ms }
    return StateListAnimator().apply {
        addState(intArrayOf(android.R.attr.state_pressed), scale(.93f, 55))
        addState(intArrayOf(), scale(1f, 160).apply { interpolator = OvershootInterpolator() })
    }
}

fun Context.captureButton(video: Boolean, recording: Boolean, click: () -> Unit): View {
    val button = row()
    button.background =
        when {
            !video -> round(Color.WHITE, 12)
            recording -> round(0xffcc2929.toInt(), 11, 0xffff7169.toInt())
            else -> round(0xee17181c.toInt(), 11, 0xe6ffffff.toInt())
        }
    if (video) {
        val indicator =
            View(this).apply { background = if (recording) round(WHITE, 2) else round(RED, 7) }
        button.add(indicator, 12, 12)
    } else {
        button.stateListAnimator = photoButtonPress(button)
        button.add(
            ImageView(this).apply {
                setImageResource(R.drawable.shoot)
                setColorFilter(INK)
            },
            21,
            21,
        )
    }
    val title = if (!video) "SHOOT" else if (recording) "STOP" else "REC"
    button.add(
        label(title, if (video) 16f else 15f, if (video) WHITE else INK, true).apply {
            letterSpacing = if (video) .075f else .045f
            isSingleLine = true
            gravity = Gravity.CENTER
            if (!video) {
                maxWidth = dp(65)
                setAutoSizeTextTypeUniformWithConfiguration(
                    10,
                    15,
                    1,
                    android.util.TypedValue.COMPLEX_UNIT_SP,
                )
            }
        },
        gap = if (video) 9 else 6,
    )
    button.action(
        if (!video) "Take photo" else if (recording) "Stop recording" else "Record",
        click,
    )
    return button
}

class Sheet(
    val host: Activity,
    val title: String,
    val color: Int,
    val fraction: Float = .89f,
    val shade: Float = .32f,
) : Dialog(host, android.R.style.Theme_Material_Dialog_NoActionBar) {
    val body =
        host.row(true).apply {
            gravity = Gravity.TOP
            pad(18, 10)
        }
    private val season = host.calendarTheme
    private val scroll = ScrollView(host)
    private val titleView = host.label(title, 21f, WHITE, true)

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        val frame = host.row(true)
        val style = season.sheetStyle()
        frame.background = host.round(style.fill, style.radius)
        // Paint one continuous outline above both the illustration and the scroll area.
        frame.foreground = host.round(Color.TRANSPARENT, style.radius, style.edge)
        frame.clipToOutline = true
        val holiday = season != Season.STANDARD
        if (!holiday) {
            val grip = View(host).apply { background = host.round(0x55ffffff, 4) }
            frame.add(grip, 34, 4, gap = 10)
        }
        val bar =
            host.row().apply {
                pad(16, 0)
                if (holiday) background = host.trim(season, Trim.HEADING, title.hashCode())
                foreground =
                    LayerDrawable(arrayOf(ColorDrawable(style.edge))).apply {
                        setLayerHeight(0, host.dp(1))
                        setLayerGravity(0, Gravity.FILL_HORIZONTAL or Gravity.BOTTOM)
                    }
            }
        titleView.maxLines = 2
        titleView.ellipsize = android.text.TextUtils.TruncateAt.END
        bar.add(titleView, 0, if (holiday) 62 else 52, 1f)
        val close = host.glyph("close", "Close") { dismiss() }
        if (holiday) close.background = host.round(0x9b100f18.toInt(), 21, 0x55eeeeee)
        bar.add(close, 42, 42, gap = if (holiday) 100 else 0)
        frame.add(bar, MATCH, if (holiday) 68 else 54)
        scroll.addView(body)
        scroll.isVerticalScrollBarEnabled = false
        frame.add(scroll, MATCH, WRAP)
        setContentView(frame)
        setCanceledOnTouchOutside(true)
        window!!.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setDimAmount(shade)
            setGravity(Gravity.BOTTOM)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            attributes = attributes.apply { windowAnimations = android.R.style.Animation_Dialog }
        }
    }

    fun open(): Sheet {
        if (!host.isFinishing && !host.isDestroyed) {
            show()
            val bounds = host.windowManager.currentWindowMetrics.bounds
            val wide = bounds.width() > bounds.height()
            val max = (bounds.height() * if (wide) max(.83f, fraction) else fraction).toInt()
            window!!.setLayout(min(host.dp(494), bounds.width()), WRAP)
            scroll.viewTreeObserver.addOnGlobalLayoutListener {
                val wanted = min(body.measuredHeight, max - host.dp(72))
                if (wanted > 0 && scroll.layoutParams.height != wanted)
                    scroll.layoutParams = scroll.layoutParams.apply { height = wanted }
            }
        }
        return this
    }

    fun section(text: String) {
        body.add(
            host.label(text.uppercase(), 11f, color, true).apply { letterSpacing = .11f },
            MATCH,
            28,
            gap = 10,
        )
    }

    fun note(text: String): TextView {
        val tv =
            host.label(text, 13f, DIM).apply {
                setLineSpacing(0f, 1.14f)
                pad(1, 6)
            }
        body.add(tv, MATCH, WRAP)
        return tv
    }

    /** A picture with advice that helps more than the settings below it. */
    fun tip(picture: Int, title: String, text: String) {
        val card =
            host.row(true).apply {
                background = host.round(RAISED, 14)
                pad(14)
            }
        card.add(ImageView(host).apply { setImageResource(picture) }, MATCH, 150)
        card.add(host.label(title, 16f, color, true), MATCH, WRAP, gap = 8)
        card.add(host.label(text, 13f).apply { setLineSpacing(0f, 1.14f) }, MATCH, WRAP, gap = 4)
        body.add(card, MATCH, WRAP, gap = 6)
    }

    private fun buttonView(text: String, highlight: Boolean, click: () -> Unit): TextView {
        val bg = if (highlight) color else season.surface()
        val v = host.chip(text, if (highlight) contrast(bg) else WHITE, bg, 14f, click)
        v.background = host.round(bg, 14)
        v.decorate(season, Trim.PLATE, text.hashCode())
        return v
    }

    fun button(text: String, highlight: Boolean = false, click: () -> Unit) {
        body.add(buttonView(text, highlight, click), MATCH, 46, gap = 8)
    }

    fun confirmButtons(text: String, confirm: () -> Unit) {
        val actions = host.row().apply { minimumHeight = host.dp(48) }
        val cancel = buttonView("Cancel", false) { dismiss() }
        val accept = buttonView(text, true) {
            dismiss()
            confirm()
        }
        actions.add(cancel, 0, MATCH, 1f)
        actions.add(accept, 0, MATCH, 1.3f, gap = 8)
        body.add(actions, MATCH, WRAP, gap = 8)
    }

    fun line(text: String, value: String = "", click: (TextView) -> Unit): TextView {
        val r = host.row().apply { pad(2, 2) }
        val v =
            host.label(value, 14f, color, true).apply {
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                maxWidth = host.dp(160)
            }
        r.add(host.label(text, 15f), 0, WRAP, 1f)
        r.add(v)
        r.add(host.label("  ›", 21f, DIM))
        r.action { click(v) }
        body.add(r, MATCH, 50)
        return v
    }

    fun toggle(text: String, on: Boolean, change: (Boolean) -> Unit) {
        val v =
            Switch(host).apply {
                if (background is RippleDrawable) background = null
                isChecked = on
                thumbTintList =
                    ColorStateList(
                        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                        intArrayOf(color, DIM),
                    )
                trackTintList =
                    ColorStateList(
                        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                        intArrayOf(color and 0x66ffffff, 0x44ffffff),
                    )
                if (season != Season.STANDARD) {
                    // Use identical thumb bounds in both states. The system thumb's
                    // optical insets would clip the artwork at the end of the track.
                    val size = host.dp(23)
                    val normal = host.round(DIM, 12).apply { setSize(size, size) }
                    val snow = host.trim(season, Trim.THUMB)
                    thumbTintList = null
                    trackTintList = null
                    trackDrawable =
                        host.round(WHITE, 12).apply {
                            setSize(2 * size, size)
                            setColor(
                                ColorStateList(
                                    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                                    intArrayOf(
                                        if (season == Season.NEW_YEAR) 0xff28617a.toInt()
                                        else 0xffb04e10.toInt(),
                                        0xff393c45.toInt(),
                                    ),
                                )
                            )
                        }
                    thumbDrawable =
                        StateListDrawable().apply {
                            addState(intArrayOf(android.R.attr.state_checked), snow)
                            addState(intArrayOf(), normal)
                        }
                }
                setOnCheckedChangeListener { _, checked -> change(checked) }
                contentDescription = text
            }
        val r = host.row()
        r.add(host.label(text, 15f), 0, WRAP, 1f)
        r.add(v, WRAP, 48)
        r.action { v.toggle() }
        body.add(r, MATCH, 48)
    }

    fun pick(text: String, selected: String, choices: List<String>, change: (String) -> Unit) =
        line(text, selected) { value ->
            choose(text, value.text.toString(), choices) {
                value.text = it
                change(it)
            }
        }

    fun choose(text: String, selected: String, choices: List<String>, change: (String) -> Unit) {
        val d = Sheet(host, text, color)
        choices.forEach { name ->
            d.line(name, if (name == selected) "✓" else "") {
                d.dismiss()
                change(name)
            }
        }
        d.open()
    }

    fun slider(
        text: String,
        value: Int,
        min: Int,
        max: Int,
        format: (Int) -> String = { it.toString() },
        change: (Int) -> Unit,
    ) {
        val r = host.row()
        val v = host.label(format(value), 14f, color, true)
        r.add(host.label(text, 14f), 0, WRAP, 1f)
        r.add(v)
        body.add(r, MATCH, 22, gap = 7)
        val bar =
            SeekBar(host).apply {
                if (background is RippleDrawable) background = null
                this.min = min
                this.max = max
                progress = value
                thumbTintList = ColorStateList.valueOf(color)
                progressTintList = ColorStateList.valueOf(color)
                contentDescription = text
                setOnSeekBarChangeListener(
                    object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(b: SeekBar?, n: Int, user: Boolean) {
                            if (user) {
                                v.text = format(n)
                                change(n)
                            }
                        }

                        override fun onStartTrackingTouch(b: SeekBar?) {}

                        override fun onStopTrackingTouch(b: SeekBar?) {}
                    }
                )
            }
        body.add(bar, MATCH, 38)
    }

    fun input(value: String, hint: String, secret: Boolean = false): EditText {
        val field =
            EditText(host).apply {
                textSize = 15f
                if (secret) {
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                    importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                    isSaveEnabled = false
                }
                setSingleLine(true)
                setText(value)
                this.hint = hint
                setHintTextColor(DIM)
                setTextColor(WHITE)
                background = host.round(season.surface(), 12)
                decorate(season, Trim.FIELD, hint.hashCode())
                setPadding(
                    host.dp(12),
                    host.dp(8),
                    host.dp(if (season == Season.STANDARD) 12 else 43),
                    host.dp(8),
                )
            }
        body.add(field, MATCH, 48, gap = 6)
        return field
    }
}

fun contrast(color: Int) = if (Color.luminance(color) > .35f) INK else WHITE
