// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.hunt

import android.graphics.ImageFormat
import android.hardware.HardwareBuffer
import android.os.SystemClock
import android.util.Size
import io.github.joynix28.camera.BuildConfig
import io.github.joynix28.camera.cam.Cam
import io.github.joynix28.camera.cam.Journal
import io.github.joynix28.camera.cam.Rig
import io.github.joynix28.camera.core.Lenses
import io.github.joynix28.camera.core.Setting
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/**
 * Looks for what this very phone can do and does not say: the whole sensor, faster films, the maker's own finishes. The driver is asked one thing at a time,
 * and what it really gives is looked at. What works is written down, and the app then uses it like anything else.
 */
class Hunt(private val dir: File, private val rig: Rig, private val shell: Shell, private val kept: Setting<String>, private val scope: CoroutineScope, /** The names of the maker's settings, from the app's own list. */ private val names: () -> List<String>) {
    data class Line(val what: String, val good: Boolean, val more: String)
    data class Hunting(val running: Boolean = false, val step: Int = 0, val steps: Int = 0, val what: Goal? = null, val lines: List<Line> = emptyList(), val done: Boolean = false, /** The camera no longer answers: only starting the phone again will help. */ val stuck: Boolean = false)
    /** One thing to find. @param label what it is called on the screen, with [lens] */
    class Goal internal constructor(val gain: Gain, val key: String, val label: String, val lens: String?, internal val ways: List<Way>, internal val cam: Cam)

    private val _s = MutableStateFlow(Hunting()); val state: StateFlow<Hunting> = _s
    private val _finds = MutableStateFlow(Find.all(kept.value)); /** What is known to work here. */ val finds: StateFlow<List<Find>> = _finds
    private val file = File(dir, "hunt.txt"); private val last = File(dir, "hunt.last"); private val poison = File(dir, "hunt.bad"); private val taught = File(dir, "hunt.ways")
    private var job: Job? = null; @Volatile private var prober: Prober? = null; private val log = StringBuilder()
    val busy get() = job?.isActive == true
    val ever get() = file.exists()

    private fun keep(l: List<Find>) { _finds.value = l; kept.value = Find.write(l) }
    /** It worked once and no longer does: a new version of the system, most often. */
    fun lost(w: Way) { if (_finds.value.any { it.way == w }) { Journal.note("! no longer works: $w"); keep(_finds.value.filter { it.way != w }) } }
    fun text(): String = runCatching { file.readText() }.getOrDefault("never searched")
    private fun note(s: String) { android.util.Log.i("Hunt", s); synchronized(log) { log.appendLine(s) } }

    fun start() { if (busy) return; job = scope.launch(Dispatchers.IO) { run() } }
    fun stop() { prober?.stop = true; job?.cancel() }
    fun close() { if (!busy) _s.value = Hunting() }

    // ---------------------------------------------------------------- what to look for

    private val xiaomi = Rig.xiaomi
    private fun size(w: Int, h: Int) = when (h) { 4320 -> "8K"; 2160 -> "4K"; else -> "${h}p" }
    private fun lens(c: Cam) = rig.main?.let { m -> if (c.id == m.id) null else if (c.front) "selfie" else Lenses.label(c.mm / m.mm) + "×" }

    /** The door through which a hidden lens opens: itself, or the camera it stands behind. */
    private fun door(c: Cam, p: Prober): Pair<String, String?> { val d = rig.door(c.id); return if (d == c.id || p.opens(c.id)) c.id to null else d to c.id }

