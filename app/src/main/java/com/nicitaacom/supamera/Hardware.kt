package com.nicitaacom.supamera

import android.graphics.*
import android.hardware.camera2.CameraCharacteristics as C
import android.media.*
import android.os.Build
import android.util.Size
import com.nicitaacom.supamera.photo.PhotoSize
import com.nicitaacom.supamera.photo.SensorLayout
import kotlin.math.*

enum class Codec(val title: String, val mime: String, val encoder: Int) {
    HEVC("H.265", "video/hevc", MediaRecorder.VideoEncoder.HEVC),
    AVC("H.264", "video/avc", MediaRecorder.VideoEncoder.H264),
    AV1("AV1", "video/av01", 7);

    private val caps by lazy {
        MediaCodecList(MediaCodecList.REGULAR_CODECS)
            .codecInfos
            .filter {
                it.isEncoder && it.isHardwareAccelerated && !it.isAlias && mime in it.supportedTypes
            }
            .mapNotNull { item ->
                val cap = item.getCapabilitiesForType(mime)
                if (MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface in cap.colorFormats)
                    cap.videoCapabilities
                else null
            }
    }

    fun supports(f: Format) =
        (this != AV1 || Build.VERSION.SDK_INT >= 34) &&
            caps.any { it.areSizeAndRateSupported(f.width, f.height, f.fps.toDouble()) }

    // Capture must obey the real-time limit. Offline encoding can take longer
    // than playback. SHARK 9 AVC and HEVC tests verified 240 samples per
    // second and moving intermediate positions at both 720p and 1080p.
    fun canExport(f: Format) =
        supports(f) ||
            (useRegularVideoSession &&
                (this == HEVC || this == AVC) &&
                (f.height == 720 || f.height == 1080) &&
                f.fps == 240 &&
                supports(f.copy(fps = 30)))

    fun limit(f: Format, rate: Int) =
        caps.firstOrNull { it.isSizeSupported(f.width, f.height) }?.bitrateRange?.clamp(rate)
            ?: rate

    val formats by lazy { HEIGHTS.flatMap { h -> RATES.map { Format(h, it) } }.filter(::canExport) }
}

data class Route(
    val plan: Plan,
    val codec: Codec,
    val inputCodec: Codec,
    val bitrate: Int,
    val resumesUs: List<Long> = emptyList(),
)

private val shark9 = Build.MODEL.equals("SHARK 9", true)

// Both 720p and 1080p constrained sessions on the SHARK 9 measured 30 fps in
// the file but only 7.6 fps in the preview. Keep normal camera requests and
// let the renderer create higher frame rates at the requested resolution.
val useRegularVideoSession = shark9

fun Settings.route(lens: Lens, noFast: Boolean = false): Route {
    val codecs = Codec.entries.filter { it.formats.isNotEmpty() }
    val requested = target()
    val candidates = codecs.find { it.title == codec }?.let { listOf(it) } ?: codecs
    val outs =
        candidates.flatMap { enc ->
            if (requested.fps in RATES) enc.formats
            else enc.formats + HEIGHTS.map { Format(it, requested.fps) }.filter(enc::canExport)
        }
    val sources =
        lens.sources.filter {
            (!it.fast || !(noFast || useRegularVideoSession)) &&
                (Codec.HEVC.supports(it) || Codec.AVC.supports(it))
        }
    val plan =
        choosePlan(
            sources.ifEmpty { listOf(Format(720, 30)) },
            outs.ifEmpty { listOf(Format(720, 30)) },
            requested,
            speed,
        )
    val enc =
        codecs.find { it.title == codec && it.canExport(plan.output) }
            ?: codecs.firstOrNull { it.canExport(plan.output) }
            ?: Codec.AVC
    val input = if (Codec.AVC.supports(plan.input)) Codec.AVC else Codec.HEVC
    return Route(plan, enc, input, enc.limit(plan.output, bitrate(plan.output, enc != Codec.AVC)))
}

