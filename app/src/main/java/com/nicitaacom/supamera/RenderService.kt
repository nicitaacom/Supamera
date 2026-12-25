package com.nicitaacom.supamera

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.os.*
import java.io.File
import java.time.ZoneId
import java.util.concurrent.Executors
import org.json.JSONArray

private fun CaptureStamp.pack() =
    JSONArray(
        listOf(
            style.pack(),
            startMs,
            zone.id,
            JSONArray(jumps.map { JSONArray(listOf(it.atMs, it.skippedMs)) }),
        )
    )

private fun JSONArray.captureStamp() =
    CaptureStamp(
        getJSONArray(0).stampStyle(),
        getLong(1),
        ZoneId.of(getString(2)),
        getJSONArray(3).let { steps ->
            List(steps.length()) {
                val pair = steps.getJSONArray(it)
                ClockJump(pair.getLong(0), pair.getLong(1))
            }
        },
    )

data class RenderTask(
    val source: File,
    val job: Export,
    val where: Destination,
    val rowId: Long = 0L,
) {
    val record
        get() = File(source.path + ".job")

    fun persist() {
        val g = job.grade
        val data =
            JSONArray(
                listOf(
                    job.format.height,
                    job.format.fps,
                    job.codec.name,
                    job.bitrate,
                    g.look.pack(),
                    g.smart,
                    g.low,
                    g.sharpen.toDouble(),
                    job.stability,
                    job.startUs,
                    job.endUs,
                    job.aspect.toDouble(),
                    where.base,
                    where.directory,
                    where.style,
                    where.prefix,
                    rowId,
                    JSONArray(job.resumesUs),
                    job.inputFps,
                    job.timestamp?.pack(),
                    g.denoise,
                    job.aiColor,
                )
            )
        val temp = File(source.path + ".tmp")
        temp.writeText(data.toString())
        check(temp.renameTo(record))
    }

    companion object {
        fun read(f: File): RenderTask {
            val a = JSONArray(f.readText())
            val grade =
                Grade(
                    a.getJSONArray(4).look(),
                    a.getBoolean(5),
                    a.getBoolean(6),
                    sharpen = a.getDouble(7).toFloat(),
                    denoise = a.optInt(20, 0),
                )
            val job =
                Export(
                    Format(a.getInt(0), a.getInt(1)),
                    Codec.valueOf(a.getString(2)),
                    a.getInt(3),
                    grade,
                    a.getInt(8),
                    a.getLong(9),
                    a.getLong(10),
                    a.getDouble(11).toFloat(),
                    a.optJSONArray(17)
                        ?.let { arr -> List(arr.length()) { arr.getLong(it) } }
                        .orEmpty(),
                    a.optInt(18, 30),
                    a.optJSONArray(19)?.captureStamp(),
                    a.optBoolean(21, false),
                )
            return RenderTask(
                File(f.path.removeSuffix(".job")),
                job,
                Destination(a.getString(12), a.getString(13), a.getString(14), a.getBoolean(15)),
                a.optLong(16, 0L),
            )
        }
    }
}

class RenderService : Service() {
    companion object {
        private const val CHANNEL = "render"
        private const val RECORD = "render_record"
        private val main = Handler(Looper.getMainLooper())
        @Volatile var message = ""
        @Volatile var busy = false
        @Volatile var capturing = false
        internal val pacing = ExportPacing()
        var notifyUi: ((String, Boolean) -> Unit)? = null

        fun pending(c: Context) = records(c.filesDir)

        // A new take should never restart a failed export ahead of it. Explicit
        // retry, startup recovery and service redelivery still drain the queue.
        internal fun records(directory: File, requested: String? = null): List<File> {
            if (requested == null)
                return directory
                    .listFiles { f -> f.name.endsWith(".mp4.job") }
                    .orEmpty()
                    .sortedBy { it.lastModified() }
            if (!requested.endsWith(".mp4.job") || File(requested).name != requested)
                return emptyList()
            val file = File(directory, requested)
            return if (file.isFile) listOf(file) else emptyList()
        }

        fun enqueue(ctx: Context, task: RenderTask? = null) {
            task?.persist()
            val start = Intent(ctx, RenderService::class.java)
            if (task != null) start.putExtra(RECORD, task.record.name)
            ctx.startForegroundService(start)
        }
    }

    private val worker = Executors.newSingleThreadExecutor()
    private val queued = mutableSetOf<String>()
    private var latest = 0

    private fun notification(text: String): Notification {
        val intent =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE,
            )
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setContentTitle("Supamera")
            .setContentText(text)
            .setContentIntent(intent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(CHANNEL, "Video rendering", NotificationManager.IMPORTANCE_LOW)
            )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        latest = startId
        busy = true
        val type =
            if (Build.VERSION.SDK_INT >= 35) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROCESSING
            else ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        if (queued.isEmpty()) {
            message = "Preparing video"
            startForeground(97, notification(message), type)
        }
        val requested =
            if (flags and START_FLAG_REDELIVERY != 0) null else intent?.getStringExtra(RECORD)
        for (f in records(filesDir, requested)) {
            if (!queued.add(f.path)) continue
            worker.execute {
                try {
                    val task = RenderTask.read(f)
                    val output = task.job.format
                    var last = 0L
                    while (capturing) Thread.sleep(60)
                    val result =
                        Library(this).saveVideo(task) { percent ->
                            val now = SystemClock.elapsedRealtime()
                            if (now - last > 600) {
                                last = now
                                val text =
                                    "Rendering ${output.height}p · ${output.fps} fps    $percent%"
                                update(text)
                                startForeground(97, notification(text), type)
                            }
                        }
                    task.source.delete()
                    f.delete()
                    update("Video saved · ${"%.1f".format(result.rate)} fps", true)
                } catch (e: Exception) {
                    update("Render paused · open Gallery to retry", true)
                } finally {
                    main.post {
                        queued.remove(f.path)
                        if (queued.isEmpty()) finish()
                    }
                }
            }
        }
        if (queued.isEmpty()) finish()
        return START_REDELIVER_INTENT
    }

    private fun update(text: String, done: Boolean = false) {
        message = text
        main.post { notifyUi?.invoke(text, done) }
    }

    private fun finish() {
        busy = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelfResult(latest)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        worker.shutdownNow()
        stopSelf()
    }

    override fun onDestroy() {
        worker.shutdown()
        busy = false
        super.onDestroy()
    }
}
