// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.hunt

import org.json.JSONArray
import org.json.JSONObject

/**
 * Reads what Android's camera service says about the cameras in use (dumpsys media.camera), which only the debugging shell may ask.
 * It shows how another app, the maker's own one first of all, asks the driver for what it gets. Pure.
 */
internal object Dump {
    /** Sent from the helper to the app. */
    fun write(l: List<Seen>): String = JSONArray(l.map { s -> JSONObject().put("app", s.app).put("camera", s.camera).put("mode", s.mode).put("rate", s.rate?.let { "${it.first}-${it.second}" } ?: "").put("tags", JSONObject(s.tags)).put("streams", JSONArray(s.streams.map { x -> JSONObject().put("w", x.w).put("h", x.h).put("format", x.format).put("usage", x.usage).put("lens", x.lens ?: "").put("name", x.name) })) }).toString()
    fun of(s: String): List<Seen> { val a = JSONArray(s); return List(a.length()) { n -> val o = a.getJSONObject(n); val t = o.getJSONObject("tags"); val x = o.getJSONArray("streams"); val r = o.getString("rate").split('-').mapNotNull { it.toIntOrNull() }
        Seen(o.getString("app"), o.getString("camera"), o.getInt("mode"), List(x.length()) { k -> val y = x.getJSONObject(k); Stream(y.getInt("w"), y.getInt("h"), y.getInt("format"), y.getLong("usage"), y.getString("lens").ifEmpty { null }, y.getString("name")) }, t.keys().asSequence().associateWith { t.getString(it) }, if (r.size == 2) r[0] to r[1] else null) } }

    data class Stream(val w: Int, val h: Int, /** Android's number for the way pictures are stored in memory. */ val format: Int, val usage: Long, val lens: String?, val name: String)
    data class Seen(val app: String, val camera: String, val mode: Int, val streams: List<Stream>, /** The maker's settings in the last request, as [Vendor] writes them. */ val tags: Map<String, String>, val rate: Pair<Int, Int>?) {
        /** The same from one look to the next, whatever the light or the zoom. */
        val sign get() = "$app $camera $mode " + streams.map { "${it.w}x${it.h}/${it.format}/${it.lens}" }.sorted() + " $rate"
        override fun toString() = "$app camera $camera mode 0x${mode.toString(16)}${rate?.let { " ${it.first}-${it.second}/s" } ?: ""}\n" + streams.joinToString("\n") { "   ${it.w}x${it.h} format 0x${it.format.toString(16)} usage 0x${it.usage.toString(16)}${it.lens?.let { l -> " lens $l" } ?: ""} ${it.name}" } + "\n" + tags.entries.joinToString("\n") { "   ${it.key} = ${it.value.take(160)}" }
    }

    private val open = Regex("""Device (\S+) is open\. Client instance dump:"""); private val app = Regex("""Client package: (\S+)"""); private val mode = Regex("""Operation mode: \S+ \((\d+)\)""")
    private val stream = Regex("""Stream\[\d+]: Output"""); private val dims = Regex("""Dims: (\d+) x (\d+), format 0x([0-9a-f]+)"""); private val usage = Regex("""Combined usage: (?:0x)?([0-9a-f]+)"""); private val lens = Regex("""Physical camera id: (\S+)"""); private val name = Regex("""Consumer name: (.*)""")
    private val tag = Regex("""^\s+([A-Za-z][\w.]+) \([0-9a-f]+\): (byte|int32|float|int64|double|rational)\[(\d+)]\s*$"""); private val value = Regex("""^\s+\[(.*)]\s*$""")
    private val letters = mapOf("byte" to 'b', "int32" to 'i', "float" to 'f', "int64" to 'l', "double" to 'd')

    /** Where, when and what of a photo: nobody's business. */
    private val mine = Regex("""gps|location|dateTime|imageName|serial""", RegexOption.IGNORE_CASE)

    fun read(text: String): List<Seen> {
        val starts = open.findAll(text).toList(); return starts.mapIndexedNotNull { i, m ->
            val end = minOf(starts.getOrNull(i + 1)?.range?.first ?: text.length, text.indexOf("\n== ", m.range.last).takeIf { it > 0 } ?: text.length); one(m.groupValues[1], text.substring(m.range.first, end)) }
    }

