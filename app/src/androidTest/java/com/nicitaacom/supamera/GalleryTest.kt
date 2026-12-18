package com.nicitaacom.supamera

import android.app.Dialog
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.*
import android.graphics.drawable.BitmapDrawable
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.MediaStore
import android.test.InstrumentationTestCase
import android.view.InputDevice
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.Switch
import android.widget.TextView
import android.widget.VideoView
import java.io.File
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import kotlin.math.*
import kotlin.random.Random

@Suppress("DEPRECATION")
class GalleryTest : InstrumentationTestCase() {
    private val ctx
        get() = instrumentation.targetContext

    private fun report(s: String) =
        instrumentation.sendStatus(0, Bundle().apply { putString("report", s) })

    fun testEnhance() {
        val input = Bitmap.createBitmap(2173, 1579, Bitmap.Config.ARGB_8888)
        val rng = Random(489)
        val noise =
            IntArray(128 * 128) {
                val n = 60 + rng.nextInt(-16, 17)
                Color.rgb(n, n, n)
            }
        val row = IntArray(input.width)
        for (y in 0 until input.height) {
            for (x in row.indices) row[x] =
                when {
                    y >= 1450 -> if (x < 900) Color.RED else Color.BLUE
                    x >= 1700 -> if (x % 2 == 0) Color.WHITE else Color.BLACK
                    else -> noise[x % 128 + y % 128 * 128]
                }
            input.setPixels(row, 0, row.size, 0, y, row.size, 1)
        }
        val out = enhancePhoto(ctx, input)
        try {
            fun stats(b: Bitmap): Pair<Double, Double> {
                val values =
                    DoubleArray(128 * 128) {
                        Color.green(b.getPixel(128 + it % 128, 128 + it / 128)).toDouble()
                    }
                val mean = values.average()
                return mean to sqrt(values.sumOf { (it - mean).pow(2) } / values.size)
            }
            val (oldLevel, oldNoise) = stats(input)
            val (level, newNoise) = stats(out)
            report(
                "Shadows %.2f -> %.2f, noise %.2f -> %.2f"
                    .format(oldLevel, level, oldNoise, newNoise)
            )
            assertTrue(level > oldLevel + 8)
            assertTrue(newNoise < oldNoise * .8)
            for (i in -5..5) for (j in -5..5) {
                val pixel = out.getPixel(1024 + i, 768 + j)
                assertEquals(out.getPixel(128 + i, 128 + j), pixel)
                assertEquals(Color.red(pixel), Color.green(pixel))
                assertEquals(Color.green(pixel), Color.blue(pixel))
            }
            for (x in 1700 until input.width) assertEquals(
                input.getPixel(x, 768),
                out.getPixel(x, 768),
            )
            assertEquals(Color.RED, out.getPixel(899, out.height - 1))
            assertEquals(Color.BLUE, out.getPixel(900, out.height - 1))
            assertEquals(Color.BLUE, out.getPixel(out.width - 1, out.height - 1))
        } finally {
            out.recycle()
            input.recycle()
        }
    }

    fun testFullSize() {
        val input = Bitmap.createBitmap(3072, 4080, Bitmap.Config.ARGB_8888)
        input.eraseColor(Color.rgb(33, 50, 62))
        try {
            val start = SystemClock.elapsedRealtime()
            val out = enhancePhoto(ctx, input)
            report("3072 x 4080 neural filter in ${SystemClock.elapsedRealtime() - start} ms")
            assertEquals(input.width, out.width)
            assertEquals(input.height, out.height)
            assertEquals(out.getPixel(0, 0), out.getPixel(out.width - 1, out.height - 1))
            assertTrue(input.getPixel(0, 0) != out.getPixel(0, 0))
            out.recycle()
            assertTrue(
                runCatching { enhancePhoto(ctx, input) { true } }.exceptionOrNull()
                    is CancellationException
            )
        } finally {
            input.recycle()
        }
    }

