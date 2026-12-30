// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCharacteristics.*
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.DynamicRangeProfiles
import android.media.MediaRecorder
import android.os.Build
import android.util.Range
import android.util.Size
import io.github.joynix28.camera.core.Lens
import io.github.joynix28.camera.core.Lenses
import io.github.joynix28.camera.core.Ratio
import io.github.joynix28.camera.core.Step
import io.github.joynix28.camera.core.Targets
import kotlin.math.abs

/** One camera and what it can do. */
class Cam(val id: String, val c: CameraCharacteristics, val listed: Boolean, private val cm: CameraManager) {
    val front = c[LENS_FACING] == CameraMetadata.LENS_FACING_FRONT
    val back = c[LENS_FACING] == CameraMetadata.LENS_FACING_BACK
    val turn = c[SENSOR_ORIENTATION] ?: 90
    val abilities = c[REQUEST_AVAILABLE_CAPABILITIES]?.toSet().orEmpty()
    val level = c[INFO_SUPPORTED_HARDWARE_LEVEL] ?: 0
    val streams = c[SCALER_STREAM_CONFIGURATION_MAP]
    val array: Rect = c[SENSOR_INFO_ACTIVE_ARRAY_SIZE] ?: Rect(0, 0, 4000, 3000)
    val focal = c[LENS_INFO_AVAILABLE_FOCAL_LENGTHS]?.firstOrNull() ?: 0f
    val aperture = c[LENS_INFO_AVAILABLE_APERTURES]?.firstOrNull() ?: 1.8f
    val times: Range<Long>? = c[SENSOR_INFO_EXPOSURE_TIME_RANGE]
    val isos: Range<Int>? = c[SENSOR_INFO_SENSITIVITY_RANGE]
    val nearest = c[LENS_INFO_MINIMUM_FOCUS_DISTANCE] ?: 0f
    val evs: Range<Int> = c[CONTROL_AE_COMPENSATION_RANGE] ?: Range(0, 0)
    val evStep = c[CONTROL_AE_COMPENSATION_STEP]?.toFloat() ?: .33f
    val hasFlash = c[FLASH_INFO_AVAILABLE] == true
    val physical: Set<String> = c.physicalCameraIds
    val manual = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR in abilities && times != null && isos != null
    val raw = CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_RAW in abilities && streams?.getOutputSizes(ImageFormat.RAW_SENSOR)?.isNotEmpty() == true
    val usable = streams != null && (front || back) && CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE in abilities && streams.getOutputSizes(ImageFormat.JPEG)?.isNotEmpty() == true
    val zoom: Range<Float> = (if (Build.VERSION.SDK_INT >= 30) c[CONTROL_ZOOM_RATIO_RANGE] else null) ?: Range(1f, (c[SCALER_AVAILABLE_MAX_DIGITAL_ZOOM] ?: 1f).coerceAtLeast(1f))
    val keys by lazy { c.availableCaptureRequestKeys.map { it.name }.toSet() }
    val sessionKeys by lazy { c.availableSessionKeys.orEmpty().map { it.name }.toSet() }

    val mm: Float get() { val s = c[SENSOR_INFO_PHYSICAL_SIZE] ?: return 0f; val p = c[SENSOR_INFO_PIXEL_ARRAY_SIZE] ?: return 0f; return Lenses.equivalent(focal, s.width * array.width() / p.width, s.height * array.height() / p.height) }

    /** Fields of view of an upright picture of this shape, in radians: across, then up and down. */
    fun fov(long: Int, short: Int): Pair<Float, Float> {
        val s = c[SENSOR_INFO_PHYSICAL_SIZE]; val p = c[SENSOR_INFO_PIXEL_ARRAY_SIZE]; if (s == null || p == null || focal <= 0) return 0.99f to 1.25f
        var w = s.width * array.width() / p.width; var h = s.height * array.height() / p.height
        if (w * short > h * long) w = h * long / short else h = w * short / long // the picture is cut in the sensor
        return Targets.fov(h, focal) to Targets.fov(w, focal)
    }

