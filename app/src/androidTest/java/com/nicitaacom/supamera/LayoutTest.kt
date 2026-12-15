package com.nicitaacom.supamera

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.test.InstrumentationTestCase
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import java.io.File

@Suppress("DEPRECATION")
class LayoutTest : InstrumentationTestCase() {
    private fun ui(f: () -> Unit) = instrumentation.cameraUi(f)

    fun testPhotoShutter() = ui {
        val ctx = instrumentation.targetContext
        val shoot = ctx.captureButton(false, false) {}
        shoot.isPressed = true
        shoot.jumpDrawablesToCurrentState()
        assertTrue(shoot.scaleX < 1f)
        assertEquals(shoot.scaleX, shoot.scaleY, .001f)
        shoot.isPressed = false
        shoot.jumpDrawablesToCurrentState()
        assertEquals(1f, shoot.scaleX, .001f)
        assertEquals(1f, shoot.scaleY, .001f)
        for (recording in listOf(false, true)) {
            val video = ctx.captureButton(true, recording) {}
            assertNull(video.stateListAnimator)
        }

        val iris = ShutterIris()
        for ((w, h) in listOf(240 to 320, 320 to 240)) {
            val frame = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(frame)
                fun checkFrame(ms: Int, cornerCovered: Boolean, centerCovered: Boolean) {
                    frame.eraseColor(Color.TRANSPARENT)
                    val t = ms.toFloat() / ShutterIris.DURATION_MS
                    iris.draw(canvas, w.toFloat(), h.toFloat(), 1f, Color.CYAN, t)
                    fun covered(x: Int, y: Int) = Color.alpha(frame.getPixel(x, y)) > 220
                    assertEquals(cornerCovered, covered(1, 1))
                    assertEquals(cornerCovered, covered(w - 2, h - 2))
                    assertEquals(centerCovered, covered(w / 2, h / 2))
                }
                checkFrame(0, false, false)
                checkFrame(48, true, false)
                checkFrame(90, true, true)
                checkFrame(160, true, false)
                checkFrame(240, false, false)
            } finally {
                frame.recycle()
            }
        }
    }

    fun testCancelAndRestartTimer() {
        val ctx = instrumentation.targetContext
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, LayoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as LayoutActivity
        val count =
            MainActivity::class.java.getDeclaredField("countdown").apply { isAccessible = true }
        fun control(name: String): View {
            val root = a.finder.parent as android.view.ViewGroup
            val hud = root.getChildAt(root.childCount - 1) as android.view.ViewGroup
            return (0 until hud.childCount)
                .map { hud.getChildAt(it) }
                .first { it.contentDescription == name }
        }
        try {
            instrumentation.waitForIdleSync()
            ui {
                a.mode(true)
                a.ready(a.lens)
                a.timer = 3
                control("Record").performClick()
                assertEquals(3, count.getInt(a))
            }
            Thread.sleep(340)
            ui {
                control("Record").performClick()
                assertEquals(0, count.getInt(a))
                control("Record").performClick()
            }
            Thread.sleep(1120)
            ui {
                assertEquals(2, count.getInt(a))
                val panel = a.sheet("Settings")
                assertEquals(0, count.getInt(a))
                panel.dismiss()
            }
            Thread.sleep(1050)
            ui {
                assertEquals(0, count.getInt(a))
                a.mode(false)
                a.ready(a.lens)
                control("Take photo").performClick()
                assertEquals(3, count.getInt(a))
                control("Take photo").performClick()
                assertEquals(0, count.getInt(a))
                a.mode(true)
                a.started(a.route())
                a.warning("Control unavailable on this lens")
                if (a.camera.lenses.any { it.front != a.lens.front }) {
                    val frontal = control("Frontal")
                    assertTrue(
                        frontal.performAccessibilityAction(
                            android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK,
                            null,
                        )
                    )
                    // The click entered the switch and blocked repeat input.
                    assertFalse(frontal.isEnabled)
                }
                assertTrue(control("Stop recording").isEnabled)
            }
        } finally {
            ui { a.finish() }
        }
    }

    private fun View.findViewWithTextTag(name: String): View {
        val matches = arrayListOf<View>()
        findViewsWithText(matches, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        return matches.single()
    }

    fun testManualUpdateButtonStaysAvailable() {
        val ctx = instrumentation.targetContext
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, LayoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as LayoutActivity
        val original = a.prefs.autoUpdate
        try {
            ui {
                // Render just the release controls in Lab without contacting GitHub.
                val panel = a.sheet("Settings")
                a.updateControls(panel)
                val toggle =
                    panel.body.findViewWithTextTag("Auto-update over Wi-Fi")
                        as android.widget.Switch
                val manual = panel.body.findViewWithTextTag("Check for updates")
                assertEquals(original, toggle.isChecked)
                for (enabled in listOf(!original, original)) {
                    toggle.performClick()
                    assertEquals(enabled, Settings(ctx).autoUpdate)
                    assertTrue(manual.isEnabled && manual.isClickable)
                    assertEquals(View.VISIBLE, manual.visibility)
                }
            }
        } finally {
            ui {
                a.prefs.autoUpdate = original
                a.finish()
            }
        }
    }

    private fun assertNoRipple(drawable: Drawable?) {
        assertFalse(drawable is RippleDrawable)
        if (drawable is LayerDrawable) {
            repeat(drawable.numberOfLayers) { assertNoRipple(drawable.getDrawable(it)) }
        }
    }

    fun testFocusMarkerPosition() {
        val ctx = instrumentation.targetContext
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, LayoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as LayoutActivity
        try {
            ui {
                // Allow normal hit testing on the synthetic finder without opening a camera.
                a.finder.surfaceTextureListener = null
                a.finder.visibility = View.VISIBLE
                a.mode(true)
            }
            for (orientation in
                listOf(
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
                )) {
                ui { a.requestedOrientation = orientation }
                Thread.sleep(650)
                instrumentation.waitForIdleSync()
                for (mode in listOf("PHOTO", "VIDEO")) {
                    instrumentation.cameraTap(a, mode)
                    ui { assertEquals(mode == "VIDEO", a.video) }
                    val touch = instrumentation.cameraTap(a, fractionX = .37f, fractionY = .39f)
                    Thread.sleep(android.view.ViewConfiguration.getDoubleTapTimeout() + 80L)
                    ui {
                        val origin = IntArray(2)
                        a.overlay.getLocationOnScreen(origin)
                        assertEquals(touch.x, origin[0] + a.overlay.focusX, 1f)
                        assertEquals(touch.y, origin[1] + a.overlay.focusY, 1f)
                    }
                }
            }
        } finally {
            ui { a.finish() }
        }
    }

    fun testScrollLooks() {
        val ctx = instrumentation.targetContext
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, LayoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as LayoutActivity
        val original = a.prefs.look
        val minimal = a.prefs.minimal
        val show = a.prefs.showFilms
        val nightIndex = STOCK.indexOfFirst { it.night }
        try {
            for (vertical in listOf(false, true)) {
                ui {
                    a.prefs.minimal = false
                    a.prefs.showFilms = true
                    a.requestedOrientation =
                        if (vertical) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                        else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                    a.setLook(STOCK.first())
                }
                Thread.sleep(700)
                instrumentation.waitForIdleSync()
                lateinit var strip: View
                lateinit var tiles: ViewGroup
                var stride = 0
                fun tile(i: Int) = tiles.getChildAt(i) as StockTile
                fun move(offset: Int) {
                    if (vertical) strip.scrollTo(0, offset) else strip.scrollTo(offset, 0)
                }
                fun checkSelected(i: Int) {
                    assertTrue(strip.isAttachedToWindow)
                    assertEquals(1, (0 until tiles.childCount).count { tile(it).isSelected })
                    assertTrue(tile(i).isSelected)
                    assertEquals(tile(i).stock, a.grade().look)
                    assertEquals(tile(i).stock, Settings(ctx).look)
                }
                ui {
                    val root = a.finder.parent as View
                    tiles = root.findViewWithTextTag("Skin").parent as ViewGroup
                    strip = tiles.parent as View
                    assertEquals(vertical, strip is android.widget.ScrollView)
                    stride =
                        if (vertical) tile(1).top - tile(0).top else tile(1).left - tile(0).left
                    checkSelected(0)
                    for (i in 1..nightIndex) {
                        move(i * stride - stride / 4)
                        checkSelected(i)
                    }
                }
                Thread.sleep(500)
                ui {
                    assertEquals(nightIndex * stride, strip.scrollX + strip.scrollY)
                    assertTrue(a.grade().look.night)
                    move(Int.MAX_VALUE / 2)
                    checkSelected(tiles.childCount - 1)
                    move(0)
                    checkSelected(0)
                    tile(3).performClick()
                    checkSelected(3)

                    // Drag without lifting. Selection must change before a tap or release.
                    val now = android.os.SystemClock.uptimeMillis()
                    fun touch(action: Int, delta: Float, time: Long) {
                        val x = strip.width * .5f - if (vertical) 0f else delta
                        val y = strip.height * .5f - if (vertical) delta else 0f
                        val event = MotionEvent.obtain(now, now + time, action, x, y, 0)
                        strip.dispatchTouchEvent(event)
                        event.recycle()
                    }
                    touch(MotionEvent.ACTION_DOWN, 0f, 0)
                    touch(MotionEvent.ACTION_MOVE, stride * .3f, 60)
                    touch(MotionEvent.ACTION_MOVE, stride * 1.2f, 180)
                    checkSelected(4)
                    touch(MotionEvent.ACTION_CANCEL, stride * 1.2f, 280)
                    a.layoutHud()
                }
                instrumentation.waitForIdleSync()
                ui {
                    assertEquals("Sunset", a.prefs.look.name)
                    val row = (a.finder.parent as View).findViewWithTextTag("Skin").parent as View
                    val restored = row.parent as View
                    assertEquals(4 * stride, restored.scrollX + restored.scrollY)
                }
            }
        } finally {
            ui {
                a.prefs.look = original
                a.prefs.minimal = minimal
                a.prefs.showFilms = show
                a.finish()
            }
        }
    }

    fun testHeaderBorders() {
        val ctx = instrumentation.targetContext
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, LayoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as LayoutActivity
        val field =
            MainActivity::class.java.getDeclaredField("panelNow").apply { isAccessible = true }
        val menus =
            listOf<() -> Unit>({ a.settingsMenu() }, { a.formatMenu(true) }, { a.timerMenu() })
        try {
            for (orientation in
                listOf(
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE,
                )) {
                ui { a.requestedOrientation = orientation }
                Thread.sleep(600)
                for (theme in Season.entries) {
                    for (show in menus) {
                        ui {
                            a.decoration = theme
                            show()
                        }
                        Thread.sleep(230)
                        instrumentation.waitForIdleSync()
                        ui {
                            val sheet = field.get(a) as Sheet
                            try {
                                val scroll = sheet.body.parent as View
                                scroll.scrollTo(0, a.dp(45))
                                val panel = scroll.parent as View
                                val style = theme.sheetStyle()
                                val w = panel.width
                                val y = scroll.top
                                val image =
                                    Bitmap.createBitmap(w, y + a.dp(3), Bitmap.Config.ARGB_8888)
                                panel.draw(Canvas(image))
                                val margin = a.dp(style.radius + 2)
                                val stroke = a.dp(1)
                                val edge = image.getPixel(w / 2, 0)
                                val message = "${sheet.title} $theme ${w}x$y"
                                assertTrue(message, edge != style.fill)
                                if (theme != Season.STANDARD)
                                    assertEquals(message, style.edge, edge)
                                assertEquals(message, 0, Color.alpha(image.getPixel(0, 0)))
                                for (x in margin until w - margin) assertEquals(
                                    message,
                                    edge,
                                    image.getPixel(x, 0),
                                )
                                for (x in stroke until w - stroke) assertEquals(
                                    message,
                                    edge,
                                    image.getPixel(x, y - 1),
                                )
                                for (row in margin until y + stroke) {
                                    if (row in y - stroke until y) continue
                                    assertEquals(message, edge, image.getPixel(0, row))
                                    assertEquals(message, edge, image.getPixel(w - 1, row))
                                }
                                image.recycle()
                            } finally {
                                sheet.dismiss()
                            }
                        }
                    }
                }
            }
        } finally {
            ui { a.finish() }
        }
    }

    fun testScreens() {
        val ctx = instrumentation.targetContext
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, LayoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as LayoutActivity
        fun save(name: String, v: View) {
            Thread.sleep(640)
            ui {
                check(a.finder.visibility == View.INVISIBLE)
                val image = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
                v.draw(Canvas(image))
                File(ctx.cacheDir, "layout-$name.png").outputStream().use {
                    image.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                image.recycle()
            }
        }
        fun checkRecordLayout(recording: Boolean, minimal: Boolean) {
            val state =
                MainActivity::class.java.getDeclaredField("recording").apply { isAccessible = true }
            ui {
                state.setBoolean(a, recording)
                a.prefs.minimal = minimal
                a.layoutHud()
            }
            instrumentation.waitForIdleSync()
            ui {
                val root = a.finder.parent as android.view.ViewGroup
                val hud = root.getChildAt(root.childCount - 1) as android.view.ViewGroup
                val label =
                    if (!a.video) "Take photo" else if (recording) "Stop recording" else "Record"
                val button =
                    (0 until hud.childCount)
                        .map { hud.getChildAt(it) }
                        .first { it.contentDescription == label } as ViewGroup
                assertNoRipple(button.foreground)
                if (a.camera.lenses.any { it.front != a.lens.front }) {
                    assertNoRipple(hud.findViewWithTextTag("Frontal").foreground)
                }
                assertEquals(a.dp(12), hud.width - button.right)
                assertEquals(a.dp(12), hud.height - button.bottom)
                assertEquals(a.dp(104), button.width)
                assertEquals(a.dp(54), button.height)
                val title = button.getChildAt(1) as android.widget.TextView
                assertEquals(
                    if (!a.video) "SHOOT" else if (recording) "STOP" else "REC",
                    title.text.toString(),
                )
                assertTrue(title.paint.measureText(title.text.toString()) <= title.width + 1)
                val icon = button.getChildAt(0)
                assertEquals(a.dp(if (a.video) 12 else 21), icon.width)
                if (!a.video) {
                    val background = button.background as android.graphics.drawable.GradientDrawable
                    assertEquals(Color.WHITE, background.color!!.defaultColor)
                    assertEquals(INK, title.currentTextColor)
                    val aim = icon as android.widget.ImageView
                    assertNotNull(aim.drawable)
                    assertNotNull(aim.colorFilter)
                } else {
                    assertEquals(WHITE, title.currentTextColor)
                }
                if (!recording) {
                    val stamp = hud.findViewWithTextTag("Timestamp settings")
                    assertEquals(button.right, stamp.right)
                    assertTrue(stamp.bottom < button.top)
                } else if (a.camera.lenses.any { it.front != a.lens.front }) {
                    val control = hud.findViewWithTextTag("Frontal") as android.widget.ToggleButton
                    val pause = hud.findViewWithTextTag("Pause recording")
                    assertTrue(control.isShown && control.isEnabled)
                    assertEquals(a.lens.front, control.isChecked)
                    assertEquals("Frontal\nDouble-tap", control.text.toString())
                    assertEquals(2, control.lineCount)
                    assertTrue(control.left >= 0 && control.right <= hud.width)
                    assertTrue(control.bottom <= pause.top || control.right < pause.left)
                    assertTrue(pause.right < button.left)
                    if (!minimal && a.prefs.lockTools) {
                        val lock = hud.findViewWithTextTag("Lock focus and exposure")
                        val box = Rect()
                        val lockBox = Rect()
                        control.getHitRect(box)
                        lock.getHitRect(lockBox)
                        assertFalse(Rect.intersects(box, lockBox))
                    }
                }
            }
        }
        fun checkFrontal(example: String? = null) {
            if (a.camera.lenses.none { it.front } || a.camera.lenses.none { !it.front }) return
            val root = a.finder.parent as View
            val menuRow =
                root.width > root.height &&
                    root.height >= a.dp(275) &&
                    a.decoration == Season.NEW_YEAR &&
                    !a.prefs.minimal
            fun toggle() = root.findViewWithTextTag("Frontal") as android.widget.ToggleButton
            ui {
                assertFalse(toggle().isChecked)
                assertTrue(toggle().isLongClickable)
                if (menuRow) {
                    val menu = toggle().parent as ViewGroup
                    val divider = menu.getChildAt(menu.indexOfChild(toggle()) - 1)
                    assertEquals(a.dp(1), divider.height)
                    assertEquals(a.dp(80), divider.width)
                    assertNull(toggle().background)
                    assertEquals(WHITE, toggle().currentTextColor)
                }
                toggle().performClick()
                assertTrue(a.lens.front)
                assertTrue(toggle().isChecked)
                val old = a.prefs.accent
                try {
                    for (color in COLORS) {
                        a.prefs.accent = color
                        a.layoutHud()
                        if (menuRow) {
                            assertNull(toggle().background)
                            assertEquals(color.color(), toggle().currentTextColor)
                        } else {
                            val bg =
                                toggle().background as android.graphics.drawable.GradientDrawable
                            assertEquals(color.color(), bg.color!!.defaultColor)
                        }
                    }
                } finally {
                    a.prefs.accent = old
                    a.layoutHud()
                }
            }
            instrumentation.waitForIdleSync()
            if (example != null) save(example, root)
            else Thread.sleep(android.view.ViewConfiguration.getDoubleTapTimeout() + 50L)
            ui {
                assertEquals("Frontal", toggle().text.toString())
                assertTrue(toggle().width > 0)
                assertEquals(0, toggle().layout.getEllipsisCount(0))
                toggle().performClick()
                assertFalse(a.lens.front)
                assertFalse(toggle().isChecked)
                if (menuRow) {
                    assertNull(toggle().background)
                    assertEquals(WHITE, toggle().currentTextColor)
                } else {
                    val bg = toggle().background as android.graphics.drawable.GradientDrawable
                    assertTrue(a.accent != bg.color!!.defaultColor)
                }
            }
        }
        try {
            ui {
                a.prefs.useDisplayFps()
                a.prefs.look = STOCK.first()
                a.prefs.timestamp = StampStyle()
                a.prefs.histogram = false
                a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                a.status(100, 10_000_000)
            }
            checkRecordLayout(false, false)
            save("main", a.finder.parent as View)
            ui { (a.finder.parent as View).findViewWithTextTag("Night").performClick() }
            save("night", a.finder.parent as View)
            ui {
                assertTrue(a.grade().look.night)
                a.setLook(STOCK.first())
                a.mode(false)
            }
            checkRecordLayout(false, false)
            save("photo", a.finder.parent as View)
            checkRecordLayout(false, true)
            ui { a.mode(true) }
            checkRecordLayout(false, false)
            ui { (a.finder.parent as View).findViewWithTextTag("Skin").performClick() }
            checkFrontal("frontal")
            checkRecordLayout(true, false)
            save("stop-portrait", a.finder.parent as View)
            checkRecordLayout(true, true)
            checkRecordLayout(false, true)
            save("minimal", a.finder.parent as View)
            checkFrontal()
            checkRecordLayout(false, false)
            val field =
                MainActivity::class.java.getDeclaredField("panelNow").apply { isAccessible = true }
            val before = a.prefs.timestamp
            ui {
                (a.finder.parent as View).findViewWithTextTag("Timestamp settings").performClick()
            }
            val stamp = field.get(a) as Sheet
            ui {
                (stamp.body.findViewWithTextTag("Stamp photos and videos") as android.widget.Switch)
                    .isChecked = true
                stamp.body.findViewWithTextTag("Stamp color #FFB44D").performClick()
                assertEquals(a.prefs.timestamp, Settings(ctx).timestamp)
                assertTrue(a.prefs.timestamp.enabled)
            }
            save("timestamp", stamp.window!!.decorView)
            ui { stamp.dismiss() }
            save("stamped", a.finder.parent as View)
            ui {
                a.decoration = Season.HALLOWEEN
                a.prefs.look = STOCK.first { it.name == "Sunset" }
                a.layoutHud()
            }
            save("halloween", a.finder.parent as View)
            ui { a.mode(false) }
            checkRecordLayout(false, false)
            ui { a.mode(true) }
            ui { a.timestampMenu() }
            val fall = field.get(a) as Sheet
            save("halloween-sheet", fall.window!!.decorView)
            ui {
                fall.dismiss()
                a.decoration = Season.STANDARD
                a.layoutHud()
            }
            save("standard", a.finder.parent as View)
            ui { a.mode(false) }
            checkRecordLayout(false, false)
            save("photo-standard", a.finder.parent as View)
            ui { a.mode(true) }
            ui {
                a.decoration = Season.NEW_YEAR
                a.prefs.look = STOCK.first { it.name == "Vision 250D" }
                a.layoutHud()
            }
            ui { a.timerMenu() }
            val timer = field.get(a) as Sheet
            save("timer", timer.window!!.decorView)
            ui {
                timer.dismiss()
                a.settingsMenu()
            }
            val settings = field.get(a) as Sheet
            save("settings", settings.window!!.decorView)
            ui {
                settings.dismiss()
                a.formatMenu(true)
            }
            val format = field.get(a) as Sheet
            save("format", format.window!!.decorView)
            ui {
                val reduction =
                    format.body.findViewWithTextTag("Reduce file size") as android.widget.Switch
                val slider =
                    format.body.findViewWithTextTag("Bitrate reduction") as android.widget.SeekBar
                reduction.isChecked = false
                assertEquals(View.GONE, slider.visibility)
                reduction.isChecked = true
                assertEquals(View.VISIBLE, slider.visibility)
                format.dismiss()
            }
            val sheets =
                listOf<() -> Unit>(
                    { a.namingMenu() },
                    { a.director() },
                    { a.lookMenu() },
                    { a.manualMenu("ISO") },
                    { a.manualMenu("Shutter") },
                    { a.gallery() },
                    { a.formatMenu(false) },
                )
            for (show in sheets) {
                ui { show() }
                Thread.sleep(180)
                val sheet = field.get(a) as Sheet
                assertTrue(sheet.isShowing)
                ui { sheet.dismiss() }
            }
            ui { a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            Thread.sleep(700)
            checkRecordLayout(false, false)
            save("stamp-wide", a.finder.parent as View)
            ui {
                val root = a.finder.parent as View
                val matches = arrayListOf<View>()
                root.findViewsWithText(
                    matches,
                    "Film adjustments",
                    View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION,
                )
                matches.first { it.isClickable }.performClick()
            }
            val looks = field.get(a) as Sheet
            ui {
                assertTrue(looks.isShowing)
                looks.dismiss()
                a.mode(false)
            }
            checkRecordLayout(false, false)
            save("photo-wide", a.finder.parent as View)
            checkFrontal("frontal-wide")
            ui { a.mode(true) }
            ui {
                a.prefs.timestamp = before
                a.layoutHud()
            }
            save("wide", a.finder.parent as View)
            ui {
                a.decoration = Season.HALLOWEEN
                a.layoutHud()
            }
            save("halloween-wide", a.finder.parent as View)
            ui { a.decoration = Season.NEW_YEAR }
            checkRecordLayout(true, false)
            save("stop", a.finder.parent as View)
            checkRecordLayout(true, true)
            checkRecordLayout(false, true)
            ui { a.prefs.look = STOCK.first() }
            checkRecordLayout(false, false)
        } finally {
            ui { a.finish() }
        }
    }
}