class Lens(val id: String, val c: C) {
    private val map = c[C.SCALER_STREAM_CONFIGURATION_MAP]!!
    val front = c[C.LENS_FACING] == C.LENS_FACING_FRONT
    val angle = c[C.SENSOR_ORIENTATION] ?: 90
    val name =
        (if (front) "Front" else "Rear") +
            "  ·  ${c[C.LENS_INFO_AVAILABLE_FOCAL_LENGTHS]?.firstOrNull()?.let { "%.1f".format(it) } ?: "–"} mm  /  $id"
    val active = c[C.SENSOR_INFO_ACTIVE_ARRAY_SIZE]!!
    val zoom = c[C.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM] ?: 1f
    private val caps = c[C.REQUEST_AVAILABLE_CAPABILITIES] ?: intArrayOf()
    val manual = C.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in caps
    val useMeasuredExposureLock = shark9 && manual
    val sensitivity = c[C.SENSOR_INFO_SENSITIVITY_RANGE]
    val ev = c[C.CONTROL_AE_COMPENSATION_RANGE]
    val step = c[C.CONTROL_AE_COMPENSATION_STEP]?.toFloat()?.takeIf { it > 0 } ?: 1f
    val diopter = c[C.LENS_INFO_MINIMUM_FOCUS_DISTANCE] ?: 0f
    val flash = c[C.FLASH_INFO_AVAILABLE] == true
    val raw = C.REQUEST_AVAILABLE_CAPABILITIES_RAW in caps
    val canDisableEdges =
        C.EDGE_MODE_OFF in (c[C.EDGE_AVAILABLE_EDGE_MODES] ?: intArrayOf()) &&
            android.hardware.camera2.CaptureRequest.EDGE_MODE in c.availableCaptureRequestKeys
    val hdr = C.CONTROL_SCENE_MODE_HDR in (c[C.CONTROL_AVAILABLE_SCENE_MODES] ?: intArrayOf())
    val stab =
        C.CONTROL_VIDEO_STABILIZATION_MODE_ON in
            (c[C.CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES] ?: intArrayOf())
    val af = c[C.CONTROL_AF_AVAILABLE_MODES] ?: intArrayOf(0)
    val rates = c[C.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES]!!.toList()
    val jpeg =
        map.getOutputSizes(ImageFormat.JPEG)
            .filter { it.width <= 8192 && it.width.toLong() * it.height <= 26_000_000 }
            .maxByOrNull { it.width * it.height }
            ?: map.getOutputSizes(ImageFormat.JPEG).minBy { it.width }
    val dng =
        if (raw) map.getOutputSizes(ImageFormat.RAW_SENSOR)?.maxByOrNull { it.width * it.height }
        else null

    /**
     * Sensor data for merging. Phones may list RAW10 without promising full RAW support, so the
     * color of these pictures has to come from a normal photo.
     */
    val sensor =
        map.getOutputSizes(ImageFormat.RAW10)
            ?.maxByOrNull { it.width * it.height }
            ?.takeIf {
                c[C.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT] ==
                    C.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT_RGGB
            }
            ?.let {
                val black = c[C.SENSOR_BLACK_LEVEL_PATTERN]?.getOffsetForIndex(0, 0) ?: return@let null
                val white = c[C.SENSOR_INFO_WHITE_LEVEL] ?: return@let null
                SensorLayout(PhotoSize(it.width, it.height), black, white)
            }
    val sources = buildList {
        val supported = map.getOutputSizes(MediaRecorder::class.java).toList()
        HEIGHTS.forEach { h ->
            val size = Size(h * 16 / 9, h)
            if (size in supported) {
                val duration = map.getOutputMinFrameDuration(MediaRecorder::class.java, size)
                rates
                    .map { it.upper }
                    .distinct()
                    .filter { it in RATES && (duration <= 0 || it <= 1.02e9 / duration) }
                    .forEach { add(Format(h, it)) }
                if (
                    C.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO in caps &&
                        size in map.highSpeedVideoSizes
                ) {
                    map.getHighSpeedVideoFpsRangesFor(size)
                        .filter { it.lower == it.upper && it.upper in RATES }
                        .forEach { add(Format(h, it.upper, true)) }
                }
            }
        }
    }

    fun preview(video: Boolean): Size {
        val ratio = if (video) 16.0 / 9 else jpeg.width.toDouble() / jpeg.height
        return map.getOutputSizes(SurfaceTexture::class.java).minBy {
            abs(it.width.toDouble() / it.height - ratio) * 100000 + abs(it.width - 1280)
        }
    }

    // Only the repeating preview targets this surface. A full-size still has
    // its own exposure request and may legitimately take longer.
    private fun previewRate(video: Boolean): android.util.Range<Int>? {
        val duration = map.getOutputMinFrameDuration(SurfaceTexture::class.java, preview(video))
        val maxRate = if (duration > 0) 1.02e9 / duration else 60.0
        return rates
            .filter { it.upper <= maxRate && it.upper >= 24 }
            .maxWithOrNull(compareBy({ it.upper }, { it.lower }))
    }

    val photoRate by lazy { previewRate(false) }
    val videoRate by lazy { previewRate(true) }

    fun rotation(display: Int) = (angle + (if (front) display else -display) + 360) % 360

    fun crop(zoom: Float): Rect {
        val w = (active.width() / zoom.coerceIn(1f, this.zoom)).toInt() / 2
        val h = (active.height() / zoom.coerceIn(1f, this.zoom)).toInt() / 2
        return Rect(
            active.centerX() - w,
            active.centerY() - h,
            active.centerX() + w,
            active.centerY() + h,
        )
    }
}