    val lens: Lens get() = Lens(id, mm, zoom.lower, zoom.upper, physical.mapNotNull { p -> runCatching { Cam(p, cm.getCameraCharacteristics(p), false, cm).mm }.getOrNull() }, listed)

    private fun fits(s: Size, r: Ratio) = abs(s.width.toFloat() / s.height - r.w.toFloat() / r.h) < .02f

    /** The largest picture of that shape. @param most points, 0 for no limit */
    fun still(format: Int, r: Ratio, most: Long = 0): Size? {
        val shape = if (r == Ratio.R11) Ratio.R43 else r // a square is cut out afterwards
        val all = (streams?.getOutputSizes(format)?.toList().orEmpty() + (if (most == 0L) streams?.getHighResolutionOutputSizes(format)?.toList().orEmpty() else emptyList())).filter { most == 0L || it.width.toLong() * it.height <= most }
        return all.filter { fits(it, shape) }.maxByOrNull { it.width.toLong() * it.height } ?: all.maxByOrNull { it.width.toLong() * it.height }
    }

    /** The whole sensor, when the driver gives it. True: the sensor must be told to change its way of reading. */
    fun whole(format: Int): Pair<Size, Boolean>? {
        val normal = streams?.getOutputSizes(format)?.maxOfOrNull { it.width.toLong() * it.height } ?: 0
        val far = if (Build.VERSION.SDK_INT >= 31) c[SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION]?.let { m -> (m.getOutputSizes(format)?.toList().orEmpty() + m.getHighResolutionOutputSizes(format)?.toList().orEmpty()) }?.maxByOrNull { it.width.toLong() * it.height } else null
        val high = still(format, Ratio.R43, 0)
        return if (far != null && far.width.toLong() * far.height > maxOf(normal, USUAL)) far to true else high?.takeIf { it.width.toLong() * it.height > USUAL }?.let { it to false }
    }

    fun preview(r: Ratio, most: Int = 1920): Size {
        val shape = if (r == Ratio.R11) Ratio.R43 else r; val all = streams?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty()
        return all.filter { fits(it, shape) && it.width <= most && it.height <= 1440 }.maxByOrNull { it.width * it.height } ?: all.filter { it.width <= 1920 }.maxByOrNull { it.width * it.height } ?: Size(1280, 720)
    }

    fun small(r: Ratio, most: Int): Size {
        val shape = if (r == Ratio.R11) Ratio.R43 else r; val all = streams?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
        return all.filter { fits(it, shape) && it.width in 480..most }.maxByOrNull { it.width } ?: all.filter { it.width in 480..most }.maxByOrNull { it.width } ?: Size(640, 480)
    }

    /** @param way how it is asked for, when the phone does not announce it: see [io.github.joynix28.camera.hunt.Hunt] */
    data class FilmSize(val w: Int, val h: Int, val fps: Int, val way: io.github.joynix28.camera.hunt.Way? = null) { /** All that the sensor sees, to be framed afterwards. */ val open get() = w * 3 == h * 4 }

    val rates: List<Range<Int>> = c[CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES]?.toList().orEmpty()

    /** What it films in one go, sizes from the largest. */
    val films: List<FilmSize> by lazy {
        val sizes = streams?.getOutputSizes(MediaRecorder::class.java)?.toList().orEmpty()
        listOf(7680 to 4320, 4096 to 3072, 3840 to 2160, 1920 to 1080, 1280 to 720).filter { (w, h) -> sizes.any { it.width == w && it.height == h } }.flatMap { (w, h) ->
            val least = runCatching { streams!!.getOutputMinFrameDuration(MediaRecorder::class.java, Size(w, h)) }.getOrDefault(0L)
            listOf(24, 30, 60, 120).filter { f -> rates.any { it.upper == f } && (least == 0L || 1_000_000_000.0 / least > f - 1.5) }.map { FilmSize(w, h, it) }
        }
    }

    /** What it films fast, to be shown slowly. */
    val fast: List<FilmSize> by lazy {
        if (CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_CONSTRAINED_HIGH_SPEED_VIDEO !in abilities) emptyList() else streams?.highSpeedVideoSizes?.toList().orEmpty().filter { it.width in listOf(1280, 1920, 3840) }.sortedByDescending { it.width }
            .flatMap { s -> streams!!.getHighSpeedVideoFpsRangesFor(s).filter { it.lower == it.upper }.map { FilmSize(s.width, s.height, it.upper) } }.distinct()
    }

