// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * What a style does to a picture. Everything is on 0..1.
 * [sat]: strength of the colours; [vib]: same, but only for the weak ones, which spares the skin; [con]: contrast; [dark]: above 1, darker middle tones;
 * [warm], [tint]: towards orange, towards pink; [fade]: blacks that are no longer black; [low], [high]: a colour in the shadows, another in the lights;
 * [mix]: three rows that move colours into each other, each adding up to one so that grey stays grey; [bloom]: lights that spread like on a soft lens;
 * [vignette], [grain]: not colours, so not in the table: drawn afterwards.
 */
class Grade(val sat: Float = 1f, val vib: Float = 0f, val con: Float = 0f, val dark: Float = 1f, val warm: Float = 0f, val tint: Float = 0f, val fade: Float = 0f, val low: FloatArray = Z, val high: FloatArray = Z, val vignette: Float = 0f, val grain: Float = 0f, val mono: FloatArray? = null, val bloom: Float = 0f, val mix: FloatArray? = null) {
    companion object { private val Z = FloatArray(3); fun c(r: Float, g: Float, b: Float) = floatArrayOf(r, g, b) }
}

enum class Shelf { COLOUR, FILM, CINEMA, MOOD, MONO }

/** The styles, by shelf. The names already saved on phones must not change. */
enum class Style(val shelf: Shelf, val grade: Grade) {
    NATURAL(Shelf.COLOUR, Grade()),
    VIBRANT(Shelf.COLOUR, Grade(sat = 1.05f, vib = .5f, con = .18f)),
    VIVID(Shelf.COLOUR, Grade(sat = 1.32f, vib = .15f, con = .3f)),
    CLASSIC(Shelf.COLOUR, Grade(sat = .86f, con = .34f, dark = 1.16f, warm = .015f, vignette = .3f)),
    SOFT(Shelf.COLOUR, Grade(sat = .88f, con = -.16f, dark = .92f, warm = .02f, fade = .03f)),
    WARM(Shelf.COLOUR, Grade(sat = 1.06f, con = .06f, warm = .09f)),
    COOL(Shelf.COLOUR, Grade(con = .08f, warm = -.08f)),
    GOLD(Shelf.COLOUR, Grade(sat = 1.05f, vib = .2f, con = .1f, warm = .1f, low = Grade.c(.03f, .0f, -.02f), high = Grade.c(.05f, .025f, -.05f))),
    /** A table of colours the user brought: see Cube. */
    OWN(Shelf.COLOUR, Grade()),
    FILM(Shelf.FILM, Grade(sat = .84f, con = .2f, warm = .04f, fade = .055f, low = Grade.c(-.01f, .012f, .012f), high = Grade.c(.025f, .012f, -.025f), vignette = .2f, grain = .35f)),
    FILM_SUN(Shelf.FILM, Grade(sat = 1.1f, con = .14f, warm = .075f, fade = .03f, low = Grade.c(.012f, .008f, -.01f), high = Grade.c(.03f, .022f, -.045f), grain = .25f)),
    FILM_SKIN(Shelf.FILM, Grade(sat = .92f, con = .04f, dark = .94f, warm = .035f, fade = .03f, low = Grade.c(-.008f, .01f, .012f), high = Grade.c(.025f, .012f, -.008f), grain = .18f, bloom = .12f)),
    FILM_SLIDE(Shelf.FILM, Grade(sat = 1.22f, con = .48f, dark = 1.08f, low = Grade.c(-.01f, .0f, .025f), high = Grade.c(.015f, .01f, -.01f), vignette = .15f)),
    FILM_CHROME(Shelf.FILM, Grade(sat = .66f, con = .32f, dark = 1.05f, low = Grade.c(-.02f, .008f, .02f), high = Grade.c(.012f, .01f, -.008f), grain = .2f)),
    FILM_GREEN(Shelf.FILM, Grade(sat = .85f, con = .16f, fade = .05f, tint = -.025f, low = Grade.c(-.02f, .022f, .012f), high = Grade.c(.02f, .018f, -.02f), grain = .3f)),
    FILM_INSTANT(Shelf.FILM, Grade(sat = .8f, con = -.02f, dark = .93f, warm = .03f, fade = .1f, low = Grade.c(-.01f, .012f, .05f), high = Grade.c(.045f, .03f, -.045f), vignette = .45f, bloom = .2f)),
    FILM_LOMO(Shelf.FILM, Grade(sat = 1.34f, con = .55f, dark = 1.05f, low = Grade.c(-.02f, .0f, .035f), high = Grade.c(.03f, .025f, -.05f), vignette = .8f, grain = .3f)),
    FILM_EXPIRED(Shelf.FILM, Grade(sat = .78f, con = .06f, tint = .05f, fade = .085f, low = Grade.c(.035f, -.01f, .04f), high = Grade.c(.03f, .02f, -.03f), vignette = .3f, grain = .6f)),
    RETRO(Shelf.FILM, Grade(sat = .72f, con = .05f, dark = .95f, warm = .08f, tint = .02f, fade = .09f, low = Grade.c(.02f, .0f, .03f), high = Grade.c(.04f, .02f, -.06f), vignette = .35f, grain = .5f)),
    CINE(Shelf.CINEMA, Grade(sat = .95f, vib = .1f, con = .3f, dark = 1.06f, low = Grade.c(-.045f, .012f, .05f), high = Grade.c(.055f, .015f, -.05f), vignette = .25f, grain = .15f)),
    CINE_DARK(Shelf.CINEMA, Grade(sat = .7f, con = .45f, dark = 1.28f, warm = -.02f, low = Grade.c(-.02f, .0f, .025f), high = Grade.c(.02f, .012f, -.015f), vignette = .5f, grain = .25f)),
    CINE_DREAM(Shelf.CINEMA, Grade(sat = .92f, con = -.12f, dark = .9f, tint = .035f, fade = .06f, low = Grade.c(.02f, .0f, .045f), high = Grade.c(.045f, .02f, .015f), vignette = .15f, bloom = .45f)),
    CINE_NEON(Shelf.CINEMA, Grade(sat = 1.18f, vib = .2f, con = .32f, dark = 1.1f, low = Grade.c(.02f, -.03f, .075f), high = Grade.c(.05f, -.015f, .04f), vignette = .3f)),
    CINE_CODE(Shelf.CINEMA, Grade(sat = .62f, con = .34f, dark = 1.12f, tint = -.05f, low = Grade.c(-.025f, .03f, -.005f), high = Grade.c(.0f, .025f, -.02f), vignette = .35f, grain = .2f)),
    CINE_DESERT(Shelf.CINEMA, Grade(sat = .82f, con = .28f, warm = .13f, low = Grade.c(.02f, .005f, -.02f), high = Grade.c(.04f, .02f, -.06f), vignette = .3f, grain = .2f)),
    DREAMY(Shelf.MOOD, Grade(sat = 1.02f, con = -.06f, dark = .94f, fade = .02f, bloom = .85f)),
    FRESH(Shelf.MOOD, Grade(sat = 1.05f, vib = .18f, dark = .9f, warm = -.045f, high = Grade.c(-.01f, .01f, .015f))),
    FOOD(Shelf.MOOD, Grade(sat = 1.12f, vib = .28f, con = .14f, dark = .95f, warm = .055f)),
    SUNSET(Shelf.MOOD, Grade(sat = 1.1f, vib = .12f, con = .12f, warm = .1f, tint = .035f, low = Grade.c(.025f, -.01f, .035f), high = Grade.c(.06f, .015f, -.05f), vignette = .15f, bloom = .15f)),
    BLUE_HOUR(Shelf.MOOD, Grade(sat = .95f, con = .16f, dark = 1.06f, warm = -.1f, low = Grade.c(-.02f, .0f, .055f), high = Grade.c(.03f, .012f, -.01f), vignette = .2f)),
    AUTUMN(Shelf.MOOD, Grade(sat = .98f, con = .14f, warm = .03f, mix = floatArrayOf(.78f, .55f, -.33f, .12f, .80f, .08f, .04f, .16f, .80f))),
    FOREST(Shelf.MOOD, Grade(sat = .92f, con = .18f, dark = 1.06f, warm = -.02f, low = Grade.c(-.022f, .018f, .006f), mix = floatArrayOf(.88f, .08f, .04f, .02f, 1.0f, -.02f, -.02f, .18f, .84f), vignette = .2f)),
    NORDIC(Shelf.MOOD, Grade(sat = .66f, con = .08f, dark = .92f, warm = -.04f, fade = .02f)),
    MILK_TEA(Shelf.MOOD, Grade(sat = .74f, con = -.06f, dark = .9f, warm = .06f, fade = .06f, high = Grade.c(.02f, .01f, -.02f))),
    PEACH(Shelf.MOOD, Grade(sat = .95f, con = -.08f, dark = .88f, warm = .045f, tint = .04f, fade = .03f, bloom = .15f)),
    CANDY(Shelf.MOOD, Grade(sat = 1.18f, con = -.04f, dark = .88f, tint = .05f, fade = .02f, low = Grade.c(.02f, -.01f, .04f), high = Grade.c(.02f, .0f, .02f))),
    STREET(Shelf.MOOD, Grade(sat = .55f, con = .5f, dark = 1.08f, low = Grade.c(-.008f, .0f, .012f), vignette = .3f, grain = .4f)),
    TOKYO(Shelf.MOOD, Grade(sat = 1.1f, con = .26f, dark = 1.05f, tint = .02f, low = Grade.c(-.01f, -.01f, .065f), high = Grade.c(.0f, .02f, .035f), vignette = .3f, bloom = .3f)),
    BLACK_WHITE(Shelf.MONO, Grade(con = .22f, mono = Grade.c(.30f, .59f, .11f))),
    MONO_HARD(Shelf.MONO, Grade(con = .75f, dark = 1.1f, mono = Grade.c(.45f, .47f, .08f), vignette = .35f, grain = .45f)),
    MONO_SOFT(Shelf.MONO, Grade(con = -.12f, dark = .92f, fade = .05f, mono = Grade.c(.42f, .48f, .10f), grain = .2f)),
    SEPIA(Shelf.MONO, Grade(con = .12f, fade = .04f, mono = Grade.c(.35f, .55f, .10f), low = Grade.c(.045f, .012f, -.035f), high = Grade.c(.06f, .025f, -.07f), vignette = .3f, grain = .2f)),
    MONO_BLUE(Shelf.MONO, Grade(con = .22f, fade = .02f, mono = Grade.c(.30f, .58f, .12f), low = Grade.c(-.06f, .0f, .09f), high = Grade.c(-.055f, .01f, .045f)));
}