    /** Every size this sensor could have when each of its points is read, the likeliest first. */
    private fun whole(c: Cam): List<Size> {
        val said = Vendor.lists.flatMap { Vendor.offers(Vendor.read(c.c, it)) }.map { it.size }.filter { it.width.toLong() * it.height > Cam.USUAL && abs(it.width * 3 - it.height * 4) < it.width / 40 }.distinct().sortedByDescending { it.width.toLong() * it.height }
        val twice = Size(c.array.width() * 2, c.array.height() * 2); return (said + twice + if (xiaomi && c.back) listOf(Size(8192, 6144), Size(8160, 6144), Size(8160, 6120)) else emptyList()).distinct().filter { it.width <= 17_000 }
    }
    private fun photo(c: Cam, door: Pair<String, String?>): List<Way> {
        val formats = listOf(ImageFormat.JPEG, ImageFormat.YUV_420_888, ImageFormat.RAW_SENSOR); val sizes = whole(c); val read = HardwareBuffer.USAGE_CPU_READ_OFTEN or Prober.MARK; val still = if (xiaomi) mapOf("xiaomi.remosaic.enabled" to "?[1]") else emptyMap()
        val modes = if (xiaomi) listOf(0x9001, 0x80F3, 0x9007, 0x9004, 0, 0x8001) else listOf(0)
        return sizes.take(if (xiaomi) 2 else 1).flatMap { z -> modes.flatMap { m -> formats.map { f -> Way(door.first, m, z.width, z.height, f, read, 0, door.second, emptyMap(), still) } } } +
            if (xiaomi) sizes.take(1).flatMap { z -> listOf(0x9001, 0x9007).flatMap { m -> formats.take(2).map { f -> Way(door.first, m, z.width, z.height, f, read, 0, door.second, mapOf("xiaomi.app.module" to "?[167]"), still) } } + listOf(0x9001, 0x9007).map { m -> Way(door.first, m, z.width, z.height, ImageFormat.YUV_420_888, read, 0, door.second, mapOf("xiaomi.app.module" to "?[167]", CLIENT), still) } } else emptyList()
    }
    private fun film(c: Cam, door: Pair<String, String?>, w: Int, h: Int, fps: Int): List<Way> {
        val modes = if (!xiaomi) listOf(0) else if (fps == 120) listOf(0x801E, 0x8078, 0) else if (fps == 60) listOf(0, 0x8004, 0x803C) else listOf(0, 0x8004)
        return modes.map { Way(door.first, it, w, h, ImageFormat.PRIVATE, 0, fps, door.second) } + if (xiaomi) modes.filter { it != 0 }.map { Way(door.first, it, w, h, ImageFormat.PRIVATE, 0, fps, door.second, mapOf("xiaomi.app.module" to "?[162]")) } + (if (fps == 60) listOf(Way(door.first, 0x8004, w, h, ImageFormat.PRIVATE, 0, fps, door.second, mapOf("xiaomi.app.module" to "?[162]", CLIENT))) else emptyList()) else emptyList()
    }
    /** What the maker's circuits can do to the picture, by the name of the setting. */
    private fun finishes(m: Cam): List<Pair<String, Way>> = if (!xiaomi) emptyList() else buildList {
        fun one(key: String, vararg set: Pair<String, String>, mode: Int = 0) = add(key to Way(m.id, mode, session = mapOf(*set)))
        for (n in 1..3) one("style.$n", "com.xiaomi.sessionparams.stylizationType" to "?[$n]", "com.xiaomi.camera.stylizationType" to "?[$n]")
        one("log", "xiaomi.pro.video.log.enabled" to "?[1]"); one("log", "xiaomi.pro.video.log.enabled" to "?[1]", "xiaomi.app.module" to "?[180]", mode = 0x8004); one("movie", "xiaomi.pro.video.movie.enabled" to "?[1]"); one("movie", "xiaomi.pro.video.movie.enabled" to "?[1]", "xiaomi.app.module" to "?[180]", mode = 0x8004)
        one("cinelook", "xiaomi.video.cinelook.enabled" to "?[1]"); one("cinelook", "xiaomi.video.cinelook.enabled" to "?[1]", mode = 0x8033); one("vhdr", "com.xiaomi.sessionparams.EnableVideoHDR" to "?[1]"); one("vhdr", "org.codeaurora.qcamera3.sessionParameters.HDRVideoMode" to "?[1]")
        one("night", "org.codeaurora.qcamera3.sessionParameters.EnableVIULL" to "?[1]"); one("night", "org.codeaurora.qcamera3.sessionParameters.enableQLL" to "?[1]")
    }