    private fun removeTestRow(uri: Uri) {
        ctx.contentResolver.delete(
            uri,
            Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE) },
        )
    }

    private fun sampleImage(
        dest: Destination,
        size: Int = 512,
        color: Int = Color.rgb(40, 61, 73),
        height: Int = size,
    ): Uri {
        val bmp = Bitmap.createBitmap(size, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        return try {
            Library(ctx).write(dest, "jpg") {
                check(bmp.compress(Bitmap.CompressFormat.JPEG, 96, it))
            }
        } finally {
            bmp.recycle()
        }
    }

    fun testTrashAndRestore() {
        val library = Library(ctx)
        val dest =
            Destination(
                "gallery-test-" + System.nanoTime(),
                "DCIM/Supamera/Photos/Food/",
                "({n})",
                false,
            )
        val uri = sampleImage(dest)
        try {
            val item = library.items().single { it.uri == uri }
            fun data() = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val before = data()
            assertTrue(
                runCatching { library.setTrashed(item.copy(directory = null), true) }.isFailure
            )
            assertTrue(
                runCatching {
                        library.setTrashed(item.copy(directory = "DCIM/Supamera/Wrong/"), true)
                    }
                    .isFailure
            )
            library.setTrashed(item, true)
            assertFalse(library.items().any { it.uri == uri })
            val trashed = library.items(trash = true).single { it.uri == uri }
            assertEquals(item.title, trashed.title)
            assertTrue(trashed.expires > System.currentTimeMillis() / 1000)
            library.setTrashed(trashed, false)
            assertFalse(library.items(trash = true).any { it.uri == uri })
            assertEquals(item.title, library.items().single { it.uri == uri }.title)
            assertTrue(before.contentEquals(data()))
            report("Restored synthetic photo matches every byte")
        } finally {
            removeTestRow(uri)
        }
    }

    fun testTrashVideo() {
        val lib = Library(ctx)
        val file = File.createTempFile("gallery", ".mp4", ctx.cacheDir)
        try {
            syntheticClip(file)
            val dest =
                Destination(
                    "gallery-clip-" + System.nanoTime(),
                    "DCIM/Supamera/Videos/",
                    "({n})",
                    false,
                )
            val uri = lib.write(dest, "mp4") { out -> file.inputStream().use { it.copyTo(out) } }
            try {
                val item = lib.items().single { it.uri == uri }
                assertTrue(item.video)
                lib.setTrashed(item, true)
                lib.setTrashed(lib.items(trash = true).single { it.uri == uri }, false)
                assertTrue(
                    ctx.contentResolver
                        .openInputStream(uri)!!
                        .use { it.readBytes() }
                        .contentEquals(file.readBytes())
                )
            } finally {
                removeTestRow(uri)
            }
        } finally {
            file.delete()
        }
    }

    private fun ui(f: () -> Unit) = instrumentation.cameraUi(f)

    fun testPinchPhoto() = ui {
        val view = GalleryPhotoView(ctx)
        view.navigate = { _, _ -> fail("Pinching, panning or zooming changed photos") }
        val unit = ctx.dp(30)
        view.layout(0, 0, 12 * unit, 9 * unit)
        view.setImageBitmap(Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888))
        var time = SystemClock.uptimeMillis()
        var down = time
        val second = 1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT
        fun touch(action: Int, vararg xs: Float) {
            val fingers = Array(xs.size) {
                MotionEvent.PointerProperties().apply {
                    id = it
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
            val points = Array(xs.size) {
                MotionEvent.PointerCoords().apply {
                    x = xs[it] * unit
                    y = 4.5f * unit
                }
            }
            time += 16
            if (action == MotionEvent.ACTION_DOWN) down = time
            val event =
                MotionEvent.obtain(
                    down, time, action, xs.size, fingers, points,
                    0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0,
                )
            try {
                assertTrue(view.dispatchTouchEvent(event))
            } finally {
                event.recycle()
            }
        }
        fun bounds(left: Float, top: Float, width: Float) {
            val rect = RectF(view.drawable.bounds)
            view.imageMatrix.mapRect(rect)
            assertEquals(left * unit, rect.left, .1f)
            assertEquals(top * unit, rect.top, .1f)
            assertEquals(width * unit, rect.width(), .1f)
        }

        bounds(0f, 0f, 12f)
        touch(MotionEvent.ACTION_DOWN, 5f)
        touch(MotionEvent.ACTION_POINTER_DOWN or second, 5f, 9f)
        touch(MotionEvent.ACTION_MOVE, 3.5f, 9.5f)
        // The point at x = 7 moves to x = 6 while the span doubles.
        touch(MotionEvent.ACTION_MOVE, 2f, 10f)
        bounds(-8f, -4.5f, 24f)
        touch(MotionEvent.ACTION_POINTER_UP or second, 2f, 10f)
        touch(MotionEvent.ACTION_MOVE, 3f)
        bounds(-7f, -4.5f, 24f)
        touch(MotionEvent.ACTION_MOVE, 11f)
        touch(MotionEvent.ACTION_UP, 11f)
        bounds(0f, -4.5f, 24f)
        view.setImageBitmap(Bitmap.createBitmap(800, 600, Bitmap.Config.ARGB_8888))
        bounds(0f, -4.5f, 24f)

        touch(MotionEvent.ACTION_DOWN, 1f)
        touch(MotionEvent.ACTION_POINTER_DOWN or second, 1f, 11f)
        touch(MotionEvent.ACTION_MOVE, 2f, 10f)
        touch(MotionEvent.ACTION_MOVE, 4.5f, 7.5f)
        touch(MotionEvent.ACTION_POINTER_UP or second, 4.5f, 7.5f)
        touch(MotionEvent.ACTION_UP, 4.5f)
        bounds(0f, 0f, 12f)
        repeat(2) {
            touch(MotionEvent.ACTION_DOWN, 3f)
            touch(MotionEvent.ACTION_UP, 3f)
            time += 60
        }
        bounds(-3f, -4.5f, 24f)
        assertTrue(view.performClick())
        view.layout(0, 0, 12 * unit, 15 * unit)
        bounds(0f, 3f, 12f)
    }

    private fun await(what: String, condition: () -> Boolean) {
        val until = SystemClock.elapsedRealtime() + 7000
        while (SystemClock.elapsedRealtime() < until) {
            var ready = false
            ui { ready = condition() }
            if (ready) return
            Thread.sleep(35)
        }
        fail("Timed out waiting for $what")
    }

    private fun Dialog.control(name: String): View? {
        val matches = arrayListOf<View>()
        window!!
            .decorView
            .findViewsWithText(matches, name, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        return matches.singleOrNull { it.contentDescription == name }
    }

    private var down = 0L

    private fun View.touch(action: Int, x: Float) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) down = now
        val event = MotionEvent.obtain(down, now, action, x * width, height / 2f, 0)
        try {
            assertTrue(dispatchTouchEvent(event))
        } finally {
            event.recycle()
        }
    }

    private fun View.tap(x: Float) {
        touch(MotionEvent.ACTION_DOWN, x)
        touch(MotionEvent.ACTION_UP, x)
    }

    fun testSameEdgeAcrossPhotoShapes() {
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, LayoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as LayoutActivity
        val files = mutableListOf<File>()
        fun photo(w: Int, h: Int, rotate: Boolean = false): Item {
            val file = File.createTempFile("orientation-", ".jpg", ctx.cacheDir)
            files.add(file)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(Color.BLUE)
            file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it)) }
            bitmap.recycle()
            if (rotate) {
                ExifInterface(file).apply {
                    setAttribute(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_ROTATE_90.toString(),
                    )
                    saveAttributes()
                }
            }
            return Item(Uri.fromFile(file), file.name, false, 0)
        }
        val landscape = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        val portrait = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        try {
            val tall = photo(600, 800)
            val wide = photo(800, 600)
            val rotated = photo(800, 600, rotate = true)
            val square = photo(600, 600)
            val photos = listOf(tall, wide, rotated, square)
            fun expect(item: Item) {
                await("loaded ${item.title}") {
                    val view =
                        a.viewer?.control(item.title) as? GalleryPhotoView ?: return@await false
                    val drawable = view.drawable as? BitmapDrawable ?: return@await false
                    if (drawable.bitmap == null || !view.isLaidOut || view.isLayoutRequested)
                        return@await false
                    assertEquals(ActivityInfo.SCREEN_ORIENTATION_LOCKED, a.requestedOrientation)
                    val bounds = RectF(drawable.bounds)
                    view.imageMatrix.mapRect(bounds)
                    if (item == tall || item == rotated) {
                        assertTrue(bounds.height() > bounds.width())
                        if (view.height > view.width)
                            assertEquals(view.width.toFloat(), bounds.width(), 1f)
                    }
                    true
                }
            }
            for (orientation in listOf(portrait, landscape)) {
                ui { a.requestedOrientation = orientation }
                await("starting orientation") {
                    a.window.decorView.run {
                        width > 0 && height > 0 && (width > height) == (orientation == landscape)
                    }
                }
                ui { a.showMedia(tall, gallery = photos) }
                expect(tall)
                // Reuse the same window coordinates even if the next photo has a different shape.
                val edge = IntArray(2)
                var angle = 0
                ui {
                    val view = a.viewer!!.control(tall.title)!!
                    view.getLocationInWindow(edge)
                    edge[0] += view.width - a.dp(16)
                    edge[1] += view.height / 2
                    angle = a.displayDegrees
                }
                for (next in photos.drop(1)) {
                    ui {
                        val now = SystemClock.uptimeMillis()
                        for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
                            val e = MotionEvent.obtain(
                                now, now, action, edge[0].toFloat(), edge[1].toFloat(), 0,
                            )
                            try {
                                assertTrue(a.viewer!!.dispatchTouchEvent(e))
                            } finally {
                                e.recycle()
                            }
                        }
                    }
                    expect(next)
                    ui { assertEquals(angle, a.displayDegrees) }
                }
                ui { a.viewer!!.dismiss() }
                await("restored orientation") {
                    a.viewer == null && a.requestedOrientation == orientation
                }
            }
            ui {
                a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                a.showMedia(tall)
            }
            expect(tall)
            ui { a.viewer!!.dismiss() }
            await("camera rotation restored") {
                a.viewer == null &&
                    a.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
            }
        } finally {
            ui {
                a.viewer?.dismiss()
                a.finish()
            }
            files.forEach { it.delete() }
        }
    }

    private fun Sheet.emptyMessage(): TextView? {
        val matches = arrayListOf<View>()
        body.findViewsWithText(matches, "No images or videos", View.FIND_VIEWS_WITH_TEXT)
        return matches.singleOrNull() as? TextView
    }

    fun testEmptyGallery() {
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, LayoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as LayoutActivity
        lateinit var gallery: Sheet
        try {
            ui {
                gallery = a.sheet("Gallery")
                a.galleryGrid(gallery, false, loadItems = { emptyList() })
                gallery.open()
            }
            await("empty gallery") { gallery.emptyMessage()?.width?.let { it > 0 } == true }
            ui {
                val message = gallery.emptyMessage()!!
                val parent = message.parent as android.view.ViewGroup
                val illustration = parent.getChildAt(0) as ImageView
                assertTrue(illustration.isShown && illustration.bottom < message.top)
                assertNotNull(illustration.drawable)
                val image = Bitmap.createBitmap(parent.width, parent.height, Bitmap.Config.ARGB_8888)
                image.eraseColor(PANEL)
                parent.draw(Canvas(image))
                File(ctx.cacheDir, "layout-empty-gallery.png").outputStream().use {
                    image.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
                image.recycle()
            }
        } finally {
            ui {
                gallery.dismiss()
                a.finish()
            }
        }
    }

    fun testPhotoNavigation() {
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, LayoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as LayoutActivity
        val photos = mutableListOf<Item>()
        try {
            repeat(3) { i ->
                val name = "browse-$i-" + System.nanoTime()
                val dest = Destination(name, "DCIM/Supamera/Photos/", "({n})", false)
                val color = listOf(Color.RED, Color.GREEN, Color.BLUE)[i]
                photos.add(Item(sampleImage(dest, 200 + i, color), name, false, 0, dest.directory))
            }
            val clip = Item(Uri.EMPTY, "clip", true, 0)
            ui {
                a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                a.showMedia(photos[1], gallery = listOf(photos[0], clip, photos[1], photos[2]))
            }
            lateinit var pages: FrameLayout
            lateinit var view: GalleryPhotoView
            fun expect(index: Int) {
                await("photo $index") {
                    view = a.viewer?.control(photos[index].title) as? GalleryPhotoView
                        ?: return@await false
                    pages = view.parent as FrameLayout
                    val bitmap = (view.drawable as? BitmapDrawable)?.bitmap
                    view.isShown && view.height > view.width && view.width > 0 &&
                        view.scrollX == 0 && bitmap?.width == 200 + index
                }
            }
            expect(1)
            // Hold a short drag. The neighboring photo should already be visible.
            ui {
                pages.touch(MotionEvent.ACTION_DOWN, .5f)
                pages.touch(MotionEvent.ACTION_MOVE, .58f)
                assertEquals(-.08f * pages.width, view.scrollX.toFloat(), 1f)
            }
            await("neighbor while dragging") {
                val row = Bitmap.createBitmap(pages.width, 1, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(row)
                canvas.translate(0f, -pages.height / 2f)
                pages.draw(canvas)
                Color.blue(row.getPixel(pages.width / 25, 0)) > 200 &&
                    Color.green(row.getPixel(pages.width / 2, 0)) > 200
            }
            ui { pages.touch(MotionEvent.ACTION_UP, .58f) }
            expect(1)
            ui {
                pages.touch(MotionEvent.ACTION_DOWN, .5f)
                pages.touch(MotionEvent.ACTION_MOVE, .4f)
                pages.touch(MotionEvent.ACTION_CANCEL, .4f)
            }
            expect(1)
            ui {
                pages.touch(MotionEvent.ACTION_DOWN, .25f)
                pages.touch(MotionEvent.ACTION_MOVE, .35f)
                assertEquals(-.1f * pages.width, view.scrollX.toFloat(), 1f)
                pages.touch(MotionEvent.ACTION_MOVE, .55f)
            }
            // A long drag completes before ACTION_UP and cannot skip a second photo.
            expect(2)
            ui {
                pages.touch(MotionEvent.ACTION_UP, .8f)
                pages.tap(.95f) // Already at the end.
                pages.tap(.05f)
                pages.tap(.05f)
                assertEquals(0, view.scrollX)
            }
            expect(0)
            ui {
                pages.tap(.05f)
                pages.touch(MotionEvent.ACTION_DOWN, .25f)
                pages.touch(MotionEvent.ACTION_MOVE, .75f)
                assertTrue(view.scrollX > 0)
            }
            expect(1)
            ui {
                pages.touch(MotionEvent.ACTION_MOVE, .95f)
                pages.touch(MotionEvent.ACTION_UP, .95f)
                assertEquals(photos[1].title, view.contentDescription)
                pages.touch(MotionEvent.ACTION_DOWN, .75f)
                pages.touch(MotionEvent.ACTION_MOVE, .65f)
                assertEquals(.1f * pages.width, view.scrollX.toFloat(), 1f)
                pages.touch(MotionEvent.ACTION_MOVE, .25f)
                assertTrue(view.scrollX < 0)
                pages.touch(MotionEvent.ACTION_UP, .25f)
                pages.tap(.95f)
                assertEquals(0, view.scrollX)
            }
            expect(1)
        } finally {
            ui {
                a.viewer?.dismiss()
                a.finish()
            }
            photos.forEach { removeTestRow(it.uri) }
        }
    }

    fun testResumeAfterViewer() {
        val dest =
            Destination("viewer-" + System.nanoTime(), "DCIM/Supamera/Photos/", "({n})", false)
        val uri = sampleImage(dest)
        val item = Library(ctx).items().single { it.uri == uri }
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, PerformanceFixture::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as PerformanceFixture
        val samples = mutableListOf<Long>()
        try {
            assertEquals("ready", a.events.poll(8, TimeUnit.SECONDS))
            ui {
                val old = a.finder.surfaceTextureListener!!
                a.finder.surfaceTextureListener =
                    object : TextureView.SurfaceTextureListener by old {
                        override fun onSurfaceTextureUpdated(s: SurfaceTexture) {
                            samples.add(SystemClock.elapsedRealtime())
                            old.onSurfaceTextureUpdated(s)
                        }
                    }
            }
            await("preview") { samples.size >= 10 }
            ui { a.showMedia(item) }
            await("enhance available") { a.viewer?.control("AI Enhance")?.isEnabled == true }
            ui { a.viewer!!.control("AI Enhance")!!.performClick() }
            await("AI comparison") { a.viewer?.control("Enhanced photo") != null }
            Thread.sleep(250)
            ui { samples.clear() }
            Thread.sleep(400)
            ui {
                assertTrue("Rendering behind viewer", samples.isEmpty())
                a.viewer!!.dismiss()
            }
            await("restored preview") { samples.size >= 10 }
            Thread.sleep(400)
            val start = SystemClock.elapsedRealtime()
            Thread.sleep(2000)
            ui {
                val frames = samples.filter { it in start until start + 2000 }
                val hz = a.display!!.refreshRate
                val gap = frames.zipWithNext { x, y -> y - x }.maxOrNull() ?: 2000L
                report(
                    "After AI Enhance: ${frames.size/2f} updates/s at $hz Hz, largest gap $gap ms"
                )
                assertTrue("Viewfinder stalled", gap < 100)
                assertTrue("Viewfinder rate dropped", frames.size >= min(90f, hz) * 1.6f)
            }
        } finally {
            ui {
                a.viewer?.dismiss()
                a.finish()
            }
            removeTestRow(uri)
        }
    }

    fun testKeepBrowsingAfterTrash() {
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, LayoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as LayoutActivity
        val library = Library(ctx)
        val created = mutableListOf<Uri>()
        val clip = File.createTempFile("browse", ".mp4", ctx.cacheDir)
        val previousSkip = a.prefs.skipDeleteConfirmation
        lateinit var gallery: Sheet
        ui { gallery = a.sheet("Gallery") }
        try {
            syntheticClip(clip)
            repeat(6) { i ->
                val dest =
                    Destination("browse-$i-" + System.nanoTime(), "DCIM/Supamera/", "({n})", false)
                created +=
                    if (i % 2 == 0) sampleImage(dest, 200 + i, height = 300)
                    else library.write(dest, "mp4") { out ->
                        clip.inputStream().use { it.copyTo(out) }
                    }
            }
            fun remaining(): List<Item> {
                val byUri = library.items().associateBy { it.uri }
                return created.mapNotNull { byUri[it] }
            }
            val initial = remaining()
            lateinit var grid: GridView
            ui {
                a.prefs.skipDeleteConfirmation = true
                a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                a.galleryGrid(gallery, false, loadItems = ::remaining)
                grid = gallery.body.getChildAt(0) as GridView
                gallery.open()
            }
            await("mixed grid") { grid.childCount >= 3 }
            ui { grid.performItemClick(grid.getChildAt(1), 1, 1L) }
            val viewer = checkNotNull(a.viewer)
            // Start with a clip between photos. Skip clips until all photos are gone.
            for (i in listOf(1, 2, 4, 0, 3, 5)) {
                await("item $i") {
                    if (a.viewer !== viewer || viewer.control("Delete")?.isEnabled != true)
                        return@await false
                    when (val media = viewer.control(initial[i].title)) {
                        is GalleryPhotoView ->
                            (media.drawable as BitmapDrawable).bitmap.width == 200 + i
                        is VideoView -> media.duration > 0
                        else -> false
                    }
                }
                ui {
                    val expected =
                        if (initial[i].video) ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                        else ActivityInfo.SCREEN_ORIENTATION_LOCKED
                    assertEquals(expected, a.requestedOrientation)
                    assertTrue(viewer.control("Close")!!.isEnabled)
                    assertTrue(viewer.control("Delete")!!.performClick())
                }
            }
            await("last item removed") {
                a.viewer == null && grid.count == 0 && gallery.emptyMessage()?.isShown == true
            }
            assertTrue(library.items(trash = true).map { it.uri }.containsAll(created))
            report("Same viewer through next photo, previous photo and videos, then empty gallery")
        } finally {
            ui {
                a.prefs.skipDeleteConfirmation = previousSkip
                a.viewer?.dismiss()
                gallery.dismiss()
                a.finish()
            }
            created.forEach { removeTestRow(it) }
            clip.delete()
        }
    }

    fun testGalleryActions() {
        val lib = Library(ctx)
        val a =
            instrumentation.startActivitySync(
                Intent(ctx, LayoutActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            ) as LayoutActivity
        val panel =
            MainActivity::class.java.getDeclaredField("panelNow").apply { isAccessible = true }
        fun sheet() = panel.get(a) as Sheet
        fun skipConfirmation(enabled: Boolean) {
            a.settingsMenu()
            val settings = sheet()
            val toggle = settings.control("Skip delete confirmation") as Switch
            assertEquals(Settings(ctx).skipDeleteConfirmation, toggle.isChecked)
            if (toggle.isChecked != enabled) toggle.performClick()
            assertEquals(enabled, toggle.isChecked)
            assertEquals(enabled, Settings(ctx).skipDeleteConfirmation)
            settings.dismiss()
        }
        fun grid(d: Sheet) =
            (0 until d.body.childCount)
                .map { d.body.getChildAt(it) }
                .filterIsInstance<GridView>()
                .single()
        fun index(grid: GridView, uri: Uri) =
            (0 until grid.count).firstOrNull { (grid.getItemAtPosition(it) as Item).uri == uri }
        fun open(grid: GridView, uri: Uri) {
            await("grid") { index(grid, uri) != null && grid.isShown && grid.childCount > 0 }
            ui {
                val pos = index(grid, uri)!!
                grid.performItemClick(
                    grid.getChildAt(pos - grid.firstVisiblePosition),
                    pos,
                    pos.toLong(),
                )
            }
        }
        fun click(name: String, d: Dialog? = null) {
            await(name) {
                (d ?: a.viewer)?.control(name)?.run {
                    isEnabled && isShown && width > 0 && height > 0
                } == true
            }
            ui { check((d ?: a.viewer)!!.control(name)!!.performClick()) }
        }
        fun confirm(action: String) {
            click("Delete")
            val dialog = sheet()
            await("Trash buttons") {
                val cancel = dialog.control("Cancel")!!
                val move = dialog.control("Move to Trash")!!
                if (cancel.width == 0 || move.width == 0) return@await false
                assertSame(cancel.parent, move.parent)
                assertEquals(cancel.top, move.top)
                assertEquals(cancel.bottom, move.bottom)
                assertTrue(cancel.right < move.left)
                assertTrue(move.height >= a.dp(48))
                true
            }
            click(action, dialog)
        }
        val dest =
            Destination(
                "gallery-actions-" + System.nanoTime(),
                "DCIM/Supamera/Photos/Food/",
                "({n})",
                false,
            )
        val uri = sampleImage(dest, 2112)
        val created = mutableSetOf(uri)
        val previousSkip = a.prefs.skipDeleteConfirmation
        lateinit var gallery: Sheet
        lateinit var photos: GridView
        try {
            fun data() = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            val before = data()
            ui {
                a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                skipConfirmation(true)
                skipConfirmation(false)
                a.gallery()
                gallery = sheet()
                photos = grid(gallery)
            }
            open(photos, uri)
            click("AI Enhance")
            click("Cancel enhancement")
            click("AI Enhance")
            click("Original")
            ui {
                val d = a.viewer!!
                assertFalse(d.control("Save copy")!!.isEnabled)
                assertTrue(d.control("Original")!!.isSelected)
                assertNotNull(d.control("Original photo"))
                a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            }
            await("landscape") { a.viewer!!.window!!.decorView.run { width > height } }
            click("Enhanced")
            ui {
                val d = a.viewer!!
                val image = d.control("Enhanced photo") as ImageView
                val bmp = (image.drawable as BitmapDrawable).bitmap
                assertTrue(Color.green(bmp.getPixel(300, 300)) > 68)
                assertTrue(image.height > a.dp(60))
                assertTrue(d.control("Save copy")!!.isEnabled)
            }
            click("Save copy")
            await("enhanced copy") {
                a.viewer == null &&
                    (0 until photos.count).any {
                        (photos.getItemAtPosition(it) as Item).title ==
                            dest.base + " - Enhanced.jpg"
                    }
            }
            val copy = lib.items().single { it.title == dest.base + " - Enhanced.jpg" }
            created.add(copy.uri)
            assertEquals(dest.directory, copy.directory)
            assertTrue(before.contentEquals(data()))
            val output = decodePhoto(ImageDecoder.createSource(ctx.contentResolver, copy.uri))
            assertEquals(2112, output.width)
            assertTrue(Color.green(output.getPixel(400, 400)) > 68)
            output.recycle()
            report("Enhanced copy saved at source size next to unchanged original")
            // Navigate from the original to the newer copy before deleting it.
            open(photos, uri)
            val original = lib.items().single { it.uri == uri }
            await("original") { a.viewer?.control(original.title)?.isShown == true }
            ui { a.viewer!!.control(original.title)!!.tap(.05f) }
            await("copy") { a.viewer?.control(copy.title)?.isShown == true }
            confirm("Cancel")
            assertTrue(lib.items().any { it.uri == copy.uri })
            ui { a.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            await("portrait") { a.viewer!!.window!!.decorView.run { height > width } }
            confirm("Move to Trash")
            await("next photo after confirmation") {
                a.viewer?.control(original.title)?.isShown == true && index(photos, copy.uri) == null
            }
            assertTrue(lib.items(trash = true).any { it.uri == copy.uri })
            click("Close")
            click("Trash", gallery)
            lateinit var bin: Sheet
            lateinit var trashed: GridView
            ui {
                bin = sheet()
                trashed = grid(bin)
            }
            open(trashed, copy.uri)
            click("Restore")
            await("restored grids") {
                a.viewer == null &&
                    index(trashed, copy.uri) == null &&
                    index(photos, copy.uri) != null
            }
            ui {
                bin.dismiss()
                gallery.dismiss()
                skipConfirmation(true)
                a.gallery()
                gallery = sheet()
                photos = grid(gallery)
            }
            open(photos, copy.uri)
            click("Delete")
            await("next photo without confirmation") {
                a.viewer?.control(original.title)?.isShown == true && index(photos, copy.uri) == null
            }
            click("Close")
            await("viewer closed") { a.viewer == null }
            assertSame(gallery, sheet())
            assertTrue(lib.items(trash = true).any { it.uri == copy.uri })
            assertTrue(before.contentEquals(data()))
            ui {
                gallery.dismiss()
                a.showMedia(Item(uri, "Import", false, 0))
            }
            await("import viewer") { a.viewer?.control("AI Enhance")?.isEnabled == true }
            ui {
                assertNull(a.viewer!!.control("Delete"))
                assertNotNull(a.viewer!!.control("Edit copy"))
            }
            report("Checked both confirmation settings, Cancel, Trash, Restore and read-only import")
        } finally {
            ui {
                a.prefs.skipDeleteConfirmation = previousSkip
                a.viewer?.dismiss()
                (panel.get(a) as? Dialog)?.dismiss()
                runCatching { gallery.dismiss() }
                a.finish()
            }
            for (trash in listOf(false, true)) lib.items(trash = trash)
                .filter { it.title == dest.base + " - Enhanced.jpg" }
                .forEach { created.add(it.uri) }
            created.forEach { removeTestRow(it) }
        }
    }
}
