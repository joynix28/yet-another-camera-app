// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.PointF
import android.graphics.Rect
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraConstrainedHighSpeedCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.location.Location
import android.media.ImageReader
import android.media.MediaActionSound
import android.media.MediaCodec
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Range
import android.util.Size
import android.view.Surface
import io.github.joynix28.camera.core.Exposure
import io.github.joynix28.camera.core.Flash
import io.github.joynix28.camera.core.Kind
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.PhotoFormat
import io.github.joynix28.camera.core.Ratio
import io.github.joynix28.camera.core.Settings
import io.github.joynix28.camera.core.Shot
import io.github.joynix28.camera.core.Steady
import io.github.joynix28.camera.core.TrailStyle
import io.github.joynix28.camera.lab.Frame
import io.github.joynix28.camera.lab.Native
import io.github.joynix28.camera.lab.Stack
import io.github.joynix28.camera.lab.Tone
import io.github.joynix28.camera.save.Facts
import io.github.joynix28.camera.save.Store
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executor

/** Everything that needs another session when it changes. */
data class Plan(val mode: Mode, val camera: String, val ratio: Ratio, val format: PhotoFormat, val raw: Boolean, val film: Cam.FilmSize?, val hevc: Boolean, val hdr: Boolean, val steady: Steady, val lapse: Int, val smooth: Boolean, val tags: Set<String>, val mic: io.github.joynix28.camera.core.Mic)

/** The wheels of the Pro mode. Null: the camera decides. */
data class Hand(val iso: Int? = null, val time: Long? = null, val focus: Float? = null, val white: Int? = null)

data class Reading(val iso: Int = 0, val time: Long = 0, val focus: Float = 0f, val af: Int = 0, val flashNeeded: Boolean = false, val faces: Int = 0, val faceSize: Float = 0f, val faceEdge: Boolean = false)

/** The small picture used to look at the scene. [d]: mean, black, white, sharpness, then 64 columns. */
class Look(val d: FloatArray, val overlay: Bitmap?)

enum class Trouble { NO_CAMERA, BUSY, SESSION, SAVE, FILM, MEMORY, NOBODY }

data class State(
    val ready: Boolean = false, val camera: Cam? = null, val view: Size = Size(4, 3), val filming: Boolean = false, val paused: Boolean = false, val filmedSince: Long = 0, val filmedBefore: Long = 0,
    /** Work on a photo: 0..1, or null. */ val work: Float? = null, /** Photos of the burst being taken. */ val row: Int = 0, val holding: Boolean = false, val shots: Int = 0, val dropped: List<String> = emptyList(),
)