/** The light table, on top of any style: -1..1, zero changes nothing. */
data class Adjust(val shadows: Float = 0f, val lights: Float = 0f, val contrast: Float = 0f, val colour: Float = 0f, val warm: Float = 0f) { val none get() = this == Adjust() }

/** The shape of the lights in the blur. */
enum class Bokeh { ROUND, HEXAGON, CINEMA, SWIRL }

/** Pictures bent, redrawn, or in other weather. The order of the first eight is that of the painter's shader and of tricks.hpp. The names are saved on phones and must not change. */
enum class Trick(val shelf: Toy = Toy.BEND, /** Needs to know who is there. */ val who: Boolean = false) {
    NONE, MIRROR, FOUR, KALEIDO, FISHEYE, MOSAIC, GLITCH(Toy.SIGHT), SKETCH(Toy.ART),
    // From here on, a program of assets/scene/trick with the same name, for the graphics chip alone.
    PRISM, RUSH, TINY, COMIC(Toy.ART), PRESS(Toy.ART), OIL(Toy.ART), WATER(Toy.ART), PIXEL(Toy.ART), NEON(Toy.ART), CODE(Toy.ART), XRAY(Toy.SIGHT, true), THERMAL(Toy.SIGHT, true), NIGHT(Toy.SIGHT), OLD(Toy.SIGHT), TAPE(Toy.SIGHT),
    FIREWORKS(Toy.AIR, true), CONFETTI(Toy.AIR, true), SNOW(Toy.AIR, true), RAIN(Toy.AIR, true), HEARTS(Toy.AIR, true), SPARKS(Toy.AIR, true), STARS(Toy.AIR), LEAK(Toy.AIR), AQUA(Toy.AIR, true), GOLD(Toy.BODY, true), STONE(Toy.BODY, true), HOLO(Toy.BODY, true), GHOST(Toy.BODY, true), CLOAK(Toy.BODY, true);
    val scene: String? get() = if (ordinal > SKETCH.ordinal) "trick/$name" else null
}
enum class Toy { BEND, ART, SIGHT, AIR, BODY }