    /** The maker's own processing this camera lends to other apps, by Android's numbers. */
    val lent: Set<Int> by lazy { if (Build.VERSION.SDK_INT >= 31 && listed) runCatching { cm.getCameraExtensionCharacteristics(id).supportedExtensions.toSet() }.getOrDefault(emptySet()) else emptySet() }
    /** The largest picture the graphics chip can be given, up to that. */
    fun painted(w: Int, h: Int): Size { val all = streams?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty(); return all.filter { abs(it.width.toFloat() / it.height - w.toFloat() / h) < .02f && it.width <= w }.maxByOrNull { it.width } ?: Size(1280, 720) }

    val hlg: Boolean by lazy { Build.VERSION.SDK_INT >= 33 && c[REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES]?.supportedProfiles?.contains(DynamicRangeProfiles.HLG10) == true }
    val steady: Set<Int> = c[CONTROL_AVAILABLE_VIDEO_STABILIZATION_MODES]?.toSet().orEmpty()
    companion object { /** An everyday photo: larger ones are slow, and noisier in the evening. */ const val USUAL = 17_000_000L }
}

/** Every camera of the phone, those Android lists and those it does not. */
class Rig(ctx: Context) {
    val cm: CameraManager = ctx.getSystemService(CameraManager::class.java)
    val listed: List<String> = runCatching { cm.cameraIdList.toList() }.getOrDefault(emptyList())
    val all: List<Cam> = (listed + hiddenIds()).distinct().mapNotNull { id -> runCatching { Cam(id, cm.getCameraCharacteristics(id), id in listed, cm) }.getOrNull() }
    val usable = all.filter { it.usable }
    val backs = usable.filter { it.back }
    val fronts = usable.filter { it.front }
    /** The first one Android names is the one it wants everybody to use. */
    val main: Cam? = backs.firstOrNull { it.listed } ?: backs.firstOrNull()
    val front: Cam? = fronts.firstOrNull { it.listed } ?: fronts.firstOrNull()

    /** Lenses that are not in the list but answer when they are called by number, as on many Xiaomi. */
    private fun hiddenIds(): List<String> = if (!xiaomi) emptyList() else (listed.toSet().let { l -> l.mapNotNull { runCatching { cm.getCameraCharacteristics(it).physicalCameraIds }.getOrNull() }.flatten() + (0..9).map(Int::toString) }).filter { it !in listed }

    val steps: List<Step> by lazy { val m = main ?: return@lazy emptyList(); Lenses.steps(m.lens, backs.filter { it.id != m.id && it.physical.isEmpty() }.map { Lens(it.id, it.mm, it.zoom.lower, it.zoom.upper, emptyList(), it.listed) }) }
    /** Which camera to open to look through this lens: itself, or the one it hides behind. */
    fun door(id: String): String = if (id in listed) id else main?.takeIf { id in it.physical }?.id ?: fronts.find { id in it.physical }?.id ?: id

    /** Every lens one by one, wide to long, then those in front. */
    val lenses: List<Cam> by lazy { val inside = (main?.physical.orEmpty()).mapNotNull(::cam).filter { it.usable }; val m = main; (if (inside.isEmpty()) listOfNotNull(m) else inside).plus(backs.filter { it.id != m?.id && it.physical.isEmpty() && it.id !in m?.physical.orEmpty() }).distinctBy { it.id }.sortedBy { it.mm } + fronts.filter { it.listed || fronts.none { f -> f.listed } }.sortedBy { it.mm } }
    fun cam(id: String) = all.find { it.id == id }

    val together: Set<Set<String>> = if (Build.VERSION.SDK_INT >= 30) runCatching { cm.concurrentCameraIds }.getOrDefault(emptySet()) else emptySet()

    companion object { val xiaomi = Build.MANUFACTURER.equals("Xiaomi", true) || Build.BRAND.lowercase() in setOf("xiaomi", "redmi", "poco") }
}
