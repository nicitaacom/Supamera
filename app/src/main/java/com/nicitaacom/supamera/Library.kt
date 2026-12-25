package com.nicitaacom.supamera

import android.content.*
import android.graphics.*
import android.net.Uri
import android.opengl.*
import android.opengl.GLES30.*
import android.provider.MediaStore
import android.provider.MediaStore.MediaColumns as Col
import java.io.*
import java.time.LocalDateTime
import java.util.UUID
import kotlin.math.*

data class Destination(
    val base: String,
    val directory: String,
    val style: String,
    val prefix: Boolean,
)

fun Settings.destination(
    video: Boolean,
    look: Look,
    fps: Int,
    resolution: String,
    date: LocalDateTime = LocalDateTime.now(),
): Destination {
    val root = "DCIM/Supamera/" + (if (video) "Videos/" else "Photos/")
    return Destination(
        baseName(template, date, look.name, fps, resolution),
        if (folders) root + safePart(look.name) + "/" else root,
        duplicate,
        prefix,
    )
}

data class Item(
    val uri: Uri,
    val title: String,
    val video: Boolean,
    val time: Long,
    // Picked documents have no Supamera directory and are always read-only.
    val directory: String? = null,
    val expires: Long = 0,
)

internal fun Settings.enhancedDestination(item: Item): Destination {
    val dir = item.directory ?: return destination(false, Look("Enhanced"), 0, "photo")
    val name = safePart(item.title.substringBeforeLast('.'))
    // A copy of an older photo would otherwise bring its preset folder back.
    return Destination(
        "$name - Enhanced",
        if (folders) dir else "DCIM/Supamera/Photos/",
        duplicate,
        prefix,
    )
}

class Library(val ctx: Context) {
    private val cr = ctx.contentResolver
    private val images = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val clips = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    fun items(limit: Int = 200, trash: Boolean = false): List<Item> {
        if (limit <= 0) return emptyList()
        val args =
            android.os.Bundle().apply {
                putInt(
                    MediaStore.QUERY_ARG_MATCH_TRASHED,
                    if (trash) MediaStore.MATCH_ONLY else MediaStore.MATCH_EXCLUDE,
                )
                putString(
                    ContentResolver.QUERY_ARG_SQL_SELECTION,
                    "${Col.OWNER_PACKAGE_NAME}=? AND ${Col.IS_PENDING}=0 AND ${Col.RELATIVE_PATH} LIKE ? AND ${Col.MIME_TYPE}!=?",
                )
                putStringArray(
                    ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                    arrayOf(ctx.packageName, "DCIM/Supamera/%", "image/x-adobe-dng"),
                )
                putStringArray(
                    ContentResolver.QUERY_ARG_SORT_COLUMNS,
                    arrayOf(Col.DATE_ADDED, Col._ID),
                )
                putInt(
                    ContentResolver.QUERY_ARG_SORT_DIRECTION,
                    ContentResolver.QUERY_SORT_DIRECTION_DESCENDING,
                )
                putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
            }
        val list = mutableListOf<Item>()
        for (table in listOf(images, clips)) {
            cr.query(
                    table,
                    arrayOf(
                        Col._ID,
                        Col.DISPLAY_NAME,
                        Col.DATE_ADDED,
                        Col.RELATIVE_PATH,
                        Col.DATE_EXPIRES,
                    ),
                    args,
                    null,
                )
                ?.use { cursor ->
                    var n = 0
                    while (n++ < limit && cursor.moveToNext()) list.add(
                        Item(
                            ContentUris.withAppendedId(table, cursor.getLong(0)),
                            if (trash)
                                cursor.getString(1).replaceFirst(Regex("^\\.trashed-[0-9]+-"), "")
                            else cursor.getString(1),
                            table == clips,
                            cursor.getLong(2),
                            cursor.getString(3),
                            cursor.getLong(4),
                        )
                    )
                }
        }
        return list
            .sortedWith(
                compareByDescending<Item> { it.time }
                    .thenByDescending { ContentUris.parseId(it.uri) }
            )
            .take(limit)
    }