/** What is put behind somebody, or behind a thing: a program of assets/scene/back with the same name. The names are saved on phones and must not change. [tinted]: in a colour to choose. */
enum class Back(val tinted: Boolean = false) {
    NONE, SOFT, MONO, BLACK, WHITE, COLOUR(true), GLOW, STICKER(true), RAYS(true), DAWN, SKY, SPACE, NORTH, PARTY, MATRIX, SPEED, BURST, PIXELS, CLONES, /** A picture of the user's. */ OWN;
    val scene: String? get() = if (this == NONE) null else "back/$name"
    companion object { /** Colours of paper to choose from. */ val tints = listOf(0xF2F0EB, 0xF7C6D0, 0xF23D8E, 0xE5383B, 0xF5A623, 0xF7DC5C, 0x7BC47F, 0x2FA8A0, 0x4AA3E0, 0x3454D1, 0x7C4DD6, 0x8A8F98)
        /** Hue, how strong, how light. */
        fun pick(i: Int): FloatArray { val c = tints[i.coerceIn(tints.indices)]; val r = (c shr 16 and 255) / 255f; val g = (c shr 8 and 255) / 255f; val b = (c and 255) / 255f; val hi = maxOf(r, g, b); val d = hi - minOf(r, g, b); val h = if (d == 0f) 0f else if (hi == r) ((g - b) / d + 6) % 6 else if (hi == g) (b - r) / d + 2 else (r - g) / d + 4; return floatArrayOf(h / 6, if (hi == 0f) 0f else d / hi, hi) } }
}

