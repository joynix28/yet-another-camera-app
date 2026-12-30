// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import io.github.joynix28.camera.cam.Cam
import io.github.joynix28.camera.cam.Journal
import io.github.joynix28.camera.cam.Trouble
import io.github.joynix28.camera.core.Back
import io.github.joynix28.camera.core.Flash
import io.github.joynix28.camera.core.Glam
import io.github.joynix28.camera.core.Kind
import io.github.joynix28.camera.core.Lenses
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.Quality
import io.github.joynix28.camera.core.Ratio
import io.github.joynix28.camera.core.Setting
import io.github.joynix28.camera.core.Settings
import io.github.joynix28.camera.core.Style
import io.github.joynix28.camera.core.Trick
import io.github.joynix28.camera.core.Worn
import io.github.joynix28.camera.ui.title
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs

/**
 * Tries this very phone: every mode, effect and lens, with a photo or a film in each, looked at, then thrown away.
 * An emulator forgives what a phone does not; here is what the phone itself has to say.
 */
class Trial(private val deck: Deck) {
    data class Line(val what: String, val good: Boolean, val more: String)
    data class Trying(val running: Boolean = false, val step: Int = 0, val steps: Int = 0, val what: String = "", val lines: List<Line> = emptyList(), val done: Boolean = false, /** Nothing could be told: the lens saw nothing. */ val dark: Boolean = false)
    private val _s = MutableStateFlow(Trying()); val state: StateFlow<Trying> = _s
    private var job: Job? = null; private val file = File(deck.ctx.filesDir, "trial.txt")

    private class Step(val name: String, val mode: Mode, val q: Quality? = null, val z: Float = 1f, val eye: Cam? = null, val front: Boolean = false, val shot: Boolean = true, val grey: Boolean = false, /** Then painted again, as from the gallery. */ val again: Boolean = false, /** The film must follow. */ val moves: Boolean = false, val set: Settings.() -> Unit = {})
    /** What a picture looks like, in three numbers out of 255. */
    private class Seen(val light: Float, val colour: Float, val spread: Float)

    fun start() { if (job?.isActive == true) return; job = deck.scope.launch { delay(600); run() } }
    fun stop() { job?.cancel() }
    fun close() { _s.value = Trying() }
    /** The last results, for the check-up. */
    fun text(): String = runCatching { file.readText() }.getOrDefault("never tried")

