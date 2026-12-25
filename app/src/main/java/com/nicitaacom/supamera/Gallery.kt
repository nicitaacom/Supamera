package com.nicitaacom.supamera

import android.graphics.*
import android.media.*
import android.view.*
import android.widget.*
import java.io.File
import kotlin.math.*

fun MainActivity.gallery() {
    val d = sheet("Gallery")
    if (RenderService.pending(this).isNotEmpty()) {
        if (RenderService.busy) d.note(RenderService.message.ifEmpty { "Rendering video…" })
        else {
            d.note("A video is still waiting to render. Its source is safe in Supamera.")
            fun retry(smaller: Boolean) {
                if (RenderService.busy) return
                d.dismiss()
                io.execute {
                    val ok = runCatching {
                        var changed = false
                        if (smaller) {
                            for (file in RenderService.pending(this)) {
                                val t =
                                    runCatching { RenderTask.read(file) }.getOrNull() ?: continue
                                t.copy(
                                        job =
                                            t.job.copy(
                                                format = Format(720, 30),
                                                codec = Codec.AVC,
                                                bitrate = 7_000_000,
                                                stability = 0,
                                            )
                                    )
                                    .persist()
                                changed = true
                            }
                            check(changed) { "No readable export jobs" }
                        }
                        RenderService.enqueue(applicationContext)
                    }
                    if (ok.isFailure)
                        main.post {
                            if (!isDestroyed)
                                toast(
                                    "Could not resume rendering. Your source files are still in Supamera."
                                )
                        }
                }
            }
            d.button("Retry rendering", true) { retry(false) }
            d.button("Retry at 720p · 30 fps") { retry(true) }
        }
    }
    val actions = row()
    actions.add(
        chip("Import photo or video", WHITE, RAISED) {
            d.dismiss()
            pickFile(arrayOf("image/*", "video/*")) { uri ->
                val item =
                    Item(
                        uri,
                        "Import",
                        contentResolver.getType(uri)?.startsWith("video") == true,
                        0,
                    )
                if (item.video) editMedia(item) else showMedia(item)
            }
        },
        0,
        48,
        1f,
    )
    d.body.add(actions, MATCH, 48, gap = 6)
    d.section("Supamera")
    val reload = galleryGrid(d, false)
    actions.add(
        chip("Trash", WHITE, RAISED) {
            val bin = sheet("Trash")
            bin.note("Open a photo or video to restore it before Android removes it automatically.")
            galleryGrid(bin, true, reload)
            bin.open()
        },
        WRAP,
        48,
        gap = 8,
    )
    d.open()
}

