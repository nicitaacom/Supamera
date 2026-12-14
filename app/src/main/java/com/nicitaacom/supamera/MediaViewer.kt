@file:Suppress("DEPRECATION")

package com.nicitaacom.supamera

import android.app.Dialog
import android.graphics.*
import android.text.TextUtils
import android.view.*
import android.widget.*
import java.text.DateFormat
import java.util.Date

internal fun MainActivity.showMedia(item: Item, trash: Boolean = false, changed: () -> Unit = {}) {
    if (viewer?.isShowing == true || isDestroyed || isFinishing) return
    MediaViewer(this, item, trash, changed).open()
}

private class MediaViewer(
    private val host: MainActivity,
    private val item: Item,
    private val trash: Boolean,
    private val changed: () -> Unit,
) : Dialog(host, android.R.style.Theme_Material_NoActionBar) {
    private val image = GalleryPhotoView(host)
    private var video: VideoView? = null
    private val title = host.label(item.title, 15f, WHITE, true)
    private val info = host.label("", 13f, DIM)
    private val controls = host.row()
    private val close = host.glyph("close", "Close") { back() }
    private var original: Bitmap? = null
    private var loading = !item.video
    private var enhanced: Enhanced? = null
    private var comparing = false
    private var writing = false
    @Volatile private var generation = 0

    fun open() {
        val root =
            host.row(true).apply {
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
        window!!.setDecorFitsSystemWindows(false)
        val top = host.row().apply { pad(6, 0) }
        top.add(close, 48, 48)
        title.apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.MIDDLE
            gravity = Gravity.CENTER
        }
        top.add(title, 0, 48, 1f)
        top.add(View(host), 48, 48)
        root.add(top, MATCH, 52)
        val frame = FrameLayout(host)
        root.add(frame, MATCH, 0, 1f)
        info.apply {
            gravity = Gravity.CENTER
            pad(12, 6)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
            visibility = View.GONE
        }
        root.add(info, MATCH, WRAP)
        root.add(View(host).apply { setBackgroundColor(0x24ffffff) }, MATCH, 1)
        controls.setBackgroundColor(PANEL)
        root.add(controls, MATCH, 72)
        setContentView(root)
        setOnDismissListener {
            generation++
            video?.stopPlayback()
            // A confirmed save may still be encoding when the activity is destroyed.
            if (!writing) discard()
            original = null
            image.setImageDrawable(null)
            if (host.viewer === this) host.viewer = null
        }
        show()
        host.viewer = this
        if (item.video) {
            val v = VideoView(host)
            video = v
            frame.place(v, WRAP, WRAP)
            v.setMediaController(MediaController(host).apply { setAnchorView(v) })
            v.setOnPreparedListener { if (isShowing) v.start() }
            v.setOnErrorListener { _, _, _ ->
                note("This device could not play the clip.")
                true
            }
            v.setVideoURI(item.uri)
        } else {
            frame.place(image, MATCH, MATCH)
            image.contentDescription = item.title
            host.io.execute {
                val result = runCatching { decodePhoto(source(), 2000) }
                host.main.post {
                    if (!isShowing) return@post
                    loading = false
                    original = result.getOrNull()
                    image.setImageBitmap(original)
                    if (!writing) toolbar()
                }
            }
        }
        toolbar()
    }

    private fun source() = ImageDecoder.createSource(host.contentResolver, item.uri)

    private fun note(text: String) {
        info.text = text
        info.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun action(name: String, icon: String, color: Int, click: () -> Unit) {
        if (controls.childCount > 0)
            controls.add(View(host).apply { setBackgroundColor(0x32ffffff) }, 1, 32)
        val group = host.row(true)
        group.add(Glyph(host, icon, color), 36, 36)
        group.add(
            host.label(name, 13f, color, true).apply { gravity = Gravity.CENTER },
            MATCH,
            WRAP,
        )
        group.action(name, click)
        controls.add(group, 0, MATCH, 1f)
    }

    private fun toolbar() {
        title.text = item.title
        close.contentDescription = "Close"
        controls.removeAllViews()
        note(
            when {
                trash && item.expires > 0 ->
                    "In Trash until " +
                        DateFormat.getDateInstance().format(Date(item.expires * 1000))
                trash -> "In Trash"
                loading -> "Loading photo…"
                !item.video && original == null -> "Could not open this photo."
                item.directory == null -> "Imported photo · Original stays unchanged"
                else -> ""
            }
        )
        if (trash) {
            controls.add(
                host.chip("Restore", contrast(host.accent), host.accent, 15f) { move(false) },
                WRAP,
                48,
            )
            return
        }
        if (!item.video) {
            action("AI Enhance", "spark", host.accent) { enhance() }
            if (original == null) {
                controls.getChildAt(0).apply {
                    isEnabled = false
                    alpha = .5f
                }
            }
        }
        action("Edit copy", "tune", WHITE) {
            dismiss()
            host.editMedia(item, changed)
        }
        if (item.directory != null) action("Delete", "trash", 0xffff7770.toInt()) { confirmTrash() }
    }

    private fun confirmTrash() {
        video?.pause()
        val sheet = host.sheet("Move to Trash?")
        sheet.note(item.title)
        sheet.note("Restore it from Gallery → Trash before Android removes it automatically.")
        sheet.button("Move to Trash", true) {
            sheet.dismiss()
            if (isShowing) move(true)
        }
        sheet.button("Cancel") { sheet.dismiss() }
        sheet.open()
    }

    private fun move(toTrash: Boolean) {
        write(
            if (toTrash) "Moving to Trash…" else "Restoring…",
            if (toTrash) "Moved to Trash" else "Restored",
            if (toTrash) "Could not move this item to Trash." else "Could not restore this item.",
        ) {
            Library(host).setTrashed(item, toTrash)
        }
    }

    private class Enhanced(val full: Bitmap) {
        // Keep full-size bitmaps off the UI texture path. Save exactly this inference result.
        val preview =
            if (maxOf(full.width, full.height) <= 2000) full
            else {
                val scale = 2000f / maxOf(full.width, full.height)
                Bitmap.createScaledBitmap(
                    full,
                    (full.width * scale).toInt().coerceAtLeast(1),
                    (full.height * scale).toInt().coerceAtLeast(1),
                    true,
                )
            }

        fun release() {
            if (full !== preview) full.recycle()
        }
    }

    private fun discard() {
        enhanced?.release()
        enhanced = null
    }

    private fun enhance() {
        if (original == null || comparing || writing) return
        comparing = true
        close.contentDescription = "Cancel enhancement"
        title.text = "AI Enhance"
        val id = ++generation
        note("Enhancing on this phone…")
        controls.removeAllViews()
        controls.add(
            ProgressBar(host).apply {
                indeterminateTintList = android.content.res.ColorStateList.valueOf(host.accent)
            },
            30,
            30,
        )
        host.io.execute {
            if (generation != id) return@execute
            val result = runCatching {
                val full = decodePhoto(source())
                try {
                    Enhanced(enhancePhoto(host, full) { generation != id })
                } finally {
                    full.recycle()
                }
            }
            host.main.post {
                if (!isShowing || generation != id) {
                    result.getOrNull()?.release()
                    return@post
                }
                result
                    .onSuccess {
                        enhanced = it
                        compare(it)
                    }
                    .onFailure {
                        back()
                        note("Could not enhance this photo. The original is unchanged.")
                    }
            }
        }
    }

    private fun compare(result: Enhanced) {
        controls.removeAllViews()
        note("Processed offline · The original stays unchanged")
        val tabs = host.row()
        tabs.background = host.round(INK, 22)
        tabs.pad(3)
        val before = host.chip("Original") {}
        val after = host.chip("Enhanced") {}
        val save =
            host.chip("Save copy", contrast(host.accent), host.accent) {
                val dest = host.prefs.enhancedDestination(item)
                val quality = host.prefs.quality
                write("Saving copy…", "Enhanced copy saved", "Could not save this copy.") {
                    Library(host).write(dest, "jpg") {
                        check(result.full.compress(Bitmap.CompressFormat.JPEG, quality, it))
                    }
                }
            }
        fun select(showAfter: Boolean) {
            image.setImageBitmap(if (showAfter) result.preview else original)
            image.contentDescription = if (showAfter) "Enhanced photo" else "Original photo"
            for (tab in listOf(before, after)) {
                val selected = (tab === after) == showAfter
                tab.isSelected = selected
                tab.background = if (selected) host.round(RAISED, 20) else null
                tab.setTextColor(if (selected) WHITE else DIM)
            }
            save.isEnabled = showAfter
            save.alpha = if (showAfter) 1f else .45f
        }
        before.action("Original") { select(false) }
        after.action("Enhanced") { select(true) }
        for (button in listOf(before, after, save)) {
            button.pad(4, 0)
            button.isSingleLine = true
            button.setAutoSizeTextTypeUniformWithConfiguration(
                9,
                14,
                1,
                android.util.TypedValue.COMPLEX_UNIT_SP,
            )
        }
        tabs.add(before, 0, 42, 1f)
        tabs.add(after, 0, 42, 1f)
        controls.add(View(host), 10, 1)
        controls.add(tabs, 0, 48, 2f)
        controls.add(save, 0, 48, 1f, gap = 10)
        controls.add(View(host), 10, 1)
        select(true)
    }

    private fun write(status: String, success: String, failure: String, block: () -> Unit) {
        if (writing || !isShowing) return
        writing = true
        close.isEnabled = false
        setCancelable(false)
        controls.removeAllViews()
        note(status)
        host.io.execute {
            val ok = runCatching(block).isSuccess
            host.main.post {
                writing = false
                if (host.isDestroyed || !isShowing) {
                    discard()
                    return@post
                }
                if (ok) {
                    dismiss()
                    host.refreshThumb()
                    changed()
                    host.toast(success)
                } else {
                    close.isEnabled = true
                    setCancelable(true)
                    enhanced?.let { compare(it) } ?: toolbar()
                    note(failure)
                }
            }
        }
    }

    override fun onBackPressed() = back()

    private fun back() {
        if (writing) return
        if (comparing) {
            comparing = false
            generation++
            image.setImageBitmap(original)
            image.contentDescription = item.title
            discard()
            toolbar()
        } else dismiss()
    }
}