    private fun w(id: Int) = deck.ctx.getString(id)
    private fun steps(): List<Step> = buildList {
        val s = deck.settings; val main = deck.rig.main ?: return@buildList; val photo = w(Mode.AUTO.title); val video = w(Mode.VIDEO.title); fun plain(m: Mode) = w(m.title)
        for (q in listOf(Quality.FAST, Quality.FUSION, Quality.RAW)) if (q != Quality.RAW || deck.hasRaw) add(Step("$photo · ${name(q)}", Mode.AUTO, q, again = q == Quality.FUSION))
        if (deck.lender) for (m in listOf(Mode.AUTO, Mode.PORTRAIT, Mode.NIGHT)) add(Step("${plain(m)} · ${android.os.Build.MANUFACTURER.replaceFirstChar(Char::uppercase)}", m, Quality.MAKER))
        val best = if (deck.hasRaw) Quality.RAW else Quality.FUSION
        add(Step("$photo · ${w(Style.MONO_HARD.title)}", Mode.AUTO, best, grey = true) { style.lend(Style.MONO_HARD) }); add(Step("$photo · ${w(Style.DREAMY.title)}", Mode.AUTO, Quality.FAST) { style.lend(Style.DREAMY) })
        if (deck.lender) add(Step("${android.os.Build.MANUFACTURER.replaceFirstChar(Char::uppercase)} · ${w(Style.MONO_HARD.title)}", Mode.AUTO, Quality.MAKER, grey = true) { style.lend(Style.MONO_HARD) })
        add(Step("$photo · ${w(R.string.fx_face)}", Mode.AUTO, best) { smooth2.lend(.7f); glow.lend(.5f); even.lend(.4f) })
        add(Step("$photo · ${w(R.string.fc_makeup)}", Mode.AUTO, Quality.FUSION, front = deck.rig.front != null, again = true) { visage.run { glam.lend(Glam.GLAM); teeth.lend(.6f); slim.lend(.4f); worn.lend(Worn.ROUND) } })
        add(Step("$photo · ${w(R.string.fx_back)}", Mode.AUTO, best) { back.lend(Back.NORTH) })
        for (t in listOf(Trick.KALEIDO, Trick.SKETCH, Trick.COMIC, Trick.SNOW)) add(Step("$photo · ${w(t.title)}", Mode.AUTO, Quality.FUSION) { trick.lend(t) })
        add(Step("$photo · ${w(R.string.p_moving)}", Mode.AUTO, Quality.FAST, moves = true) { moving.lend(true) }); add(Step("$photo · 25 MP", Mode.AUTO, best) { points.lend(25) }); add(Step("$photo · ${w(R.string.fx_frame)}", Mode.AUTO, Quality.FAST) { border.lend(io.github.joynix28.camera.core.Border.CAPTION) })
        for (l in deck.rig.lenses.filter { it.back }) if (deck.rig.lenses.count { it.back } > 1) add(Step("$photo · ${Lenses.label(l.mm / main.mm)}×", Mode.AUTO, best, eye = l))
        val r = deck.range(); for (z in listOf(.6f, 2f, 5f, 20f)) if (z >= r.start * .95f && z <= Deck.FAR) add(Step("$photo · zoom $z", Mode.AUTO, best, z = z)); add(Step("$photo · zoom 5 · ${name(Quality.FUSION)}", Mode.AUTO, Quality.FUSION, z = 5f))
        if (deck.rig.front != null) { add(Step("${w(R.string.lens_front)}", Mode.AUTO, best, front = true)); add(Step("${w(R.string.lens_front)} · ${w(Style.MONO_HARD.title)}", Mode.AUTO, Quality.FUSION, front = true, grey = true) { style.lend(Style.MONO_HARD) }) }
        for (m in listOf(Mode.PORTRAIT, Mode.NIGHT, Mode.MACRO, Mode.PRO, Mode.HIRES, Mode.TRAILS, Mode.SCAN)) if (deck.can(m)) add(Step(plain(m), m, best) { if (m == Mode.PORTRAIT) fstop.lend(1.4f) })
        add(Step(video, Mode.VIDEO, again = true)); add(Step("$video · ${w(Style.MONO_HARD.title)}", Mode.VIDEO, grey = true) { style.lend(Style.MONO_HARD) }); if (main.films.any { it.fps == 60 }) add(Step("$video · 60", Mode.VIDEO) { filmFps.lend(60) })
        if (main.hlg) add(Step("$video · HDR", Mode.VIDEO) { filmHdr.lend(true) })
        for (m in listOf(Mode.CINEMA, Mode.LAPSE, Mode.SLOW, Mode.DUO)) if (deck.can(m)) add(Step(plain(m), m, grey = m == Mode.LAPSE || m == Mode.DUO) { if (m == Mode.CINEMA) cineStop.lend(1.4f); if (m == Mode.LAPSE || m == Mode.DUO) style.lend(Style.MONO_HARD) })
        for (m in listOf(Mode.PANORAMA, Mode.SPHERE)) if (deck.can(m)) add(Step(plain(m), m, shot = false))
    }
    private fun name(q: Quality) = when (q) { Quality.FAST -> w(R.string.q_fast); Quality.FUSION -> w(R.string.q_fusion); Quality.RAW -> "RAW"; Quality.MAKER -> android.os.Build.MANUFACTURER }

