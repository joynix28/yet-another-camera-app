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
import io.github.joynix28.camera.cam.Brush
import io.github.joynix28.camera.core.Adjust
import io.github.joynix28.camera.core.Advice
import io.github.joynix28.camera.core.Aperture
import io.github.joynix28.camera.core.Looks
import io.github.joynix28.camera.core.Style
import io.github.joynix28.camera.core.Exposure
import io.github.joynix28.camera.core.Flash
import io.github.joynix28.camera.core.Kind
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.Scene
import io.github.joynix28.camera.core.Settings
import io.github.joynix28.camera.core.Lenses
import io.github.joynix28.camera.core.Quality
import io.github.joynix28.camera.core.Tip
import io.github.joynix28.camera.hunt.Find
import io.github.joynix28.camera.hunt.Gain
import io.github.joynix28.camera.hunt.Hunt
import io.github.joynix28.camera.hunt.Shell
import io.github.joynix28.camera.hunt.Way
import io.github.joynix28.camera.save.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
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
    init { io.github.joynix28.camera.cam.Journal.open(ctx.filesDir) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val settings = Settings(ctx); val store = Store(ctx)
    private val handler = Handler(HandlerThread("camera").apply { start() }.looper)
    val motion = Motion(ctx, handler)
    val rig by lazy { Rig(ctx) }
    val engine by lazy { Engine(ctx, settings, store, rig, motion, handler).also { it.place = ::where; it.lost = { w -> hunt.lost(w) }; it.smiled = { scope.launch { if (awake && counting == null && !trial.state.value.running) fire() } }; it.filmed = { u, m -> if (m == Mode.SLOW) scope.launch { val b = paint(settings.dress(m), false); if (!b.none) again(u, b, true) } } } }
    val globe by lazy { Globe(engine, motion, settings, store) }
    val duo by lazy { Duo(ctx, settings, store, rig, motion) }
    val trial by lazy { Trial(this) }
    /** The rights of the debugging shell, for who has Shizuku. */
    val shell by lazy { Shell(ctx) }
    /** What this phone can do and does not say. */
    val hunt by lazy { Hunt(ctx.filesDir, rig, shell, settings.finds, scope) { ctx.assets.open("driver.txt").bufferedReader().use { it.readLines() } } }
    val keys = Keys(ctx); val net = Net(ctx, settings); val gemini = Gemini(keys, settings, net); val coach = Coach(gemini); val live = Live(ctx, keys, gemini, net, scope)

    internal val redo by lazy { io.github.joynix28.camera.lab.Redo(ctx, store, engine.people) }
    /** How far the film being painted again is, 0..1. Null: none is. */
    val redoing = MutableStateFlow<Float?>(null); private var redoJob: Job? = null
    private val _mode = MutableStateFlow(if (settings.keepMode.value) settings.lastMode.value else Mode.AUTO); val mode: StateFlow<Mode> = _mode
    private val _front = MutableStateFlow(false); val front: StateFlow<Boolean> = _front
    /** The camera in use, by its number. Null: the main one. */
    private val _eye = MutableStateFlow<String?>(null); val eye: StateFlow<String?> = _eye
    /** Chosen by hand: the zoom no longer changes it. */
    private var chosen = false; private val _pinned = MutableStateFlow(false); val pinned: StateFlow<Boolean> = _pinned
    /** The last picture seen, held while another camera wakes. */
    val veil = MutableStateFlow<android.graphics.Bitmap?>(null); var grab: suspend () -> android.graphics.Bitmap? = { null }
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
    private val cam: Cam? get() = if (_front.value) _eye.value?.let(rig::cam)?.takeIf { it.front } ?: rig.front else _eye.value?.let(rig::cam) ?: rig.main

    /** What each camera of the back covers, in zoom as written on the screen. Those joined behind the main one are not counted twice. */
    private val reaches: List<Lenses.Reach> by lazy { val m = rig.main ?: return@lazy emptyList(); listOf(Lenses.Reach(m.id, 1f, m.zoom.lower, m.zoom.upper)) + rig.backs.filter { it.id != m.id && it.physical.isEmpty() && it.id !in m.physical && it.mm > 0 && (it.mm / m.mm !in .8f..1.4f) }.distinctBy { (it.mm / 4).toInt() }.map { Lenses.Reach(it.id, it.mm / m.mm, it.zoom.lower, it.zoom.upper) } }
    /** The lenses hidden behind the main camera, one by one. */
    private val inner: List<Lenses.Reach> by lazy { val m = rig.main ?: return@lazy emptyList(); m.physical.mapNotNull(rig::cam).filter { it.mm > 0 && it.streams != null }.distinctBy { (it.mm / 3).toInt() }.sortedBy { it.mm }.map { Lenses.Reach(it.id, (it.mm / m.mm).let { f -> if (f in .9f..1.1f) 1f else f }, 1f, FAR) }.takeIf { it.size > 1 }.orEmpty() }
    private fun fixed(m: Mode) = m.kind == Kind.SPHERE || m == Mode.SLOW

    /** Which camera is opened, which lens gives the raw frames, how far it zooms, and what is left to cut out of the picture. */
    private data class Sight(val camera: Cam, val lens: String?, val zoom: Float, val cut: Float, /** Every point of the sensor, asked the way that was found here. */ val way: Way? = null)
    /** The lens that this zoom looks through, and what it magnifies. */
    private fun under(z: Float): Pair<Cam, Float>? { val c = cam ?: return null; if (_front.value) return c to 1f; val m = rig.main ?: return c to 1f; if (c.id != m.id) return c to c.mm / m.mm; if (inner.isEmpty()) return c to 1f; val l = Lenses.route(z, inner, named); return (rig.cam(l.id) ?: c) to l.factor }
    /** The whole sensor of that lens, if the search found how to read it. */
    private fun whole(z: Float): Pair<Find, Float>? { val (c, f) = under(z) ?: return null; return hunt.finds.value.find { it.gain == Gain.PHOTO && it.lens == c.id }?.let { it to f } }
    /** What was found for films, with the camera that has every lens or with the one this zoom looks through. */
    private fun beyondFilms(c: Cam, z: Float): List<Cam.FilmSize> { val all = hunt.finds.value; if (all.none { it.gain == Gain.FILM }) return emptyList(); val l = under(z)?.first?.id; return all.filter { it.gain == Gain.FILM && (it.lens == c.id || it.lens == l) }.sortedBy { it.lens != c.id }.map { Cam.FilmSize(it.way.w, it.way.h, it.way.fps, it.way) } }
    /** The photo of the HIRES mode comes from every point of the sensor. */
    fun entire() = whole || whole(_zoom.value) != null
    /** The settings are to be opened where hidden things are looked for. */
    var unlocking = false
    /** Every film this camera can make now: what it announces, then what was found. */
    private fun films(c: Cam, z: Float = _zoom.value): List<Cam.FilmSize> = (c.films + beyondFilms(c, z)).distinctBy { Triple(it.w, it.h, it.fps) }.sortedWith(compareByDescending<Cam.FilmSize> { it.h }.thenBy { it.fps })
    private fun sight(z: Float = _zoom.value, m: Mode = _mode.value): Sight? {
        val c = cam ?: return null
        if (m == Mode.HIRES) whole(z)?.let { (f, k) -> rig.cam(f.way.lens ?: f.way.camera)?.let { return Sight(it, null, 1f, (z / k).coerceAtLeast(1f), f.way) } }
        // A film that only one lens can make is made with that lens alone.
        if (m.films) film(c, m, z)?.way?.let { w -> val id = w.lens ?: w.camera; if (id != c.id) rig.cam(id)?.let { q -> val k = under(z)?.second ?: 1f; val a = (z / k).coerceIn(q.zoom.lower, q.zoom.upper); return Sight(q, null, a, (z / k / a).coerceAtLeast(1f)) } }
         val main = rig.main; val pin = inner.find { it.id == c.id && _pinned.value }
        if (_front.value || main == null || inner.isEmpty() || c.id != main.id && pin == null) { val r = reach() ?: return null; val a = (z / r.factor).coerceIn(r.min, r.max); return Sight(c, null, a, (z / r.factor / a).coerceAtLeast(1f)) }
        // Beyond its own lens the main camera would change by itself: a lens that was chosen keeps the picture, enlarged.
        val top = (if (pin == null) main.zoom.upper else inner.filter { it.factor > pin.factor * 1.1f }.minOfOrNull { it.factor * .98f } ?: main.zoom.upper).coerceAtMost(main.zoom.upper); val low = (pin?.factor ?: main.zoom.lower).coerceAtLeast(main.zoom.lower)
        fun joined(lens: String?, hi: Float = top): Sight { val a = z.coerceIn(low.coerceAtMost(hi), hi); return Sight(main, lens, a, (z / a).coerceAtLeast(1f)) }
        val q = quality(m); val way = settings.lensWay.value; if (way > 1 || m.films || m.kind == Kind.SPHERE || q == Quality.MAKER) return joined(null)
        val l = pin ?: Lenses.route(z, inner, named); val alone = Sight(rig.cam(l.id)!!, null, 1f, (z / l.factor).coerceAtLeast(1f))
        return when { l.factor == 1f -> joined(null); q == Quality.RAW && m in Plan.RAWS -> if (rig.cam(l.id)?.raw != true) joined(null) else if (way == 0) joined(l.id, main.zoom.upper) else alone; pin != null -> alone; else -> joined(null) }
    }
    private var named: String? = null
    /** Raw frames that cannot be asked from the right lens would show something else than the viewfinder: the phone's own frames follow the zoom by themselves. */
    private fun safe(m: Mode, q: Quality, s: Sight): Quality { if (q != Quality.RAW || m !in Plan.RAWS || inner.isEmpty() || _front.value || settings.lensWay.value < 2) return q; val z = s.zoom; return if (z < .97f || inner.any { it.factor > 1.1f && z >= it.factor * .98f }) Quality.FUSION else q }
    private fun reach(): Lenses.Reach? { val c = cam ?: return null; return if (_front.value) Lenses.Reach(c.id, 1f, c.zoom.lower, c.zoom.upper) else reaches.find { it.id == c.id } ?: Lenses.Reach(c.id, c.mm / (rig.main?.mm ?: c.mm), c.zoom.lower, c.zoom.upper) }
    /** From the widest to the longest. Beyond the lenses, a photo is cut and enlarged; a film is not. */
    fun range(): ClosedFloatingPointRange<Float> { val r = reach() ?: return 1f..1f; if (fixed(_mode.value)) return 1f..1f; val pin = inner.find { it.id == r.id && _pinned.value }; if (pin != null) return pin.factor..(if (_mode.value.films) inner.filter { it.factor > pin.factor * 1.1f }.minOfOrNull { it.factor * .98f } ?: rig.main!!.zoom.upper else FAR); val all = if (_front.value || _pinned.value || engine.state.value.filming) listOf(r) else reaches; val lo = all.minOf { it.factor * it.min }; val hi = all.maxOf { it.factor * it.max }; return lo..if (_mode.value.films) hi else if (_front.value) hi.coerceAtLeast(5f) else maxOf(hi, FAR) }
    /** The buttons of the zoom: every lens, then round numbers. */
    fun stops(): List<Float> { val r = range(); if (r.endInclusive <= 1.05f && r.start >= .95f) return emptyList(); val l = if (_front.value) listOf(1f, 2f) else if (_pinned.value) listOf(r.start, r.start * 2) else rig.steps.map { it.factor }; return (l + listOf(2f, 5f, 10f, 30f).filter { f -> l.none { it in f * .7f..f * 1.4f } }).filter { it in r.start * .99f..r.endInclusive }.distinct().sorted().take(6) }

    // ---------------------------------------------------------------- waking and sleeping

    fun wake() {
        if (awake || !canSee) return; hunt.stop(); awake = true; motion.start()
        scope.launch { apply() }
        watch = scope.launch {
            launch { merge(settings.ratio.flow.drop(1), settings.format.flow.drop(1), settings.raw.flow.drop(1), settings.filmHeight.flow.drop(1), settings.filmFps.flow.drop(1), settings.hevc.flow.drop(1), settings.filmHdr.flow.drop(1), settings.steady.flow.drop(1), settings.lapse.flow.drop(1), settings.smooth.flow.drop(1), settings.tags.flow.drop(1), settings.mic.flow.drop(1), settings.engine.flow.drop(1), settings.moving.flow.drop(1), settings.freeze.flow.drop(1), settings.flash.flow.drop(1), settings.lensWay.flow.drop(1), settings.finds.flow.drop(1), settings.extras.flow.drop(1), settings.makerSilent.flow.drop(1), settings.points.flow.drop(1)).collectLatest { delay(60); apply() } }
            launch { merge(*settings.taste.map { it.flow.drop(1) }.toTypedArray()).collectLatest { delay(16); val b = brush(_mode.value); if (_mode.value == Mode.DUO) duo.brush = b else if (paints(_mode.value, b) != painted) apply() else engine.brush(b) } }
            launch { settings.duoPair.flow.drop(1).collectLatest { if (_double.value) duoSurface?.let(::duoStart) } }
            launch { settings.flash.flow.collect { engine.light(it == Flash.TORCH); engine.flash() } }
            launch { motion.rotation.collect { r -> if (r != null) globe.moved(r) } }
            launch { advise() }
            launch { coaching.collectLatest { on -> if (on) watchOver() else coach.clear() } }
        }
    }
    fun sleep() { if (!awake) return; awake = false; trial.stop(); cancelCount(); watch?.cancel(); live.stop(); globe.cancel(); motion.stop(); engine.stop(); io.github.joynix28.camera.cam.Journal.save(); if (_double.value) duo.stop() }

    private suspend fun apply() { turns.withLock {
        if (!awake) return; val m = _mode.value
        if (m == Mode.DUO) { android.util.Log.i("Duo", "asked, double ${_double.value}"); engine.stopped(); motion.spin(false); if (_double.value) duo.brush = brush(m); duoSurface?.let(::duoStart); _double.value = true; return }
        if (_double.value) { duo.stopped(); duoSurface = null; _double.value = false }
        motion.spin(m.kind == Kind.SPHERE); val b = brush(m); painted = paints(m, b); engine.brush(b); val s = sight() ?: return; val c = s.camera; named = s.lens ?: c.id; val f = if (m.films) filmOf(m) else null; val hidden = s.way ?: f?.way
        val p = Plan(m, c.id, settings.ratio.value, settings.format.value, settings.raw.value, f, settings.hevc.value, settings.filmHdr.value && m == Mode.VIDEO && !painted /* an effect is painted in ordinary light: it wins */, if (m == Mode.CINEMA && c.steady.contains(2) && settings.steady.value != io.github.joynix28.camera.core.Steady.OFF) io.github.joynix28.camera.core.Steady.STRONG else settings.steady.value, settings.lapse.value, settings.smooth.value, settings.tags.value, settings.mic.value, safe(m, quality(m), s), painted, settings.moving.value && !m.films && m.kind != Kind.SPHERE && m != Mode.SCAN && m != Mode.TRAILS && m != Mode.HIRES, s.lens, s.way, sets(m, hidden), kind(m, hidden))
        // Another lens behind the same viewfinder is nothing to hide, nor is an effect on a picture that was painted anyway.
        val now = engine.state.value; val was = plan?.copy(lens = null)?.let { if (now.painted && (now.lent || p.moving)) it.copy(paint = p.paint) else it }
        if (p.copy(lens = null) != was || !now.seen) cover(); plan = p; engine.start(p, s.zoom, s.cut) }
    }

    private var plan: Plan? = null
    /** The maker's own finishes that were chosen, among those that do something here. */
    private fun chosen(m: Mode): List<Find> { if (m == Mode.DUO || m == Mode.SLOW || m.kind == Kind.SPHERE || m == Mode.SCAN || _front.value) return emptyList(); val on = settings.extras.value; return if (on.isEmpty()) emptyList() else hunt.finds.value.filter { it.gain == Gain.SWITCH && it.key in on && (m.films || it.key.startsWith("style")) } }
    /** Nothing is added to a way that was found: it is known to work as it is, and no other. */
    private fun sets(m: Mode, w: Way?): Map<String, String> = w?.session ?: chosen(m).flatMap { it.way.session.entries }.associate { it.key to it.value }
    private fun kind(m: Mode, w: Way?): Int = w?.mode ?: chosen(m).firstOrNull { it.way.mode != 0 }?.way?.mode ?: 0

    // ---------------------------------------------------------------- style, face, aperture

    private val ownFile = java.io.File(ctx.filesDir, "own.lut")
    /** The table of colours the user brought. */
    var own: ByteArray? = null
        get() { if (field == null && ownFile.exists()) field = runCatching { ownFile.readBytes() }.getOrNull()?.takeIf { it.size == Looks.N * Looks.N * Looks.N * 3 }; return field }
        private set
    /** @return false when the file is not a table of colours */
    suspend fun bring(u: android.net.Uri, s: io.github.joynix28.camera.core.Setting<Style>): Boolean { val t = kotlinx.coroutines.withContext(Dispatchers.IO) { runCatching { ctx.contentResolver.openInputStream(u)!!.bufferedReader().useLines { io.github.joynix28.camera.core.Cube.read(it) } }.getOrNull()?.also { runCatching { ownFile.writeBytes(it) } } } ?: return false; own = t; tableOf = null; if (s.value == Style.OWN) s.value = Style.NATURAL; s.value = Style.OWN; return true }
    private var painted = false; private var tableOf: Triple<Style, Float, Adjust>? = null; private var table: ByteArray? = null
    /** Films in cinema mode keep a style of their own. */
    fun style(m: Mode) = if (m == Mode.CINEMA) settings.cineStyle else settings.style
    fun stop(m: Mode) = if (m == Mode.CINEMA) settings.cineStop else settings.fstop
    private suspend fun brush(m: Mode): Brush {
        if (m == Mode.SCAN || m == Mode.SLOW) return Brush()
        val s = settings; val st = style(m).value; val k = s.strength.value; val a = Adjust(s.shadows.value, s.lights.value, s.punch.value, s.colour.value, s.warm.value); val key = Triple(st, k, a)
        val mine = if (st == Style.OWN) own else null; if (key != tableOf) { table = if (mine != null) kotlinx.coroutines.withContext(Dispatchers.Default) { Looks.table(mine, k, a) } else if (Looks.changes(st, k, a)) kotlinx.coroutines.withContext(Dispatchers.Default) { Looks.table(st, k, a) } else null; tableOf = key }
        if (m == Mode.DUO || m.kind == Kind.SPHERE) return Brush(table) // two pictures at once, or many joined: the colours only
        return Brush(table, st.grade.vignette * k, st.grade.grain * k, if (m == Mode.PORTRAIT || m == Mode.CINEMA) Aperture.blur(stop(m).value) else 0f, s.bokeh.value, s.smooth2.value, s.glow.value, s.even.value, m == Mode.CINEMA && s.cineBars.value, st.grade.bloom * k, bent(s.trick.value), m == Mode.CINEMA && s.falseColour.value, s.visage.mask, s.back.value, s.trick.value, s.tint.value)
    }
    /** The first tricks are done by the painter itself, the others are scenes. */
    private fun bent(t: io.github.joynix28.camera.core.Trick) = if (t.scene == null) t.ordinal else 0
    /** What these choices paint with. */
    internal suspend fun paint(d: io.github.joynix28.camera.core.Dress, blur: Boolean): Brush {
        val st = d.style.value; val k = d.strength.value; val a = d.light; val mine = if (st == Style.OWN) own else null
        val t = if (mine != null || Looks.changes(st, k, a)) kotlinx.coroutines.withContext(Dispatchers.Default) { if (mine != null) Looks.table(mine, k, a) else Looks.table(st, k, a) } else null
        return Brush(t, st.grade.vignette * k, st.grade.grain * k, if (blur) Aperture.blur(d.stop.value) else 0f, d.bokeh.value, d.smooth.value, d.glow.value, d.even.value, false, st.grade.bloom * k, bent(d.trick.value), mask = d.visage.mask, back = d.back.value, scene = d.trick.value, tint = d.tint.value)
    }
    /** Paints a film already in the gallery. The first one stays, unless it is only waiting for its style. */
    internal fun again(u: android.net.Uri, b: Brush, instead: Boolean, then: (android.net.Uri?) -> Unit = {}) {
        if (redoJob?.isActive == true) { then(null); return }
        redoJob = scope.launch { redoing.value = 0f; var made: android.net.Uri? = null
            try { made = kotlinx.coroutines.withContext(Dispatchers.IO) { redo.film(u, b, { redoing.value = it }) { !isActive } }; if (made != null) { if (instead) store.delete(u); engine.saved(made) } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { io.github.joynix28.camera.cam.Journal.note("! painted again", e); engine.trouble.value = io.github.joynix28.camera.cam.Trouble.FILM } finally { redoing.value = null }
            then(made) }
    }
    fun redoStop() { redoJob?.cancel() }
    private fun paints(m: Mode, b: Brush) = when (m) { Mode.CINEMA -> true; Mode.SLOW, Mode.SCAN, Mode.DUO -> false; else -> trying || !b.none }
    /** While the effects are open the viewfinder is painted already: the first one that is touched shows at once. */
    private var trying = false
    fun trying(on: Boolean) {
        if (trying == on) return; trying = on
        // Afterwards a film goes straight from the camera to the file again. For photos nothing depends on it: no need to start the camera once more.
        scope.launch { if (!on) engine.state.first { !it.filming }; val m = _mode.value; if (trying == on && awake && m != Mode.DUO && (on || m.films) && paints(m, brush(m)) != painted) apply() }
    }
    /** What is asked for, unless another choice cannot go with it. */
    private fun quality(m: Mode): Quality { val q = settings.engine.value; val w = if (m == Mode.HIRES) whole(_zoom.value)?.first?.way else null; return when { w != null -> when (w.format) { android.graphics.ImageFormat.RAW_SENSOR -> Quality.RAW; android.graphics.ImageFormat.JPEG -> Quality.FAST; else -> Quality.FUSION }; m == Mode.HIRES -> if (whole) Quality.FAST else if (q == Quality.FUSION) q else Quality.RAW; m == Mode.PRO && q == Quality.MAKER -> Quality.RAW; settings.freeze.value && m == Mode.AUTO && (q == Quality.MAKER || q == Quality.FAST) -> Quality.RAW; q == Quality.MAKER && settings.flash.value == Flash.ON && m != Mode.NIGHT -> Quality.FAST; else -> q } }
    private val whole by lazy { rig.main?.whole(android.graphics.ImageFormat.JPEG) != null }
    /** The maker lends its own processing to this app. */
    val lender get() = rig.main?.lent?.isNotEmpty() == true
    /** And it answered, or was never asked. */
    val maker get() = lender && settings.makerSilent.value != android.os.Build.DISPLAY
    /** Chosen by hand: tried again, even if it stayed silent before. */
    fun choose(q: Quality) { if (q == Quality.MAKER) { settings.makerSilent.value = ""; settings.makerLost.value = 0 }; settings.engine.value = q; if (q == Quality.MAKER) scope.launch { apply() } }
    /** Holds the last picture, soft, until the next camera shows its own. */
    private suspend fun cover() { val b = grab() ?: return; veil.value = b; scope.launch { val from = SystemClock.uptimeMillis(); delay(120); while (SystemClock.uptimeMillis() - from < 6000 && !engine.state.value.seen) delay(30); delay(90); if (veil.value === b) veil.value = null } }
    /** The zoom of the camera that is open now, and what is left to cut out of its picture, while the next one is on its way. */
    private fun inside(z: Float): Pair<Float, Float> { val s = sight(z) ?: return 1f to 1f; val p = plan; if (p == null || p.camera == s.camera.id) return s.zoom to s.cut
        val c = rig.cam(p.camera) ?: return s.zoom to s.cut; val f = inner.find { it.id == c.id }?.factor; if (f != null) return 1f to (z / f).coerceAtLeast(1f); val x = if (c.id == rig.main?.id) 1f else c.mm / (rig.main?.mm ?: c.mm); val a = (z / x).coerceIn(c.zoom.lower, c.zoom.upper); return a to (z / x / a).coerceAtLeast(1f) }
    /** What the viewfinder must be enlarged by, since the lens cannot. */
    fun beyond(z: Float): Float = inside(z).second

    /** The film asked for, or the nearest one this lens can do. */
    fun film(c: Cam, m: Mode, z: Float = _zoom.value): Cam.FilmSize? = when (m) {
        Mode.SLOW -> c.fast.sortedWith(compareByDescending<Cam.FilmSize> { it.h == 1080 }.thenByDescending { it.fps }).firstOrNull()
        Mode.LAPSE -> c.films.filter { it.fps == 30 && !it.open }.let { l -> l.find { it.h == settings.filmHeight.value } ?: l.firstOrNull { it.h <= 2160 } }
        Mode.CINEMA -> { val h = settings.filmHeight.value; films(c, z).filter { it.h <= h && !it.open }.maxWithOrNull(compareBy({ it.h }, { -kotlin.math.abs(it.fps - 24) })) }
        Mode.VIDEO -> { val h = settings.filmHeight.value; val f = settings.filmFps.value; val l = films(c, z); l.find { it.h == h && it.fps == f } ?: l.filter { it.h <= h && (h == 3072 || !it.open) }.maxWithOrNull(compareBy({ it.h }, { -kotlin.math.abs(it.fps - f) })) ?: l.lastOrNull() }
        else -> null
    }
    /** The film that will be made, by the camera that will make it: the one that was found for a lens alone, or what the phone announces. */
    private fun filmOf(m: Mode, z: Float = _zoom.value): Cam.FilmSize? = cam?.let { film(it, m, z) }?.takeIf { it.way != null } ?: sight(z, m)?.camera?.let { film(it, m, z) }
    fun filmNow(): Cam.FilmSize? = filmOf(_mode.value)
    fun films(): List<Cam.FilmSize> = listOfNotNull(cam, if (_front.value) null else rig.main).distinct().flatMap { films(it) }.distinctBy { Triple(it.w, it.h, it.fps) }.sortedWith(compareByDescending<Cam.FilmSize> { it.h }.thenBy { it.fps })

    // ---------------------------------------------------------------- the buttons

    fun mode(m: Mode) {
        if (m == _mode.value || !can(m) || engine.state.value.filming || duo.state.value.filming) return
        cancelCount(); globe.cancel(); _tip.value = null; _mode.value = m; settings.lastMode.value = m; _ev.value = 0; hand(Hand()); val kept = _eye.value.takeIf { chosen && _pinned.value && !_front.value && !fixed(m) && m != Mode.DUO }
        // A sphere is made with the main lens: its field is the one that is known best.
        if (fixed(m)) _front.value = false
        if (kept != null) { val r = range(); _zoom.value = _zoom.value.coerceIn(r.start, r.endInclusive) } else if (!_front.value) aim(m)
        scope.launch { apply() }
    }
    /** The lens each mode begins with. */
    private fun aim(m: Mode) { chosen = false; _pinned.value = false; val near = if (m == Mode.MACRO) macro() else null; _eye.value = near?.id; _zoom.value = near?.let { it.mm / (rig.main?.mm ?: it.mm) } ?: 1f; if (near != null) _pinned.value = true
        if (m == Mode.PORTRAIT) rig.steps.map { it.factor }.filter { it in 1.8f..3.4f }.minOrNull()?.let { z -> _zoom.value = z; _eye.value = Lenses.route(z, reaches, null).id } }

    /** Goes there at once and waits for the picture. For [Trial]. @return milliseconds, or -1 when nothing came */
    internal suspend fun go(m: Mode, eye: Cam? = null, front: Boolean = false, z: Float = 1f, most: Long = 10_000): Long {
        val from = SystemClock.uptimeMillis(); changing?.cancel(); globe.cancel(); _tip.value = null; _mode.value = m; _ev.value = 0; hand(Hand()); _front.value = front; if (front) { _eye.value = null; _pinned.value = false; chosen = false; _zoom.value = 1f } else aim(m)
        if (eye != null) { _eye.value = eye.id; _pinned.value = true; _zoom.value = eye.mm / (rig.main?.mm ?: eye.mm) } else if (z != 1f) { val r = range(); _zoom.value = z.coerceIn(r.start, r.endInclusive); if (!front) _eye.value = Lenses.route(_zoom.value, reaches, null).id }
        apply(); return if (settled(from + most)) SystemClock.uptimeMillis() - from else -1
    }
    internal suspend fun settled(until: Long): Boolean { while (SystemClock.uptimeMillis() < until) { if (if (_mode.value == Mode.DUO) duo.state.value.ready else engine.state.value.let { it.seen && it.of == plan }) return true; delay(20) }; return false }
    internal fun press() = fire()
    /** The lens that sees nearest: on most phones, the widest. */
    private fun macro(): Cam? = rig.lenses.filter { it.back && it.nearest > 0 }.maxByOrNull { it.nearest }?.takeIf { it.id != rig.main?.id && it.mm > 0 }
    /** This phone can do it. */
    fun can(m: Mode) = when (m) { Mode.MACRO -> rig.backs.any { it.nearest > 4f }; Mode.HIRES -> whole || hasRaw || hunt.finds.value.any { it.gain == Gain.PHOTO }; Mode.SLOW -> rig.main?.fast?.isNotEmpty() == true; Mode.SPHERE, Mode.PANORAMA -> motion.canSpin; Mode.DUO -> duo.pairs.isNotEmpty(); else -> true }

    /** One lens and no other, whatever the zoom would have chosen. */
    fun look(c: Cam) { if (engine.state.value.filming || globe.state.value.running) return; _front.value = c.front; _eye.value = c.id; _pinned.value = true; chosen = !c.front; _zoom.value = if (c.front) 1f else c.mm / (rig.main?.mm ?: c.mm); scope.launch { apply() } }
    fun auto() { if (engine.state.value.filming) return; _pinned.value = false; chosen = false; _front.value = false; _eye.value = null; _zoom.value = 1f; scope.launch { apply() } }

    fun flip() { if (engine.state.value.filming || globe.state.value.running) return; if (_mode.value == Mode.DUO) { duo.swap(); return }; if (rig.front == null || fixed(_mode.value)) return; _front.value = !_front.value; _eye.value = null; _pinned.value = false; chosen = false; _zoom.value = 1f; _ev.value = 0; scope.launch { apply() } }
    private var changing: Job? = null
    /** Any value: the lens follows. */
    fun zoom(z: Float) {
        val r = range(); val v = z.coerceIn(r.start, r.endInclusive); if (v == _zoom.value) return; _zoom.value = v
        val now = cam?.id; val best = if (_front.value || _pinned.value || engine.state.value.filming) now else Lenses.route(v, reaches, now).id; val s = if (best == now) sight(v) else null; val p = plan
        // The lens is changed once the finger has settled: until then the viewfinder follows by itself.
        if (best != now) { changing?.cancel(); changing = scope.launch { delay(90); _eye.value = Lenses.route(_zoom.value, reaches, now).id; apply() } }
        else if (s != null && p != null && p.mode.films && !engine.state.value.filming && (s.camera.id != p.camera || filmOf(p.mode, v) != p.film)) { changing?.cancel(); changing = scope.launch { delay(160); apply() } }
        else if (s != null && p != null && !p.mode.films && !engine.state.value.filming && (s.camera.id != p.camera || s.lens != p.lens || s.way != p.way || safe(p.mode, quality(p.mode), s) != p.quality)) { changing?.cancel(); changing = scope.launch { delay(160); apply() } } else if (best == now) changing?.cancel()
        inside(v).let { (a, k) -> engine.zoom(a, k) }
    }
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

    fun duoGone(s: Surface) { if (duoSurface?.first === s) duoSurface(null, 0, 0) }
    fun duoSurface(s: Surface?, w: Int, h: Int) { android.util.Log.i("Duo", "surface ${s != null} $w x $h, was ${duoSurface != null}"); if (s == null) { duoSurface = null; duo.stop() } else if (duoSurface?.let { it.first === s && it.second == w && it.third == h } != true) { val t = Triple(s, w, h); duoSurface = t; duoStart(t) } }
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
        "set_zoom" -> { zoom(a.optDouble("zoom", 1.0).toFloat()); "zoom is ${_zoom.value}" }
        "set_brightness" -> { val st = cam?.evStep ?: .33f; ev((a.optDouble("steps", 0.0) / st).toInt()); "done" }
        "set_flash" -> Flash.entries.find { it.name == a.optString("flash").uppercase() }?.let { settings.flash.value = it; "done" } ?: "unknown"
        "switch_camera" -> { flip(); if (_front.value) "front camera" else "back camera" }
        "set_timer" -> { settings.timer.value = listOf(0, 3, 10).minBy { kotlin.math.abs(it - a.optInt("seconds")) }; "timer is ${settings.timer.value}" }
        else -> "unknown tool"
    }

    /** The lens that takes the picture right now, even when the phone chose it by itself. */
    fun seeing(lens: String?): Cam? = lens?.let(rig::cam)?.takeIf { it.mm > 0 } ?: cam
    /** The modes under the thumb, those the user chose. */
    fun bar(names: String = settings.bar.value): List<Mode> = names.split(',').mapNotNull { n -> Mode.entries.find { it.name == n } }.filter(::can).ifEmpty { Mode.main }
    /** Millions of points of the photo that would be taken now. */
    fun points(): Int { val c = cam ?: return 0; val m = _mode.value; val f = android.graphics.ImageFormat.JPEG; if (m == Mode.HIRES) whole(_zoom.value)?.first?.way?.let { w -> return if (settings.points.value == 25) 25 else Math.round(w.w * w.h.toLong() / 1e6f) }; if (m == Mode.HIRES && (!whole || c.front)) return if (settings.points.value == 25) 25 else 50; val z = if (m == Mode.HIRES) c.whole(f)?.first else c.still(if (settings.engine.value == Quality.RAW && c.raw) android.graphics.ImageFormat.RAW_SENSOR else f, settings.ratio.value.base, Cam.USUAL); return settings.points.value.takeIf { it > 0 && m != Mode.HIRES } ?: z?.let { Math.round(it.width * it.height / 1e6f) } ?: 0 }
    /** Millions of points of the sensor behind this lens. */
    fun sensor(c: Cam): Int = (c.still(android.graphics.ImageFormat.RAW_SENSOR, io.github.joynix28.camera.core.Ratio.R43, Long.MAX_VALUE) ?: c.still(android.graphics.ImageFormat.JPEG, io.github.joynix28.camera.core.Ratio.R43))?.let { Math.round(it.width * it.height / 1e6f) } ?: 0
    val hasRaw get() = rig.main?.let { it.raw && it.manual } == true

    companion object { const val FAR = 50f }

    @SuppressLint("MissingPermission")
    private fun where(): Location? { if (!allowed(Manifest.permission.ACCESS_COARSE_LOCATION)) return null; val lm = ctx.getSystemService(LocationManager::class.java); return runCatching { lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }.filter { System.currentTimeMillis() - it.time < 30 * 60_000 }.minByOrNull { it.accuracy } }.getOrNull() }
}