    // ---------------------------------------------------------------- the search

    private suspend fun run() {
        val from = SystemClock.uptimeMillis(); val lines = ArrayList<Line>(); val found = ArrayList<Find>(); val main = rig.main ?: return; synchronized(log) { log.clear() }
        // The phone went down in the middle of a question: that one is not asked again.
        if (last.exists()) { runCatching { poison.appendText(last.readText() + "\n") }; last.delete() }; val bad = runCatching { poison.readLines().toSet() }.getOrDefault(emptySet())
        val p = Prober(rig.cm, ::note); prober = p; _s.value = Hunting(true, 0, 1); Journal.note("hunt"); note("${java.util.Date()}, build ${BuildConfig.MADE}, ${android.os.Build.MODEL} ${android.os.Build.DISPLAY}, bad before: ${bad.size}")
        fun tell(l: Line) { lines += l; _s.update { it.copy(lines = lines.toList()) }; Journal.note("hunt: ${if (l.good) "yes" else "no "} ${l.what}: ${l.more}") }
        try {
            val eyes = shell.use { it.facts() }; if (eyes != null) note("--- the shell says\n$eyes"); val all = shell.use { it.names() }?.lines()?.filter { it.contains(' ') }.orEmpty(); census(all.map { it.substringBefore(' ') }); if (all.isNotEmpty()) note("--- ${all.size} settings of the maker\n" + all.joinToString("\n"))
            val seen = learnt(); val lenses = rig.lenses; val doors = lenses.associate { it.id to door(it, p) }; note("doors: $doors")
            val goals = buildList {
                for (c in lenses) if (c.back || Vendor.lists.any { l -> Vendor.offers(Vendor.read(c.c, l)).isNotEmpty() }) { val w = photo(c, doors[c.id]!!); if (c.whole(ImageFormat.JPEG) == null && w.isNotEmpty()) add(Goal(Gain.PHOTO, "photo.${c.id}", "${Math.round(w[0].w * w[0].h.toLong() / 1e6)} MP", lens(c), taught(seen, Gain.PHOTO, doors[c.id]!!, null) + w, c)) }
                val firsts = listOf(main to (main.id to null as String?)) + lenses.filter { it.back && it.id != main.id }.sortedBy { abs(it.mm - main.mm) }.map { it to doors[it.id]!! }
                for ((w, h, f) in listOf(Triple(3840, 2160, 60), Triple(7680, 4320, 30), Triple(7680, 4320, 24), Triple(3840, 2160, 120))) {
                    // The camera that zooms through every lens first; then the main lens alone. The other lenses only for what is filmed every day.
                    val l = firsts.filterIndexed { i, _ -> i < 2 || f == 60 }.filter { (c, _) -> c.films.none { it.w == w && it.h == h && it.fps == f } }; if (firsts.any { (c, _) -> c.id == main.id && c !in l.map { it.first } }) continue
                    for ((c, d) in l) add(Goal(Gain.FILM, "film.${c.id}.$h.$f", "${size(w, h)} $f", lens(c), taught(seen, Gain.FILM, d, Triple(w, h, f)) + film(c, d, w, h, f), c))
                }
            }
            val switches = finishes(main).groupBy { it.first }; val steps = goals.size + if (switches.isEmpty()) 0 else switches.size + 1; var n = 0; val liked = LinkedHashSet<Pair<Int, Int>>()
            for (g in goals) {
                ensure(); _s.update { it.copy(step = ++n, steps = steps, what = g) }; if (skip.any { g.key.endsWith(it) }) continue
                // The way that worked for one lens is the first to be tried on the next. After a lens that knows none, the others are asked less.
                val ways = g.ways.filter { "$it" !in bad }.sortedBy { w -> if (liked.isEmpty()) 0 else if ((w.mode to w.format) in liked) 0 else 1 }; val poor = g.gain == Gain.PHOTO && liked.isEmpty() && lines.any { it.what.contains("MP") }
                val r = one(g, if (poor) ways.filter { it.w == ways[0].w }.take(9) else ways, p); if (r != null) { found += r; if (g.gain == Gain.PHOTO) liked += r.way.mode to r.way.format }
                tell(Line(listOfNotNull(g.label, g.lens).joinToString(" · "), r != null, r?.note ?: ""))
                // Found with the camera that has every lens: no need to ask them one by one.
                if (g.gain == Gain.FILM && r != null && g.cam.id == main.id && main.physical.isNotEmpty()) skip += g.key.substringAfter("film.${main.id}")
            }
            // The other shapes the same way would give: only told in the check-up.
            found.firstOrNull { it.gain == Gain.PHOTO }?.let { f -> note("--- the same way, other formats"); for (x in listOf(ImageFormat.JPEG, ImageFormat.YUV_420_888, ImageFormat.RAW_SENSOR, ImageFormat.RAW10).filter { it != f.way.format }) { ensure(); val w = f.way.copy(format = x); if ("$w" in bad) continue; last.writeText("$w"); val q = p.photo(w); last.delete(); note("$w: $q") } }
            if (switches.isNotEmpty()) { ensure(); finish(main, switches, bad, p, { g -> _s.update { it.copy(step = ++n, steps = steps, what = g) } }) { f -> found += f; tell(Line(f.key, true, f.note)) } }
            // What the shell gets and the app does not, to know where the door is closed.
            for (g in goals.filter { g -> found.none { it.key == g.key } && (g.key.startsWith("photo") || g.key.endsWith("2160.60")) }.take(2)) { ensure(); val ask = JSONArray(g.ways.take(4).map { JSONObject().put("ask", if (g.gain == Gain.PHOTO) "photo" else "film").put("way", it.json()) }); shell.use { it.ask(ask.toString()) }?.let { a -> note("--- as the shell, ${g.key}: " + runCatching { val r = JSONArray(a); List(r.length()) { Prober.Got.of(r.getJSONObject(it)) }.joinToString() }.getOrDefault(a)) } }
            shell.use { it.log() }?.let { note("--- the driver's journal\n$it") }
            keep(found); _s.value = Hunting(done = true, steps = steps, lines = lines, stuck = !p.opens(main.id))
        } catch (e: Throwable) { note("stopped: $e"); if (found.isNotEmpty()) keep((found + _finds.value).distinctBy { it.key }); _s.value = if (e is Gone) Hunting(done = true, lines = lines, stuck = true) else Hunting(done = lines.isNotEmpty(), lines = lines); if (e is kotlinx.coroutines.CancellationException) throw e }
        finally { withContext(NonCancellable) { last.delete(); prober = null; p.close(); skip.clear(); note("found ${found.size} in ${(SystemClock.uptimeMillis() - from) / 1000} s"); runCatching { file.writeText(synchronized(log) { log.toString() }.take(900_000)) }; Journal.note("hunt: over, ${found.size} found"); shell.close() } }
    }
    private val skip = HashSet<String>(); private class Gone : Exception("the camera no longer opens")
    private suspend fun ensure() { currentCoroutineContext().ensureActive(); if (prober?.stop == true) throw kotlinx.coroutines.CancellationException("stopped") }