/** What goes around the photo, or on its corner, once it is finished. */
enum class Border { NONE, CAPTION, INSTANT, WHITE, DATE }

/** Ready-made choices for the face; each can be adjusted afterwards. */
enum class Skin(val smooth: Float, val glow: Float, val even: Float) { NONE(0f, 0f, 0f), NATURAL(.35f, .15f, .2f), LUMINOUS(.45f, .7f, .35f), DEWY(.6f, .45f, .15f), MATTE(.7f, .1f, .75f) }

/**
 * A blur worth that of a large lens at this aperture. The lens of a phone is always wide open: here the aperture is computed, as on every phone.
 */
object Aperture {
    val stops = listOf(1f, 1.2f, 1.4f, 1.8f, 2f, 2.4f, 2.8f, 4f, 5.6f, 8f, 11f, 16f)
    /** 0..1: what the blurring wants. */
    fun blur(f: Float): Float = if (f >= 16f) 0f else (1.05f / f).coerceIn(0f, 1f)
    fun words(f: Float) = "f/" + if (f >= 10 || f == f.roundToInt().toFloat()) "${f.roundToInt()}" else "$f"
}

/** Styles as tables of colours: the same table paints the viewfinder, the film and the photo. Pure. */
object Looks {
    /** Points on each side of the table. */
    const val N = 33

