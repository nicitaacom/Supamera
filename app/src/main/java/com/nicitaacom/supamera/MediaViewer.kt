@file:Suppress("DEPRECATION")

package com.nicitaacom.supamera

import android.animation.ValueAnimator
import android.app.Dialog
import android.content.pm.ActivityInfo
import android.graphics.*
import android.text.TextUtils
import android.view.*
import android.view.animation.DecelerateInterpolator
import android.widget.*
import java.text.DateFormat
import java.util.Date
import kotlin.math.abs
import kotlin.math.roundToInt

internal typealias GalleryRefresh = (loaded: (List<Item>) -> Unit) -> Unit

internal fun MainActivity.showMedia(
    item: Item,
    trash: Boolean = false,
    gallery: List<Item> = listOf(item),
    thumbnail: (Item) -> Bitmap? = { null },
    refresh: GalleryRefresh? = null,
) {
    if (viewer?.isShowing == true || isDestroyed || isFinishing) return
    MediaViewer(this, item, gallery, trash, thumbnail, refresh).open()
}

private class MediaViewer(
    private val host: MainActivity,
    private var item: Item,
    private var gallery: List<Item>,
    private val trash: Boolean,
    private val thumbnail: (Item) -> Bitmap?,
    private val refresh: GalleryRefresh?,
) : Dialog(host, android.R.style.Theme_Material_NoActionBar) {
    private var photos = emptyList<Item>()
    private var index = 0
    private val frame = FrameLayout(host)
    private val image = GalleryPhotoView(host)
    private val neighbor = ImageView(host)
    private var neighborIndex = -1
    private var settle: ValueAnimator? = null
    private val previews = mutableMapOf<Item, Bitmap?>()
    private var decoding = false
    private var video: VideoView? = null
    private var orientationBeforePhotos: Int? = null
    private val title = host.label(item.title, 15f, WHITE, true)
    private val info = host.label("", 13f, DIM)
    private val controls = host.row()
    private val close = host.glyph("close", "Close") { back() }
    private var original: Bitmap? = null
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
            settle?.cancel()
            previews.clear()
            image.setImageDrawable(null)
            neighbor.setImageDrawable(null)
            if (host.viewer === this) {
                host.viewer = null
                restoreOrientation()
            }
        }
        show()
        host.viewer = this
        image.dragPhoto = ::dragPhoto
        image.addOnLayoutChangeListener { _, l, _, r, _, oldL, _, oldR, _ ->
            if (r - l != oldR - oldL) resetSlide()
        }
        display(item)
    }

    private fun display(selected: Item) {
        resetSlide()
        video?.stopPlayback()
        video = null
        item = selected
        if (item.video) {
            restoreOrientation()
            frame.removeAllViews()
            photos = emptyList()
            previews.clear()
            original = null
            image.setImageDrawable(null)
            val v = VideoView(host)
            video = v
            v.contentDescription = item.title
            frame.place(v, WRAP, WRAP)
            v.setMediaController(MediaController(host).apply { setAnchorView(v) })
            v.setOnPreparedListener { if (isShowing && video === v) v.start() }
            v.setOnErrorListener { _, _, _ ->
                if (video === v) note("This device could not play the clip.")
                true
            }
            v.setVideoURI(item.uri)
            toolbar()
        } else {
            if (image.parent == null) {
                // "I tap on right side of the phone to change image
                // it suddenly rotates screen
                // it's no way for me to tap for next image"
                // Lock once so the right edge stays under the same finger.
                orientationBeforePhotos = host.requestedOrientation
                host.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LOCKED
                frame.removeAllViews()
                frame.place(neighbor, MATCH, MATCH)
                frame.place(image, MATCH, MATCH)
            }
            photos = gallery.filterNot { it.video }
            index = photos.indexOf(item)
            loadPhoto()
        }
    }

    private fun reload(loaded: (List<Item>) -> Unit = {}) {
        if (refresh == null) loaded(gallery) else refresh.invoke(loaded)
    }

    private fun afterTrash(reloaded: List<Item>) {
        if (!isShowing) return
        val position = gallery.indexOf(item)
        gallery = reloaded.filterNot { it.uri == item.uri }
        if (gallery.isEmpty()) {
            dismiss()
            return
        }
        // The next item takes the deleted item's place in grid order.
        val next =
            gallery.asSequence().drop(position).firstOrNull { !it.video }
                ?: gallery.lastOrNull { !it.video }
                ?: gallery[position.coerceAtMost(gallery.lastIndex)]
        writing = false
        close.isEnabled = true
        setCancelable(true)
        display(next)
    }

    private fun preview(i: Int) = previews[photos[i]] ?: thumbnail(photos[i])

    private fun restoreOrientation() {
        val previous = orientationBeforePhotos ?: return
        orientationBeforePhotos = null
        if (!host.isFinishing && !host.isDestroyed) host.requestedOrientation = previous
    }

    // Keep only the current photo and its two neighbors. Recheck the selection
    // between decodes so fast swipes never queue a backlog of obsolete photos.
    private fun preparePhotos() {
        if (decoding || comparing || writing || !isShowing || item.video) return
        val i =
            listOf(index, index + 1, index - 1).firstOrNull {
                it in photos.indices && photos[it] !in previews
            } ?: return
        val photo = photos[i]
        decoding = true
        host.io.execute {
            val result = runCatching {
                decodePhoto(ImageDecoder.createSource(host.contentResolver, photo.uri), 2000)
            }
            host.main.post {
                decoding = false
                if (!isShowing) return@post
                if (abs(i - index) <= 1 && photos.getOrNull(i) == photo) {
                    previews[photo] = result.getOrNull()
                    if (i == index) {
                        original = previews[photo]
                        image.setImageBitmap(preview(i))
                        toolbar()
                    } else if (i == neighborIndex) neighbor.setImageBitmap(preview(i))
                }
                preparePhotos()
            }
        }
    }

    private fun loadPhoto(step: Int = 0, animate: Boolean = false) {
        if (comparing || writing || index + step !in photos.indices) return
        // Continue from the finger's position, moving only the remaining distance.
        val progress = (-image.scrollX * step).coerceIn(0, image.width)
        resetSlide()
        index += step
        item = photos[index]
        // Deleting an item shifts positions. Keep previews by photo identity.
        previews.keys.retainAll(photos.subList(maxOf(0, index - 1), minOf(photos.size, index + 2)))
        original = previews[item]
        image.showPhoto(item.title, preview(index))
        if (animate) settleFrom(step * (progress - image.width))
        toolbar()
        preparePhotos()
    }

    private fun positionPhotos(offset: Int) {
        // Scroll the content so the touch coordinates stay fixed under the finger.
        image.scrollTo(-offset, 0)
        if (offset == 0) {
            neighborIndex = -1
            neighbor.visibility = View.INVISIBLE
            neighbor.setImageDrawable(null)
            return
        }
        val step = if (offset > 0) 1 else -1
        if (neighborIndex != index + step) {
            neighborIndex = index + step
            neighbor.setImageBitmap(preview(neighborIndex))
            neighbor.visibility = View.VISIBLE
        }
        neighbor.translationX = (offset - step * image.width).toFloat()
    }

    private fun resetSlide() {
        settle?.cancel()
        positionPhotos(0)
    }

    private fun dragPhoto(distance: Float) {
        if (writing || comparing) return
        val step = if (distance > 0) 1 else -1
        if (distance == 0f || index + step !in photos.indices) {
            if (image.scrollX != 0 && settle?.isRunning != true) settleFrom(-image.scrollX)
            return
        }
        settle?.cancel()
        positionPhotos(distance.roundToInt().coerceIn(-image.width, image.width))
    }

    private fun settleFrom(offset: Int) {
        settle?.cancel()
        positionPhotos(offset)
        settle =
            ValueAnimator.ofInt(offset, 0).apply {
                duration = 140
                interpolator = DecelerateInterpolator()
                addUpdateListener { positionPhotos(it.animatedValue as Int) }
                start()
            }
    }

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
        image.navigate = if (photos.size > 1) ::loadPhoto else null
        title.text = item.title
        close.contentDescription = "Close"
        controls.removeAllViews()
        if (!item.video && item !in previews) {
            note(if (image.drawable == null) "Loading photo…" else "")
            return
        }
        note(
            when {
                trash && item.expires > 0 ->
                    "In Trash until " +
                        DateFormat.getDateInstance().format(Date(item.expires * 1000))
                trash -> "In Trash"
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
            host.editMedia(item) { reload() }
        }
        if (item.directory != null) action("Delete", "trash", 0xffff7770.toInt()) { delete() }
    }

    private fun delete() {
        video?.pause()
        if (host.prefs.skipDeleteConfirmation) {
            move(true)
            return
        }
        val sheet = host.sheet("Move to Trash?")
        sheet.note(item.title)
        sheet.note("Restore it from Gallery → Trash before Android removes it automatically.")
        sheet.confirmButtons("Move to Trash") { if (isShowing) move(true) }
        sheet.open()
    }

    private fun move(toTrash: Boolean) {
        val selected = item
        write(
            if (toTrash) "Moving to Trash…" else "Restoring…",
            if (toTrash) "Moved to Trash" else "Restored",
            if (toTrash) "Could not move this item to Trash." else "Could not restore this item.",
            toTrash = toTrash,
        ) {
            Library(host).setTrashed(selected, toTrash)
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
        val photo = item
        resetSlide()
        image.navigate = null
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
                val full = decodePhoto(ImageDecoder.createSource(host.contentResolver, photo.uri))
                try {
                    val colors = AiColor.forPhoto(host, full)
                    Enhanced(enhancePhoto(host, full, colors) { generation != id })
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

    private fun write(
        status: String,
        success: String,
        failure: String,
        toTrash: Boolean = false,
        block: () -> Unit,
    ) {
        if (writing || !isShowing) return
        writing = true
        close.isEnabled = false
        setCancelable(false)
        controls.removeAllViews()
        note(status)
        host.io.execute {
            val ok = runCatching(block).isSuccess
            host.main.post {
                writing = ok && toTrash
                if (host.isDestroyed || !isShowing) {
                    discard()
                    return@post
                }
                if (ok) {
                    if (toTrash) {
                        reload(::afterTrash)
                    } else {
                        dismiss()
                        reload()
                    }
                    host.refreshThumb()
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
            preparePhotos()
        } else dismiss()
    }
}
