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
import io.github.joynix28.camera.core.Quality
import io.github.joynix28.camera.core.Recipe
import io.github.joynix28.camera.core.Recipes
import io.github.joynix28.camera.core.Taste
import io.github.joynix28.camera.core.Tone
import io.github.joynix28.camera.core.Flash
import io.github.joynix28.camera.core.Kind
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.PhotoFormat
import io.github.joynix28.camera.core.Ratio
import io.github.joynix28.camera.core.Settings
import io.github.joynix28.camera.core.Shot
import io.github.joynix28.camera.core.Steady
import io.github.joynix28.camera.core.TrailStyle
import io.github.joynix28.camera.hunt.Vendor
import io.github.joynix28.camera.hunt.Way
import io.github.joynix28.camera.lab.Frame
import io.github.joynix28.camera.lab.Native
import io.github.joynix28.camera.lab.Stack
import io.github.joynix28.camera.lab.Colours
import io.github.joynix28.camera.lab.RawStack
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
data class Plan(val mode: Mode, val camera: String, val ratio: Ratio, val format: PhotoFormat, val raw: Boolean, val film: Cam.FilmSize?, val hevc: Boolean, val hdr: Boolean, val steady: Steady, val lapse: Int, val smooth: Boolean, val tags: Set<String>, val mic: io.github.joynix28.camera.core.Mic, val quality: Quality = Quality.FAST, /** Goes through the painter. */ val paint: Boolean = false, val moving: Boolean = false, /** The lens the raw frames are taken from by name, when several hide behind [camera]. */ val lens: String? = null, /** The whole sensor, asked the way that was found on this phone. */ val way: Way? = null, /** The maker's own settings, chosen among those that were found to do something. */ val sets: Map<String, String> = emptyMap(), /** The kind of session: 0 like everybody. */ val kind: Int = 0) {
    /** What the phone does not announce and was found by trying. Asked exactly as it was then: nothing more goes with it. */
    val hidden: Way? get() = if (mode.films) film?.way else way
    /** Several frames for one photo. */
    val many get() = mode.kind == Kind.BURST || quality != Quality.FAST && mode in SEVERAL
    val bayer get() = quality == Quality.RAW && mode in RAWS
    companion object { private val SEVERAL = setOf(Mode.AUTO, Mode.MACRO, Mode.HIRES, Mode.PRO); /** Where the photo can be made from what the sensor sees. */ val RAWS = SEVERAL + Mode.NIGHT + Mode.PORTRAIT }
}

/** What a photo was taken with. It is finished later, when the camera may already be doing something else. */
internal class Dish(val cam: Cam, val eye: Cam, val plan: Plan, val brush: Brush, val ratio: Ratio, val points: Int, val shines: Boolean, val border: io.github.joynix28.camera.core.Border = io.github.joynix28.camera.core.Border.NONE)

/** The wheels of the Pro mode. Null: the camera decides. */
data class Hand(val iso: Int? = null, val time: Long? = null, val focus: Float? = null, val white: Int? = null)

data class Reading(val iso: Int = 0, val time: Long = 0, val focus: Float = 0f, val af: Int = 0, val flashNeeded: Boolean = false, val faces: Int = 0, val faceSize: Float = 0f, val faceEdge: Boolean = false, /** Left, top, right, bottom, 0..1 of the viewfinder. */ val boxes: List<FloatArray> = emptyList())

/** The small picture used to look at the scene. [d]: mean, black, white, sharpness, then 64 columns. */
class Look(val d: FloatArray, val overlay: Bitmap?)

enum class Trouble { HIDDEN, EFFECTS, /** The photo is there, without its background or its drawing. */ SCENE, /** Not a trouble of ours: somebody has their eyes closed. */ BLINK, MAKER, NO_CAMERA, BUSY, SESSION, SAVE, FILM, MEMORY, NOBODY }