    // Only the selected, published Supamera item can change state. No permanent delete.
    internal fun setTrashed(item: Item, trash: Boolean) {
        require(item.directory?.startsWith("DCIM/Supamera/") == true)
        val collection = if (item.video) clips else images
        require(item.uri == ContentUris.withAppendedId(collection, ContentUris.parseId(item.uri)))
        val condition =
            android.os.Bundle().apply {
                putInt(
                    MediaStore.QUERY_ARG_MATCH_TRASHED,
                    if (trash) MediaStore.MATCH_EXCLUDE else MediaStore.MATCH_ONLY,
                )
                putString(
                    ContentResolver.QUERY_ARG_SQL_SELECTION,
                    "${Col.OWNER_PACKAGE_NAME}=? AND ${Col.RELATIVE_PATH}=? AND ${Col.IS_PENDING}=0 AND ${Col.IS_TRASHED}=?",
                )
                putStringArray(
                    ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS,
                    arrayOf(ctx.packageName, item.directory, if (trash) "0" else "1"),
                )
            }
        val values = ContentValues().apply { put(Col.IS_TRASHED, if (trash) 1 else 0) }
        check(cr.update(item.uri, values, condition) == 1) { "Media is no longer available" }
    }

    private fun reserve(dest: Destination, ext: String): Uri {
        val table = if (ext == "mp4") clips else images
        val mime =
            when (ext) {
                "mp4" -> "video/mp4"
                "dng" -> "image/x-adobe-dng"
                else -> "image/jpeg"
            }
        val uri =
            synchronized(Library::class.java) {
                // A date-only template can have hundreds of duplicates. Resolve them
                // with one query per save and still fill holes in the numbering.
                val used = HashSet<String>()
                val pattern = (if (dest.prefix) "%" else "") + dest.base + "%." + ext
                cr.query(
                        table,
                        arrayOf(Col.DISPLAY_NAME),
                        "${Col.RELATIVE_PATH}=? AND ${Col.DISPLAY_NAME} LIKE ?",
                        arrayOf(dest.directory, pattern),
                        null,
                    )
                    ?.use { rows ->
                        while (rows.moveToNext()) used.add(rows.getString(0).lowercase())
                    }
                var n = 0
                var name: String
                do {
                    name = numbered(dest.base, ext, n++, dest.style, dest.prefix)
                } while (name.lowercase() in used)
                checkNotNull(
                    cr.insert(
                        table,
                        ContentValues().apply {
                            put(Col.DISPLAY_NAME, name)
                            put(Col.RELATIVE_PATH, dest.directory)
                            put(Col.MIME_TYPE, mime)
                            put(Col.IS_PENDING, 1)
                        },
                    )
                ) {
                    "Could not create media"
                }
            }
        return uri
    }

    private fun <T> publish(uri: Uri, writer: () -> T): T {
        try {
            val result = writer()
            check(cr.update(uri, ContentValues().apply { put(Col.IS_PENDING, 0) }, null, null) == 1)
            return result
        } catch (e: Throwable) {
            runCatching { cr.delete(uri, "${Col.IS_PENDING}=1", null) }
            throw e
        }
    }

    fun write(dest: Destination, ext: String, out: (OutputStream) -> Unit): Uri {
        val uri = reserve(dest, ext)
        return publish(uri) {
            checkNotNull(cr.openOutputStream(uri, "w")).buffered(128 * 1024).use(out)
            uri
        }
    }

    // Keep an unfinished export hidden. If Android stopped us after publishing,
    // a retry recognizes the saved item and never truncates it or creates a duplicate.
    fun saveVideo(task: RenderTask, progress: (Int) -> Unit): Measurement {
        var pending: Uri? = null
        if (task.rowId > 0) {
            val previous = ContentUris.withAppendedId(clips, task.rowId)
            val state =
                checkNotNull(
                        cr.query(
                            previous,
                            arrayOf(Col.IS_PENDING, Col.OWNER_PACKAGE_NAME, Col.RELATIVE_PATH),
                            null,
                            null,
                            null,
                        )
                    )
                    .use { rows ->
                        if (
                            rows.moveToFirst() &&
                                rows.getString(1) == ctx.packageName &&
                                rows.getString(2) == task.where.directory
                        )
                            rows.getInt(0)
                        else null
                    }
            if (state == 0)
                return checkNotNull(cr.openFileDescriptor(previous, "r")).use {
                    measure(it.fileDescriptor)
                }
            if (state == 1) pending = previous
        }
        val uri = pending ?: reserve(task.where, "mp4")
        return publish(uri) {
            if (pending == null) task.copy(rowId = ContentUris.parseId(uri)).persist()
            checkNotNull(cr.openFileDescriptor(uri, "rwt")).use {
                Movie(ctx).render(task.source, it.fileDescriptor, task.job, progress)
            }
        }
    }