    private suspend fun one(g: Goal, ways: List<Way>, p: Prober): Find? {
        note("--- ${g.key}, ${ways.size} ways"); var spare: Find? = null; var dumb = 0
        for (w in ways) {
            ensure(); last.writeText("$w"); val r = if (g.gain == Gain.PHOTO) p.photo(w) else p.film(w); last.delete(); note("$w: $r")
            if (r.why.contains("does not open")) { if (++dumb >= 2) throw Gone() } else dumb = 0
            if (!r.ok) continue
            if (g.gain == Gain.FILM) { ensure(); val s = w.copy(steady = true); val q = p.film(s); note("$s: $q"); return Find(g.gain, if (q.ok) s else w, g.cam.id, g.key, "%.0f/s".format(r.fps)) }
            // A picture with nothing finer than a small one: perhaps enlarged by the phone. Another way may do better.
            val f = Find(g.gain, w, g.cam.id, g.key, "${w.w} × ${w.h}, ${r.ms} ms"); if (r.detail >= .52f || r.light <= 12) return f; if (spare != null) return spare; spare = f
        }
        return spare
    }

    // ---------------------------------------------------------------- finishes

    private suspend fun finish(main: Cam, all: Map<String, List<Pair<String, Way>>>, bad: Set<String>, p: Prober, step: (Goal) -> Unit, yes: (Find) -> Unit) {
        val none = listOf(emptyMap<String, String>()); val plain = Way(main.id); note("--- finishes")
        fun goal(k: String) = Goal(Gain.SWITCH, k, k, null, emptyList(), main)
        val template = p.known(main.id, all.values.flatten().flatMap { it.second.session.keys }.distinct() + FILTERS); note("known: $template")
        for ((key, ways) in all) { ensure(); step(goal(key)); for ((_, w) in ways) { if ("$w" in bad || w.session.keys.none { it in template }) continue; ensure()
            // The scene as it is, then with the setting, then as it is again: what does not come back has another reason.
            last.writeText("$w"); val a = p.looks(plain, none, false)[0]; val b = p.looks(w, none, false)[0]; val c = p.looks(plain, none, false)[0]; last.delete(); if (a == null || c == null) { note("$w: no picture"); continue }; if (b == null) { note("$w: refused"); continue }
            val k = change(a, b, c); note("$w: change %.2f  before ${short(a)} with ${short(b)} after ${short(c)}".format(k)); if (k > 1) { yes(Find(Gain.SWITCH, w, main.id, key, "%.1f".format(k))); break } } }
        step(goal("filter")); if (!FILTERS.all { it in template }) return
        val w = Way(main.id, session = mapOf(FILTERS[0] to "?[1]")); val off = mapOf(FILTERS[1] to "?[0]"); val r = p.looks(w, listOf(off) + NUMBERS.map { mapOf(FILTERS[1] to "?[$it]") } + off, true); val a = r.first(); val z = r.last(); if (a == null || z == null) { note("filters: no picture"); return }
        NUMBERS.forEachIndexed { i, n -> val b = r[i + 1]; if (b != null) { val k = change(a, b, z); note("filter $n: change %.2f ${short(b)}".format(k)); if (k > 1.5f) yes(Find(Gain.SWITCH, w.copy(session = w.session + (FILTERS[1] to "?[$n]")), main.id, "filter.$n", "%.1f".format(k))) } }
    }
    private fun short(f: FloatArray) = f.joinToString(" ", "[", "]") { "%.1f".format(it) }
    /** How much of the difference is not chance. Above 1, the setting did it. */
    private fun change(a: FloatArray, b: FloatArray, c: FloatArray): Float { val least = floatArrayOf(5f, 3f, 5f, 6f, 2f, 2f, 2f, 1.2f); return a.indices.maxOf { i -> val m = (a[i] + c[i]) / 2; abs(b[i] - m) / (least[i] + 2.5f * abs(a[i] - c[i])) } }