data class State(
    val ready: Boolean = false, /** A picture has come since the last change. */ val seen: Boolean = false, /** What was asked when that picture came. */ val of: Plan? = null, val camera: Cam? = null, val view: Size = Size(4, 3), /** The picture reaches the screen head up, through the painter. */ val painted: Boolean = false, /** The maker's own processing is at work. */ val lent: Boolean = false, val filming: Boolean = false, val paused: Boolean = false, val filmedSince: Long = 0, val filmedBefore: Long = 0,
    /** The lens that really takes the picture, when several stand behind one camera. */ val lens: String? = null, /** The photo is being taken: hold still. */ val hold: Boolean = false, /** Work on a photo: 0..1, or null. */ val work: Float? = null, /** Photos of the burst being taken. */ val row: Int = 0, val holding: Boolean = false, val shots: Int = 0, val dropped: List<String> = emptyList(),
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

    private val painter by lazy { painting = true; Painter(person) }; @Volatile private var painting = false; /** 1: not for this session; 2: this phone's graphics chip will not. */ private var noPaint = 0; private var unpaints = 0
    private var front: Surface? = null // where the camera writes what is seen: the screen, or the painter
    private var maker: Maker? = null; private var ext: Int? = null; private var rewind: Rewind? = null
    /** Style, face, blur: the same on the screen and in the photo. */
    @Volatile internal var brush = Brush(); private set
    internal fun brush(b: Brush) = handler.post { val was = brush.slow; brush = b; if (painting) painter.brush = shown(); if (maker != null || was != b.slow) refresh() }
    /** What the maker blurs is not blurred twice. */
    private fun shown() = brush.let { if (ext == 2) it.sharp() else it }

    private var asked: Plan? = null; private var plan: Plan? = null; private var cam: Cam? = null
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
    /** Beyond what the lens can do: cut out of the photo afterwards. */
    @Volatile private var cut = 1f; @Volatile private var moving = 0f
    private var bayers: ImageReader? = null; private var single = false
    private var ev = 0; private var hand = Hand(); private var torch = false; private var spot: PointF? = null; private var held = false; private var sphereLock = false

    // ---------------------------------------------------------------- the outside

    /** For the tests only: something that never answers. */
    @Volatile var fault = ""
    fun start(p: Plan, z: Float, k: Float = 1f) = handler.post { want = Want(p, z, k); stopping = false; handler.removeCallbacks(turning); change() }

    // A camera that is changed before it has shown anything, or in the middle of a photo, may stay busy for ten seconds and refuse everything.
    // So what is asked waits for the first picture and for the photo, and of several changes in a row only the last one is made.
    private class Want(val p: Plan, val z: Float, val k: Float)
    private var want: Want? = null; private var stopping = false; private var begun = 0L; private var eager = 0L; private val turning = Runnable { change() }
    private fun waking() = SystemClock.uptimeMillis() - begun < 2600 && (opening != null && leaving == null && coming == doors || building || (session != null || maker != null) && seenAge != age)
    private fun shooting() = SystemClock.uptimeMillis() - shotAt < (if (maker != null) 10_000 else 6_000) && (job.let { it != null && !it.over && it.mode != Mode.TRAILS && it.got < it.expected } || pendings.isNotEmpty())
    private var shotAt = 0L
    /** Once the photo being taken is safe. */
    private fun freely(f: () -> Unit) { if (!shooting()) f() else { runCatching { session?.stopRepeating() }; handler.postDelayed({ freely(f) }, 50) } }
    private fun change() {
        val w = want ?: return; val a = asked
        // Painted already, for the maker's sake or for a moving photo: an effect starts nothing again.
        if (a != null && a != w.p && w.p.copy(paint = a.paint) == a && (ext != null || a.moving) && _state.value.painted && (session != null || maker != null)) { asked = w.p; plan = plan?.copy(paint = w.p.paint) }
        if (w.p == asked && (device != null || opening != null) && plan != null) { want = null; cut = w.k; if (painting) painter.beyond = w.k; zoom = w.z; refresh(); _state.update { it.copy(ready = session != null || maker != null, seen = seenAge == age, of = w.p) }; return }
        if (_state.value.ready || _state.value.seen) _state.update { it.copy(ready = false, seen = false) }
        if (waking() || shooting()) { handler.removeCallbacks(turning); handler.postDelayed(turning, 40); return }
        want = null; begin(w.p, w.z, w.k)
    }
    /** The first picture of a session: from here on it can be trusted, and changed. */
    private fun first() {
        if (seenAge == age) return; seenAge = age; tries = 0; plan?.hidden?.let(fails::remove); Journal.note("first picture"); if (want == null) _state.update { it.copy(seen = true, of = asked) }
        // The button was pressed while the camera was turning: the photo is taken now rather than forgotten.
        if (want == null && SystemClock.uptimeMillis() - eager < 4000) { val mine = age; handler.postDelayed({ if (mine == age) { if (plan?.mode?.films == true) filmStart() else shoot() } }, 260) }; if (want == null) eager = 0
    }
    private fun begin(p: Plan, z: Float, k: Float) {
        cut = k; if (painting) painter.beyond = k
        val same = device != null && device?.id == door(p) && ext == null && (plan?.kind ?: 0) == p.kind && (plan?.hidden != null) == (p.hidden != null) && lent(p, rig.cam(p.camera)) == null // the maker's processing and ours do not share an open camera
        if (_state.value.filming) endFilm(); if (noPaint == 1) noPaint = 0; unpaints = 0
        asked = p; plan = real(p); stucks = 0; Journal.note("start ${p.mode} camera ${p.camera}${p.lens?.let { " lens $it" } ?: ""} zoom $z cut $k ${plan?.quality} paint ${p.paint} moving ${p.moving} film ${p.film}"); zoom = z; single = false; spot = null; held = false; ev = 0; sphereLock = false; tries = 0
        dropSession()
        if (!same) { closeDevice(); open(p.camera) } else { cam = rig.cam(p.camera) ?: rig.main; size() }
    }
    /** What is really done, which may be less than what was asked. For the check-up. */
    fun how(): String = plan?.let { p -> "${p.quality}${p.lens?.let { " lens $it" } ?: ""}${if (_state.value.lent) " maker" else ""}${if (_state.value.painted) " painted ${painter.shown}/${painter.given} ${painter.facing}" else ""}" } ?: "nothing"
    /** The same camera, another way. */
    private fun anew() { val p = plan ?: return; val apart = ext != null || lent(p, cam) != null; dropSession(); if (apart) { closeDevice(); open(p.camera) } else size() }
    /** A small picture of the scene without any style, to show what each would do. */
    suspend fun sample(w: Int = 96, h: Int = 128): Bitmap? { val d = CompletableDeferred<Bitmap?>(); if (_state.value.painted && painting) painter.snap(w, h, 0) { d.complete(it) } else return glance()?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }?.let { Bitmap.createScaledBitmap(it, w, h, true) }; return withTimeoutOrNull(900) { d.await() } }
    fun stop() = handler.post { serious = true; lab.post { person.rest() }; want = null; eager = 0; stopping = true; if (_state.value.filming) endFilm(); freely { if (stopping) { stopping = false; plan = null; asked = null; dropSession(); closeDevice(); _state.update { it.copy(ready = false, seen = false, camera = null) } } } }
    /** Same, and only comes back once the camera is free for somebody else. */
    suspend fun stopped() { val d = CompletableDeferred<Unit>(); stop(); fun gone(n: Int) { if (leaving == null && coming == 0 && !stopping || n > 60) d.complete(Unit) else handler.postDelayed({ gone(n + 1) }, 40) }; handler.post { gone(0) }; withTimeoutOrNull(4500) { d.await() } }

    /** The screen says a surface is no more. It may say so after having given the next one: only the one in use matters. */
    fun gone(s: Surface) = handler.post { if (screen === s) shown(null, 0, 0) else Journal.note("an old surface left") }
    fun screen(s: Surface?, w: Int, h: Int) = handler.post { shown(s, w, h) }
    private fun shown(s: Surface?, w: Int, h: Int) { Journal.note("surface ${s != null} $w x $h"); if (s == null) { screen = null; if (painting) painter.screen(null, 0, 0); freely { if (screen == null && (session != null || maker != null)) dropSession() } } else { val new = s !== screen || screenSize != Size(w, h); screen = s; screenSize = Size(w, h); if (new) freely { if (screen === s) { if (session != null || maker != null || building) dropSession(); build() } } } }
    fun zoom(z: Float, k: Float = 1f) = handler.post { val c = cam ?: return@post; want?.let { want = Want(it.p, z, k); return@post }; cut = k; if (painting) painter.beyond = k; zoom = z.coerceIn(c.zoom.lower, c.zoom.upper); refresh() }
    fun light(on: Boolean) = handler.post { torch = on; refresh() }
    fun flash() = handler.post { refresh() }
    fun exposure(steps: Int) = handler.post { val c = cam ?: return@post; ev = steps.coerceIn(c.evs.lower, c.evs.upper); refresh() }
    fun hand(h: Hand) = handler.post { hand = h; refresh() }
    fun reset() = handler.post { spot = null; held = false; ev = 0; refresh() }

    /** @param x 0..1 from the left of the viewfinder, y from the top; [hold] keeps focus and light where they are */
    fun touch(x: Float, y: Float, hold: Boolean) = handler.post {
        val s = session; if (s is CameraConstrainedHighSpeedCaptureSession || s == null && maker == null) return@post
        spot = PointF(x, y); held = false
        if (Build.VERSION.SDK_INT >= 31) maker?.let { m -> refresh(); runCatching { m.once { asks(it); it.ask(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START) } } }
        if (s != null) runCatching {
            val b = base(CameraDevice.TEMPLATE_PREVIEW); targets(b); b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL); s.capture(b.build(), null, handler)
            refresh()
            b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START); b.set(CaptureRequest.CONTROL_AE_PRECAPTURE_TRIGGER, CameraMetadata.CONTROL_AE_PRECAPTURE_TRIGGER_START); s.capture(b.build(), null, handler)
        }
        val here = spot
        if (hold) handler.postDelayed({ if (spot === here) { held = true; _state.update { it.copy(holding = true) }; refresh() } }, 900)
        else handler.postDelayed({ if (spot === here && !held) { spot = null; refresh(cancel = true) } }, 5000)
    }

    fun shoot() = handler.post {
        val p = plan ?: return@post; if (want != null || session == null && maker == null || seenAge != age) { eager = SystemClock.uptimeMillis(); Journal.note("shot asked, waiting"); return@post }; if (maker != null) { lentShot(p); return@post }; if (session == null || job != null) return@post; Journal.note("shot ${p.mode} ${p.quality} zoom $zoom cut $cut")
        when { p.mode.films -> if (_state.value.filming) snapshot(); p.many && !single && !(settings.flash.value == Flash.ON || settings.flash.value == Flash.AUTO && _reading.value.flashNeeded) && (photos != null || bayers != null) -> burst(p); p.mode.kind == Kind.BURST -> burst(p); p.mode.kind == Kind.STILL -> flashThen { still(p) }; else -> Unit }
    }
    /** Trails: enough. */
    fun enough() = handler.post { job?.let { endTrails(it) } }

    /** A small upright JPEG of what is seen now. Null when the viewfinder is off. */
    suspend fun glance(): ByteArray? { val none = maker != null || plan?.hidden != null; if (none && !_state.value.painted) return null; if (none) { val b = CompletableDeferred<Bitmap?>(); val t = motion.turn.value; val z = _state.value.view; val long = 1024; val short = long * z.height / z.width; painter.snap(if (t % 180 == 0) short else long, if (t % 180 == 0) long else short, t) { b.complete(it) }; return withTimeoutOrNull(1500) { b.await() }?.let { x -> ByteArrayOutputStream().also { x.compress(Bitmap.CompressFormat.JPEG, 78, it) }.toByteArray() } }; val d = CompletableDeferred<ByteArray?>(); wanted = d; return withTimeoutOrNull(1500) { d.await() }.also { if (wanted === d) wanted = null } }
    @Volatile private var wanted: CompletableDeferred<ByteArray?>? = null
    fun codeSeen() { _code.value = null }

    // ---------------------------------------------------------------- opening

    @SuppressLint("MissingPermission")
    private fun open(id: String) {
        val c = rig.cam(id) ?: rig.main; if (c == null) { trouble.value = Trouble.NO_CAMERA; return }
        val door = door(id); cam = c; opening = door; begun = SystemClock.uptimeMillis(); val mine = ++doors; size(); if (leaving != null || coming != 0) { next = id; return }
        Journal.note("open $door for ${c.id}"); coming = mine; await(mine)
        try {
            rig.cm.openCamera(door, object : CameraDevice.StateCallback() {
                override fun onOpened(d: CameraDevice) { Journal.note("opened ${d.id}"); if (coming == mine && mine != doors && plan != null && next?.let(::door) == d.id) { next = null; doors = mine } // left, then asked again: this one will do
                    if (mine != doors || plan == null || cam?.let { door(it.id) } != d.id) { if (coming == mine) coming = 0; leave(d); return }; coming = 0; opening = null; device = d; build() }
                override fun onClosed(d: CameraDevice) { Journal.note("closed ${d.id}"); if (leaving === d) left() }
                override fun onDisconnected(d: CameraDevice) { Journal.note("! disconnected ${d.id}"); d.close(); if (device === d) { device = null; dropSession() }; if (coming == mine && mine == doors) { opening = null; again(800L) }; come(mine) }
                override fun onError(d: CameraDevice, e: Int) {
                    Journal.note("! error $e on ${d.id}"); d.close(); come(mine); if (mine == doors && (device === d || opening == d.id)) { device = null; opening = null; dropSession(); again(500L * (tries + 1)) }
                }
            }, handler)
        } catch (e: Exception) { Journal.note("! open", e); coming = 0; opening = null; again(500L) }
    }
    /** A camera takes a moment to leave. Opening it again before it has is what makes some drivers go silent. */
    private fun closeDevice() { device?.let(::leave); device = null; opening = null; next = null; doors++; cam = null }
    private fun leave(d: CameraDevice) { leaving = d; d.close(); handler.postDelayed({ if (leaving === d) { Journal.note("! ${d.id} is slow to leave"); left() } }, 1500) }
    /** Asked of Android and not answered yet: closed in the meantime, it still opens, and only then can it leave. */
    private var coming = 0
    private fun come(n: Int) { if (coming != n) return; coming = 0; if (n != doors && leaving == null) left() }
    private fun await(n: Int) { handler.postDelayed({ if (coming == n) { if (n == doors) await(n) else { Journal.note("! a camera never answered"); come(n) } } }, 3000) }
    private fun again(wait: Long) { if (plan != null && tries++ < 5) handler.postDelayed({ plan?.let { if (device == null && opening == null) open(it.camera) } }, wait) else if (plan != null) trouble.value = Trouble.BUSY }
    private var leaving: CameraDevice? = null; private var next: String? = null; private var doors = 0
    private fun left() { leaving = null; next?.let { next = null; if (plan != null) open(it) } }

    // ---- nobody should ever have to look at a black screen: if no picture comes, something simpler is tried
    private var guards = 0; private var stucks = 0; private var seenAge = -1
    private fun alive() = if (_state.value.painted) painting && painter.count > 0 else seenAge == age && (session != null || maker != null)
    private fun guard() { val g = ++guards; handler.postDelayed({ if (g == guards && plan != null && screen != null && !alive()) { if (shooting()) guard() else stuck() } }, if (ext != null) 6000 else 4500) }
    private fun stuck() {
        val p = plan ?: return; stucks++; Journal.note("! no picture: ${p.mode} ${p.quality} ext $ext painted ${_state.value.painted} device ${device != null} opening $opening building $building session ${session != null} maker ${maker != null} screen $screenSize view ${_state.value.view} valid ${screen?.isValid} times $stucks")
        if (stucks > 6) { trouble.value = Trouble.BUSY; return }; if (device == null) coming = 0 // it never answered: it is not waited for any longer
        if (plain(p)) { dropSession(); closeDevice(); return }
        p.hidden?.let { w -> if (_state.value.painted && noPaint == 0) noPaint = 1 else if (lose(w)) { dropSession(); closeDevice(); return }; dropSession(); closeDevice(); open(p.camera); return }
        if (ext != null) { if (_state.value.painted) noPaint = maxOf(noPaint, 1) else noMaker(p) } // shown as it is first, given up afterwards
        else if (byName(p) && settings.lensWay.value < 2) { dropSession(); closeDevice(); asked = null; settings.lensWay.value++; return } // the deck asks again, another way
        else if (_state.value.painted) noPaint = maxOf(noPaint, 1)
        else if (stucks > 1 && !p.mode.films) when (p.quality) { Quality.RAW -> plan = p.copy(quality = Quality.FUSION); Quality.FUSION -> if (p.mode.kind == Kind.STILL) plan = p.copy(quality = Quality.FAST); else -> Unit }
        dropSession(); val c = plan!!.camera; closeDevice(); open(c)
    }

    /** The graphics chip refuses the paint: a plain viewfinder is better than a black one. The photo is not made by that chip and keeps its effect. */
    private fun unpainted(why: String) { Journal.note("! painting refused: $why"); if (_state.value.filming) endFilm(); noPaint = 2; trouble.value = Trouble.EFFECTS; anew() }
    private fun noMaker(p: Plan) { settings.makerSilent.value = Build.DISPLAY; trouble.value = Trouble.MAKER; plan = p.copy(quality = Quality.RAW) }
    /** Asks a lens hidden behind another camera by its own name. Not every driver takes it. */
    private fun byName(p: Plan) = p.lens != null || p.hidden == null && rig.door(p.camera) != p.camera
    /** Which camera to open: the lens itself, the one it stands behind, or whatever answered during the search. */
    private fun door(p: Plan) = p.hidden?.camera ?: rig.door(p.camera)
    private fun door(id: String) = plan?.takeIf { it.camera == id }?.let(::door) ?: rig.door(id)

    /** The maker's finishes are the first thing to go when the driver refuses. */
    private fun plain(p: Plan): Boolean { if (p.sets.isEmpty() || p.hidden != null) return false; Journal.note("! refused with ${p.sets.keys}"); trouble.value = Trouble.HIDDEN; asked = null; settings.extras.value = emptySet(); return true }

    /** What was found by trying fails: it is tried once more, then forgotten, and the phone's ordinary ways come back. */
    var lost: (Way) -> Unit = {}; private val fails = HashMap<Way, Int>()
    private fun lose(w: Way, sure: Boolean = false): Boolean { val n = (fails[w] ?: 0) + 1; fails[w] = n; Journal.note("! hidden way failed, time $n: $w"); if (n < 2 && !sure) return false; fails.remove(w); trouble.value = Trouble.HIDDEN; asked = null; lost(w); return true }

    /** What the maker lends for this mode, if anything. A blur that cannot be adjusted is no use: the photo is taken plain and blurred here. */
    private fun lent(p: Plan, c: Cam?): Int? { if (p.quality != Quality.MAKER || Build.VERSION.SDK_INT < 31 || c == null || !c.listed || settings.makerSilent.value == Build.DISPLAY) return null; if (fault == "maker") return 0; val e = Maker.wants(p.mode) ?: return null; return if (e == 2 && (2 !in c.lent || !Maker.adjustable(rig.cm, c.id))) 0.takeIf { it in c.lent } else e.takeIf { it in c.lent } }
    private fun real(p: Plan) = if (p.quality == Quality.MAKER && lent(p, rig.cam(p.camera) ?: rig.main) == null) p.copy(quality = Quality.RAW) else p
    private fun ratio(p: Plan) = if (p.mode.films) (if (p.film?.open == true) Ratio.R43 else Ratio.R169) else if (p.mode.kind == Kind.SPHERE || p.bayer || p.way != null) Ratio.R43 else p.ratio.base

    /** Tells the screen what shape is coming; it answers through [screen]. */
    private fun size() {
        val p = plan ?: return; val c = cam ?: return
        ext = lent(p, c); val v = ext?.let { if (Build.VERSION.SDK_INT >= 31) Maker.view(rig.cm, c.id, it, ratio(p)) else null } ?: if (p.mode == Mode.SLOW && p.film != null) Size(p.film.w, p.film.h).let { if (it.width > 1920) Size(1920, 1080) else it } else c.preview(ratio(p))
        _state.update { it.copy(camera = c, view = v, painted = noPaint == 0 && (p.paint || ext != null || p.moving), lent = ext != null, ready = false, holding = false) }
        guard(); build()
    }

    // ---------------------------------------------------------------- the session

    private class Out(val o: OutputConfiguration, val spare: Boolean, val drop: () -> Unit)

    private fun build() {
        val p = plan ?: return; val c = cam ?: return; val d = device ?: return; val s = screen ?: return
        val painted = _state.value.painted; if (building || session != null || maker != null || !s.isValid || screenSize != _state.value.view.let { if (painted) Size(it.height, it.width) else it }) return
        building = true; begun = SystemClock.uptimeMillis(); guard(); Journal.note("build ${p.mode} ${p.quality} painted $painted ext $ext"); val mine = ++age; val outs = ArrayList<Out>(); val r = ratio(p); front = s
        if (painted) try { val v = _state.value.view; val z = if (p.mode.films && p.film != null) c.painted(p.film.w, p.film.h) else v; painter.brush = shown(); painter.beyond = cut; painter.screen(s, v.height, v.width).getOrThrow(); painter.flip = c.front && (p.mode.films || !settings.mirror.value); front = painter.open(z.width, z.height, c.turn, c.front); painter.frozen = fault == "painter"; painter.began = { handler.post { if (mine == age) first() } }; painter.refused = { why -> handler.post { if (mine == age) unpainted(why) } }; painter.peek = if (ext != null || p.hidden != null) { y, w, h -> eye.post { study(y, w, h, w); smiles { Frame.grey(y, w, h, w) } } } else null }
        catch (e: Exception) { Journal.note("! painter", e); building = false; painter.screen(null, 0, 0); if (++unpaints < 4) handler.postDelayed({ if (mine == age) build() }, 150L * unpaints) else { noPaint = 1; size() }; return } // the screen may still be in somebody's hands
        ext?.let { x -> if (Build.VERSION.SDK_INT >= 31) try { lend(p, c, d, x, mine); return } catch (e: Exception) { Journal.note("! maker", e); building = false; dropSession(); if (!easier()) trouble.value = Trouble.SESSION; return } }
        try {
            outs += Out(OutputConfiguration(front!!), false) {}
            if (p.mode.films) {
                val f = p.film ?: c.films.firstOrNull() ?: Cam.FilmSize(1280, 720, 30); val alone = f.way != null; val hevc = p.hevc || f.w.toLong() * f.h > 9_000_000
                val t = when (p.mode) { Mode.SLOW -> Tape(f.w, f.h, 30, f.fps.toDouble(), p.hevc); Mode.LAPSE -> Tape(f.w, f.h, 30, 30.0 / p.lapse, hevc); else -> Tape(f.w, f.h, f.fps, null, hevc || p.hdr, p.hdr && c.hlg && !alone, p.mic) }
                val input = MediaCodec.createPersistentInputSurface(); persistent = input; filmTape = t; film = Film(ctx, t, input).also { it.warm() }
                if (!painted) outs += Out(OutputConfiguration(input), false) {}
                if (!alone && (p.mode == Mode.VIDEO || p.mode == Mode.CINEMA) && f.fps <= 60 && f.w <= 4096) c.still(ImageFormat.JPEG, r, 9_000_000)?.let { z -> photos = jpegs(z, ImageFormat.JPEG); outs += Out(OutputConfiguration(photos!!.surface), true) { photos?.close(); photos = null } }
                if (!alone && f.fps <= 30) looker(c, r, 640).let { outs += Out(OutputConfiguration(it), true) { looks?.close(); looks = null } }
                if (Build.VERSION.SDK_INT >= 33 && t.hdr) outs.take(2).forEach { it.o.dynamicRangeProfile = DynamicRangeProfiles.HLG10 }
            } else if (p.way != null) p.way.let { w ->
                // The viewfinder and the photo, as when it was found to work, and nothing else.
                wholeSensor = true; single = w.format == ImageFormat.JPEG; val z = Size(w.w, w.h)
                val got = if (single) jpegs(z, w.format, w.usage) else ImageReader.newInstance(w.w, w.h, w.format, 2, w.usage).apply { setOnImageAvailableListener(::arrived, lab) }; if (w.format == ImageFormat.RAW_SENSOR) bayers = got else photos = got
                outs += Out(OutputConfiguration(got.surface), false) {}
            } else {
                val from = p.lens?.let(rig::cam) ?: c; val bayer = p.bayer && from.raw && c.manual; single = p.mode.kind == Kind.STILL && p.many && !c.manual
                val yuv = (p.many && !single && !bayer) || p.mode.kind == Kind.SPHERE; val all = if (p.mode == Mode.HIRES) c.whole(ImageFormat.JPEG) else null
                // Never the driver's own Ultra HDR: beside other streams it freezes some phones (Xiaomi 15, Android 17). The light above white is drawn here.
                val fmt = when { all != null || bayer -> ImageFormat.JPEG; yuv -> ImageFormat.YUV_420_888; p.format == PhotoFormat.HEIC && !p.moving && c.still(ImageFormat.HEIC, r) != null -> ImageFormat.HEIC; else -> ImageFormat.JPEG }
                val z = all?.first ?: c.still(fmt, r, if (p.mode.kind == Kind.SPHERE) 3_200_000 else if (yuv) 13_000_000 else Cam.USUAL) ?: Size(1280, 960); wholeSensor = all?.second == true
                if (bayer) from.still(ImageFormat.RAW_SENSOR, Ratio.R43, Long.MAX_VALUE)!!.let { q -> bayers = ImageReader.newInstance(q.width, q.height, ImageFormat.RAW_SENSOR, 4).apply { setOnImageAvailableListener(::arrived, lab) }; outs += Out(OutputConfiguration(bayers!!.surface).also { if (p.lens != null) it.setPhysicalCameraId(p.lens) }, false) {} }
                photos = if (yuv) ImageReader.newInstance(z.width, z.height, fmt, 5).apply { setOnImageAvailableListener(::arrived, lab) } else jpegs(z, fmt)
                val shot = Out(OutputConfiguration(photos!!.surface).also { if (wholeSensor && Build.VERSION.SDK_INT >= 31) it.addSensorPixelModeUsed(CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION) }, bayer) { photos?.close(); photos = null }; if (!bayer) outs += shot
                looker(c, r, if (yuv || bayer) 640 else 1280).let { outs += Out(OutputConfiguration(it), true) { looks?.close(); looks = null } }; if (bayer) outs += shot // the first to go when there is no room for all
                if (p.raw && c.raw && p.mode == Mode.PRO && !bayer) c.still(ImageFormat.RAW_SENSOR, Ratio.R43, Long.MAX_VALUE)?.let { q -> raws = ImageReader.newInstance(q.width, q.height, ImageFormat.RAW_SENSOR, 2).apply { setOnImageAvailableListener({ rawArrived(it) }, lab) }; outs += Out(OutputConfiguration(raws!!.surface), true) { raws?.close(); raws = null } }
            }
            if (painted && p.moving && !p.mode.films) rewinds()
            // A lens behind another camera: every picture must be taken from it, not from the one the driver prefers.
            if (d.id != c.id) outs.forEach { it.o.setPhysicalCameraId(c.id) }
            ask(d, outs, mine)
        } catch (e: Exception) { Journal.note("! build", e); building = false; dropSession(); if (!easier()) trouble.value = Trouble.SESSION }
    }

    private fun jpegs(z: Size, fmt: Int, usage: Long = 0) = (if (usage != 0L) ImageReader.newInstance(z.width, z.height, fmt, 3, usage) else ImageReader.newInstance(z.width, z.height, fmt, 4)).apply { setOnImageAvailableListener({ r -> jpegArrived(r, fmt) }, lab) }

    private fun ask(d: CameraDevice, outs: MutableList<Out>, mine: Int) {
        val fast = plan?.mode == Mode.SLOW; val type = if (fast) SessionConfiguration.SESSION_HIGH_SPEED else plan?.kind ?: SessionConfiguration.SESSION_REGULAR; val odd = plan?.let { it.kind != 0 || it.hidden != null } == true
        fun again() { val i = outs.indexOfLast { it.spare }; if (i < 0 || device !== d) { building = false; dropSession(); if (device === d && !easier()) { if (tries++ < 3) { Journal.note("closed and opened again"); val c = plan?.camera; closeDevice(); if (c != null) open(c) } else trouble.value = Trouble.SESSION } } else { outs.removeAt(i).drop(); ask(d, outs, mine) } }
        val conf = SessionConfiguration(type, outs.map { it.o }, exec, object : CameraCaptureSession.StateCallback() {
            override fun onConfigured(s: CameraCaptureSession) { if (mine != age || device !== d) { runCatching { s.close() }; return }; building = false; session = s; begun = SystemClock.uptimeMillis(); Journal.note("session ready, ${outs.size} outputs"); refresh(); _state.update { it.copy(ready = true) } }
            override fun onConfigureFailed(s: CameraCaptureSession) { Journal.note("! session refused, ${outs.size} outputs"); if (mine == age) again() }
        })
        // The driver knows before it tries. Some do not answer the question: then it is tried.
        if (!fast && !odd && runCatching { @Suppress("DEPRECATION") d.isSessionConfigurationSupported(conf) }.getOrDefault(true) == false && outs.any { it.spare }) { again(); return }
        if (!fast) runCatching { conf.sessionParameters = base(if (plan?.mode?.films == true) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW).build() }
        if (fault == "session" && plan?.quality != Quality.FAST) return
        try { d.createCaptureSession(conf) } catch (e: Exception) { Journal.note("! session", e); again() }
    }

    /** The driver refused: asks for less rather than showing nothing. RAW, then several frames, then one. */
    private fun easier(): Boolean { val p = plan ?: return false; p.hidden?.let { w -> if (lose(w)) return true; closeDevice(); open(p.camera); return true }; if (plain(p)) return true; if (byName(p) && settings.lensWay.value < 2) { Journal.note("no lens by name, way ${settings.lensWay.value}"); asked = null; settings.lensWay.value++; return true }; val q = when { p.quality == Quality.MAKER -> Quality.RAW; p.quality == Quality.RAW -> Quality.FUSION; p.quality == Quality.FUSION && p.mode.kind == Kind.STILL -> Quality.FAST; else -> return false }; Journal.note("easier: $q"); plan = p.copy(quality = q); if (p.quality == Quality.MAKER) { closeDevice(); ext = null; open(p.camera) } else size(); return true }

    private fun dropSession() {
        age++; building = false; job?.let { j -> lab.post { if (!j.over) { if (j.got > 0) finish(j) else { j.over = true; j.free() } } } }; job = null
        session?.let { runCatching { it.stopRepeating() }; runCatching { it.close() } }; session = null; if (Build.VERSION.SDK_INT >= 31) maker?.close(); maker = null; pendings.clear()
        if (painting) { painter.peek = null; painter.film(null); painter.tape(null); painter.shut() }; rewind?.close(); rewind = null
        val old = listOfNotNull(photos, raws, looks, bayers); photos = null; raws = null; bayers = null; looks = null
        // Closed where they are read, never under somebody's feet, and not before the driver has given back the pictures still on their way.
        old.forEach { r -> r.setOnImageAvailableListener(null, null); lab.postDelayed({ eye.post { runCatching { r.close() } } }, LINGER) }
        film = null; persistent?.let { x -> handler.postDelayed({ x.release() }, LINGER) }; persistent = null
        _state.update { it.copy(ready = false, seen = false, work = null, hold = false) }
    }

    // ---------------------------------------------------------------- requests

    private fun base(template: Int): CaptureRequest.Builder {
        val d = device!!; val c = cam!!; val p = plan!!; val b = d.createCaptureRequest(template)
        fun has(k: CaptureRequest.Key<*>) = k.name in c.keys
        b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)
        // Behind another camera the zoom is that camera's: wide enough for the lens to show all it sees, the rest is cut here.
        val door = if (d.id == c.id) null else rig.cam(d.id)
        if (door != null) { if (Build.VERSION.SDK_INT >= 30) b.set(CaptureRequest.CONTROL_ZOOM_RATIO, minOf(1f, c.mm / door.mm).coerceAtLeast(door.zoom.lower)) }
        else if (Build.VERSION.SDK_INT >= 30 && has(CaptureRequest.CONTROL_ZOOM_RATIO)) b.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
        else { val a = c.array; val w = (a.width() / zoom).toInt(); val h = (a.height() / zoom).toInt(); b.set(CaptureRequest.SCALER_CROP_REGION, Rect((a.width() - w) / 2, (a.height() - h) / 2, (a.width() + w) / 2, (a.height() + h) / 2)) }
        // Focus
        val afs = c.c[android.hardware.camera2.CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES]?.toSet().orEmpty()
        val byWheel = p.mode == Mode.PRO || p.mode == Mode.CINEMA; val focus = hand.focus?.takeIf { byWheel }
        val af = when { focus != null -> CameraMetadata.CONTROL_AF_MODE_OFF; spot != null && p.mode != Mode.MACRO -> CameraMetadata.CONTROL_AF_MODE_AUTO; p.mode == Mode.MACRO && CameraMetadata.CONTROL_AF_MODE_MACRO in afs && spot != null -> CameraMetadata.CONTROL_AF_MODE_MACRO; p.mode.films -> CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO; else -> CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE }
        if (af in afs) b.set(CaptureRequest.CONTROL_AF_MODE, af); if (focus != null) b.set(CaptureRequest.LENS_FOCUS_DISTANCE, focus)
        spot?.let { s -> val m = arrayOf(meter(s)); if ((c.c[android.hardware.camera2.CameraCharacteristics.CONTROL_MAX_REGIONS_AF] ?: 0) > 0) b.set(CaptureRequest.CONTROL_AF_REGIONS, m); if ((c.c[android.hardware.camera2.CameraCharacteristics.CONTROL_MAX_REGIONS_AE] ?: 0) > 0) b.set(CaptureRequest.CONTROL_AE_REGIONS, m) }
        // Light
        val h = hand; val byHand = byWheel && c.manual && (h.iso != null || h.time != null)
        if (byHand) manual(b, h.time ?: _reading.value.time.takeIf { it > 0 } ?: 10_000_000, h.iso ?: _reading.value.iso.takeIf { it > 0 } ?: 100)
        else {
            val f = settings.flash.value; b.set(CaptureRequest.CONTROL_AE_MODE, if (!c.hasFlash || p.mode.kind != Kind.STILL) CameraMetadata.CONTROL_AE_MODE_ON else when (f) { Flash.AUTO -> CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH; Flash.ON -> CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH; else -> CameraMetadata.CONTROL_AE_MODE_ON })
            b.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, ev); b.set(CaptureRequest.CONTROL_AE_LOCK, held || sphereLock)
        }
        if (template == CameraDevice.TEMPLATE_STILL_CAPTURE) {
            // The best the phone's own circuits can do on each frame, whatever the time it takes.
            fun best(k: CaptureRequest.Key<Int>, modes: IntArray?, v: Int) { if (modes?.contains(v) == true) b.set(k, v) }
            best(CaptureRequest.NOISE_REDUCTION_MODE, c.c[android.hardware.camera2.CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES], CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY); if (p.many) best(CaptureRequest.NOISE_REDUCTION_MODE, c.c[android.hardware.camera2.CameraCharacteristics.NOISE_REDUCTION_AVAILABLE_NOISE_REDUCTION_MODES], CameraMetadata.NOISE_REDUCTION_MODE_MINIMAL) // cleaned one by one, the frames lose the fine textures that joining them would have saved
            best(CaptureRequest.EDGE_MODE, c.c[android.hardware.camera2.CameraCharacteristics.EDGE_AVAILABLE_EDGE_MODES], if (p.many) CameraMetadata.EDGE_MODE_OFF else CameraMetadata.EDGE_MODE_HIGH_QUALITY)
            best(CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE, c.c[android.hardware.camera2.CameraCharacteristics.COLOR_CORRECTION_AVAILABLE_ABERRATION_MODES], CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY); best(CaptureRequest.HOT_PIXEL_MODE, c.c[android.hardware.camera2.CameraCharacteristics.HOT_PIXEL_AVAILABLE_HOT_PIXEL_MODES], CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY); best(CaptureRequest.TONEMAP_MODE, c.c[android.hardware.camera2.CameraCharacteristics.TONEMAP_AVAILABLE_TONE_MAP_MODES], CameraMetadata.TONEMAP_MODE_HIGH_QUALITY)
            if (bayers != null && c.c[android.hardware.camera2.CameraCharacteristics.STATISTICS_INFO_AVAILABLE_LENS_SHADING_MAP_MODES]?.contains(1) == true) b.set(CaptureRequest.STATISTICS_LENS_SHADING_MAP_MODE, CameraMetadata.STATISTICS_LENS_SHADING_MAP_MODE_ON)
        }
        if (torch && c.hasFlash) b.set(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_TORCH)
        val w = hand.white; b.set(CaptureRequest.CONTROL_AWB_MODE, if (byWheel && w != null) w else CameraMetadata.CONTROL_AWB_MODE_AUTO); if (sphereLock) b.set(CaptureRequest.CONTROL_AWB_LOCK, true)
        rate(c, p)?.let { b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
        // Shaking. A photo has the lens for it; a film has the picture as well.
        val vs = when { p.film?.way?.steady == false && p.mode.films || !p.mode.films || p.mode == Mode.SLOW || p.mode == Mode.LAPSE && p.steady == Steady.OFF || p.steady == Steady.OFF -> CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF; p.steady == Steady.STRONG && 2 in c.steady -> 2; 1 in c.steady -> CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON; else -> CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF }
        if (vs in c.steady) b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, vs)
        if (vs == 0 && c.c[android.hardware.camera2.CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION]?.contains(1) == true) b.set(CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE, CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)
        val fm = c.c[android.hardware.camera2.CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES]; if (fm?.contains(1) == true) b.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE)
        if (p.sets.isNotEmpty()) Vendor.put(b, p.sets)
        if (p.tags.isNotEmpty()) { val no = XiaomiTags.put(b, c, p.tags, template == CameraDevice.TEMPLATE_STILL_CAPTURE); if (no.isNotEmpty() && no != _state.value.dropped) _state.update { it.copy(dropped = no) } }
        return b
    }

    private fun manual(b: CaptureRequest.Builder, time: Long, iso: Int) {
        val c = cam!!; val t = time.coerceIn(c.times!!.lower, c.times.upper)
        b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF); b.set(CaptureRequest.SENSOR_EXPOSURE_TIME, t); b.set(CaptureRequest.SENSOR_SENSITIVITY, iso.coerceIn(c.isos!!.lower, c.isos.upper)); b.set(CaptureRequest.SENSOR_FRAME_DURATION, maxOf(t, plan?.film?.takeIf { plan?.mode?.films == true }?.let { 1_000_000_000L / it.fps } ?: 33_333_333L))
        b.set(CaptureRequest.CONTROL_AE_LOCK, false)
    }

    private fun rate(c: Cam, p: Plan): Range<Int>? {
        if (p.mode == Mode.SLOW) { val f = p.film?.fps ?: return null; return if (_state.value.filming) Range(f, f) else Range(30, f) }
        if (p.mode == Mode.VIDEO || p.mode == Mode.CINEMA) { val f = p.film?.fps ?: 30; if (p.hidden != null) return Range(f, f); return c.rates.find { it.lower == f && it.upper == f } ?: c.rates.filter { it.upper == f }.maxByOrNull { it.lower } }
        val top = if (p.smooth && !brush.slow && c.rates.any { it.upper == 60 } && !p.mode.films && p.mode.kind != Kind.SPHERE && p.mode != Mode.TRAILS) 60 else 30
        return c.rates.filter { it.upper == top && it.lower <= 30 }.minByOrNull { it.lower } ?: c.rates.filter { it.upper == 30 }.minByOrNull { it.lower }
    }

    /** From the viewfinder, upright, to the sensor, which lies on its side; and mirrored in front. */
    private fun meter(s: PointF): MeteringRectangle {
        val c = cam!!; val u = if (c.front) 1 - s.x else s.x; val v = s.y
        val (x, y) = when (c.turn) { 90 -> v to 1 - u; 270 -> 1 - v to u; 180 -> 1 - u to 1 - v; else -> u to v }
        val a = c.array; val view = _state.value.view; var w = a.width().toFloat(); var h = a.height().toFloat(); if (w * view.height > h * view.width) w = h * view.width / view.height else h = w * view.height / view.width
        val side = (w * .09f).toInt(); val cx = a.width() / 2f + (x - .5f) * w; val cy = a.height() / 2f + (y - .5f) * h
        return MeteringRectangle((cx - side / 2).toInt().coerceIn(0, a.width() - side - 1), (cy - side / 2).toInt().coerceIn(0, a.height() - side - 1), side, side, MeteringRectangle.METERING_WEIGHT_MAX - 1)
    }

    /** The way back: from the sensor to the viewfinder. */
    private fun box(r: Rect): FloatArray {
        val c = cam ?: return FloatArray(4); val a = c.array; val view = _state.value.view; var w = a.width().toFloat(); var h = a.height().toFloat(); if (w * view.height > h * view.width) w = h * view.width / view.height else h = w * view.height / view.width
        fun at(x: Int, y: Int): Pair<Float, Float> { val X = (x - a.width() / 2f) / w + .5f; val Y = (y - a.height() / 2f) / h + .5f; val (u, v) = when (c.turn) { 90 -> 1 - Y to X; 270 -> Y to 1 - X; 180 -> 1 - X to 1 - Y; else -> X to Y }; return (if (c.front) 1 - u else u) to v }
        val (x0, y0) = at(r.left, r.top); val (x1, y1) = at(r.right, r.bottom); return floatArrayOf(minOf(x0, x1), minOf(y0, y1), maxOf(x0, x1), maxOf(y0, y1))
    }

    private fun targets(b: CaptureRequest.Builder, still: Boolean = false) { front?.let(b::addTarget); looks?.let { b.addTarget(it.surface) }; if (_state.value.filming && !_state.value.painted) persistent?.let(b::addTarget); if (still) photos?.let { b.addTarget(it.surface) } }

    private fun refresh(cancel: Boolean = false) {
        if (Build.VERSION.SDK_INT >= 31) maker?.let { m -> runCatching { m.show { asks(it) } }.onFailure { Journal.note("! maker view", it) }; if (!held && _state.value.holding) _state.update { it.copy(holding = false) }; return }
        val s = session ?: return; val p = plan ?: return; val j = job
        try {
            if (s is CameraConstrainedHighSpeedCaptureSession) { val b = base(CameraDevice.TEMPLATE_RECORD); front?.let(b::addTarget); if (_state.value.filming) persistent?.let(b::addTarget); s.setRepeatingBurst(s.createHighSpeedRequestList(b.build()), results, handler); return }
            if (j != null && j.mode == Mode.TRAILS) { val b = base(CameraDevice.TEMPLATE_PREVIEW); targets(b, true); if (cam!!.manual) manual(b, j.shot.time, j.shot.iso); s.setRepeatingRequest(b.build(), results, handler); return }
            val b = base(if (p.mode.films) CameraDevice.TEMPLATE_RECORD else CameraDevice.TEMPLATE_PREVIEW); targets(b)
            if (cancel) { b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_CANCEL); s.capture(b.build(), null, handler); b.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE) }
            s.setRepeatingRequest(b.build(), results, handler)
            if (!held && _state.value.holding) _state.update { it.copy(holding = false) }
        } catch (e: Exception) { Journal.note("! request", e) }
    }

    private val results = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, r: TotalCaptureResult) { waiting?.invoke(r); if (s === session || session is CameraConstrainedHighSpeedCaptureSession) { if (!_state.value.painted) first(); heard(r) } } // painted, it counts once it is on the screen
    }
    private var readAt = 0L
    /** What was measured by one lens in particular, when it was asked by its name. */
    private fun part(r: TotalCaptureResult, id: String?): CaptureResult = (if (id == null) null else if (Build.VERSION.SDK_INT >= 31) r.physicalCameraTotalResults[id] else @Suppress("DEPRECATION") r.physicalCameraResults[id]) ?: r
    private fun heard(all: TotalCaptureResult) {
            val now = SystemClock.uptimeMillis(); if (now - readAt < 90) return; val r = part(all, cam?.id?.takeIf { it != device?.id }); readAt = now; if (painting) painter.held = motion.turn.value
            val a = cam?.array ?: return; val f = r[CaptureResult.STATISTICS_FACES]?.toList().orEmpty().filter { it.score > 40 }; val big = f.maxByOrNull { it.bounds.width() * it.bounds.height() }?.bounds
            val m = a.width() * .015f
            if (Build.VERSION.SDK_INT >= 29) (cam?.id?.takeIf { it != device?.id } ?: all[CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID]).let { id -> if (id != _state.value.lens) _state.update { it.copy(lens = id) } }
            _reading.value = Reading(r[CaptureResult.SENSOR_SENSITIVITY] ?: 0, r[CaptureResult.SENSOR_EXPOSURE_TIME] ?: 0, r[CaptureResult.LENS_FOCUS_DISTANCE] ?: 0f, r[CaptureResult.CONTROL_AF_STATE] ?: 0, r[CaptureResult.CONTROL_AE_STATE] == CameraMetadata.CONTROL_AE_STATE_FLASH_REQUIRED,
                f.size, big?.let { it.width().toFloat() * it.height() / (a.width().toFloat() * a.height()) } ?: 0f, big?.let { it.left < m || it.top < m || it.right > a.width() - m || it.bottom > a.height() - m } ?: false, f.take(6).map { box(it.bounds) })
    }
    private var waiting: ((TotalCaptureResult) -> Unit)? = null

    // ---------------------------------------------------------------- the maker's own processing

    @androidx.annotation.RequiresApi(31)
    private fun lend(p: Plan, c: Cam, d: CameraDevice, x: Int, mine: Int) {
        if (fault == "maker") return; val r = ratio(p); val shining = p.format == PhotoFormat.ULTRA_HDR && !p.moving; val best = if (shining) Maker.photo(rig.cm, c.id, x, r, ImageFormat.JPEG_R) else null; val fmt = if (best != null) ImageFormat.JPEG_R else ImageFormat.JPEG
        val z = best ?: Maker.photo(rig.cm, c.id, x, r, ImageFormat.JPEG) ?: throw IllegalStateException("no size"); photos = jpegs(z, fmt); if (p.moving && _state.value.painted) rewinds(); Journal.note("maker $x, photo $z, format $fmt, view ${_state.value.view}")
        maker = Maker(d, rig.cm, x, front!!, photos!!.surface, exec, { m -> if (mine == age && maker === m) { building = false; tries = 0; Journal.note("maker ready"); refresh(); _state.update { it.copy(ready = true) } } }, { if (mine == age) { Journal.note("! maker refused"); building = false; dropSession(); easier() } }, ::heard)
    }
    private fun rewinds() { runCatching { val v = _state.value.view; val w = 1080; Rewind(w, (w * v.width / v.height + 15) / 16 * 16).also { rewind = it; painter.tape(it.input, it.w, it.h).getOrThrow() } }.onFailure { android.util.Log.w(TAG, "moving photo", it); rewind?.close(); rewind = null } }

    @androidx.annotation.RequiresApi(31)
    private fun Maker.asks(b: CaptureRequest.Builder) {
        val c = cam ?: return; b.ask(CaptureRequest.CONTROL_ZOOM_RATIO, zoom); b.ask(CaptureRequest.CONTROL_AF_MODE, if (spot != null) CameraMetadata.CONTROL_AF_MODE_AUTO else CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE); b.ask(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, ev); b.ask(CaptureRequest.CONTROL_AE_LOCK, held)
        spot?.let { val m = arrayOf(meter(it)); b.ask(CaptureRequest.CONTROL_AF_REGIONS, m); b.ask(CaptureRequest.CONTROL_AE_REGIONS, m) }
        if (c.hasFlash) { if (settings.flash.value == Flash.AUTO) b.ask(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH); if (torch) b.ask(CaptureRequest.FLASH_MODE, CameraMetadata.FLASH_MODE_TORCH) }
        if (Build.VERSION.SDK_INT >= 34 && ext == 2) b.ask(CaptureRequest.EXTENSION_STRENGTH, (brush.blur * 100).toInt().coerceIn(0, 100))
    }

    private fun lentShot(p: Plan) {
        val m = maker ?: return; if (pendings.isNotEmpty() || !_state.value.ready || Build.VERSION.SDK_INT < 31) { Journal.note("maker is busy"); return }; Journal.note("maker shot, ext $ext zoom $zoom"); shotAt = SystemClock.uptimeMillis(); val from = shotAt; val t = System.currentTimeMillis(); val f = facts(t)
        val pend = Pending(dish(p), f, store.name("IMG_", t, when (p.mode) { Mode.NIGHT -> "_NIGHT"; Mode.PORTRAIT -> "_PORTRAIT"; else -> "" } + tail), cut, moment(), p.mode == Mode.PORTRAIT && ext != 2); pendings += pend; _state.update { it.copy(work = .05f, hold = p.mode == Mode.NIGHT) }
        fun lost(why: String) { if (pendings.remove(pend)) { Journal.note("! maker photo: $why after ${SystemClock.uptimeMillis() - from} ms"); _state.update { it.copy(work = null, hold = false) }
            // No photo came: the phone's own frames are used from now on, and the photo is taken again at once.
            if (maker === m) { settings.makerLost.value++; if (settings.makerLost.value >= 2) settings.makerSilent.value = Build.DISPLAY; trouble.value = Trouble.MAKER; plan = p.copy(quality = Quality.RAW); dropSession(); closeDevice(); eager = SystemClock.uptimeMillis(); open(p.camera) } } }
        try { m.shoot({ b -> asks(b); b.ask(CaptureRequest.JPEG_ORIENTATION, f.turn); b.ask(CaptureRequest.JPEG_QUALITY, settings.quality.value.toByte()); f.place?.let { b.ask(CaptureRequest.JPEG_GPS_LOCATION, it) } }, { Journal.note("maker photo taken"); shutter() }, { n -> if (n >= 100) Journal.note("maker photo processed"); _state.update { if (it.work == null) it else it.copy(work = (n / 100f).coerceIn(.05f, .9f)) } }, { lost("failed") }) } catch (e: Exception) { lost("$e") }
        handler.postDelayed({ lost("too long") }, if (p.mode == Mode.NIGHT) 16_000 else 9_000)
    }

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

    private fun dish(p: Plan) = Dish(cam!!, p.lens?.let(rig::cam) ?: cam!!, p, brush, settings.ratio.value, settings.points.value, settings.format.value == PhotoFormat.ULTRA_HDR && rewind == null, if (p.mode.films || p.mode == Mode.SCAN) io.github.joynix28.camera.core.Border.NONE else settings.border.value)
    private fun turnNow(): Int { val c = cam ?: return 0; val d = if (c.front) -motion.turn.value else motion.turn.value; return (c.turn + d + 720) % 360 }
    private fun facts(t: Long, iso: Int = 0, time: Long = 0, turn: Int = turnNow()) = Facts(t, turn, cam?.front == true && settings.mirror.value, iso, time, seeing()?.aperture ?: 0f, seeing()?.focal ?: 0f, ((cam?.mm ?: 0f) * zoom * cut).toInt(), if (settings.place.value) place() else null)

    /** The lens the photo comes from. */
    private fun seeing(): Cam? = (plan?.lens ?: _state.value.lens)?.let(rig::cam)?.takeIf { it.focal > 0 } ?: cam
    private class Pending(val dish: Dish, val facts: Facts, val name: String, val k: Float = 1f, val at: Long = 0, val portrait: Boolean = false)
    /** When the button was pressed, on the clock of the film that never stops. */
    private fun moment(): Long {
        val w = rewind ?: return 0; val at = painter.now / 1000; if (at <= 0) return 0; val f = java.io.File(ctx.cacheDir, "moving-$at.mp4")
        // Written at once: once the photo is developed, what came before the button would be forgotten.
        val t = java.util.concurrent.FutureTask { val p = w.write(at, f); if (p >= 0) f to p else null }; tapes[at] = t; Thread(t, "moving").start(); return at
    }
    private val tapes = java.util.concurrent.ConcurrentHashMap<Long, java.util.concurrent.FutureTask<Pair<java.io.File, Long>?>>()
    private val tail get() = if (rewind != null) "_MP" else ""
    private val pendings = java.util.concurrent.ConcurrentLinkedQueue<Pending>()
    private val rawResults = java.util.concurrent.ConcurrentHashMap<Long, Pair<TotalCaptureResult, Pending>>(); private val rawImages = HashMap<Long, android.media.Image>()

    private fun still(p: Plan, tail: String = "", then: () -> Unit = {}) {
        val s = session ?: return; val reader = photos ?: return; shotAt = SystemClock.uptimeMillis(); val t = if (tail.isEmpty()) System.currentTimeMillis() else rowStart
        try {
            val b = base(CameraDevice.TEMPLATE_STILL_CAPTURE); b.addTarget(reader.surface); if (tail.isEmpty()) raws?.let { b.addTarget(it.surface) }; if (wholeSensor && p.way == null && Build.VERSION.SDK_INT >= 31) b.set(CaptureRequest.SENSOR_PIXEL_MODE, CameraMetadata.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION); p.way?.let { w -> Vendor.put(b, w.still) }
            val f = facts(t); b.set(CaptureRequest.JPEG_ORIENTATION, f.turn); b.set(CaptureRequest.JPEG_QUALITY, settings.quality.value.toByte()); f.place?.let { b.set(CaptureRequest.JPEG_GPS_LOCATION, it) }
            if (CaptureRequest.CONTROL_ENABLE_ZSL.name in cam!!.keys && raws == null && settings.flash.value != Flash.ON && p.mode == Mode.AUTO && p.quality == Quality.FAST) b.set(CaptureRequest.CONTROL_ENABLE_ZSL, true)
            val pend = Pending(dish(p), f, store.name("IMG_", t, tail.ifEmpty { this.tail }), cut, if (tail.isEmpty()) moment() else 0L, p.mode == Mode.CINEMA && brush.blur > 0); pendings += pend
            s.capture(b.build(), object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureStarted(s: CameraCaptureSession, q: CaptureRequest, ts: Long, n: Long) { shutter() }
                override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, r: TotalCaptureResult) { then(); if (raws != null && tail.isEmpty()) { rawResults[r[CaptureResult.SENSOR_TIMESTAMP] ?: 0] = r to pend; lab.post { pairRaw() } } }
                override fun onCaptureFailed(s: CameraCaptureSession, q: CaptureRequest, e: CaptureFailure) { Journal.note("! photo failed ${e.reason}"); pendings.remove(pend); pressing = false; if (p.way != null) forsaken(p.way) else trouble.value = Trouble.SAVE }
            }, handler)
            // Nothing is announced about these: the photo may never come, and nobody would say so.
            p.way?.let { w -> handler.postDelayed({ if (pendings.remove(pend)) { Journal.note("! no photo from the whole sensor"); forsaken(w) } }, 9000) }
        } catch (e: Exception) { Journal.note("! still", e); trouble.value = Trouble.SAVE }
    }
    /** No photo came the way that was found: the usual one takes it at once. */
    private fun forsaken(w: Way) { if (plan?.way != w) return; eager = SystemClock.uptimeMillis(); lose(w, true); dropSession(); closeDevice() }
    // The finger stays on the button: one photo after the other until it leaves, thirty at most.
    @Volatile private var rowTake: ((Frame) -> Unit)? = null
    @Volatile private var pressing = false; private var rowStart = 0L
    fun rowBegin() = handler.post { val p = plan ?: return@post; if (want != null || seenAge != age) return@post; if (session == null || p.mode.kind != Kind.STILL || p.mode == Mode.HIRES || pressing || photos == null || job != null) { if (maker != null && !pressing && p.mode.kind == Kind.STILL && _state.value.work == null) quick(p); return@post }; pressing = true; rowStart = System.currentTimeMillis(); _state.update { it.copy(row = 0) }; next(p) }
    /** The maker's processing takes one photo at a time: a burst borrows the camera from it, then gives it back. */
    private fun quick(p: Plan) {
        pressing = true; rowStart = System.currentTimeMillis(); _state.update { it.copy(row = 0) }; val q = p.copy(quality = Quality.FAST); plan = q; anew()
        fun wait(n: Int) { if (plan !== q) return; if (!pressing) back(q, 0) else if (session != null) { next(q); back(q, 0) } else if (n < 40) handler.postDelayed({ wait(n + 1) }, 50) else { pressing = false; back(q, 0) } }; wait(0)
    }
    private fun back(q: Plan, n: Int) { if (plan !== q) return; if (pressing || pendings.isNotEmpty() && n < 60) handler.postDelayed({ back(q, if (pressing) 0 else n + 1) }, 100) else { plan = asked?.let(::real) ?: return; anew() } }
    fun rowEnd() { pressing = false; handler.postDelayed({ if (!pressing) _state.update { it.copy(row = 0) } }, 900) }
    private fun next(p: Plan) {
        if (!pressing || plan !== p || session == null) return; val n = _state.value.row + 1; if (n > 30) { pressing = false; return }
        if (pendings.size > 3) { handler.postDelayed({ next(p) }, 40); return } // the memory is full: waits for the oldest to be written
        if (photos?.imageFormat != ImageFormat.YUV_420_888) { _state.update { it.copy(row = n) }; still(p, "_BURST%02d".format(n)) { next(p) }; return }
        // Frames straight from the stream: quicker than waiting for the phone to finish each one.
        val s = session ?: return; val k = cut; val dish = dish(p); val f = facts(rowStart + n, _reading.value.iso, _reading.value.time); val name = store.name("IMG_", rowStart, "_BURST%02d".format(n))
        rowTake = { i -> i.use { x -> save { last(x, k, f.turn, dish).use { store.frame(it, name, 92, f, false, dish.border, settings.signature.value) } } }; handler.post { next(p) } }
        try { val b = base(CameraDevice.TEMPLATE_PREVIEW); targets(b, true); s.capture(b.build(), null, handler); shutter(); _state.update { it.copy(row = n) } } catch (_: Exception) { pressing = false; rowTake = null }
    }

    /** A photo while filming. */
    private fun snapshot() { val p = plan ?: return; if (photos != null) still(p) }

    private fun shutter() { if (settings.sound.value) sounds.play(MediaActionSound.SHUTTER_CLICK); _state.update { it.copy(shots = it.shots + 1) } }

    private fun jpegArrived(r: ImageReader, fmt: Int) {
        val i = runCatching { r.acquireNextImage() }.getOrNull() ?: return; val bytes = i.use { val b = it.planes[0].buffer; ByteArray(b.remaining()).also(b::get) }
        val p = pendings.poll() ?: return; val x = p.dish; if (maker != null) { Journal.note("maker photo here, ${bytes.size / 1024} KB"); settings.makerLost.value = 0 }
        if (maker != null) _state.update { it.copy(hold = false, work = .95f) }
        save(at = p.at) { if (if (x.plan.mode.films) x.brush.colours || x.brush.faces || x.brush.scenes.isNotEmpty() || p.portrait else (needsWork(p.k, x) || p.portrait || x.brush.faces || x.shines && p.at == 0L && !p.name.contains("_BURST"))) worked(bytes, p) else if (fmt == ImageFormat.HEIC) store.file(bytes, p.name, "heic", "image/heic", p.facts, false) else store.file(bytes, p.name, "jpg", "image/jpeg", p.facts, false) }
        if (job == null) _state.update { it.copy(work = null) }
    }
    private fun shape(d: Dish): Float { val r = d.ratio; val p = d.plan; return if (p.mode.films || r == Ratio.R43 || r == Ratio.R169 && !p.bayer) 0f else r.long }
    private fun needsWork(k: Float, d: Dish) = k > 1.01f || shape(d) > 0 || d.points > 0 && d.plan.mode != Mode.HIRES || d.points == 25 && d.plan.way != null || d.brush.colours || d.brush.scenes.isNotEmpty() || d.border != io.github.joynix28.camera.core.Border.NONE
    /** Length of the long side for the size asked, 0: as it comes. @param full what one frame has, when the zoom has already been cut */
    private fun side(w: Int, h: Int, k: Float, d: Dish, full: Int = 0): Int { val r = shape(d).takeIf { it > 0 } ?: (maxOf(w, h).toFloat() / minOf(w, h)); val mp = if (d.plan.mode == Mode.HIRES) (if (d.points == 25) 25 else if (d.plan.way != null || wholeSensor) 0 else 50) else d.points
        return if (mp > 0) kotlin.math.sqrt(mp * 1_000_000.0 * r).toInt() else if (full > 0) full else if (k > 1.01f) maxOf(w, h) else 0 }
    /** Shape, size and style: the last things done to any photo. The frame given is closed. */
    private fun last(f: Frame, k: Float, turn: Int, d: Dish, full: Int = 0): Frame { val b = d.brush; val r = shape(d); val s = side(f.w, f.h, k, d, full); val n = if (b.scenes.isNotEmpty() && (if (s > 0) s else maxOf(f.w, f.h)) > 6000) 6000 /* a drawing has no use for more, and the graphics chip no room */ else s; val o = if (k > 1.01f || r > 0 || n > 0) f.use { it.crop(k, r, n) } else f; if (!person.scene(o, b, turn)) trouble.value = Trouble.SCENE; o.dress(b, turn); return o }
    /** The people: what is behind them out of focus, their skin smoothed. */
    private fun people(f: Frame, turn: Int, blur: Boolean, b: Brush, flip: Boolean, say: Boolean = true) { if (!person.dress(f, turn, b, blur, flip) && blur && say) trouble.value = Trouble.NOBODY }
    private fun worked(bytes: ByteArray, p: Pending): Uri {
        val was = androidx.exifinterface.media.ExifInterface(bytes.inputStream()); val b = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size); val f = Frame.of(b); b.recycle()
        people(f, was.rotationDegrees, p.portrait, p.dish.brush, p.facts.flip, !p.dish.plan.mode.films); return last(f, p.k, was.rotationDegrees, p.dish).use { store.frame(it, p.name, settings.quality.value, p.facts.copy(turn = was.rotationDegrees, iso = was.getAttributeInt(androidx.exifinterface.media.ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, 0), exposure = (was.getAttributeDouble(androidx.exifinterface.media.ExifInterface.TAG_EXPOSURE_TIME, 0.0) * 1e9).toLong()), p.dish.shines, p.dish.border, settings.signature.value) }
    }

    /** What the sensor gave, untouched, for those who finish their photos on a computer. */
    private fun negative(c: Cam, r: CaptureResult, f: Facts, name: String, write: (DngCreator, java.io.OutputStream) -> Unit): Uri = DngCreator(c.c, r).use { d -> d.setOrientation(when (f.turn) { 90 -> 6; 180 -> 3; 270 -> 8; else -> 1 }); f.place?.let(d::setLocation); store.stream(name, "dng", "image/x-adobe-dng", f.time) { o -> write(d, o) } }
    private fun rawArrived(r: ImageReader) { val i = runCatching { r.acquireNextImage() }.getOrNull() ?: return; rawImages[i.timestamp] = i; pairRaw() }
    /** The negative needs the measures taken with it: they arrive by another door. */
    private fun pairRaw() {
        for ((t, i) in rawImages.toMap()) { val (r, p) = rawResults.remove(t) ?: continue; rawImages.remove(t)
            i.use { save(last = false) { negative(p.dish.eye, part(r, p.dish.cam.id.takeIf { it != door(p.dish.plan) }), p.facts, p.name) { d, o -> d.writeImage(o, i) } } } }
        while (rawImages.size > 1) { val k = rawImages.keys.min(); rawImages.remove(k)?.close() }
    }

    private fun save(last: Boolean = true, at: Long = 0, write: () -> Uri) { try { val u = write(); if (last) { _last.value = u; blinks(u) }; val w = tapes.remove(at); if (w != null) Thread { runCatching { val x = w.get(); if (x != null) { if (!store.animate(u, x.first, x.second)) Journal.note("! moving photo: nowhere to write that there is a film"); x.first.delete() } }.onFailure { Journal.note("! moving photo", it) } }.start() } catch (e: OutOfMemoryError) { trouble.value = Trouble.MEMORY } catch (e: Exception) { Journal.note("! save", e); trouble.value = Trouble.SAVE } }

    // ---------------------------------------------------------------- several frames, one photo

    /** Waits for one small picture of the scene as the phone shows it. */
    @Volatile private var model: Job? = null
    private inner class Job(val dish: Dish, val mode: Mode, val recipe: Recipe, val facts: Facts, val name: String, val goal: Float, val k: Float, val cut: Float = 1f, val at: Long = 0) {
        val shot get() = recipe.shot
        var stack: Stack? = null; var raw: RawStack? = null; /** The first raw frame, when it is also kept as it is. */ var plain: java.nio.ByteBuffer? = null; @Volatile var seen: Frame? = null; var got = 0; @Volatile var expected = shot.frames; @Volatile var over = false; @Volatile var result: TotalCaptureResult? = null; val until = SystemClock.uptimeMillis() + settings.trailSeconds.value * 1000L
        fun free() { stack?.close(); stack = null; raw?.close(); raw = null; seen?.close(); seen = null }
    }

    private fun burst(p: Plan) {
        val s = session ?: return; val c = cam ?: return; val bay = bayers; val reader = bay ?: photos ?: return; shotAt = SystemClock.uptimeMillis(); val dish = dish(p); val r = _reading.value; val t = System.currentTimeMillis()
        val time = r.time.takeIf { it > 0 } ?: 16_000_000L; val iso = r.iso.takeIf { it > 0 } ?: 200; val times = c.times?.let { it.lower..it.upper } ?: (100_000L..100_000_000L); val isos = c.isos?.let { it.lower..it.upper } ?: (100..1600)
        val l = _look.value?.d; val still = motion.shake < .35f; val go = if (settings.freeze.value) 1f else if (motion.shake > 14f) 0f else moving; val hdr = settings.hdr.value
        val recipe = when (p.mode) {
            Mode.NIGHT -> Recipes.night(time, iso, times, isos, still, l?.get(1) ?: .1f, bay != null)
            Mode.TRAILS -> Recipe(Exposure.trails(time, iso, times, isos), Tone(1f, .1f, .2f, .2f, 1.05f, .2f, .06f, .1f, .15f))
            Mode.PORTRAIT -> Recipes.portrait(time, iso, times, isos, l?.get(2) ?: 0f, bay != null, hdr)
            Mode.SCAN -> Recipe(Shot(time, iso, 3, 1f), Tone(sharpen = .3f, chroma = .3f, clean = .1f))
            Mode.PRO -> Recipes.hand(hand.time ?: time, hand.iso ?: iso, times, isos, hand.time != null || hand.iso != null, l?.get(1) ?: .05f, l?.get(2) ?: 0f, go, still, bay != null, hdr)
            else -> Recipes.auto(time, iso, times, isos, l?.get(1) ?: .05f, l?.get(2) ?: 0f, go, still, bay != null, hdr)
        }.let { x -> // What is enlarged, by the zoom or by the size asked, is drawn from more frames.
            val k = if (bay != null) cut * rawZoom(dish) else cut; val n = x.shot.frames; if (n > 1 && (k > 1.5f || p.mode == Mode.HIRES || dish.points > 12)) x.copy(shot = x.shot.copy(frames = maxOf(n, if (k > 1.5f) 10 else 8).coerceAtMost(most))) else x.copy(shot = x.shot.copy(frames = n.coerceAtMost(most))) }.let { x -> p.way?.let { w -> x.copy(shot = x.shot.copy(frames = if (w.format == ImageFormat.RAW_SENSOR || most < 12) 1 else x.shot.frames.coerceIn(1, 4))) } ?: x }
        val j = Job(dish, p.mode, recipe, facts(t, recipe.shot.iso, recipe.shot.time), store.name("IMG_", t, when (p.mode) { Mode.NIGHT -> "_NIGHT"; Mode.PORTRAIT -> "_PORTRAIT"; Mode.SCAN -> "_SCAN"; Mode.TRAILS -> "_LONG"; Mode.HIRES -> "_UHD"; else -> "" } + tail), ((l?.get(0) ?: .42f) * recipe.goal).coerceIn(.12f, .72f), if (bay != null) cut * rawZoom(dish) else cut, cut, moment()); if (bay != null) model = j; job = j
        shutter(); _state.update { it.copy(work = 0f, hold = recipe.night) }
        try {
            if (p.mode == Mode.TRAILS) { refresh(); handler.postDelayed({ if (job === j) endTrails(j) }, settings.trailSeconds.value * 1000L); return }
            val shot = recipe.shot; val b = base(CameraDevice.TEMPLATE_STILL_CAPTURE); b.addTarget(reader.surface); p.way?.let { w -> Vendor.put(b, w.still) }; if (c.manual && p.mode != Mode.SCAN && p.way == null) manual(b, shot.time, shot.iso)
            s.captureBurst(List(shot.frames) { b.build() }, object : CameraCaptureSession.CaptureCallback() {
                override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, r: TotalCaptureResult) { if (j.result == null) { j.result = r; if (p.lens != null) part(r, p.lens).let { x -> Journal.note("lens ${p.lens}: own result ${x !== r}, iso ${x[CaptureResult.SENSOR_SENSITIVITY]} time ${x[CaptureResult.SENSOR_EXPOSURE_TIME]} focal ${x[CaptureResult.LENS_FOCAL_LENGTH]}, seen by ${r[CaptureResult.LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID]}") } } }
                override fun onCaptureFailed(s: CameraCaptureSession, q: CaptureRequest, e: CaptureFailure) { Journal.note("! frame failed ${e.reason}"); lab.post { j.expected--; if (j.got >= j.expected) finish(j) } }
            }, handler)
            // A frame may be lost without a word. The others are still worth a photo.
            handler.postDelayed({ lab.post { if (!j.over) { Journal.note("! ${j.got} frames of ${j.expected}"); finish(j) } } }, 5000 + shot.time * shot.frames / 1_000_000 * 3)
        } catch (e: Exception) { Journal.note("! burst", e); job = null; _state.update { it.copy(work = null, hold = false) }; trouble.value = Trouble.SAVE }
    }

    private fun endTrails(j: Job) { if (job !== j || j.over || j.mode != Mode.TRAILS) return; job = null; refresh(); lab.post { finish(j) } }

    /** On [lab]. */
    private fun arrived(r: ImageReader) {
        val i = runCatching { r.acquireNextImage() }.getOrNull() ?: return
        val sj = sphereWait; if (sj != null) { sphereWait = null; try { sj(i.use(Frame::of)) } catch (e: Throwable) { trouble.value = Trouble.MEMORY }; return }
        val rt = rowTake; if (rt != null && i.format == ImageFormat.YUV_420_888) { rowTake = null; try { rt(i.use(Frame::of)) } catch (e: Throwable) { pressing = false; trouble.value = Trouble.MEMORY }; return }
        val j = job; if (j == null || j.over) { i.close(); return }
        try {
            if (i.format == ImageFormat.RAW_SENSOR) i.use { x -> if (j.got == 0 && j.dish.plan.raw && j.mode == Mode.PRO) j.plain = copy(x); (j.raw ?: rawStack(j.dish.eye, x.width, x.height).also { j.raw = it }).add(x) }
            else i.use(Frame::of).use { f -> val st = j.stack ?: Stack(f.w, f.h, if (j.mode == Mode.TRAILS) (if (settings.trailStyle.value == TrailStyle.WATER) Stack.Mix.MEAN else Stack.Mix.LIGHTEN) else Stack.Mix.MERGE).also { j.stack = it }; st.add(f) }
            j.got++
            _state.update { it.copy(work = if (j.mode == Mode.TRAILS) (1 - (j.until - SystemClock.uptimeMillis()) / (settings.trailSeconds.value * 1000f)).coerceIn(0f, .95f) else .8f * j.got / j.shot.frames.coerceAtLeast(1)) }
            if (j.mode != Mode.TRAILS && j.got >= j.expected) finish(j)
        } catch (e: Throwable) { android.util.Log.w(TAG, "frame", e); j.over = true; j.free(); if (job === j) job = null; _state.update { it.copy(work = null, hold = false) }; trouble.value = Trouble.MEMORY }
    }

    private fun copy(x: android.media.Image): java.nio.ByteBuffer? = runCatching { val p = x.planes[0]; val row = x.width * 2; val o = java.nio.ByteBuffer.allocateDirect(row * x.height); val b = p.buffer; for (y in 0 until x.height) { b.limit(y * p.rowStride + row); b.position(y * p.rowStride); o.put(b) }; b.clear(); o.rewind(); o }.getOrNull()
    /** Raw frames at once: each takes 50 MB while it is worked on. */
    private val most by lazy { val m = android.app.ActivityManager.MemoryInfo().also { ctx.getSystemService(android.app.ActivityManager::class.java).getMemoryInfo(it) }; if (m.totalMem > 10_000_000_000) 12 else if (m.totalMem > 5_000_000_000) 10 else 6 }

    /** The sensor gives all it sees, whatever the zoom: the rest is cut here. */
    private fun rawZoom(d: Dish): Float { val a = d.cam.mm; val b = d.eye.mm; if (d.cam.id != door(d.plan)) return 1f; return (if (a <= 0 || b <= 0) zoom else zoom * a / b).coerceAtLeast(1f).let { if (it < 1.04f) 1f else it } }

    private fun rawStack(c: Cam, w: Int, h: Int): RawStack {
        val k = c.c; val b = k[android.hardware.camera2.CameraCharacteristics.SENSOR_BLACK_LEVEL_PATTERN]
        return RawStack(w, h, k[android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_COLOR_FILTER_ARRANGEMENT] ?: 0, FloatArray(4) { i -> b?.getOffsetForIndex(i % 2, i / 2)?.toFloat() ?: 64f }, (k[android.hardware.camera2.CameraCharacteristics.SENSOR_INFO_WHITE_LEVEL] ?: 1023).toFloat())
    }

    /** The balance and the colours the phone had chosen for this photo. */
    private fun colours(c: Cam, r: CaptureResult?): Colours {
        val g = r?.get(CaptureResult.COLOR_CORRECTION_GAINS); val green = g?.let { (it.greenEven + it.greenOdd) / 2 }?.takeIf { it > 0 } ?: 1f
        val m = r?.get(CaptureResult.COLOR_CORRECTION_TRANSFORM)?.let { t -> FloatArray(9) { i -> t.getElement(i % 3, i / 3).toFloat() } }
        val good = m != null && (0..2).all { row -> m[row * 3] + m[row * 3 + 1] + m[row * 3 + 2] in .7f..1.4f } && (m[0] != 1f || m[4] != 1f)
        val s = r?.get(CaptureResult.STATISTICS_LENS_SHADING_CORRECTION_MAP); val shade = s?.let { x -> FloatArray(x.gainFactorCount).also { x.copyGainFactors(it, 0) } }
        return Colours(floatArrayOf((g?.red ?: 2f) / green, 1f, (g?.blue ?: 1.6f) / green), if (good) m!! else forward(c), shade, s?.columnCount ?: 0, s?.rowCount ?: 0)
    }
    /** From the maker's own measures, when the driver keeps its matrix to itself. */
    private fun forward(c: Cam): FloatArray {
        val f = c.c[android.hardware.camera2.CameraCharacteristics.SENSOR_FORWARD_MATRIX2] ?: c.c[android.hardware.camera2.CameraCharacteristics.SENSOR_FORWARD_MATRIX1] ?: return floatArrayOf(1.6f, -.45f, -.15f, -.25f, 1.45f, -.2f, 0f, -.5f, 1.5f)
        val d50 = floatArrayOf(3.1339f, -1.6169f, -.4906f, -.9788f, 1.9161f, .0335f, .0719f, -.2290f, 1.4052f); return FloatArray(9) { i -> (0..2).sumOf { k -> (d50[i / 3 * 3 + k] * f.getElement(i % 3, k).toFloat()).toDouble() }.toFloat() }
    }

    /** On [lab]. The camera is given back first: the next photo can be taken while this one is finished. */
    private fun finish(j: Job) {
        if (j.over) return; j.over = true; if (job === j) job = null; _state.update { it.copy(hold = false, work = .9f) }
        save(at = j.at) {
            try {
                val tone = Taste(settings.sharp.value, settings.clean.value, settings.contrast.value).on(j.recipe.tone); val d = j.dish; val from = SystemClock.uptimeMillis(); var full = 0; var k = j.k
                val raw = j.raw; val developed = if (raw != null) { var n = 0; while (j.result == null && n++ < 60) Thread.sleep(20); val res = j.result?.let { part(it, d.eye.id.takeIf { id -> id != door(d.plan) }) }
                    j.plain?.let { b -> j.plain = null; if (res != null) runCatching { negative(d.eye, res, j.facts, j.name) { g, o -> g.writeByteBuffer(o, Size(raw.w, raw.h), b, 0) } }.onFailure { Journal.note("! negative", it) } }
                    full = raw.w; raw.finish(colours(d.eye, res), j.goal, tone.copy(gain = 1f), k, side(raw.w, raw.h, 1f, d).coerceAtMost(if (most < 12) raw.w * 3 / 2 else raw.w * 2)).also { raw.close(); j.raw = null } }
                    else (j.stack ?: throw java.io.IOException("no frame")).finish(tone).also { j.stack?.close(); j.stack = null }
                val first = developed; if (raw != null) { if (k <= 1.01f && side(full, full * 3 / 4, 1f, d) == 0) full = 0; k = 1f } // already cut to the zoom
                j.seen?.let { like -> // the viewfinder shows what the lens zoomed; what was cut beyond is cut there too
                    if (j.cut > 1.02f) like.crop(j.cut, 0f, 0).use { first.follow(it, if (j.recipe.night) .45f else .75f, .9f) } else first.follow(like, if (j.recipe.night) .45f else .75f, .9f) }
                if (j.mode != Mode.SCAN && j.mode != Mode.TRAILS) first.quiet(when (settings.clean.value) { io.github.joynix28.camera.core.Level.LOW -> .4f; io.github.joynix28.camera.core.Level.MID -> 1f; io.github.joynix28.camera.core.Level.HIGH -> 1.7f }, if (j.recipe.night) .1f else .25f)
                if (j.mode != Mode.SCAN && j.mode != Mode.TRAILS) people(first, j.facts.turn, j.mode == Mode.PORTRAIT, d.brush, j.facts.flip)
                if (j.mode == Mode.SCAN) first.scan()
                last(first, k, j.facts.turn, d, full).use { Journal.note("photo of ${j.got} frames, zoom ${j.k}, ${it.w}x${it.h}, ${SystemClock.uptimeMillis() - from} ms"); store.frame(it, j.name, settings.quality.value, j.facts, d.shines && j.mode != Mode.SCAN, d.border, settings.signature.value) }
            } finally { j.free() }
        }
        _state.update { if (job == null) it.copy(work = null) else it }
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
    fun forget() { _last.value = null }
    /** A film is in the gallery. */
    var filmed: ((Uri, Mode) -> Unit)? = null
    internal val people: io.github.joynix28.camera.lab.Person get() = person
    /** Faces in the viewfinder now, when an effect looks for them. */
    val faces: Int get() = if (painting) painter.met else 0
    /** The paint in use. */
    internal val taste: Brush get() = brush

    // ---------------------------------------------------------------- films

    fun filmStart() = handler.post {
        if (_state.value.filming) return@post; if (want != null || session == null || seenAge != age) { eager = SystemClock.uptimeMillis(); return@post }; val f = film ?: return@post
        try {
            val x = store.reel(when (plan?.mode) { Mode.SLOW -> "_SLOW"; Mode.LAPSE -> "_LAPSE"; else -> "" }); reel = x; f.begin(x.fd.fileDescriptor, turnNow()) { filmStop() }
            if (settings.sound.value) sounds.play(MediaActionSound.START_VIDEO_RECORDING)
            _state.update { it.copy(filming = true, paused = false, filmedBefore = 0, filmedSince = SystemClock.elapsedRealtime()) }
            if (_state.value.painted) { val t = filmTape!!; painter.film(persistent, t.w, t.h).getOrThrow() }
            refresh(); f.start()
        } catch (e: Exception) { Journal.note("! film", e); f.stop(); reel?.let(store::drop); reel = null; _state.update { it.copy(filming = false) }; refresh(); trouble.value = Trouble.FILM }
    }
    /** How loud it is, 0..1, since the last time it was asked. */
    fun loud(): Float = film?.loud() ?: 0f
    fun filmPause() = handler.post { val s = _state.value; if (!s.filming) return@post; runCatching { if (s.paused) { film?.resume(); _state.update { it.copy(paused = false, filmedSince = SystemClock.elapsedRealtime()) } } else { film?.pause(); _state.update { it.copy(paused = true, filmedBefore = it.filmedBefore + SystemClock.elapsedRealtime() - it.filmedSince) } } } }
    fun filmStop() = handler.post { endFilm() }
    private fun endFilm() {
        if (!_state.value.filming) return; val ok = film?.stop() == true; if (painting) painter.film(null); val x = reel; reel = null
        _state.update { it.copy(filming = false, paused = false) }; refresh(); if (settings.sound.value) sounds.play(MediaActionSound.STOP_VIDEO_RECORDING)
        val m = plan?.mode ?: Mode.VIDEO; if (x != null) lab.post { if (ok) { val u = store.keep(x); _last.value = u; filmed?.invoke(u, m) } else { store.drop(x); trouble.value = Trouble.FILM } }
    }

    // ---------------------------------------------------------------- looking at the scene

    private var seenBefore: IntArray? = null
    private val overlays = arrayOfNulls<Bitmap>(2); private var over = 0; private var looked = 0L; private var read = 0L
    private val codes by lazy { com.google.zxing.MultiFormatReader().apply { setHints(mapOf(com.google.zxing.DecodeHintType.POSSIBLE_FORMATS to listOf(com.google.zxing.BarcodeFormat.QR_CODE))) } }

    private fun looker(c: Cam, r: Ratio, most: Int): Surface { val z = c.small(r, most); looks = ImageReader.newInstance(z.width, z.height, ImageFormat.YUV_420_888, 3).apply { setOnImageAvailableListener(::seen, eye) }; return looks!!.surface }

    private fun seen(r: ImageReader) {
        val i = runCatching { r.acquireLatestImage() }.getOrNull() ?: return
        i.use {
            val now = SystemClock.uptimeMillis(); val w = wanted; if (model != null) looked = 0L
            if (w != null) { wanted = null; w.complete(runCatching { Frame.of(i).use { f -> val t = turnNow(); val side = t % 180 != 0; val k = minOf(1f, 1024f / maxOf(f.w, f.h)); val bw = ((if (side) f.h else f.w) * k).toInt(); val bh = ((if (side) f.w else f.h) * k).toInt(); val o = ByteArrayOutputStream(); f.bitmap(t, bw, bh).compress(Bitmap.CompressFormat.JPEG, 78, o); o.toByteArray() } }.getOrNull()) }
            if (now - looked < 100) return; looked = now
            model?.let { j -> model = null; if (!j.over) j.seen = runCatching { Frame.of(i) }.getOrNull() }
            val y = i.planes[0]; study(y.buffer, i.width, i.height, y.rowStride); smiles { Frame.of(i) }
        }
    }

    /** Everybody smiles: [Deck] knows whether a photo may be taken now. */
    var smiled: (() -> Unit)? = null; private var grins = 0; @Volatile private var serious = true; private var grinAt = 0L
    /** The photo goes when the last one smiles, once each time the app is opened; for the next, somebody has to be serious again first. */
    private fun smiles(f: () -> Frame) {
        val m = plan?.mode; val now = SystemClock.uptimeMillis(); if (!settings.smiles.value || m != Mode.AUTO && m != Mode.PORTRAIT || now < grinAt) return; val z = _state.value; if (z.work != null || z.row > 0) { grins = 0; return }
        val s = runCatching { f().use { person.smile(it, turnNow()) } }.onFailure { Journal.note("! smile", it) }.getOrNull(); val end = SystemClock.uptimeMillis(); grinAt = end + maxOf(150L, (end - now) * 3)
        if (s == null) grins = 0 else if (s < .55f) { serious = true; grins = 0 } else if (s < .72f || !serious) grins = 0 else if (++grins >= 2) { grins = 0; serious = false; Journal.note("everybody smiles"); smiled?.invoke() }
    }
    /** Looks at the photo that was just saved, small, once it is out of the way. */
    private fun blinks(u: Uri) { val m = plan?.mode; if (!settings.blinks.value || m != Mode.AUTO && m != Mode.PORTRAIT && m != Mode.NIGHT || _state.value.row > 0) return
        Thread { runCatching { val b = android.graphics.ImageDecoder.decodeBitmap(android.graphics.ImageDecoder.createSource(ctx.contentResolver, u)) { d, i, _ -> d.allocator = android.graphics.ImageDecoder.ALLOCATOR_SOFTWARE; val k = maxOf(i.size.width, i.size.height) / 1100f; if (k > 1) d.setTargetSize((i.size.width / k).toInt(), (i.size.height / k).toInt()) }; if (Frame.of(b).use(person::asleep)) { Journal.note("closed eyes"); if (trouble.value == null) trouble.value = Trouble.BLINK } }.onFailure { Journal.note("! blinks", it) } }.apply { priority = Thread.MIN_PRIORITY }.start() }

    /** Light, movement, edges, codes: everything that only needs luma. */
    private fun study(y: java.nio.ByteBuffer, w: Int, h: Int, stride: Int) {
            val now = SystemClock.uptimeMillis(); val p = plan ?: return
            // Does the scene move, when the phone does not?
            run { val g = IntArray(24 * 18) { k -> val x = (k % 24 * 2 + 1) * w / 48; val yy = (k / 24 * 2 + 1) * h / 36; y.get(yy * stride + x).toInt() and 255 }; seenBefore?.let { b -> val d = IntArray(g.size) { g[it] - b[it] }; val m = d.average(); var n = 0; for (v in d) if (kotlin.math.abs(v - m) > 14) n++; val now2 = (n / g.size.toFloat() * 3.2f).coerceAtMost(1f); moving = moving * .6f + now2 * .4f }; seenBefore = g }
            val edges = settings.peaking.value && p.mode == Mode.PRO && hand.focus != null; val burnt = settings.zebra.value; var o: Bitmap? = null
            if (edges || burnt) { over = 1 - over; val W = w / 4; val H = h / 4; o = overlays[over]?.takeIf { it.width == W && it.height == H } ?: Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888).also { overlays[over] = it } }
            _look.value = Look(Native.look(y, w, h, stride, o, edges, burnt), o)
            if (settings.codes.value && now - read > 450 && (p.mode == Mode.AUTO || p.mode == Mode.SCAN)) { read = now; val b = y; b.rewind(); val d = ByteArray(b.remaining()); b.get(d)
                if (d.size >= stride * (h - 1) + w) runCatching { codes.decodeWithState(com.google.zxing.BinaryBitmap(com.google.zxing.common.HybridBinarizer(com.google.zxing.PlanarYUVLuminanceSource(if (d.size < stride * h) d.copyOf(stride * h) else d, stride, h, 0, 0, w, h, false)))).text }.onSuccess { _code.value = it }.also { codes.reset() } }
    }

    companion object { private const val TAG = "Camera"; private const val LINGER = 1200L }
}