    /** Every choice that is moved here comes back afterwards; nothing is written meanwhile. */
    private fun loans(): List<Setting<*>> = deck.settings.run { listOf(engine, style, strength, trick, border, smooth2, glow, even, shadows, lights, punch, colour, warm, moving, points, timer, flash, sound, fstop, bokeh, cineStyle, cineStop, falseColour, makerSilent, makerLost, trailSeconds, ratio, raw, freeze, filmFps, filmHdr, hevc, duoFiles, tips, back, tint, smiles) + visage.all }
    private fun <T> hold(s: Setting<T>): () -> Unit { val v = s.value; return { s.lend(v) } }
    /** A pretend phone writes HEVC one picture every few seconds. */
    private val pretend = android.os.Build.HARDWARE in setOf("ranchu", "goldfish")
    private fun calm() = deck.settings.run { if (pretend) hevc.lend(false); engine.lend(Quality.FAST); style.lend(Style.NATURAL); strength.lend(1f); trick.lend(Trick.NONE); border.lend(io.github.joynix28.camera.core.Border.NONE); smooth2.lend(0f); glow.lend(0f); even.lend(0f); for (x in listOf(shadows, lights, punch, colour, warm)) x.lend(0f); visage.plain(); back.lend(Back.NONE); moving.lend(false); points.lend(0); timer.lend(0); flash.lend(Flash.OFF); sound.lend(false); falseColour.lend(false); trailSeconds.lend(2); ratio.lend(Ratio.R43); raw.lend(false); freeze.lend(false); filmFps.lend(30); filmHdr.lend(false); tips.lend(false); smiles.lend(false); makerSilent.lend(""); makerLost.lend(0) }

    private suspend fun run() {
        val back = loans().map { hold(it) }; val was = deck.mode.value; val lines = ArrayList<Line>(); val woes = ArrayList<Trouble>(); val from = SystemClock.uptimeMillis()
        val ear = deck.scope.launch { launch { deck.engine.trouble.filterNotNull().collect { woes += it } }; launch { deck.duo.trouble.filterNotNull().collect { woes += it } } }
        try {
            val all = steps(); Journal.note("trial: ${all.size} steps"); _s.value = Trying(true, 0, all.size); var base = -1f; var i = 0
            for (st in all) {
                _s.update { it.copy(step = ++i, what = st.name) }; calm(); st.q?.let { deck.settings.engine.lend(it) }; st.set(deck.settings); woes.clear(); deck.engine.trouble.value = null
                val l = try { one(st, base, woes) { base = it } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Line(st.name, false, "$e") }
                Journal.note("trial: ${if (l.good) "OK " else "BAD"} ${l.what}: ${l.more}"); lines += l; _s.update { it.copy(lines = lines.toList()) }
                // Not worth going on if the lens is covered: nothing could be told.
                if (i == 1 && base in 0f..DARK) { _s.value = Trying(done = true, dark = true); return }
            }
            lines += touch().also { Journal.note("trial: ${if (it.good) "OK " else "BAD"} ${it.what}: ${it.more}") }
            lines += hurry().also { Journal.note("trial: ${if (it.good) "OK " else "BAD"} ${it.what}: ${it.more}") }
            _s.value = Trying(done = true, steps = all.size, lines = lines)
        } finally {
            withContext(NonCancellable) {
                ear.cancel(); if (deck.engine.state.value.filming) deck.engine.filmStop(); if (deck.duo.state.value.filming) deck.duo.filmStop(); back.forEach { it() }; deck.engine.trouble.value = null; deck.duo.trouble.value = null; deck.engine.forget(); deck.duo.forget()
                if (lines.isNotEmpty()) runCatching { file.writeText("${java.util.Date()}, ${BuildConfig.VERSION_NAME} build ${BuildConfig.MADE}, ${lines.count { it.good }} of ${lines.size} good, ${(SystemClock.uptimeMillis() - from) / 1000} s\n" + lines.joinToString("\n") { "${if (it.good) "ok " else "BAD"} ${it.what}: ${it.more}" }) }
                Journal.note("trial: done, ${lines.count { !it.good }} bad of ${lines.size}"); if (_s.value.running) _s.value = Trying(); deck.go(if (deck.can(was)) was else Mode.AUTO, most = 10)
            }
        }
    }