internal fun MainActivity.galleryGrid(
    d: Sheet,
    trash: Boolean,
    changed: () -> Unit = {},
    loadItems: () -> List<Item> = { Library(this).items(5000, trash) },
): () -> Unit {
    val list =
        GridView(this).apply {
            numColumns = 3
            verticalSpacing = dp(4)
            horizontalSpacing = dp(4)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            visibility = View.GONE
        }
    d.body.add(list, MATCH, 340)
    val state = d.note("Loading…")
    val empty =
        if (trash) null
        else row(true).apply {
            visibility = View.GONE
            pad(0, 24)
            add(ImageView(context).apply { setImageResource(R.drawable.empty_gallery) })
            add(label("No images or videos", 17f, WHITE, true), gap = 10)
            d.body.add(this, MATCH, WRAP)
        }
    var items = emptyList<Item>()
    val thumbs = android.util.LruCache<android.net.Uri, Bitmap>(24)
    val requests = mutableSetOf<android.os.CancellationSignal>()
    d.setOnDismissListener {
        requests.forEach { it.cancel() }
        requests.clear()
        thumbs.evictAll()
        list.adapter = null
    }
    val adapter =
        object : BaseAdapter() {
            override fun getCount() = items.size

            override fun getItem(i: Int) = items[i]

            override fun getItemId(i: Int) = i.toLong()

            override fun getView(i: Int, old: View?, parent: ViewGroup): View {
                val item = items[i]
                val frame =
                    old as? FrameLayout
                        ?: FrameLayout(this@galleryGrid).also {
                            it.layoutParams = AbsListView.LayoutParams(MATCH, dp(100))
                            it.place(
                                ImageView(this@galleryGrid).apply {
                                    scaleType = ImageView.ScaleType.CENTER_CROP
                                    background = round(RAISED, 9)
                                    clipToOutline = true
                                },
                                MATCH,
                                MATCH,
                            )
                            it.place(
                                Glyph(this@galleryGrid, "play"),
                                30,
                                30,
                                Gravity.BOTTOM or Gravity.LEFT,
                            )
                            it.place(
                                label("", 11f).apply {
                                    maxLines = 3
                                    ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
                                    pad(6)
                                    gravity = Gravity.CENTER
                                },
                                MATCH,
                                MATCH,
                            )
                        }
                (frame.tag as? android.os.CancellationSignal)?.let {
                    it.cancel()
                    requests.remove(it)
                }
                frame.tag = null
                val image = frame.getChildAt(0) as ImageView
                val fallback = frame.getChildAt(2) as TextView
                fallback.text = ""
                frame.foreground = trim(decoration, Trim.FILM, item.uri.hashCode())
                image.contentDescription = item.title
                frame.getChildAt(1).visibility = if (item.video) View.VISIBLE else View.GONE
                val cached = thumbs.get(item.uri)
                image.setImageBitmap(cached)
                if (cached != null || io.isShutdown) return frame
                val request = android.os.CancellationSignal()
                frame.tag = request
                requests.add(request)
                io.execute load@{
                    if (request.isCanceled) return@load
                    val bmp =
                        runCatching {
                                contentResolver.loadThumbnail(
                                    item.uri,
                                    android.util.Size(260, 260),
                                    request,
                                )
                            }
                            .getOrNull()
                    main.post {
                        requests.remove(request)
                        if (d.isShowing && frame.tag === request) {
                            if (bmp == null) fallback.text = item.title
                            else {
                                thumbs.put(item.uri, bmp)
                                image.setImageBitmap(bmp)
                            }
                            frame.tag = null
                        }
                    }
                }
                return frame
            }
        }
    list.adapter = adapter
    fun reload(loaded: (List<Item>) -> Unit = {}) {
        if (io.isShutdown) return
        io.execute {
            val result = runCatching(loadItems)
            main.post {
                if (!d.isShowing) {
                    loaded(emptyList())
                    return@post
                }
                items = result.getOrDefault(emptyList())
                val message =
                    when {
                        result.isFailure -> "Could not load these items. Reopen to retry."
                        trash && items.isEmpty() -> "Trash is empty."
                        else -> ""
                    }
                list.visibility = if (items.isEmpty()) View.GONE else View.VISIBLE
                state.text = message
                state.visibility = if (message.isEmpty()) View.GONE else View.VISIBLE
                empty?.visibility =
                    if (result.isSuccess && items.isEmpty()) View.VISIBLE else View.GONE
                adapter.notifyDataSetChanged()
                loaded(items)
            }
        }
    }
    list.setOnItemClickListener { _, _, i, _ ->
        items.getOrNull(i)?.let { item ->
            showMedia(item, trash, items, { thumbs.get(it.uri) }) { loaded ->
                reload(loaded)
                changed()
            }
        }
    }
    reload()
    return { reload() }
}