/** One camera, one session at a time. Every call to Camera2 is made on [handler]. */
class Engine(private val ctx: Context, private val settings: Settings, private val store: Store, val rig: Rig, private val motion: Motion, private val handler: Handler) {
    private val exec = Executor { handler.post(it) }
    private val lab = Handler(HandlerThread("lab").apply { start() }.looper)
    private val eye = Handler(HandlerThread("eye").apply { start() }.looper)
    private val sounds by lazy { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK); load(MediaActionSound.START_VIDEO_RECORDING); load(MediaActionSound.STOP_VIDEO_RECORDING) } }
    private val person by lazy { io.github.joynix28.camera.lab.Person(ctx) }

    private val _state = MutableStateFlow(State()); val state: StateFlow<State> = _state
    private val _reading = MutableStateFlow(Reading()); val reading: StateFlow<Reading> = _reading
    private val _look = MutableStateFlow<Look?>(null); val look: StateFlow<Look?> = _look
    private val _code = MutableStateFlow<String?>(null); val code: StateFlow<String?> = _code
    private val _last = MutableStateFlow<Uri?>(null); val last: StateFlow<Uri?> = _last
    val trouble = MutableStateFlow<Trouble?>(null)

    /** Where the phone is, when the user wants it in the photo. */
    @Volatile var place: () -> Location? = { null }

    private var plan: Plan? = null; private var cam: Cam? = null
    private var device: CameraDevice? = null; private var opening: String? = null
    private var session: CameraCaptureSession? = null; private var building = false
    private var screen: Surface? = null; private var screenSize = Size(0, 0)
    private var photos: ImageReader? = null; private var raws: ImageReader? = null; private var looks: ImageReader? = null
    private var persistent: Surface? = null; private var film: Film? = null; private var reel: Store.Reel? = null; private var filmTape: Tape? = null
    private var job: Job? = null
    private var age = 0 // sessions so far: what arrives from an older one is ignored
    private var tries = 0; private var wholeSensor = false

    // What a request is made of
    @Volatile var zoom = 1f; private set
    private var ev = 0; private var hand = Hand(); private var torch = false; private var spot: PointF? = null; private var held = false; private var sphereLock = false

    // ---------------------------------------------------------------- the outside

    fun start(p: Plan, z: Float) = handler.post {
        if (p == plan && device != null) { zoom = z; refresh(); return@post }
        val same = device != null && device?.id == rig.door(p.camera)
        if (_state.value.filming) endFilm()
        plan = p; zoom = z; spot = null; held = false; ev = 0; sphereLock = false; tries = 0
        dropSession()
        if (!same) { closeDevice(); open(p.camera) } else { cam = rig.cam(p.camera) ?: rig.main; size() }
    }
    fun stop() = handler.post { if (_state.value.filming) endFilm(); plan = null; dropSession(); closeDevice(); _state.update { it.copy(ready = false, camera = null) } }
    /** Same, and only comes back once the camera is free for somebody else. */
    suspend fun stopped() { val d = CompletableDeferred<Unit>(); stop(); handler.post { d.complete(Unit) }; withTimeoutOrNull(2500) { d.await() } }

    fun screen(s: Surface?, w: Int, h: Int) = handler.post { if (s == null) { screen = null; if (session != null) dropSession() } else { val new = s !== screen || screenSize != Size(w, h); screen = s; screenSize = Size(w, h); if (new && session == null) build() } }
    fun zoom(z: Float) = handler.post { val c = cam ?: return@post; zoom = z.coerceIn(c.zoom.lower, c.zoom.upper); refresh() }
    fun light(on: Boolean) = handler.post { torch = on; refresh() }
    fun flash() = handler.post { refresh() }
    fun exposure(steps: Int) = handler.post { val c = cam ?: return@post; ev = steps.coerceIn(c.evs.lower, c.evs.upper); refresh() }
    fun hand(h: Hand) = handler.post { hand = h; refresh() }
    fun reset() = handler.post { spot = null; held = false; ev = 0; refresh() }

    /** @param x 0..1 from the left of the viewfinder, y from the top; [hold] keeps focus and light where they are */
    fun touch(x: Float, y: Float, hold: Boolean) = handler.post {
        val s = session ?: return@post; if (s is CameraConstrainedHighSpeedCaptureSession) return@post
        spot = PointF(x, y); held = false
        runCatching {
            val b = base(CameraDevice.TEMPLATE_PREVIEW); targets(b); b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL); s.capture(b.build(), null, handler)
            refresh()
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START); b.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START); s.capture(b.build(), null, handler)
        }
        val here = spot
        if (hold) handler.postDelayed({ if (spot === here) { held = true; _state.update { it.copy(holding = true) }; refresh() } }, 900)
        else handler.postDelayed({ if (spot === here && !held) { spot = null; refresh(cancel = true) } }, 5000)
    }

    fun shoot() = handler.post {
        val p = plan ?: return@post; if (session == null || job != null) return@post
        when { p.mode.films -> if (_state.value.filming) snapshot(); p.mode.kind == Kind.BURST -> burst(p); p.mode.kind == Kind.STILL -> flashThen { still(p) }; else -> Unit }
    }
    /** Trails: enough. */
    fun enough() = handler.post { job?.let { endTrails(it) } }

    /** A small upright JPEG of what is seen now. Null when the viewfinder is off. */
    suspend fun glance(): ByteArray? { val d = CompletableDeferred<ByteArray?>(); wanted = d; return withTimeoutOrNull(1500) { d.await() }.also { if (wanted === d) wanted = null } }
    @Volatile private var wanted: CompletableDeferred<ByteArray?>? = null
    fun codeSeen() { _code.value = null }

    // ---------------------------------------------------------------- opening

    @SuppressLint("MissingPermission")
    private fun open(id: String) {
        val c = rig.cam(id) ?: rig.main; if (c == null) { trouble.value = Trouble.NO_CAMERA; return }
        val door = rig.door(c.id); cam = c; opening = door; size()
        try {
            rig.cm.openCamera(door, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) { if (plan == null || cam?.let { rig.door(it.id) } != d.id) { d.close(); return }; opening = null; device = d; build() }
                override fun onDisconnected(d: CameraDevice) { d.close(); if (device === d) { device = null; dropSession() } }
                override fun onError(d: CameraDevice, e: Int) {
                    d.close(); if (device === d || opening == d.id) { device = null; opening = null; dropSession(); if (plan != null && tries++ < 3) handler.postDelayed({ plan?.let { if (device == null && opening == null) open(it.camera) } }, 400L * tries) else trouble.value = Trouble.BUSY }
                }
            }, handler)
        } catch (e: Exception) { opening = null; if (tries++ < 3 && plan != null) handler.postDelayed({ plan?.let { if (device == null && opening == null) open(it.camera) } }, 500) else trouble.value = Trouble.BUSY }
    }
    private fun closeDevice() { device?.close(); device = null; opening = null; cam = null }

    private fun ratio(p: Plan) = if (p.mode.films) Ratio.R169 else if (p.mode.kind == Kind.SPHERE) Ratio.R43 else p.ratio

    /** Tells the screen what shape is coming; it answers through [screen]. */
    private fun size() {
        val p = plan ?: return; val c = cam ?: return
        val v = if (p.mode == Mode.SLOW && p.film != null) Size(p.film.w, p.film.h).let { if (it.width > 1920) Size(1920, 1080) else it } else c.preview(ratio(p))
        _state.update { it.copy(camera = c, view = v, ready = false, holding = false) }
        build()
    }

    // ---------------------------------------------------------------- the session

    private class Out(val o: OutputConfiguration, val spare: Boolean, val drop: () -> Unit)

    private fun build() {
        val p = plan ?: return; val c = cam ?: return; val d = device ?: return; val s = screen ?: return
        if (building || session != null || !s.isValid || screenSize != _state.value.view) return
        building = true; val mine = ++age; val outs = ArrayList<Out>(); val r = ratio(p)
        try {
            outs += Out(OutputConfiguration(s), false) {}
            if (p.mode.films) {
                val f = p.film ?: c.films.firstOrNull() ?: Cam.FilmSize(1280, 720, 30)
                val t = when (p.mode) { Mode.SLOW -> Tape(f.w, f.h, 30, f.fps.toDouble(), p.hevc); Mode.LAPSE -> Tape(f.w, f.h, 30, 30.0 / p.lapse, p.hevc); else -> Tape(f.w, f.h, f.fps, null, p.hevc || p.hdr, p.hdr && c.hlg, p.mic) }
                val input = MediaCodec.createPersistentInputSurface(); persistent = input; filmTape = t; film = Film(ctx, t, input).also { it.warm() }
                outs += Out(OutputConfiguration(input), false) {}
                if (p.mode == Mode.VIDEO && f.fps <= 60 && f.w <= 3840) c.still(ImageFormat.JPEG, Ratio.R169, 9_000_000)?.let { z -> photos = jpegs(z, ImageFormat.JPEG); outs += Out(OutputConfiguration(photos!!.surface), true) { photos?.close(); photos = null } }
                if (f.fps <= 30) looker(c, r, 640).let { outs += Out(OutputConfiguration(it), true) { looks?.close(); looks = null } }
                if (Build.VERSION.SDK_INT >= 33 && t.hdr) outs.take(2).forEach { it.o.dynamicRangeProfile = DynamicRangeProfiles.HLG10 }
            } else {
                val yuv = p.mode.kind != Kind.STILL; val all = if (p.mode == Mode.HIRES) c.whole(ImageFormat.JPEG) else null
                val fmt = when { all != null -> ImageFormat.JPEG; yuv -> ImageFormat.YUV_420_888; p.format == PhotoFormat.HEIC && c.still(ImageFormat.HEIC, r) != null -> ImageFormat.HEIC; p.format == PhotoFormat.ULTRA_HDR && Build.VERSION.SDK_INT >= 34 && c.still(ImageFormat.JPEG_R, r) != null -> ImageFormat.JPEG_R; else -> ImageFormat.JPEG }
                val z = all?.first ?: c.still(fmt, r, if (p.mode.kind == Kind.SPHERE) 3_200_000 else if (yuv) 13_000_000 else Cam.USUAL) ?: Size(1280, 960); wholeSensor = all?.second == true
                photos = if (yuv) ImageReader.newInstance(z.width, z.height, fmt, 5).apply { setOnImageAvailableListener(::arrived, lab) } else jpegs(z, fmt)
                outs += Out(OutputConfiguration(photos!!.surface).also { if (wholeSensor && Build.VERSION.SDK_INT >= 31) it.addSensorPixelModeUsed(CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION) }, false) {}
                looker(c, r, if (yuv) 640 else 1280).let { outs += Out(OutputConfiguration(it), true) { looks?.close(); looks = null } }
                if (p.raw && c.raw && p.mode == Mode.PRO) c.still(ImageFormat.RAW_SENSOR, Ratio.R43, Long.MAX_VALUE)?.let { q -> raws = ImageReader.newInstance(q.width, q.height, ImageFormat.RAW_SENSOR, 2).apply { setOnImageAvailableListener({ rawArrived(it) }, lab) }; outs += Out(OutputConfiguration(raws!!.surface), true) { raws?.close(); raws = null } }
            }
            // A lens behind another camera: every picture must be taken from it, not from the one the driver prefers.
            if (d.id != c.id) outs.forEach { it.o.setPhysicalCameraId(c.id) }
            ask(d, outs, mine)
        } catch (e: Exception) { android.util.Log.w(TAG, "build", e); building = false; dropSession(); trouble.value = Trouble.SESSION }
    }

    private fun jpegs(z: Size, fmt: Int) = ImageReader.newInstance(z.width, z.height, fmt, 4).apply { setOnImageAvailableListener({ r -> jpegArrived(r, fmt) }, lab) }

    private fun ask(d: CameraDevice, outs: MutableList<Out>, mine: Int) {
        val fast = plan?.mode == Mode.SLOW; val type = if (fast) SessionConfiguration.SESSION_HIGH_SPEED else SessionConfiguration.SESSION_REGULAR
        fun again() { val i = outs.indexOfLast { it.spare }; if (i < 0 || device !== d) { building = false; dropSession(); if (device === d) trouble.value = Trouble.SESSION } else { outs.removeAt(i).drop(); ask(d, outs, mine) } }
        val conf = SessionConfiguration(type, outs.map { it.o }, exec, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) { if (mine != age || device !== d) { runCatching { s.close() }; return }; building = false; session = s; tries = 0; refresh(); _state.update { it.copy(ready = true) } }
            override fun onConfigureFailed(s: CameraCaptureSession) { if (mine == age) again() }
        })
        // The driver knows before it tries. Some do not answer the question: then it is tried.
        if (!fast && runCatching { @Suppress("DEPRECATION") d.isSessionConfigurationSupported(conf) }.getOrDefault(true) == false && outs.any { it.spare }) { again(); return }
        if (!fast) runCatching { conf.sessionParameters = base(if (plan?.mode?.films == true) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW).build() }
        try { d.createCaptureSession(conf) } catch (e: Exception) { android.util.Log.w(TAG, "session", e); again() }
    }

    private fun dropSession() {
        age++; building = false; job?.let { it.over = true; lab.post { it.free() } }; job = null
        session?.let { runCatching { it.stopRepeating() }; runCatching { it.close() } }; session = null
        val old = listOfNotNull(photos, raws, looks); photos = null; raws = null; looks = null
        // Closed where they are read: never under somebody's feet.
        old.forEach { r -> r.setOnImageAvailableListener(null, null); lab.post { eye.post { runCatching { r.close() } } } }
        film = null; persistent?.release(); persistent = null
        _state.update { it.copy(ready = false, work = null) }
    }

    // ---------------------------------------------------------------- requests

    private fun base(template: Int): CaptureRequest.Builder {
        val d = device!!; val c = cam!!; val p = plan!!; val b = d.createCaptureRequest(template)
        fun has(k: CaptureRequest.Key<*>) = k.name in c.keys
        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        if (Build.VERSION.SDK_INT >= 30 && has(CaptureRequest.CONTROL_ZOOM_RATIO)) b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
        else { val a = c.array; val w = (a.width() / zoom).toInt(); val h = (a.height() / zoom).toInt(); b.set(CaptureRequest.SCALER_CROP_REGION, Rect((a.width() - w) / 2, (a.height() - h) / 2, (a.width() + w) / 2, (a.height() + h) / 2)) }
        // Focus
        val afs = c.c[android.hardware.camera2.CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES]?.toSet().orEmpty()
        val focus = hand.focus?.takeIf { p.mode == Mode.PRO }
        val af = when { focus != null -> CameraMetadata.CONTROL_AF_MODE_OFF; spot != null && p.mode != Mode.MACRO -> CameraMetadata.CONTROL_AF_MODE_AUTO; p.mode == Mode.MACRO && CameraMetadata.CONTROL_AF_MODE_MACRO in afs && spot != null -> CameraMetadata.CONTROL_AF_MODE_MACRO; p.mode.films -> CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO; else -> CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE }
        if (af in afs) b.set(CaptureRequest.CONTROL_AF_MODE, af); if (focus != null) b.set(CaptureRequest.LENS_FOCUS_DISTANCE, focus)
        spot?.let { s -> val m = arrayOf(meter(s)); if ((c.c[android.hardware.camera2.CameraCharacteristics.CONTROL_MAX_REGIONS_AF] ?: 0) > 0) b.set(CaptureRequest.CONTROL_AF_REGIONS, m); if ((c.c[android.hardware.camera2.CameraCharacteristics.CONTROL_MAX_REGIONS_AE] ?: 0) > 0) b.set(CaptureRequest.CONTROL_AE_REGIONS, m) }
        // Light
        val h = hand; val byHand = p.mode == Mode.PRO && c.manual && (h.iso != null || h.time != null)
        if (byHand) manual(b, h.time ?: _reading.value.time.takeIf { it > 0 } ?: 10_000_000, h.iso ?: _reading.value.iso.takeIf { it > 0 } ?: 100)
        else {
            val f = settings.flash.value; b.set(CaptureRequest.CONTROL_AE_MODE, if (!c.hasFlash || p.mode.kind != Kind.STILL) CameraMetadata.CONTROL_AE_MODE_ON else when (f) { Flash.AUTO -> CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH; Flash.ON -> CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH; else -> CameraMetadata.CONTROL_AE_MODE_ON })
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, ev); b.set(CaptureRequest.CONTROL_AE_LOCK, held || sphereLock)
        }
        if (torch && c.hasFlash) b.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_TORCH)
        val w = hand.white; b.set(CaptureRequest.CONTROL_AWB_MODE, if (p.mode == Mode.PRO && w != null) w else CameraMetadata.CONTROL_AWB_MODE_AUTO); if (sphereLock) b.set(CaptureRequest.CONTROL_AWB_LOCK, true)
        rate(c, p)?.let { b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
        // Shaking. A photo has the lens for it; a film has the picture as well.
        val vs = when { !p.mode.films || p.mode == Mode.SLOW || p.mode == Mode.LAPSE && p.steady == Steady.OFF || p.steady == Steady.OFF -> CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF; p.steady == Steady.STRONG && 2 in c.steady -> 2; 1 in c.steady -> CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON; else -> CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF }
        if (vs in c.steady) b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, vs)
        if (vs == 0 && c.c[android.hardware.camera2.CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION]?.contains(1) == true) b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        val fm = c.c[android.hardware.camera2.CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES]; if (fm?.contains(1) == true) b.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE)
        if (p.tags.isNotEmpty()) { val no = XiaomiTags.put(b, c, p.tags, template == CameraDevice.TEMPLATE_STILL_CAPTURE); if (no.isNotEmpty() && no != _state.value.dropped) _state.update { it.copy(dropped = no) } }
        return b
    }

    private fun manual(b: CaptureRequest.Builder, time: Long, iso: Int) {
        val c = cam!!; val t = time.coerceIn(c.times!!.lower, c.times.upper)
        b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF); b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, t); b.set(CaptureRequest.SENSOR_SENSITIVITY, iso.coerceIn(c.isos!!.lower, c.isos.upper)); b.set(CaptureRequest.SENSOR_FRAME_DURATION, maxOf(t, 33_333_333L))
        b.set(CaptureRequest.CONTROL_AE_LOCK, false)
    }

    private fun rate(c: Cam, p: Plan): Range<Int>? {
        if (p.mode == Mode.SLOW) { val f = p.film?.fps ?: return null; return if (_state.value.filming) Range(f, f) else Range(30, f) }
        if (p.mode == Mode.VIDEO) { val f = p.film?.fps ?: 30; return c.rates.find { it.lower == f && it.upper == f } ?: c.rates.filter { it.upper == f }.maxByOrNull { it.lower } }
        val top = if (p.smooth && c.rates.any { it.upper == 60 } && p.mode.kind == Kind.STILL) 60 else 30
        return c.rates.filter { it.upper == top }.minByOrNull { it.lower }
    }

    /** From the viewfinder, upright, to the sensor, which lies on its side; and mirrored in front. */
    private fun meter(s: PointF): MeteringRectangle {
        val c = cam!!; val u = if (c.front) 1 - s.x else s.x; val v = s.y
        val (x, y) = when (c.turn) { 90 -> v to 1 - u; 270 -> 1 - v to u; 180 -> 1 - u to 1 - v; else -> u to v }
        val a = c.array; val view = _state.value.view; var w = a.width().toFloat(); var h = a.height().toFloat(); if (w * view.height > h * view.width) w = h * view.width / view.height else h = w * view.height / view.width
        val side = (w * .09f).toInt(); val cx = a.width() / 2f + (x - .5f) * w; val cy = a.height() / 2f + (y - .5f) * h
        return MeteringRectangle((cx - side / 2).toInt().coerceIn(0, a.width() - side - 1), (cy - side / 2).toInt().coerceIn(0, a.height() - side - 1), side, side, MeteringRectangle.METERING_WEIGHT_MAX - 1)
    }

    private fun targets(b: CaptureRequest.Builder, still: Boolean = false) { screen?.let(b::addTarget); looks?.let { b.addTarget(it.surface) }; if (_state.value.filming) persistent?.let(b::addTarget); if (still) photos?.let { b.addTarget(it.surface) } }

    private fun refresh(cancel: Boolean = false) {
        val s = session ?: return; val p = plan ?: return; val j = job
        try {
            if (s is CameraConstrainedHighSpeedCaptureSession) { val b = base(CameraDevice.TEMPLATE_RECORD); screen?.let(b::addTarget); if (_state.value.filming) persistent?.let(b::addTarget); s.setRepeatingBurst(s.createHighSpeedRequestList(b.build()), results, handler); return }
            if (j != null && j.mode == Mode.TRAILS) { val b = base(CameraDevice.TEMPLATE_PREVIEW); targets(b, true); if (cam!!.manual) manual(b, j.shot.time, j.shot.iso); s.setRepeatingRequest(b.build(), results, handler); return }
            val b = base(if (p.mode.films) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW); targets(b)
            if (cancel) { b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL); s.capture(b.build(), null, handler); b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE) }
            s.setRepeatingRequest(b.build(), results, handler)
            if (!held && _state.value.holding) _state.update { it.copy(holding = false) }
        } catch (e: Exception) { android.util.Log.w(TAG, "request", e) }
    }

    private val results = object : CameraCaptureSession.CaptureCallback() {
        private var at = 0L
        override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, r: TotalCaptureResult) {
            waiting?.invoke(r)
            val now = SystemClock.uptimeMillis(); if (now - at < 90) return; at = now
            val a = cam?.array ?: return; val f = r[CaptureResult.STATISTICS_FACES]?.toList().orEmpty().filter { it.score > 40 }; val big = f.maxByOrNull { it.bounds.width() * it.bounds.height() }?.bounds
            val m = a.width() * .015f
            _reading.value = Reading(r[CaptureResult.SENSOR_SENSITIVITY] ?: 0, r[CaptureResult.SENSOR_EXPOSURE_TIME] ?: 0, r[CaptureResult.LENS_FOCUS_DISTANCE] ?: 0f, r[CaptureResult.CONTROL_AF_STATE] ?: 0, r[CaptureResult.CONTROL_AE_STATE] == CameraMetadata.CONTROL_AE_STATE_FLASH_REQUIRED,
                f.size, big?.let { it.width().toFloat() * it.height() / (a.width().toFloat() * a.height()) } ?: 0f, big?.let { it.left < m || it.top < m || it.right > a.width() - m || it.bottom > a.height() - m } ?: false)
        }
    }
    private var waiting: ((TotalCaptureResult) -> Unit)? = null

    // ---------------------------------------------------------------- one photo

    /** The flash lights the scene once for the camera to measure it, then again for the photo. */
    private fun flashThen(go: () -> Unit) {
        val s = session ?: return; val c = cam ?: return; val f = settings.flash.value
        if (!c.hasFlash || f == Flash.OFF || f == Flash.TORCH || (f == Flash.AUTO && !_reading.value.flashNeeded)) { go(); return }
        try {
            val b = base(CameraDevice.TEMPLATE_PREVIEW); targets(b); b.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START); s.capture(b.build(), results, handler)
            val from = SystemClock.uptimeMillis(); var seen = false; var done = false
            fun finish() { if (!done) { done = true; waiting = null; go() } }
            waiting = { r -> val st = r[CaptureResult.CONTROL_AE_STATE]; val t = SystemClock.uptimeMillis() - from; if (st == CameraMetadata.CONTROL_AE_STATE_PRECAPTURE) seen = true; if (t > 1500 || (seen || t > 500) && st != CameraMetadata.CONTROL_AE_STATE_PRECAPTURE && st != CameraMetadata.CONTROL_AE_STATE_SEARCHING) finish() }
            handler.postDelayed({ finish() }, 2200)
        } catch (_: Exception) { waiting = null; go() }
    }

    private fun turnNow(): Int { val c = cam ?: return 0; val d = if (c.front) -motion.turn.value else motion.turn.value; return (c.turn + d + 720) % 360 }
    private fun facts(t: Long, iso: Int = 0, time: Long = 0, turn: Int = turnNow()) = Facts(t, turn, cam?.front == true && settings.mirror.value, iso, time, cam?.aperture ?: 0f, cam?.focal ?: 0f, ((cam?.mm ?: 0f) * zoom).toInt(), if (settings.place.value) place() else null)

    private class Pending(val facts: Facts, val name: String)
    private val pendings = java.util.concurrent.ConcurrentLinkedQueue<Pending>()
    private val rawResults = java.util.concurrent.ConcurrentHashMap<Long, Pair<TotalCaptureResult, Pending>>(); private val rawImages = HashMap<Long, android.media.Image>()

    private fun still(p: Plan, tail: String = "", then: () -> Unit = {}) {
        val s = session ?: return; val reader = photos ?: return; val t = if (tail.isEmpty()) System.currentTimeMillis() else rowStart
        try {
            val b = base(CameraDevice.TEMPLATE_STILL_CAPTURE); b.addTarget(reader.surface); if (tail.isEmpty()) raws?.let { b.addTarget(it.surface) }; if (wholeSensor && Build.VERSION.SDK_INT >= 31) b.set(CaptureRequest.SENSOR_PIXEL_MODE, CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION)
            val f = facts(t); b.set(CaptureRequest.JPEG_ORIENTATION, f.turn); b.set(CaptureRequest.JPEG_QUALITY, settings.quality.value.toByte()); f.place?.let { b.set(CaptureRequest.JPEG_GPS_LOCATION, it) }
            if (CaptureRequest.CONTROL_ENABLE_ZSL.name in cam!!.keys && raws == null && settings.flash.value != Flash.ON && p.mode == Mode.AUTO) b.set(CaptureRequest.CONTROL_ENABLE_ZSL, true)
            val pend = Pending(f, store.name("IMG_", t, tail)); pendings += pend
            s.capture(b.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureStarted(s: CameraCaptureSession, q: CaptureRequest, ts: Long, n: Long) { shutter() }
                override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, r: TotalCaptureResult) { then(); if (raws != null && tail.isEmpty()) { rawResults[r[CaptureResult.SENSOR_TIMESTAMP] ?: 0] = r to pend; lab.post { pairRaw() } } }
                override fun onCaptureFailed(s: CameraCaptureSession, q: CaptureRequest, e: CaptureFailure) { pendings.remove(pend); pressing = false; trouble.value = Trouble.SAVE }
            }, handler)
        } catch (e: Exception) { android.util.Log.w(TAG, "still", e); trouble.value = Trouble.SAVE }
    }
    // The finger stays on the button: one photo after the other until it leaves, thirty at most.
    @Volatile private var pressing = false; private var rowStart = 0L
    fun rowBegin() = handler.post { val p = plan ?: return@post; if (session == null || p.mode.kind != Kind.STILL || p.mode == Mode.HIRES || pressing) return@post; pressing = true; rowStart = System.currentTimeMillis(); _state.update { it.copy(row = 0) }; next(p) }
    fun rowEnd() { pressing = false; handler.postDelayed({ if (!pressing) _state.update { it.copy(row = 0) } }, 900) }
    private fun next(p: Plan) {
        if (!pressing || plan !== p || session == null) return; val n = _state.value.row + 1; if (n > 30) { pressing = false; return }
        if (pendings.size > 3) { handler.postDelayed({ next(p) }, 40); return } // the memory is full: waits for the oldest to be written
        _state.update { it.copy(row = n) }; still(p, "_BURST%02d".format(n)) { next(p) }
    }

    /** A photo while filming. */
    private fun snapshot() { val p = plan ?: return; if (photos != null) still(p) }

    private fun shutter() { if (settings.sound.value) sounds.play(MediaActionSound.SHUTTER_CLICK); _state.update { it.copy(shots = it.shots + 1) } }

    private fun jpegArrived(r: ImageReader, fmt: Int) {
        val i = runCatching { r.acquireNextImage() }.getOrNull() ?: return; val bytes = i.use { val b = it.planes[0].buffer; ByteArray(b.remaining()).also(b::get) }
        val p = pendings.poll() ?: Pending(facts(System.currentTimeMillis()), store.name("IMG_", System.currentTimeMillis()))
        save { if (plan?.ratio == Ratio.R11 && plan?.mode?.films == false && fmt != ImageFormat.HEIC) square(bytes, p) else if (fmt == ImageFormat.HEIC) store.file(bytes, p.name, "heic", "image/heic", p.facts, false) else store.file(bytes, p.name, "jpg", "image/jpeg", p.facts, false) }
    }
    private fun square(bytes: ByteArray, p: Pending): Uri {
        @Suppress("DEPRECATION") val d = android.graphics.BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)!!; val n = minOf(d.width, d.height); val b = d.decodeRegion(Rect((d.width - n) / 2, (d.height - n) / 2, (d.width + n) / 2, (d.height + n) / 2), null); d.recycle()
        val was = androidx.exifinterface.media.ExifInterface(bytes.inputStream()); val turn = was.rotationDegrees
        return store.bitmap(b, p.name, settings.quality.value, p.facts.copy(turn = turn, iso = was.getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0), exposure = (was.getAttributeDouble(androidx.exifinterface.media.ExifInterface.TAG_EXPOSURE_TIME, 0.0) * 1e9).toLong()))
    }

    private fun rawArrived(r: ImageReader) { val i = runCatching { r.acquireNextImage() }.getOrNull() ?: return; rawImages[i.timestamp] = i; pairRaw() }
    /** The negative needs the measures taken with it: they arrive by another door. */
    private fun pairRaw() {
        for ((t, i) in rawImages.toMap()) { val (r, p) = rawResults.remove(t) ?: continue; rawImages.remove(t); val c = cam
            i.use { if (c != null) save(last = false) { DngCreator(c.c, r).use { d -> d.setOrientation(when (p.facts.turn) { 90 -> 6; 180 -> 3; 270 -> 8; else -> 1 }); p.facts.place?.let(d::setLocation); store.stream(p.name, "dng", "image/x-adobe-dng", p.facts.time) { o -> d.writeImage(o, i) } } } } }
        while (rawImages.size > 1) { val k = rawImages.keys.min(); rawImages.remove(k)?.close() }
    }

    private fun save(last: Boolean = true, write: () -> Uri) { try { val u = write(); if (last) _last.value = u } catch (e: OutOfMemoryError) { trouble.value = Trouble.MEMORY } catch (e: Exception) { android.util.Log.w(TAG, "save", e); trouble.value = Trouble.SAVE } }

    // ---------------------------------------------------------------- several frames, one photo

    private inner class Job(val mode: Mode, val shot: Shot, val facts: Facts, val name: String) {
        var stack: Stack? = null; var best: Frame? = null; var bestSharp = -1f; var got = 0; @Volatile var expected = shot.frames; @Volatile var over = false; val until = SystemClock.uptimeMillis() + settings.trailSeconds.value * 1000L
        fun free() { stack?.close(); stack = null; best?.close(); best = null }
    }

    private fun burst(p: Plan) {
        val s = session ?: return; val c = cam ?: return; val reader = photos ?: return; val r = _reading.value; val t = System.currentTimeMillis()
        val time = r.time.takeIf { it > 0 } ?: 16_000_000L; val iso = r.iso.takeIf { it > 0 } ?: 200; val times = c.times?.let { it.lower..it.upper } ?: (100_000L..100_000_000L); val isos = c.isos?.let { it.lower..it.upper } ?: (100..1600)
        val shot = when (p.mode) {
            Mode.NIGHT -> Exposure.night(time, iso, motion.shake < .35f, times, isos)
            Mode.ACTION -> Exposure.action(time, iso, times, isos)
            Mode.TRAILS -> Exposure.trails(time, iso, times, isos)
            Mode.BACKLIGHT -> { val dim = time * .38; val i = isos.first.coerceAtLeast(iso / 2); Shot((dim * iso / i).toLong().coerceIn(times), i, 7, 1f) } // dark enough for the sky, seven times to keep the shadows clean
            Mode.PORTRAIT -> Shot(time, iso, 3, 1f)
            else -> Shot(time, iso, 1, 1f)
        }
        val j = Job(p.mode, shot, facts(t, shot.iso, shot.time), store.name("IMG_", t, when (p.mode) { Mode.NIGHT -> "_NIGHT"; Mode.PORTRAIT -> "_PORTRAIT"; Mode.BACKLIGHT -> "_HDR"; Mode.SCAN -> "_SCAN"; Mode.TRAILS -> "_LONG"; else -> "" })); job = j
        shutter(); _state.update { it.copy(work = 0f) }
        try {
            if (p.mode == Mode.TRAILS) { refresh(); handler.postDelayed({ if (job === j) endTrails(j) }, settings.trailSeconds.value * 1000L); return }
            val byHand = c.manual && p.mode in setOf(Mode.NIGHT, Mode.ACTION, Mode.BACKLIGHT)
            val b = base(CameraDevice.TEMPLATE_STILL_CAPTURE); b.addTarget(reader.surface); if (byHand) manual(b, shot.time, shot.iso) else if (p.mode == Mode.BACKLIGHT) b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, (-1.4f / c.evStep).toInt().coerceAtLeast(c.evs.lower))
            s.captureBurst(List(shot.frames) { b.build() }, object : CameraCaptureSession.CaptureCallback() { override fun onCaptureFailed(s: CameraCaptureSession, q: CaptureRequest, e: CaptureFailure) { lab.post { j.expected--; if (j.got >= j.expected) finish(j) } } }, handler)
            // A frame may be lost without a word. The others are still worth a photo.
            handler.postDelayed({ lab.post { if (!j.over) finish(j) } }, 5000 + shot.time * shot.frames / 1_000_000 * 3)
        } catch (e: Exception) { android.util.Log.w(TAG, "burst", e); job = null; _state.update { it.copy(work = null) }; trouble.value = Trouble.SAVE }
    }

    private fun endTrails(j: Job) { if (job !== j || j.over || j.mode != Mode.TRAILS) return; job = null; refresh(); lab.post { finish(j) } }

    /** On [lab]. */
    private fun arrived(r: ImageReader) {
        val i = runCatching { r.acquireNextImage() }.getOrNull() ?: return
        val sj = sphereWait; if (sj != null) { sphereWait = null; try { sj(i.use(Frame::of)) } catch (e: Throwable) { trouble.value = Trouble.MEMORY }; return }
        val j = job; if (j == null || j.over) { i.close(); return }
        try {
            val f = i.use(Frame::of); j.got++
            if (j.mode == Mode.ACTION) { val k = f.sharp; if (k > j.bestSharp) { j.best?.close(); j.best = f; j.bestSharp = k } else f.close() }
            else f.use { val st = j.stack ?: Stack(f.w, f.h, if (j.mode == Mode.TRAILS) (if (settings.trailStyle.value == TrailStyle.WATER) Stack.Mix.MEAN else Stack.Mix.LIGHTEN) else Stack.Mix.MERGE).also { j.stack = it }; st.add(f) }
            _state.update { it.copy(work = if (j.mode == Mode.TRAILS) (1 - (j.until - SystemClock.uptimeMillis()) / (settings.trailSeconds.value * 1000f)).coerceIn(0f, .95f) else .9f * j.got / j.shot.frames.coerceAtLeast(1)) }
            if (j.mode != Mode.TRAILS && j.got >= j.expected) finish(j)
        } catch (e: Throwable) { android.util.Log.w(TAG, "frame", e); j.over = true; j.free(); if (job === j) job = null; _state.update { it.copy(work = null) }; trouble.value = Trouble.MEMORY }
    }

    /** On [lab]. The camera is given back first: the next photo can be taken while this one is finished. */
    private fun finish(j: Job) {
        if (j.over) return; j.over = true; if (job === j) job = null
        save {
            try {
                val g = j.shot.gain; val iso = j.shot.iso; val clean = if (iso > 1600) 3 else if (iso > 500) 2 else 1
                val out = j.best ?: (j.stack ?: throw java.io.IOException("no frame")).finish(when (j.mode) {
                    Mode.NIGHT -> Tone(g, .55f, .5f, .35f, 1.05f, clean); Mode.BACKLIGHT -> Tone(1.75f, .85f, .7f, .25f, 1.08f, 1); Mode.PORTRAIT -> Tone(1f, .15f, .15f, .1f, 1f, 0)
                    Mode.TRAILS -> Tone(1f, .1f, .2f, .15f, 1.05f, 0); else -> Tone()
                })
                out.use { f ->
                    if (j.mode == Mode.PORTRAIT) { val m = person.mask(f, j.facts.turn); if (m.average() < .02) trouble.value = Trouble.NOBODY else f.portrait(m, io.github.joynix28.camera.lab.Person.N, io.github.joynix28.camera.lab.Person.N, settings.bokeh.value) }
                    if (j.mode == Mode.SCAN) f.scan()
                    if (j.mode == Mode.ACTION && g > 1.05f) { j.best = null; Stack(f.w, f.h, Stack.Mix.MERGE).use { s -> s.add(f); s.finish(Tone(g, .1f, .2f, .2f, 1f, 1)).use { store.frame(it, j.name, settings.quality.value, j.facts) } } }
                    else { j.best = null; if (plan?.ratio == Ratio.R11) { val o = ByteArrayOutputStream(); android.graphics.YuvImage(f.bytes(), ImageFormat.NV21, f.w, f.h, null).compressToJpeg(Rect(((f.w - f.h) / 2) and 1.inv(), 0, (((f.w - f.h) / 2) and 1.inv()) + f.h, f.h), settings.quality.value, o); store.file(o.toByteArray(), j.name, "jpg", "image/jpeg", j.facts, true) } else store.frame(f, j.name, settings.quality.value, j.facts) }
                }
            } finally { j.free() }
        }
        _state.update { it.copy(work = null) }
    }

    // ---------------------------------------------------------------- the sphere asks for one frame at a time

    @Volatile private var sphereWait: ((Frame) -> Unit)? = null
    /** [take] runs on the lab's thread and must close the frame. */
    internal fun sphereShot(take: (Frame) -> Unit, failed: () -> Unit) = handler.post {
        val s = session; val r = photos; if (s == null || r == null || sphereWait != null) { failed(); return@post }
        sphereWait = take
        try {
            val b = base(CameraDevice.TEMPLATE_STILL_CAPTURE); b.addTarget(r.surface); s.capture(b.build(), object : CameraCaptureSession.CaptureCallback() { override fun onCaptureFailed(s: CameraCaptureSession, q: CaptureRequest, e: CaptureFailure) { sphereWait = null; failed() } }, handler); shutter()
            if (!sphereLock) { sphereLock = true; refresh() } // the same light all around, or the seams show
        } catch (_: Exception) { sphereWait = null; failed() }
    }
    fun sphereOver() = handler.post { sphereLock = false; sphereWait = null; refresh() }
    fun inLab(f: () -> Unit) = lab.post(f)
    fun saved(u: Uri) { _last.value = u }

    // ---------------------------------------------------------------- films

    fun filmStart() = handler.post {
        val f = film ?: return@post; if (session == null || _state.value.filming) return@post
        try {
            val x = store.reel(when (plan?.mode) { Mode.SLOW -> "_SLOW"; Mode.LAPSE -> "_LAPSE"; else -> "" }); reel = x; f.begin(x.fd.fileDescriptor, turnNow()) { filmStop() }
            if (settings.sound.value) sounds.play(MediaActionSound.START_VIDEO_RECORDING)
            _state.update { it.copy(filming = true, paused = false, filmedBefore = 0, filmedSince = SystemClock.elapsedRealtime()) }
            refresh(); f.start()
        } catch (e: Exception) { android.util.Log.w(TAG, "film", e); f.stop(); reel?.let(store::drop); reel = null; _state.update { it.copy(filming = false) }; refresh(); trouble.value = Trouble.FILM }
    }
    fun filmPause() = handler.post { val s = _state.value; if (!s.filming) return@post; runCatching { if (s.paused) { film?.resume(); _state.update { it.copy(paused = false, filmedSince = SystemClock.elapsedRealtime()) } } else { film?.pause(); _state.update { it.copy(paused = true, filmedBefore = it.filmedBefore + SystemClock.elapsedRealtime() - it.filmedSince) } } } }
    fun filmStop() = handler.post { endFilm() }
    private fun endFilm() {
        if (!_state.value.filming) return; val ok = film?.stop() == true; val x = reel; reel = null
        _state.update { it.copy(filming = false, paused = false) }; refresh(); if (settings.sound.value) sounds.play(MediaActionSound.STOP_VIDEO_RECORDING)
        if (x != null) lab.post { if (ok) _last.value = store.keep(x) else { store.drop(x); trouble.value = Trouble.FILM } }
    }

    // ---------------------------------------------------------------- looking at the scene

    private val overlays = arrayOfNulls<Bitmap>(2); private var over = 0; private var looked = 0L; private var read = 0L
    private val codes by lazy { com.google.zxing.MultiFormatReader().apply { setHints(mapOf(com.google.zxing.DecodeHintType.POSSIBLE_FORMATS to listOf(com.google.zxing.BarcodeFormat.QR_CODE))) } }

    private fun looker(c: Cam, r: Ratio, most: Int): Surface { val z = c.small(r, most); looks = ImageReader.newInstance(z.width, z.height, ImageFormat.YUV_420_888, 3).apply { setOnImageAvailableListener(::seen, eye) }; return looks!!.surface }

    private fun seen(r: ImageReader) {
        val i = runCatching { r.acquireLatestImage() }.getOrNull() ?: return
        i.use {
            val now = SystemClock.uptimeMillis(); val w = wanted
            if (w != null) { wanted = null; w.complete(runCatching { Frame.of(i).use { f -> val t = turnNow(); val side = t % 180 != 0; val k = minOf(1f, 1024f / maxOf(f.w, f.h)); val bw = ((if (side) f.h else f.w) * k).toInt(); val bh = ((if (side) f.w else f.h) * k).toInt(); val o = ByteArrayOutputStream(); f.bitmap(t, bw, bh).compress(Bitmap.CompressFormat.JPEG, 78, o); o.toByteArray() } }.getOrNull()) }
            if (now - looked < 100) return; looked = now; val y = i.planes[0]; val p = plan ?: return
            val edges = settings.peaking.value && p.mode == Mode.PRO && hand.focus != null; val burnt = settings.zebra.value; var o: Bitmap? = null
            if (edges || burnt) { over = 1 - over; val W = i.width / 4; val H = i.height / 4; o = overlays[over]?.takeIf { it.width == W && it.height == H } ?: Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { overlays[over] = it } }
            _look.value = Look(Native.look(y.buffer, i.width, i.height, y.rowStride, o, edges, burnt), o)
            if (settings.codes.value && now - read > 450 && (p.mode == Mode.AUTO || p.mode == Mode.SCAN)) { read = now; val b = y.buffer; b.rewind(); val d = ByteArray(b.remaining()); b.get(d)
                if (d.size >= y.rowStride * (i.height - 1) + i.width) runCatching { codes.decodeWithState(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(com.google.zxing.PlanarYUVLuminanceSource(if (d.size < y.rowStride * i.height) d.copyOf(y.rowStride * i.height) else d, y.rowStride, i.height, 0, 0, i.width, i.height, false)))).text }.onSuccess { _code.value = it }.also { codes.reset() } }
        }
    }

    companion object { private const val TAG = "Camera" }
}