    private suspend fun one(st: Step, base: Float, woes: List<Trouble>, first: (Float) -> Unit): Line {
        val ms = deck.go(st.mode, st.eye, st.front, st.z); if (ms < 0) return Line(st.name, false, "no picture, ${deck.engine.how()} ${woes.joinToString()}")
        delay(700); var v: Seen? = null; for (n in 0 until 6) { v = deck.grab()?.let(::look); if (v != null) break; delay(150) }
        if (base < 0) first(v?.light ?: 0f); val known = if (base < 0) v?.light ?: 0f else base; val how = deck.engine.how(); val out = StringBuilder("picture $ms ms"); var good = true; fun no(s: String) { good = false; out.append(" ! $s") }
        if (v == null) no("the screen cannot be read") else { out.append(", light ${v.light.toInt()}"); if (known > DARK && v.light < known * .1f && !st.front) no("black screen"); if (st.grey && v.colour > 6) no("the effect does not show, colour ${v.colour.toInt()}") }
        if (st.shot) {
            val films = st.mode.films || st.mode == Mode.DUO; val last = if (st.mode == Mode.DUO) deck.duo.last else deck.engine.last; val before = last.value; val t0 = SystemClock.uptimeMillis(); val filming = { deck.engine.state.value.filming || deck.duo.state.value.filming }
            deck.press(); if (films) { if (!until(4000) { filming() }) no("the film does not begin"); delay(if (st.mode == Mode.LAPSE) 5000 else 3200); if (filming()) deck.press() }
            if (!until(if (films) 9000 else 40_000) { last.value != before && last.value != null }) no(if (films) "no film" else "no photo") else { val u = last.value!!; delay(120); val (size, p) = withContext(Dispatchers.IO) { if (films) film(u) else photo(u) }; out.append(" · $size in ${SystemClock.uptimeMillis() - t0} ms")
                if (p == null) no("cannot be read") else { out.append(", light ${p.light.toInt()}"); if (known > DARK && p.light < known * .1f && !st.front) no("black"); if (p.spread < .6f && known > DARK) no("nothing in it"); if (st.grey && p.colour > 8) no("without the effect, colour ${p.colour.toInt()}") }
                if (st.moves && !withContext(Dispatchers.IO) { var ok = false; for (n in 0 until 40) { ok = deck.store.moves(u); if (ok) break; delay(150) }; ok }) no("without its film")
                if (st.again) { val t1 = SystemClock.uptimeMillis(); val d = io.github.joynix28.camera.core.Dress.fresh(); d.style.value = Style.MONO_HARD; val b = deck.paint(d, true)
                    val n = withContext(Dispatchers.IO) { runCatching { if (films) deck.redo.film(u, b, {}) { false } else deck.redo.photo(u, b, 92, true) }.onFailure { Journal.note("! again", it) }.getOrNull() }
                    if (n == null) no("not painted again") else { val (z, q) = withContext(Dispatchers.IO) { if (films) film(n) else photo(n) }; out.append(" · again $z in ${SystemClock.uptimeMillis() - t1} ms, light ${q?.light?.toInt()}"); if (q == null || q.colour > 8 || known > DARK && q.light < known * .1f) no("badly painted again, colour ${q?.colour?.toInt()}"); withContext(Dispatchers.IO) { deck.store.delete(n) } } }
                withContext(Dispatchers.IO) { deck.store.delete(u) } }
            until(3000) { deck.engine.state.value.work == null }
        }
        if (woes.isNotEmpty()) { out.append(" [${woes.distinct().joinToString()}]"); if (woes.any { it != Trouble.NOBODY && it != Trouble.BLINK }) good = false }
        return Line(st.name, good, "$out ($how)")
    }