    fun importCube(uri: Uri): String {
        val name = "lut-${UUID.randomUUID()}.bin"
        var size = 0
        var rows = 0
        val bytes = ByteArrayOutputStream()
        val raw =
            checkNotNull(cr.openInputStream(uri)).use { input ->
                val memory = ByteArrayOutputStream()
                val block = ByteArray(32 * 1024)
                while (memory.size() <= 12_000_000) {
                    val n = input.read(block)
                    if (n < 0) break
                    memory.write(block, 0, n)
                }
                memory.toByteArray()
            }
        require(raw.size <= 12_000_000) { "Choose a LUT smaller than 12 MB" }
        val splitter = Regex("\\s+")
        raw.toString(Charsets.UTF_8).lineSequence().forEach { line ->
            val content = line.substringBefore('#').trim()
            if (content.isEmpty() || content.startsWith("TITLE")) return@forEach
            val parts = content.split(splitter)
            when (parts[0]) {
                "LUT_3D_SIZE" -> {
                    size = parts[1].toInt()
                    require(size in 2..65 && rows == 0)
                    bytes.write(size)
                }
                "DOMAIN_MIN",
                "DOMAIN_MAX" ->
                    require(
                        parts.drop(1).all {
                            it.toFloat() == if (parts[0] == "DOMAIN_MIN") 0f else 1f
                        }
                    )
                else -> {
                    require(size > 0 && parts.size == 3 && rows++ < size * size * size)
                    for (x in parts) bytes.write((x.toFloat().coerceIn(0f, 1f) * 255).roundToInt())
                }
            }
        }
        require(size > 0 && rows == size * size * size && bytes.size() == 1 + 3 * rows)
        ctx.openFileOutput(name, 0).use { bytes.writeTo(it) }
        return name
    }
}

fun decodePhoto(source: ImageDecoder.Source, limit: Int = 5000): Bitmap =
    ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        val s = info.size
        val f =
            max(
                max(s.width, s.height).toDouble() / limit,
                sqrt(s.width.toDouble() * s.height / 18_000_000.0),
            )
        if (f > 1)
            decoder.setTargetSize(
                (s.width / f).toInt().coerceAtLeast(1),
                (s.height / f).toInt().coerceAtLeast(1),
            )
    }

fun renderPhoto(ctx: Context, bmp: Bitmap, g: Grade, aspect: Float = 0f): Bitmap {
    // A full-size still may contain many more pixels than the viewfinder.
    // Let queued screen work run first while this offscreen pass completes.
    Egl(background = true).use {
        val w = bmp.width
        val h = bmp.height
        val ow = if (aspect == 0f) w else min(w, (h * aspect).roundToInt())
        val oh = if (aspect == 0f) h else min(h, (w / aspect).roundToInt())
        val texture = texture()
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, bmp, 0)
        check(glGetError() == GL_NO_ERROR) { "Unsupported image size" }
        val f = Frame(ow, oh)
        val film = Film(ctx)
        f.target()
        film.draw(texture, w, h, g, sx = ow.toFloat() / w, sy = oh.toFloat() / h)
        val data = direct(ow * oh * 4)
        f.read(data)
        check(glGetError() == GL_NO_ERROR) { "Could not render photo" }
        return Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888).apply {
            copyPixelsFromBuffer(data)
        }
    }
}

fun Library.savePhoto(
    source: ImageDecoder.Source,
    g: Grade,
    dest: Destination,
    quality: Int,
    aspect: Float = 0f,
    timestamp: CaptureStamp? = null,
    aiColor: Boolean = false,
): Uri {
    val decoded = decodePhoto(source)
    // Without the enhancement the photo still saves with its film look.
    val improved =
        if (aiColor)
            runCatching { enhancePhoto(ctx, decoded, AiColor.forPhoto(ctx, decoded)) }.getOrNull()
        else null
    if (improved != null) decoded.recycle()
    val original = improved ?: decoded
    val processed =
        try {
            renderPhoto(ctx, original, g, aspect)
        } finally {
            original.recycle()
        }
    return try {
        timestamp?.printOn(processed)
        write(dest, "jpg") { check(processed.compress(Bitmap.CompressFormat.JPEG, quality, it)) }
    } finally {
        processed.recycle()
    }
}
