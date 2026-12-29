// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera

import android.Manifest
import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Surface
import io.github.joynix28.camera.ai.Coach
import io.github.joynix28.camera.ai.Gemini
import io.github.joynix28.camera.ai.Keys
import io.github.joynix28.camera.ai.Live
import io.github.joynix28.camera.ai.Net
import io.github.joynix28.camera.cam.Cam
import io.github.joynix28.camera.cam.Duo
import io.github.joynix28.camera.cam.Engine
import io.github.joynix28.camera.cam.Globe
import io.github.joynix28.camera.cam.Hand
import io.github.joynix28.camera.cam.Motion
import io.github.joynix28.camera.cam.Plan
import io.github.joynix28.camera.cam.Rig
import io.github.joynix28.camera.core.Advice
import io.github.joynix28.camera.core.Exposure
import io.github.joynix28.camera.core.Flash
import io.github.joynix28.camera.core.Kind
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.Scene
import io.github.joynix28.camera.core.Settings
import io.github.joynix28.camera.core.Step
import io.github.joynix28.camera.core.Tip
import io.github.joynix28.camera.save.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

class App : Application() {
    val deck by lazy { Deck(this) }
    /** Reading what each camera can do takes a moment: done before the first screen needs it. */
    override fun onCreate() { super.onCreate(); if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) Thread { runCatching { deck.rig.steps } }.start() }
}

