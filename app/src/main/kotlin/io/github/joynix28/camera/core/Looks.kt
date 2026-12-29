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
 * [vignette], [grain]: not colours, so not in the table: drawn afterwards.
 */
class Grade(val sat: Float = 1f, val vib: Float = 0f, val con: Float = 0f, val dark: Float = 1f, val warm: Float = 0f, val tint: Float = 0f, val fade: Float = 0f, val low: FloatArray = Z, val high: FloatArray = Z, val vignette: Float = 0f, val grain: Float = 0f, val mono: FloatArray? = null) {
    companion object { private val Z = FloatArray(3); fun c(r: Float, g: Float, b: Float) = floatArrayOf(r, g, b) }
}

enum class Shelf { COLOUR, CINEMA, MONO }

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
    FILM(Shelf.COLOUR, Grade(sat = .84f, con = .2f, warm = .04f, fade = .055f, low = Grade.c(-.01f, .012f, .012f), high = Grade.c(.025f, .012f, -.025f), vignette = .2f, grain = .35f)),
    RETRO(Shelf.COLOUR, Grade(sat = .72f, con = .05f, dark = .95f, warm = .08f, tint = .02f, fade = .09f, low = Grade.c(.02f, .0f, .03f), high = Grade.c(.04f, .02f, -.06f), vignette = .35f, grain = .5f)),
    CINE(Shelf.CINEMA, Grade(sat = .95f, vib = .1f, con = .3f, dark = 1.06f, low = Grade.c(-.045f, .012f, .05f), high = Grade.c(.055f, .015f, -.05f), vignette = .25f, grain = .15f)),
    CINE_DARK(Shelf.CINEMA, Grade(sat = .7f, con = .45f, dark = 1.28f, warm = -.02f, low = Grade.c(-.02f, .0f, .025f), high = Grade.c(.02f, .012f, -.015f), vignette = .5f, grain = .25f)),
    CINE_DREAM(Shelf.CINEMA, Grade(sat = .92f, con = -.12f, dark = .9f, tint = .035f, fade = .06f, low = Grade.c(.02f, .0f, .045f), high = Grade.c(.045f, .02f, .015f), vignette = .15f)),
    CINE_NEON(Shelf.CINEMA, Grade(sat = 1.18f, vib = .2f, con = .32f, dark = 1.1f, low = Grade.c(.02f, -.03f, .075f), high = Grade.c(.05f, -.015f, .04f), vignette = .3f)),
    CINE_CODE(Shelf.CINEMA, Grade(sat = .62f, con = .34f, dark = 1.12f, tint = -.05f, low = Grade.c(-.025f, .03f, -.005f), high = Grade.c(.0f, .025f, -.02f), vignette = .35f, grain = .2f)),
    CINE_DESERT(Shelf.CINEMA, Grade(sat = .82f, con = .28f, warm = .13f, low = Grade.c(.02f, .005f, -.02f), high = Grade.c(.04f, .02f, -.06f), vignette = .3f, grain = .2f)),
    BLACK_WHITE(Shelf.MONO, Grade(con = .22f, mono = Grade.c(.30f, .59f, .11f))),
    MONO_HARD(Shelf.MONO, Grade(con = .75f, dark = 1.1f, mono = Grade.c(.45f, .47f, .08f), vignette = .35f, grain = .45f)),
    MONO_SOFT(Shelf.MONO, Grade(con = -.12f, dark = .92f, fade = .05f, mono = Grade.c(.42f, .48f, .10f), grain = .2f)),
    SEPIA(Shelf.MONO, Grade(con = .12f, fade = .04f, mono = Grade.c(.35f, .55f, .10f), low = Grade.c(.045f, .012f, -.035f), high = Grade.c(.06f, .025f, -.07f), vignette = .3f, grain = .2f));
}

/** The light table, on top of any style: -1..1, zero changes nothing. */
data class Adjust(val shadows: Float = 0f, val lights: Float = 0f, val contrast: Float = 0f, val colour: Float = 0f, val warm: Float = 0f) { val none get() = this == Adjust() }

/** The shape of the lights in the blur. */
enum class Bokeh { ROUND, HEXAGON, CINEMA }

/** The face, 0..1. */
data class Beauty(val smooth: Float = 0f, val glow: Float = 0f, val even: Float = 0f) { val none get() = smooth <= 0 && glow <= 0 && even <= 0 }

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

    /** One colour, in place. */
    fun paint(c: FloatArray, g: Grade, strength: Float, a: Adjust) {
        if (!a.none) grade(c, Grade(sat = 1 + a.colour * (if (a.colour > 0) .6f else 1f), con = a.contrast * .6f, warm = a.warm * .14f), a.shadows, a.lights)
        if (strength > 0f) { val r = c[0]; val v = c[1]; val b = c[2]; grade(c, g, 0f, 0f); c[0] = r + (c[0] - r) * strength; c[1] = v + (c[1] - v) * strength; c[2] = b + (c[2] - b) * strength }
    }

    private fun grade(c: FloatArray, g: Grade, shadows: Float, lights: Float) {
        c[0] *= 1 + g.warm + g.tint * .5f; c[1] *= 1 + g.warm * .12f - g.tint * .5f; c[2] *= 1 - g.warm + g.tint * .5f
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