    private fun one(camera: String, t: String): Seen? {
        val a = app.find(t)?.groupValues?.get(1) ?: return null; val n = mode.find(t)?.groupValues?.get(1)?.toIntOrNull() ?: return null; val at = stream.findAll(t).map { it.range.first }.toList()
        val l = at.mapIndexedNotNull { i, from -> val s = t.substring(from, minOf(at.getOrNull(i + 1) ?: t.length, from + 2500)); val d = dims.find(s) ?: return@mapIndexedNotNull null
            Stream(d.groupValues[1].toInt(), d.groupValues[2].toInt(), d.groupValues[3].toLong(16).toInt(), usage.find(s)?.groupValues?.get(1)?.toULongOrNull(16)?.toLong() ?: 0, lens.find(s)?.groupValues?.get(1), name.find(s)?.groupValues?.get(1)?.trim() ?: "") }
        val tags = tags(t.substring(t.indexOf("Last request sent:").takeIf { it >= 0 } ?: t.length)); val r = tags["android.control.aeTargetFpsRange"]?.let(Vendor::numbers)
        return Seen(a, camera, n, l, tags.filter { !it.key.startsWith("android.") && !mine.containsMatchIn(it.key) }, if (r?.size == 2) r[0].toInt() to r[1].toInt() else null)
    }

    private val known = Regex("""0x[0-9a-f]+ \(([\w.]+)\) with type \d+ \((\w+)\) defined in section ([\w.]+)""")
    /** Every setting of the maker this driver knows, with the letter of its kind. */
    fun names(t: String): Map<String, Char> { val at = t.indexOf("== Vendor tags"); return if (at < 0) emptyMap() else known.findAll(t, at).associate { "${it.groupValues[3]}.${it.groupValues[1]}" to (letters[it.groupValues[2]] ?: '?') } }

    /** Every setting of a request: name, kind, how many, then the values between brackets on the lines below. */
    fun tags(t: String): Map<String, String> {
        val o = LinkedHashMap<String, String>(); var name: String? = null; var kind = '?'; val v = ArrayList<String>()
        fun end() { name?.let { n -> if (kind != '?' && v.isNotEmpty() && v.all { it.toDoubleOrNull() != null }) o.putIfAbsent(n, "$kind[${v.joinToString(",")}]") }; name = null; v.clear() }
        for (l in t.lineSequence()) { val m = tag.find(l); if (m != null) { end(); name = m.groupValues[1]; kind = letters[m.groupValues[2]] ?: '?' } else if (name != null) { val q = value.find(l); if (q != null) v += q.groupValues[1].trim().split(Regex("""\s+""")).filter { it.isNotEmpty() } else end() } }
        end(); return o
    }

    /** Settings that belong to one app or one moment, or that make the driver fail on purpose. */
    private val own = Regex("""processId|Induce|enableSecureMode|overrideResource|shootingtime|timestamp|imageName|gpsLocation|dateTime|rotationMatrix|Sunrise|Sunset|watermark|ROI|Rectangle|sessionId""", RegexOption.IGNORE_CASE)
    /** What [s] shows how to ask for, if it is more than anybody gets: the whole sensor, or a film. */
    fun ways(s: Seen): List<Pair<Gain, Way>> {
        val all = s.tags.filter { !own.containsMatchIn(it.key) && it.value.length < 700 }
        return s.streams.mapNotNull { x -> val points = x.w.toLong() * x.h; val f = when (x.format) { 0x21 -> 0x100; 0x23, 0x20, 0x25, 0x26, 0x36 -> x.format; else -> 0x22 }
            if (f != 0x22 && points > 17_000_000) Gain.PHOTO to Way(s.camera, s.mode, x.w, x.h, f, Prober.MARK or 3L, 0, null, all, mapOf("xiaomi.remosaic.enabled" to "?[1]"))
            else if (x.usage and 0x10000L != 0L && points >= 1920L * 1080 && s.rate != null) Gain.FILM to Way(s.camera, s.mode, x.w, x.h, 0x22, 0, s.rate.second, null, all) else null }.distinct()
    }
}