    // ---------------------------------------------------------------- what the driver says when asked by name

    private fun census(more: List<String>) {
        val every = (runCatching { names() }.getOrDefault(emptyList()) + more).distinct(); val many = rig.all.map { it.id } + (10..127).map(Int::toString).filter { runCatching { rig.cm.getCameraCharacteristics(it) }.isSuccess }.filter { i -> rig.all.none { it.id == i } }; note("cameras: $many"); val first = HashMap<String, String>()
        for (id in many) runCatching { val c = rig.cm.getCameraCharacteristics(id); val o = StringBuilder(); var known = 0; for (n in every) { val v = Vendor.read(c, n) ?: continue; known++; if (v != Vendor.MUTE && first[n] != v) { first.putIfAbsent(n, v); o.appendLine("  $n = ${v.take(420)}") } }; note("--- camera $id knows $known names; what it says, when no other said the same before\n$o") }
    }

    // ---------------------------------------------------------------- learning from another app

    private val lesson = File(dir, "hunt.learning"); private val _learning = MutableStateFlow(lesson.exists()); val learning: StateFlow<Boolean> = _learning
    /** Watches the cameras until [learned]: the maker's own app shows how it asks for what it gets. */
    suspend fun learn(): Boolean { val ok = shell.use { it.watch(true); true } == true; since = SystemClock.elapsedRealtime(); if (ok) runCatching { lesson.createNewFile() }; _learning.value = ok; return ok }
    private var since = 0L
    /** @return how many things were seen, or null when there is nothing to look at yet */
    suspend fun learned(): Int? {
        if (!_learning.value || since > 0 && SystemClock.elapsedRealtime() - since < 4000) return null; _learning.value = false; lesson.delete(); val l = shell.use { it.watch(false); val s = it.seen() to it.changed(); s } ?: return -1; val seen = runCatching { Dump.of(l.first) }.getOrDefault(emptyList()); val w = seen.flatMap(Dump::ways)
        runCatching { taught.writeText(JSONArray(w.map { JSONObject().put("gain", it.first.name).put("way", it.second.json()) }).toString()); File(dir, "hunt.seen").writeText("${java.util.Date()}\n" + seen.joinToString("\n") + "\n" + l.second) }
        Journal.note("learnt: ${seen.size} sessions, ${w.size} ways"); return w.size
    }
    fun lesson(): String = runCatching { File(dir, "hunt.seen").readText() }.getOrDefault("nothing seen")
    private fun learnt(): List<Pair<Gain, Way>> = runCatching { val a = JSONArray(taught.readText()); List(a.length()) { a.getJSONObject(it) }.map { Gain.valueOf(it.getString("gain")) to Way.of(it.getJSONObject("way")) } }.getOrDefault(emptyList())
    /** What was seen for this lens and this film: as it was, then with less and less said. */
    private fun taught(seen: List<Pair<Gain, Way>>, g: Gain, door: Pair<String, String?>, film: Triple<Int, Int, Int>?): List<Way> = seen.filter { (k, w) -> k == g && (w.lens ?: w.camera) == (door.second ?: door.first) && (film == null || w.w == film.first && w.h == film.second && w.fps == film.third) }.map { it.second }.distinctBy { listOf(it.mode, it.w, it.h, it.format) }.take(4)
        .flatMap { w -> val few = w.session.filterKeys { k -> SAID.any { k.contains(it, true) } }; listOf(w, w.copy(session = few), w.copy(session = emptyMap()), w.copy(camera = door.first, lens = door.second, session = few)) }.distinct()

    private companion object {
        /** Some drivers of the brand open more to the name of its own app, which any request may carry. Only asked when nothing else worked. */
        val CLIENT = "com.xiaomi.sessionparams.clientName" to Vendor.words("com.android.camera")
        val FILTERS = listOf("xiaomi.videofilter.enabled", "xiaomi.videofilter.filterApplied"); val NUMBERS = listOf(110) + (129..134) + listOf(144) + (146..162)
        val SAID = listOf("sessionparam", "app.module", "pro.video", "videofilter.enabled", "cinelook", "remosaic", "qcfa")
    }
}
