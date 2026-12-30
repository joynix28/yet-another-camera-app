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
    /** For a moment only: nothing is written. */
    fun lend(v: T) { f.value = v }
}

/** What is done to a face, apart from its skin. */
class Visage(val glam: Setting<Glam>, val glamK: Setting<Float>, /** 0: the lipstick of the look. */ val stick: Setting<Int>, /** 0: the eyes as they are. */ val iris: Setting<Int>, val teeth: Setting<Float>, val bright: Setting<Float>, val slim: Setting<Float>, val chin: Setting<Float>, val eyes: Setting<Float>, val nose: Setting<Float>, val lips: Setting<Float>, val smile: Setting<Float>, val worn: Setting<Worn>) {
    val all: List<Setting<*>> get() = listOf(glam, glamK, stick, iris, teeth, bright, slim, chin, eyes, nose, lips, smile, worn)
    val mask get() = Mask(Glam.kit(glam.value, glamK.value, stick.value, teeth.value, bright.value, iris.value), Shape(slim.value, chin.value, eyes.value, nose.value, lips.value, smile.value), worn.value)
    // Under which names it is written.
    val words get() = listOf("glam" to glam, "worn" to worn); val parts get() = listOf("glamK" to glamK, "faceTeeth" to teeth, "faceBright" to bright, "faceSlim" to slim, "faceChin" to chin, "faceEyes" to eyes, "faceNose" to nose, "faceLips" to lips, "faceSmile" to smile); val counts get() = listOf("stick" to stick, "iris" to iris)
    fun wear(o: org.json.JSONObject) { Glam.entries.find { it.name == o.optString("glam") }?.let { glam.value = it }; Worn.entries.find { it.name == o.optString("worn") }?.let { worn.value = it }; for ((k, s) in parts) if (o.has(k)) s.value = o.getDouble(k).toFloat(); for ((k, s) in counts) if (o.has(k)) s.value = o.getInt(k) }
    /** Everything as nature made it, for a moment only. */
    fun plain() { glam.lend(Glam.NONE); worn.lend(Worn.NONE); stick.lend(0); iris.lend(0); for (s in listOf(teeth, bright, slim, chin, eyes, nose, lips, smile)) s.lend(0f) }
}

/** All that is painted on a picture, whether it is being taken or was taken long ago. */
class Dress(val style: Setting<Style>, val strength: Setting<Float>, val shadows: Setting<Float>, val lights: Setting<Float>, val punch: Setting<Float>, val colour: Setting<Float>, val warm: Setting<Float>, val smooth: Setting<Float>, val glow: Setting<Float>, val even: Setting<Float>, val stop: Setting<Float>, val bokeh: Setting<Bokeh>, val trick: Setting<Trick>, val border: Setting<Border>, val visage: Visage, val back: Setting<Back>, /** The colour of what is behind, in [Back.tints]. */ val tint: Setting<Int>) {
    val all: List<Setting<*>> get() = listOf(style, strength, shadows, lights, punch, colour, warm, smooth, glow, even, stop, bokeh, trick, border, back, tint) + visage.all
    val light get() = Adjust(shadows.value, lights.value, punch.value, colour.value, warm.value)
    val bare get() = !Looks.changes(style.value, strength.value, light) && smooth.value == 0f && glow.value == 0f && even.value == 0f && stop.value >= 16f && trick.value == Trick.NONE && border.value == Border.NONE && back.value == Back.NONE && visage.mask.none
    /** Nothing at all is painted any more; the aperture stays, it belongs to the mode. */
    fun clear() { val f = fresh(); for ((a, b) in all.zip(f.all)) if (a !== stop && a !== bokeh) { @Suppress("UNCHECKED_CAST") (a as Setting<Any?>).value = b.value } }
    /** One of the user's looks, as [Settings.keep] wrote it. */
    fun wear(o: org.json.JSONObject) { fun n(k: String, s: Setting<Float>) { if (o.has(k)) s.value = o.getDouble(k).toFloat() }; Style.entries.find { it.name == o.optString("style") }?.let { style.value = it }; Trick.entries.find { it.name == o.optString("trick") }?.let { trick.value = it }; Bokeh.entries.find { it.name == o.optString("bokehShape") }?.let { bokeh.value = it }; Border.entries.find { it.name == o.optString("border") }?.let { border.value = it }
        n("strength", strength); n("shadows", shadows); n("lights", lights); n("punch", punch); n("colour", colour); n("warm", warm); n("faceSmooth", smooth); n("faceGlow", glow); n("faceEven", even); Back.entries.find { it.name == o.optString("back") }?.let { back.value = it }; if (o.has("tint")) tint.value = o.getInt("tint"); visage.wear(o) }
    companion object { private fun <T> s(v: T) = Setting(v) { }; fun fresh() = Dress(s(Style.NATURAL), s(1f), s(0f), s(0f), s(0f), s(0f), s(0f), s(0f), s(0f), s(0f), s(16f), s(Bokeh.ROUND), s(Trick.NONE), s(Border.NONE), Visage(s(Glam.NONE), s(.8f), s(0), s(0), s(0f), s(0f), s(0f), s(0f), s(0f), s(0f), s(0f), s(0f), s(Worn.NONE)), s(Back.NONE), s(2)) }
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
    val makerSilent = text("makerSilent3", "")
    /** Photos it was asked for and never gave, in a row. */
    val makerLost = number("makerLost3", 0)
    /** How a lens hidden behind the main camera is asked for: 0 beside the usual viewfinder, 1 for everything, 2 never. Learnt from what the driver accepts. */
    val lensWay = number("lensWay2", 0)
    private val lensWayOf = text("lensWayOf2", "")
    init { if (lensWayOf.value != android.os.Build.DISPLAY) { lensWay.value = 0; makerLost.value = 0; lensWayOf.value = android.os.Build.DISPLAY } }
    /** The modes under the thumb, in order. */
    val bar = text("bar", Mode.main.joinToString(",") { it.name })
    /** The colour of what is chosen. */
    val accent = number("accent", 0)
    /** The user's own looks: a name and all that goes with it. */
    val saved = text("saved", "[]")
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
    /** Make-up, eyes, shape, what is worn. */
    val visage = Visage(one("glam", Glam.NONE), part("glamK", .8f), number("stick", 0), number("iris", 0), part("faceTeeth", 0f), part("faceBright", 0f), part("faceSlim", 0f), part("faceChin", 0f), part("faceEyes", 0f), part("faceNose", 0f), part("faceLips", 0f), part("faceSmile", 0f), one("worn", Worn.NONE))
    /** Millions of points, 0: what the lens gives. */
    val points = number("points", 0)
    val sharp = one("sharp", Level.MID)
    val clean = one("clean", Level.MID)
    val contrast = one("contrast", Level.MID)
    val quality = number("quality", 95)
    val timer = number("timer", 0)
    val flash = one("flash", Flash.OFF)
    val mirror = flag("mirror", true)
    /** The photo goes by itself when everybody smiles. */
    val smiles = flag("smiles", false)
    /** Says so when somebody has their eyes closed. */
    val blinks = flag("blinks", true)
    val trick = one("trick", Trick.NONE)
    val border = one("border", Border.NONE)
    val back = one("back", Back.NONE)
    val tint = number("tint", 2)
    /** What the caption says on the left. Empty: the name of the phone. */
    val signature = text("signature", "")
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

