package com.nicitaacom.supamera

import android.app.Dialog
import android.content.*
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
    d.button("Import photo or video") {
        d.dismiss()
        pickFile(arrayOf("image/*", "video/*")) { uri ->
            editMedia(
                Item(uri, "Import", contentResolver.getType(uri)?.startsWith("video") == true, 0)
            )
        }
    }
    d.section("Supamera")
    val list =
        GridView(this).apply {
            numColumns = 3
            verticalSpacing = dp(4)
            horizontalSpacing = dp(4)
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
        }
    d.body.add(list, MATCH, 340)
    d.open()
    io.execute {
        val items = runCatching { Library(this).items(5000) }.getOrDefault(emptyList())
        main.post {
            if (!d.isShowing) return@post
            if (items.isEmpty()) {
                list.visibility = View.GONE
                d.note("Your photos and rendered videos will appear here.")
            } else {
                val thumbs = android.util.LruCache<android.net.Uri, Bitmap>(24)
                val requests = mutableSetOf<android.os.CancellationSignal>()
                d.setOnDismissListener {
                    requests.forEach { it.cancel() }
                    requests.clear()
                    thumbs.evictAll()
                }
                list.adapter =
                    object : BaseAdapter() {
                        override fun getCount() = items.size

                        override fun getItem(i: Int) = items[i]

                        override fun getItemId(i: Int) = i.toLong()

                        override fun getView(i: Int, old: View?, parent: ViewGroup): View {
                            val item = items[i]
                            val frame =
                                old as? FrameLayout
                                    ?: FrameLayout(this@gallery).also {
                                        it.layoutParams = AbsListView.LayoutParams(MATCH, dp(100))
                                        it.place(
                                            ImageView(this@gallery).apply {
                                                scaleType = ImageView.ScaleType.CENTER_CROP
                                                background = round(RAISED, 9)
                                                clipToOutline = true
                                            },
                                            MATCH,
                                            MATCH,
                                        )
                                        it.place(
                                            Glyph(this@gallery, "play"),
                                            30,
                                            30,
                                            Gravity.BOTTOM or Gravity.LEFT,
                                        )
                                    }
                            (frame.tag as? android.os.CancellationSignal)?.let {
                                it.cancel()
                                requests.remove(it)
                            }
                            frame.tag = null
                            val image = frame.getChildAt(0) as ImageView
                            frame.foreground = trim(decoration, Trim.FILM, item.uri.hashCode())
                            image.contentDescription = item.title
                            frame.getChildAt(1).visibility =
                                if (item.video) View.VISIBLE else View.GONE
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
                                    if (d.isShowing && frame.tag === request && bmp != null) {
                                        thumbs.put(item.uri, bmp)
                                        image.setImageBitmap(bmp)
                                        frame.tag = null
                                    }
                                }
                            }
                            return frame
                        }
                    }
                list.setOnItemClickListener { _, _, i, _ -> showMedia(items[i]) }
            }
        }
    }
}

private fun MainActivity.showMedia(item: Item) {
    val dialog = Dialog(this, android.R.style.Theme_Material_NoActionBar)
    val root = row(true).apply { setBackgroundColor(INK) }
    val top = row()
    top.add(glyph("close", "Close") { dialog.dismiss() }, 48, 48)
    top.add(
        label(item.title, 13f).apply {
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        },
        0,
        44,
        1f,
    )
    top.add(
        chip("Edit copy", accent) {
            dialog.dismiss()
            editMedia(item)
        },
        WRAP,
        42,
    )
    root.add(top, MATCH, 58)
    if (item.video) {
        val holder = FrameLayout(this)
        val v = VideoView(this)
        holder.place(v, WRAP, WRAP)
        v.setMediaController(MediaController(this).apply { setAnchorView(v) })
        v.setVideoURI(item.uri)
        v.setOnPreparedListener { v.start() }
        v.setOnErrorListener { _, _, _ ->
            toast("This device could not play the clip")
            true
        }
        dialog.setOnDismissListener { v.stopPlayback() }
        root.add(holder, MATCH, 0, 1f)
    } else {
        val v = ImageView(this)
        root.add(v, MATCH, 0, 1f)
        io.execute {
            runCatching { decodePhoto(ImageDecoder.createSource(contentResolver, item.uri), 2000) }
                .onSuccess { main.post { v.setImageBitmap(it) } }
        }
    }
    dialog.setContentView(root)
    dialog.show()
}

private fun MainActivity.editMedia(item: Item) {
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
                                    ImageDecoder.createSource(contentResolver, item.uri),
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
