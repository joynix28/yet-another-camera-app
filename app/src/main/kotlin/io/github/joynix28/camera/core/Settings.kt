// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class Ratio(val w: Int, val h: Int) { R43(4, 3), R32(3, 2), R169(16, 9), R11(1, 1); val long get() = w.toFloat() / h
    /** What the camera is asked for; the rest is cut afterwards. */ val base get() = if (this == R169) R169 else R43 }
/** MAKER: the maker's own processing, when the phone lends it. FAST: one picture, finished by the phone. FUSION: several, joined here. RAW: several, straight from the sensor. */
enum class Quality { MAKER, FAST, FUSION, RAW }
enum class PhotoFormat { JPEG, HEIC, ULTRA_HDR }
enum class Grid { NONE, THIRDS, GOLDEN, CROSS }
enum class VolumeKey { SHUTTER, ZOOM, SOUND }
enum class Flash { OFF, AUTO, ON, TORCH }
enum class Steady { OFF, NORMAL, STRONG }
enum class DuoLook { INSET, STACKED, SIDE }
enum class DuoFiles { ONE, TWO, ALL }
enum class TrailStyle { WATER, LIGHTS }
enum class Mic { STEREO, FRONT, BACK, NONE }
enum class NetUse { WIFI, ANY }

/** One setting: read it, follow it, write it. */
class Setting<T>(first: T, private val save: (T) -> Unit) {
    private val f = MutableStateFlow(first)
    val flow: StateFlow<T> get() = f
    var value: T get() = f.value; set(v) { if (v != f.value) { f.value = v; save(v) } }
}

class Settings(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private fun flag(k: String, d: Boolean) = Setting(sp.getBoolean(k, d)) { sp.edit().putBoolean(k, it).apply() }
    private fun number(k: String, d: Int) = Setting(sp.getInt(k, d)) { sp.edit().putInt(k, it).apply() }
    private fun part(k: String, d: Float) = Setting(sp.getFloat(k, d)) { sp.edit().putFloat(k, it).apply() }
    private fun text(k: String, d: String) = Setting(sp.getString(k, d) ?: d) { sp.edit().putString(k, it).apply() }
    private fun names(k: String, d: Set<String>) = Setting(sp.getStringSet(k, d)?.toSet() ?: d) { sp.edit().putStringSet(k, it).apply() }
    private inline fun <reified E : Enum<E>> one(k: String, d: E) = Setting(enumValues<E>().find { it.name == sp.getString(k, null) } ?: d) { sp.edit().putString(k, it.name).apply() }

    // Photo
    val ratio = one("ratio", Ratio.R43)
    val format = one("format", if (android.os.Build.VERSION.SDK_INT >= 34) PhotoFormat.ULTRA_HDR else PhotoFormat.JPEG)
    val raw = flag("raw", false)
    val engine = one("engine3", Quality.RAW)
    /** The system version on which the maker's processing stayed silent: not asked again until it changes. */
    val makerBad = text("makerBad", "")
    val style = one("style", Style.NATURAL)
    val strength = part("strength", 1f)
    val shadows = part("shadows", 0f)
    val lights = part("lights", 0f)
    val punch = part("punch", 0f)
    val colour = part("colour", 0f)
    val warm = part("warm", 0f)
    val hdr = one("hdrPhoto", Hdr.AUTO)
    /** A fast shutter before anything else. */
    val freeze = flag("freeze", false)
    /** One second before the photo and one after, kept with it. */
    val moving = flag("moving", false)
    val smooth2 = part("faceSmooth", 0f)
    val glow = part("faceGlow", 0f)
    val even = part("faceEven", 0f)
    /** Millions of points, 0: what the lens gives. */
    val points = number("points", 0)
    val sharp = one("sharp", Level.MID)
    val clean = one("clean", Level.MID)
    val contrast = one("contrast", Level.MID)
    val quality = number("quality", 95)
    val timer = number("timer", 0)
    val flash = one("flash", Flash.OFF)
    val mirror = flag("mirror", true)
    val trick = one("trick", Trick.NONE)
    val fstop = part("fstop", 2f)
    val bokeh = one("bokehShape", Bokeh.ROUND)
    val trailSeconds = number("trailSeconds", 8)
    val trailStyle = one("trailStyle", TrailStyle.LIGHTS)
    val sphereWidth = number("sphereWidth", 6144)

    // Viewfinder
    val grid = one("grid", Grid.THIRDS)
    val level = flag("level", true)
    val histogram = flag("histogram", false)
    val peaking = flag("peaking", true)
    val zebra = flag("zebra", false)
    val smooth = flag("smooth", true)
    val tips = flag("tips", true)
    val codes = flag("codes", true)

    // Film
    val filmHeight = number("filmHeight", 2160)
    val filmFps = number("filmFps", 30)
    val hevc = flag("hevc", true)
    val filmHdr = flag("filmHdr", false)
    val steady = one("steady", Steady.NORMAL)
    val mic = one("mic", Mic.STEREO)
    val lapse = number("lapse", 10)
    val cineStyle = one("cineStyle", Style.CINE)
    val cineStop = part("cineStop", 16f)
    val cineBars = flag("cineBars", true)
    /** Exposure as colours, on the screen only. */
    val falseColour = flag("falseColour", false)
    val duoLook = one("duoLook", DuoLook.INSET)
    val duoFiles = one("duoFiles", DuoFiles.ONE)
    val duoPair = text("duoPair", "")

    /** All that is painted over the picture. */
    val taste: List<Setting<*>> get() = listOf(style, strength, shadows, lights, punch, colour, warm, smooth2, glow, even, fstop, bokeh, cineStyle, cineStop, cineBars, falseColour, trick)

    // Habits
    val sound = flag("sound", true)
    val volume = one("volume", VolumeKey.SHUTTER)
    val place = flag("place", false)
    val keepMode = flag("keepMode", false)
    val lastMode = one("lastMode", Mode.AUTO)
    val welcomed = flag("welcomed", false)

    // Gemini
    val aiAgreed = flag("aiAgreed", false)
    val aiNet = one("aiNet", NetUse.ANY)
    val aiSeconds = number("aiSeconds", 6)
    val modelText = text("modelText", "")
    val modelLive = text("modelLive", "")
    val modelImage = text("modelImage", "")

    // Xiaomi's own switches, by name
    val tags = names("tags", emptySet())
}