    /** What this mode paints with: films in cinema mode keep a style and an aperture of their own. */
    fun dress(m: Mode) = Dress(if (m == Mode.CINEMA) cineStyle else style, strength, shadows, lights, punch, colour, warm, smooth2, glow, even, if (m == Mode.CINEMA) cineStop else fstop, bokeh, trick, border, visage, back, tint)
    /** All that is painted over the picture. */
    val taste: List<Setting<*>> get() = listOf(style, strength, shadows, lights, punch, colour, warm, smooth2, glow, even, fstop, bokeh, cineStyle, cineStop, cineBars, falseColour, trick, back, tint) + visage.all

    // A look: the style, the light, the face, the aperture and the finish, under one name.
    private val words get() = listOf("style" to style, "bokehShape" to bokeh, "cineStyle" to cineStyle, "trick" to trick, "border" to border, "sharp" to sharp, "clean" to clean, "contrast" to contrast, "hdrPhoto" to hdr, "engine3" to engine, "ratio" to ratio, "back" to back) + visage.words
    private val parts get() = listOf("strength" to strength, "shadows" to shadows, "lights" to lights, "punch" to punch, "colour" to colour, "warm" to warm, "faceSmooth" to smooth2, "faceGlow" to glow, "faceEven" to even, "fstop" to fstop, "cineStop" to cineStop) + visage.parts
    fun looks(): List<Pair<String, org.json.JSONObject>> = runCatching { val a = org.json.JSONArray(saved.value); List(a.length()) { a.getJSONObject(it) }.map { it.getString("name") to it } }.getOrDefault(emptyList())
    fun keep(name: String) { val o = org.json.JSONObject().put("name", name); for ((k, s) in words) o.put(k, (s.value as Enum<*>).name); for ((k, s) in parts) o.put(k, s.value.toDouble()); for ((k, s) in visage.counts + ("tint" to tint)) o.put(k, s.value); write(looks().filter { it.first != name }.map { it.second } + o) }
    fun forget(name: String) = write(looks().filter { it.first != name }.map { it.second })
    private fun write(l: List<org.json.JSONObject>) { saved.value = org.json.JSONArray(l).toString() }
    fun wear(o: org.json.JSONObject) { for ((k, s) in words) { @Suppress("UNCHECKED_CAST") val x = s as Setting<Enum<*>>; x.value.declaringJavaClass.enumConstants?.find { (it as Enum<*>).name == o.optString(k) }?.let { x.value = it as Enum<*> } }; for ((k, s) in parts) if (o.has(k)) s.value = o.getDouble(k).toFloat(); for ((k, s) in visage.counts + ("tint" to tint)) if (o.has(k)) s.value = o.getInt(k) }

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

    /** What the search found this phone can do without saying so, see Hunt. */
    val finds = text("finds", "")
    /** The maker's finishes that are on, by name. */
    val extras = names("extras", emptySet())

    // Xiaomi's own switches, by name
    val tags = names("tags", emptySet())
}