    fun changes(s: Style, strength: Float, a: Adjust) = s != Style.NATURAL && strength > 0f || !a.none

    /** Red goes fastest, then green, then blue; three bytes each. */
    fun table(s: Style, strength: Float, a: Adjust): ByteArray {
        val o = ByteArray(N * N * N * 3); val c = FloatArray(3); var i = 0
        for (b in 0 until N) for (g in 0 until N) for (r in 0 until N) { c[0] = r / (N - 1f); c[1] = g / (N - 1f); c[2] = b / (N - 1f); paint(c, s.grade, strength, a); for (k in 0..2) o[i++] = (c[k] * 255).roundToInt().coerceIn(0, 255).toByte() }
        return o
    }

    /** A style brought by the user, more or less strong, with the light table on top. */
    fun table(own: ByteArray, strength: Float, a: Adjust): ByteArray { val base = table(Style.NATURAL, 0f, a); val o = ByteArray(base.size); val c = FloatArray(3); for (i in 0 until N * N * N) { for (k in 0..2) c[k] = (base[i * 3 + k].toInt() and 255) / 255f; val q = Cube.at(own, c[0], c[1], c[2]); for (k in 0..2) o[i * 3 + k] = ((c[k] + (q[k] - c[k]) * strength) * 255).roundToInt().coerceIn(0, 255).toByte() }; return o }

    /** One colour, in place. */
    fun paint(c: FloatArray, g: Grade, strength: Float, a: Adjust) {
        if (!a.none) grade(c, Grade(sat = 1 + a.colour * (if (a.colour > 0) .6f else 1f), con = a.contrast * .6f, warm = a.warm * .14f), a.shadows, a.lights)
        if (strength > 0f) { val r = c[0]; val v = c[1]; val b = c[2]; grade(c, g, 0f, 0f); c[0] = r + (c[0] - r) * strength; c[1] = v + (c[1] - v) * strength; c[2] = b + (c[2] - b) * strength }
    }

    private fun grade(c: FloatArray, g: Grade, shadows: Float, lights: Float) {
        c[0] *= 1 + g.warm + g.tint * .5f; c[1] *= 1 + g.warm * .12f - g.tint * .5f; c[2] *= 1 - g.warm + g.tint * .5f
        g.mix?.let { m -> val r = c[0]; val v = c[1]; val b = c[2]; for (i in 0..2) c[i] = m[i * 3] * r + m[i * 3 + 1] * v + m[i * 3 + 2] * b }
        g.mono?.let { m -> val l = c[0] * m[0] + c[1] * m[1] + c[2] * m[2]; c.fill(l) }
        for (k in 0..2) {
            var x = c[k].coerceIn(0f, 1f); if (g.dark != 1f) x = x.pow(g.dark)
            if (shadows != 0f) x += shadows * 1.5f * x * (1 - x) * (1 - x) * (1 - x)
            if (lights != 0f) x += lights * 1.2f * x * x * x * (1 - x)
            // Steeper in the middle, flat at both ends: nothing is ever cut off.
            x += g.con * x * (1 - x) * (2 * x - 1) * 1.6f
            c[k] = x.coerceIn(0f, 1f)
        }
        val l = .299f * c[0] + .587f * c[1] + .114f * c[2]
        if (g.sat != 1f || g.vib != 0f) { val chroma = max(c[0], max(c[1], c[2])) - min(c[0], min(c[1], c[2])); val k = g.sat + g.vib * (1 - chroma) * (1 - chroma); for (i in 0..2) c[i] = l + (c[i] - l) * k }
        // Neither black nor white takes a colour, or paper would look dirty.
        val dark = 4 * l * (1 - l) * (1 - l); val light = 4 * l * l * (1 - l) * 1.4f
        for (i in 0..2) c[i] = ((c[i] + g.low[i] * dark + g.high[i] * light) * (1 - g.fade) + g.fade).coerceIn(0f, 1f)
    }
}
