// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.hunt

import org.json.JSONArray
import org.json.JSONObject

/**
 * How to ask the driver for something it does not announce. Written down once it has worked, never guessed.
 * @param mode the kind of session: 0 like everybody, 0x8000 and beyond the maker's own
 * @param lens a lens asked by its name behind [camera], when it does not open by itself
 * @param usage what the pictures are for. A size Android has not been told about only goes through with a special mark, see [Prober.MARK]
 */
data class Way(
    val camera: String, val mode: Int = 0, val w: Int = 0, val h: Int = 0, val format: Int = 0, val usage: Long = 0, val fps: Int = 0, val lens: String? = null,
    /** The maker's settings, said when the session is made and in every request after that. */ val session: Map<String, String> = emptyMap(),
    /** Only with the photo itself. */ val still: Map<String, String> = emptyMap(),
    /** A film: Android's own steadying goes with it. */ val steady: Boolean = false,
) {
    fun json(): JSONObject = JSONObject().put("camera", camera).put("mode", mode).put("w", w).put("h", h).put("format", format).put("usage", usage).put("fps", fps).put("lens", lens ?: "").put("session", JSONObject(session)).put("still", JSONObject(still)).put("steady", steady)
    override fun toString() = "camera $camera${lens?.let { " lens $it" } ?: ""} mode 0x${mode.toString(16)}${if (w > 0) " ${w}x$h" else ""}${if (format != 0) " " + (NAMES[format] ?: "format $format") else ""}${if (usage != 0L) " usage 0x${usage.toString(16)}" else ""}${if (fps > 0) " $fps/s" else ""}${if (session.isNotEmpty()) " $session" else ""}${if (still.isNotEmpty()) " photo $still" else ""}${if (steady) " steady" else ""}"

    companion object {
        val NAMES = mapOf(0x22 to "PRIVATE", 0x23 to "YUV", 0x100 to "JPEG", 0x20 to "RAW", 0x25 to "RAW10", 0x26 to "RAW12", 0x36 to "P010")
        private fun map(o: JSONObject?): Map<String, String> = o?.keys()?.asSequence()?.associateWith { o.getString(it) }.orEmpty()
        fun of(o: JSONObject) = Way(o.getString("camera"), o.optInt("mode"), o.optInt("w"), o.optInt("h"), o.optInt("format"), o.optLong("usage"), o.optInt("fps"), o.optString("lens").ifEmpty { null }, map(o.optJSONObject("session")), map(o.optJSONObject("still")), o.optBoolean("steady"))
    }
}

/** PHOTO: every point of the sensor. FILM: a size or a speed. SWITCH: something the maker's circuits do to the picture. */
enum class Gain { PHOTO, FILM, SWITCH }

/** @param lens whose it is, by the number of the camera @param key what it is, for a switch; the same from one search to the next */
data class Find(val gain: Gain, val way: Way, val lens: String, val key: String, val note: String) {
    fun json(): JSONObject = JSONObject().put("gain", gain.name).put("way", way.json()).put("lens", lens).put("key", key).put("note", note)
    companion object {
        fun of(o: JSONObject) = Find(Gain.valueOf(o.getString("gain")), Way.of(o.getJSONObject("way")), o.getString("lens"), o.getString("key"), o.optString("note"))
        fun all(s: String): List<Find> = runCatching { val a = JSONArray(s); List(a.length()) { of(a.getJSONObject(it)) } }.getOrDefault(emptyList())
        fun write(l: List<Find>): String = JSONArray(l.map { it.json() }).toString()
    }
}