/** Everything there is, and what the buttons do. No screen in here. */
class Deck(val ctx: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = Settings(ctx); val store = Store(ctx)
    private val handler = Handler(HandlerThread("camera").apply { start() }.looper)
    val motion = Motion(ctx, handler)
    val rig by lazy { Rig(ctx) }
    val engine by lazy { Engine(ctx, settings, store, rig, motion, handler).also { it.place = ::where } }
    val globe by lazy { Globe(engine, motion, settings, store) }
    val duo by lazy { Duo(ctx, settings, store, rig, motion) }
    val keys = Keys(ctx); val net = Net(ctx, settings); val gemini = Gemini(keys, settings, net); val coach = Coach(gemini); val live = Live(ctx, keys, gemini, net, scope)

    private val _mode = MutableStateFlow(if (settings.keepMode.value) settings.lastMode.value else Mode.AUTO); val mode: StateFlow<Mode> = _mode
    private val _front = MutableStateFlow(false); val front: StateFlow<Boolean> = _front
    private val _step = MutableStateFlow<Step?>(null); val step: StateFlow<Step?> = _step
    /** As written on the screen: 1 is the main lens. */
    private val _zoom = MutableStateFlow(1f); val zoom: StateFlow<Float> = _zoom
    private val _ev = MutableStateFlow(0); val ev: StateFlow<Int> = _ev
    private val _hand = MutableStateFlow(Hand()); val hand: StateFlow<Hand> = _hand
    private val _count = MutableStateFlow(0); val countdown: StateFlow<Int> = _count
    private val _tip = MutableStateFlow<Tip?>(null); val tip: StateFlow<Tip?> = _tip
    /** The two-camera view is on the screen instead of the other. */
    private val _double = MutableStateFlow(false); val double: StateFlow<Boolean> = _double
    val coaching = MutableStateFlow(false)
    private var awake = false; private var counting: Job? = null; private var watch: Job? = null; private val turns = Mutex()
    private var duoSurface: Triple<Surface, Int, Int>? = null

    fun allowed(p: String) = ctx.checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED
    val canSee get() = allowed(Manifest.permission.CAMERA)
    val steps: List<Step> get() = if (_front.value) emptyList() else rig.steps
    private val cam: Cam? get() = if (_front.value) _step.value?.camera?.let(rig::cam)?.takeIf { it.front } ?: rig.front else rig.cam(_step.value?.camera ?: "") ?: rig.main

    // ---------------------------------------------------------------- waking and sleeping

    fun wake() {
        if (awake || !canSee) return; awake = true; motion.start()
        scope.launch { apply() }
        watch = scope.launch {
            launch { merge(settings.ratio.flow.drop(1), settings.format.flow.drop(1), settings.raw.flow.drop(1), settings.filmHeight.flow.drop(1), settings.filmFps.flow.drop(1), settings.hevc.flow.drop(1), settings.filmHdr.flow.drop(1), settings.steady.flow.drop(1), settings.lapse.flow.drop(1), settings.smooth.flow.drop(1), settings.tags.flow.drop(1), settings.mic.flow.drop(1)).collectLatest { delay(60); apply() } }
            launch { settings.duoPair.flow.drop(1).collectLatest { if (_double.value) duoSurface?.let(::duoStart) } }
            launch { settings.flash.flow.collect { engine.light(it == Flash.TORCH); engine.flash() } }
            launch { motion.rotation.collect { r -> if (r != null) globe.moved(r) } }
            launch { advise() }
            launch { coaching.collectLatest { on -> if (on) watchOver() else coach.clear() } }
        }
    }
    fun sleep() { if (!awake) return; awake = false; cancelCount(); watch?.cancel(); live.stop(); globe.cancel(); motion.stop(); engine.stop(); if (_double.value) duo.stop() }

    private suspend fun apply() { turns.withLock {
        if (!awake) return; val m = _mode.value
        if (m == Mode.DUO) { engine.stopped(); motion.spin(false); _double.value = true; return }
        if (_double.value) { duo.stopped(); duoSurface = null; _double.value = false }
        val c = cam ?: return; motion.spin(m.kind == Kind.SPHERE)
        engine.start(Plan(m, c.id, settings.ratio.value, settings.format.value, settings.raw.value, film(c, m), settings.hevc.value, settings.filmHdr.value && m == Mode.VIDEO, settings.steady.value, settings.lapse.value, settings.smooth.value, settings.tags.value, settings.mic.value), inside()) }
    }
    /** The zoom of the camera itself, from the one on the screen. */
    private fun inside(): Float { val s = _step.value; return if (s == null || s.camera == rig.main?.id) _zoom.value else _zoom.value / s.factor }

    /** The film asked for, or the nearest one this lens can do. */
    fun film(c: Cam, m: Mode): Cam.FilmSize? = when (m) {
        Mode.SLOW -> c.fast.sortedWith(compareByDescending<Cam.FilmSize> { it.h == 1080 }.thenByDescending { it.fps }).firstOrNull()
        Mode.LAPSE -> c.films.filter { it.fps == 30 }.let { l -> l.find { it.h == settings.filmHeight.value } ?: l.firstOrNull { it.h <= 2160 } }
        Mode.VIDEO -> { val h = settings.filmHeight.value; val f = settings.filmFps.value; c.films.find { it.h == h && it.fps == f } ?: c.films.filter { it.h <= h }.maxWithOrNull(compareBy({ it.h }, { -kotlin.math.abs(it.fps - f) })) ?: c.films.lastOrNull() }
        else -> null
    }
    fun filmNow(): Cam.FilmSize? = cam?.let { film(it, _mode.value) }
    fun films(): List<Cam.FilmSize> = cam?.films.orEmpty()

    // ---------------------------------------------------------------- the buttons

    fun mode(m: Mode) {
        if (m == _mode.value || !can(m) || engine.state.value.filming || duo.state.value.filming) return
        cancelCount(); globe.cancel(); _tip.value = null; _mode.value = m; settings.lastMode.value = m; _ev.value = 0
        // A sphere is made with the main lens: its field is the one that is known best.
        if (m.kind == Kind.SPHERE || m == Mode.SLOW) { _front.value = false; _step.value = null; _zoom.value = 1f }
        else if (m == Mode.MACRO && !_front.value) macro()?.let { _step.value = it; _zoom.value = it.factor }
        else if (m == Mode.PORTRAIT && !_front.value) steps.filter { it.camera == rig.main?.id && it.factor in 1.8f..3.4f }.minByOrNull { it.factor }?.let { _step.value = it; _zoom.value = it.factor }
        else if (!_front.value) { _step.value = null; _zoom.value = 1f }
        scope.launch { apply() }
    }
    /** The lens that sees nearest: on most phones, the widest. */
    private fun macro(): Step? { val near = rig.lenses.filter { it.back && it.nearest > 0 }.maxByOrNull { it.nearest } ?: return null; val m = rig.main ?: return null; return if (near.mm < m.mm * .8f) steps.first() else if (near.id == m.id || near.mm in m.mm * .8f..m.mm * 1.2f) null else eye(near) }
    /** This phone can do it. */
    fun can(m: Mode) = when (m) { Mode.MACRO -> rig.backs.any { it.nearest > 4f }; Mode.HIRES -> rig.main?.whole(android.graphics.ImageFormat.JPEG) != null; Mode.SLOW -> rig.main?.fast?.isNotEmpty() == true; Mode.SPHERE, Mode.PANORAMA -> motion.canSpin; Mode.DUO -> duo.pairs.isNotEmpty(); else -> true }

    /** One lens and no other, whatever the zoom would have chosen. */
    fun eye(c: Cam): Step { val f = if (c.front) 1f else c.mm / (rig.main?.mm ?: c.mm); return Step(io.github.joynix28.camera.core.Lenses.label(f), c.id, 1f, f) }
    fun look(c: Cam) { if (engine.state.value.filming) return; _front.value = c.front; _step.value = eye(c); _zoom.value = if (c.front) 1f else eye(c).factor; scope.launch { apply() } }
    fun auto() { _step.value = null; _zoom.value = 1f; scope.launch { apply() } }

    fun flip() { if (engine.state.value.filming || globe.state.value.running) return; if (_mode.value == Mode.DUO) { duo.swap(); return }; if (rig.front == null || _mode.value.kind == Kind.SPHERE) return; _front.value = !_front.value; _step.value = null; _zoom.value = 1f; _ev.value = 0; scope.launch { apply() } }
    fun step(s: Step) { val same = (s.camera == cam?.id); if (!same && engine.state.value.filming) return; _step.value = s; _zoom.value = s.factor; if (same) engine.zoom(inside()) else scope.launch { apply() } }
    fun zoom(z: Float) { val c = cam ?: return; val f = _step.value?.takeIf { it.camera != rig.main?.id && !_front.value }?.factor ?: 1f; val v = z.coerceIn(c.zoom.lower * f, c.zoom.upper * f); _zoom.value = v; engine.zoom(v / f) }
    fun ev(n: Int) { val c = cam ?: return; val v = n.coerceIn(c.evs.lower, c.evs.upper); if (v != _ev.value) { _ev.value = v; engine.exposure(v) } }
    fun evStops() = _ev.value * (cam?.evStep ?: .33f)
    fun hand(h: Hand) { _hand.value = h; engine.hand(h) }
    fun lens(): Cam? = cam
    fun release() { _ev.value = 0; engine.reset() }

    fun shutter() {
        if (counting != null) { cancelCount(); return }
        val m = _mode.value; val busy = engine.state.value.filming || duo.state.value.filming || globe.state.value.running || engine.state.value.work != null
        val t = settings.timer.value; if (t > 0 && !busy && m.kind != Kind.SPHERE) { counting = scope.launch { for (i in t downTo 1) { _count.value = i; delay(1000) }; _count.value = 0; counting = null; fire() } } else fire()
    }
    /** The finger stays down. @return true when a burst begins */
    fun hold(): Boolean { if (_mode.value.kind != Kind.STILL || _mode.value == Mode.HIRES || engine.state.value.work != null) return false; cancelCount(); engine.rowBegin(); return true }
    fun letGo() = engine.rowEnd()
    private fun cancelCount() { counting?.cancel(); counting = null; _count.value = 0 }
    private fun fire() {
        when (_mode.value.kind) {
            Kind.FILM, Kind.FAST -> if (engine.state.value.filming) engine.filmStop() else engine.filmStart()
            Kind.DUO -> if (duo.state.value.filming) duo.filmStop() else duo.filmStart()
            Kind.SPHERE -> if (globe.state.value.running) globe.end() else globe.begin(_mode.value)
            else -> if (_mode.value == Mode.TRAILS && engine.state.value.work != null) engine.enough() else engine.shoot()
        }
    }

    fun duoSurface(s: Surface?, w: Int, h: Int) { if (s == null) { duoSurface = null; duo.stop() } else if (duoSurface?.let { it.first === s && it.second == w && it.third == h } != true) { val t = Triple(s, w, h); duoSurface = t; duoStart(t) } }
    private fun duoStart(t: Triple<Surface, Int, Int>) { val all = duo.pairs; val p = all.find { "${it.first}+${it.second}" == settings.duoPair.value } ?: all.firstOrNull() ?: return; duo.start(p, t.first, t.second, t.third) }

    // ---------------------------------------------------------------- advice

    private suspend fun advise() {
        val a = Advice()
        combine(engine.look, engine.reading) { l, r -> l to r }.collect { (l, r) ->
            if (l == null || !settings.tips.value || coaching.value || live.state.value.on) { _tip.value = null; return@collect }
            val c = engine.state.value.camera; val s = engine.state.value; if (c == null || s.filming || s.work != null || globe.state.value.running) { _tip.value = null; return@collect }
            val scene = Scene(l.d[0], l.d[1], l.d[2], l.d[3], if (r.time > 0 && r.iso > 0) Exposure.ev100(r.time, r.iso, c.aperture) else 8f, r.time, r.faces, r.faceSize, r.faceEdge, motion.roll.value, motion.shake, c.front, _zoom.value, c.nearest > 0 && r.focus > c.nearest * .97f)
            _tip.value = a.hear(scene, _mode.value, SystemClock.uptimeMillis())
        }
    }
    private suspend fun watchOver() { while (true) { if (engine.state.value.ready && motion.shake < 25f) engine.glance()?.let { coach.look(it, _mode.value, _zoom.value) }; delay(settings.aiSeconds.value * 1000L) } }

    fun talk() { if (live.state.value.on) live.stop() else { coaching.value = false; live.start({ if (_double.value) null else engine.glance() }, ::act) } }

    /** What the voice may do, and what it is told afterwards. */
    private suspend fun act(name: String, a: JSONObject): String = when (name) {
        "take_photo" -> { shutter(); "done" }
        "set_mode" -> Mode.entries.find { it.name == a.optString("mode").uppercase() }?.let { mode(it); "mode is ${it.name}" } ?: "unknown mode"
        "set_zoom" -> { val z = a.optDouble("zoom", 1.0).toFloat(); val c = cam; if (c != null && z < c.zoom.lower || z > (c?.zoom?.upper ?: 1f)) steps.minByOrNull { kotlin.math.abs(it.factor - z) }?.let(::step) else zoom(z); "zoom is ${_zoom.value}" }
        "set_brightness" -> { val st = cam?.evStep ?: .33f; ev((a.optDouble("steps", 0.0) / st).toInt()); "done" }
        "set_flash" -> Flash.entries.find { it.name == a.optString("flash").uppercase() }?.let { settings.flash.value = it; "done" } ?: "unknown"
        "switch_camera" -> { flip(); if (_front.value) "front camera" else "back camera" }
        "set_timer" -> { settings.timer.value = listOf(0, 3, 10).minBy { kotlin.math.abs(it - a.optInt("seconds")) }; "timer is ${settings.timer.value}" }
        else -> "unknown tool"
    }

    @SuppressLint("MissingPermission")
    private fun where(): Location? { if (!allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) return null; val lm = ctx.getSystemService(LocationManager::class.java); return runCatching { lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.filter { System.currentTimeMillis() - it.time < 30 * 60_000 }.minByOrNull { it.accuracy } }.getOrNull() }
}