    /** The effects are open and one of them is touched: it must show at once, without the camera starting again. */
    private suspend fun touch(): Line {
        val name = w(R.string.trial_touch); calm(); if (deck.go(Mode.AUTO) < 0) return Line(name, false, "no picture, ${deck.engine.how()}"); deck.trying(true)
        try {
            if (!until(7000) { deck.engine.state.value.let { it.painted && it.seen } }) return Line(name, false, "the viewfinder is not painted, ${deck.engine.how()}")
            delay(700); val was = deck.grab()?.let(::look) ?: return Line(name, false, "the screen cannot be read"); if (was.colour < 9) return Line(name, true, "nothing coloured in front of the lens")
            val from = SystemClock.uptimeMillis(); deck.settings.style.lend(Style.MONO_HARD); var now = was
            while (SystemClock.uptimeMillis() - from < 4000) { delay(20); now = deck.grab()?.let(::look) ?: continue; if (now.colour < 6) return Line(name, true, "shows within ${SystemClock.uptimeMillis() - from} ms") }
            return Line(name, false, "does not show, colour ${was.colour.toInt()} then ${now.colour.toInt()}, ${deck.engine.how()}")
        } finally { deck.trying(false) }
    }

    /** Somebody in a hurry: six changes without waiting, and the last one must show. */
    private suspend fun hurry(): Line {
        val name = w(R.string.trial_hurry); calm(); var worst = 0L
        for (wait in listOf(60L, 250L, 700L)) { val from = SystemClock.uptimeMillis(); for ((k, m) in listOf(Mode.VIDEO, Mode.PRO, Mode.PORTRAIT, Mode.NIGHT, Mode.CINEMA, Mode.AUTO).withIndex()) { deck.settings.style.lend(if (k % 2 == 0) Style.VIVID else Style.NATURAL); deck.mode(m); delay(wait) }
            delay(300); val ok = deck.settled(SystemClock.uptimeMillis() + 9000); if (!ok) return Line(name, false, "no picture after changes every $wait ms, ${deck.engine.how()}"); worst = maxOf(worst, SystemClock.uptimeMillis() - from - wait * 6 - 300) }
        return Line(name, true, "the last one shows within $worst ms")
    }

    private suspend fun until(most: Long, ok: () -> Boolean): Boolean { val end = SystemClock.uptimeMillis() + most; while (SystemClock.uptimeMillis() < end) { if (ok()) return true; delay(30) }; return ok() }

    private fun look(b: Bitmap): Seen {
        val px = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }; var l = 0.0; var c = 0.0; var q = 0.0
        for (p in px) { val r = p shr 16 and 255; val g = p shr 8 and 255; val u = p and 255; val y = .299 * r + .587 * g + .114 * u; l += y; q += y * y; c += maxOf(abs(r - g), abs(g - u), abs(r - u)) }
        val n = px.size.toDouble(); val m = l / n; return Seen(m.toFloat(), (c / n).toFloat(), kotlin.math.sqrt((q / n - m * m).coerceAtLeast(0.0)).toFloat())
    }
    private fun photo(u: Uri): Pair<String, Seen?> = runCatching {
        val r = deck.ctx.contentResolver; val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }; r.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o) }; val w = o.outWidth; val h = o.outHeight
        o.inJustDecodeBounds = false; o.inSampleSize = (maxOf(w, h) / 320).coerceAtLeast(1); "${w}x$h" to r.openInputStream(u)!!.use { BitmapFactory.decodeStream(it, null, o) }?.let(::look)
    }.getOrElse { "$it" to null }
    private fun film(u: Uri): Pair<String, Seen?> = runCatching {
        val m = MediaMetadataRetriever()
        try {
            deck.ctx.contentResolver.openFileDescriptor(u, "r")!!.use { m.setDataSource(it.fileDescriptor) }
            fun k(i: Int): String? = m.extractMetadata(i)
            val ms = k(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            "${k(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)}x${k(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)}, $ms ms, ${k(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)} pictures${if (k(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == "yes") ", sound" else ""}" to m.getScaledFrameAtTime(ms * 500, MediaMetadataRetriever.OPTION_CLOSEST, 320, 320)?.let(::look)
        } finally { m.release() }
    }.getOrElse { "$it" to null }

    private companion object { const val DARK = 9f }
}