internal fun MainActivity.editMedia(item: Item, changed: () -> Unit = {}) {
    val d = sheet("Edit a copy", .94f)
    val view = ImageView(this).apply { setBackgroundColor(INK) }
    d.body.add(view, MATCH, 184)
    val state = d.note("Loading…")
    var current = Look()
    var aspect = 0f
    var durationMs = 0
    var start = 0
    var end = 0
    var base: Bitmap? = null
    var version = 0
    var saving = false
    fun editGrade() =
        if (current.night) grade().copy(look = current) else Grade(current, false, false)
    fun update() {
        val id = ++version
        val style = editGrade()
        val crop = aspect
        val t = start
        main.postDelayed(
            {
                if (id != version || !d.isShowing || io.isShutdown) return@postDelayed
                io.execute {
                    val result = runCatching {
                        val frame =
                            if (item.video) {
                                val r = MediaMetadataRetriever()
                                try {
                                    r.setDataSource(this, item.uri)
                                    checkNotNull(
                                        r.getFrameAtTime(
                                            t * 1000L,
                                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                                        )
                                    )
                                } finally {
                                    r.release()
                                }
                            } else checkNotNull(base)
                        try {
                            renderPhoto(this, frame, style, crop)
                        } finally {
                            if (item.video) frame.recycle()
                        }
                    }
                    main.post {
                        if (id == version && d.isShowing)
                            result
                                .onSuccess { view.setImageBitmap(it) }
                                .onFailure { state.text = "Preview unavailable" }
                    }
                }
            },
            140,
        )
    }
    d.open()
    io.execute {
        val result = runCatching {
            if (item.video) {
                val r = MediaMetadataRetriever()
                try {
                    r.setDataSource(this, item.uri)
                    durationMs =
                        r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toInt()
                    end = durationMs
                } finally {
                    r.release()
                }
            } else base = decodePhoto(ImageDecoder.createSource(contentResolver, item.uri), 800)
        }
        main.post {
            if (!d.isShowing) return@post
            if (result.isFailure) {
                state.text = "Cannot open this file."
                return@post
            }
            state.text =
                if (item.video) "Preview at trim start. Export uses your video settings."
                else "Original stays unchanged."
            update()
            val looks = prefs.looks
            d.pick("Film stock", current.name, looks.map { it.name }) { name ->
                current = looks.first { it.name == name }
                update()
            }
            val crops =
                mapOf(
                    "Original" to 0f,
                    "1 × 1" to 1f,
                    "4 × 3" to 4f / 3,
                    "3 × 4" to 3f / 4,
                    "16 × 9" to 16f / 9,
                    "9 × 16" to 9f / 16,
                )
            d.pick("Center crop", "Original", crops.keys.toList()) {
                aspect = crops.getValue(it)
                update()
            }
            if (item.video && durationMs > 250) {
                d.slider("Start", 0, 0, durationMs - 100, { "%.1f s".format(it / 1000f) }) {
                    start = it
                    update()
                }
                d.slider("End", durationMs, 100, durationMs, { "%.1f s".format(it / 1000f) }) {
                    end = it
                }
            }
            d.slider("Temperature", 0, -100, 100) {
                current = current.copy(warmth = it)
                update()
            }
            d.slider("Contrast", 0, -100, 100) {
                current = current.copy(contrast = it)
                update()
            }
            d.slider("Saturation", 0, -100, 100) {
                current = current.copy(saturation = it)
                update()
            }
            d.button("Save copy", true) {
                if (saving) return@button
                if (item.video && end - start < 100) {
                    toast("Choose a longer section")
                    return@button
                }
                saving = true
                val grade = editGrade()
                val r = route()
                val job =
                    Export(
                        r.plan.output,
                        r.codec,
                        r.bitrate,
                        grade,
                        0,
                        start * 1000L,
                        end * 1000L,
                        aspect,
                    )
                val dest =
                    prefs.destination(
                        item.video,
                        current,
                        if (item.video) job.format.fps else 0,
                        if (item.video) "${job.format.height}p" else "photo",
                    )
                val crop = aspect
                state.text = "Saving…"
                io.execute {
                    val ok = runCatching {
                        if (item.video) {
                            val file = File.createTempFile("take-", ".mp4", filesDir)
                            try {
                                checkNotNull(contentResolver.openInputStream(item.uri)).use { input
                                    ->
                                    file.outputStream().use { input.copyTo(it, 262144) }
                                }
                                RenderService.enqueue(this, RenderTask(file, job, dest))
                            } catch (e: Exception) {
                                if (!File(file.path + ".job").exists()) file.delete()
                                throw e
                            }
                        } else
                            Library(this)
                                .savePhoto(
                                    decodePhoto(
                                        ImageDecoder.createSource(contentResolver, item.uri)
                                    ),
                                    grade,
                                    dest,
                                    prefs.quality,
                                    crop,
                                )
                    }
                    main.post {
                        if (ok.isSuccess) {
                            d.dismiss()
                            toast(if (item.video) "Rendering copy" else "Photo saved")
                            refreshThumb()
                            if (!item.video) changed()
                        } else {
                            saving = false
                            state.text = "Could not save this copy."
                        }
                    }
                }
            }
        }
    }
}
