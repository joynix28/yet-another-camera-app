// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

import kotlin.math.ln
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** How a photo is finished. Zero: left as it is. */
data class Tone(val gain: Float = 1f, val shadows: Float = 0f, val highlights: Float = 0f, val sharpen: Float = 0f, val colour: Float = 1f, val chroma: Float = 0f, val clean: Float = 0f, val contrast: Float = 0f, val relief: Float = 0f)

/** How the photo is taken, and how it is finished. [night]: worth telling the user to hold still. */
data class Recipe(val shot: Shot, val tone: Tone, val night: Boolean = false, val goal: Float = 1f)

/** The user's taste, applied on top of every recipe. */
data class Taste(val sharp: Level = Level.MID, val clean: Level = Level.MID, val contrast: Level = Level.MID) {
    fun on(t: Tone) = t.copy(sharpen = t.sharpen * k(sharp, .3f, 2f), clean = t.clean * k(clean, .25f, 1.9f), chroma = t.chroma * k(clean, .5f, 1.6f), contrast = t.contrast * k(contrast, 0f, 2.2f), relief = t.relief * k(contrast, .3f, 1.8f))
    private fun k(l: Level, low: Float, high: Float) = when (l) { Level.LOW -> low; Level.MID -> 1f; Level.HIGH -> high }
}
enum class Level { LOW, MID, HIGH }

/**
 * The Photo mode decides by itself what used to be modes of their own: a bright sky behind, something that moves, a dark room. Pure.
 */
object Recipes {
    private const val S = 1_000_000_000.0

    /**
     * @param time and [iso]: what the viewfinder uses. @param black, white: parts of the picture without detail.
     * @param motion how much the scene itself moves, 0..1. @param raw keeps more room above white: a raw frame can be lifted without harm
     */
    fun auto(time: Long, iso: Int, times: LongRange, isos: IntRange, black: Float, white: Float, motion: Float, still: Boolean, raw: Boolean): Recipe {
        val light = time.toDouble() * iso; val dark = ln(light / (S / 30 * 400)) / ln(2.0)
        if (dark > 1.4 && motion < .5f) return night(time, iso, times, isos, still, black, raw)
        val burnt = ((white - .008f) / .05f).coerceIn(0f, 1f); val cut = 1 / (1 + 1.5 * burnt + if (raw) .5 else .0)
        // Something moves: a fast shutter first. Nothing moves: as much light as a hand allows.
        val longest = if (motion > .12f) (S / 60 + (S / 400 - S / 60) * ((motion - .12) / .3).coerceIn(0.0, 1.0)) else if (still) S / 12 else S / 40
        val top = min(isos.last, if (motion > .12f) 3200 else 2400).toDouble()
        var t = min(min(time.toDouble(), longest), light * cut / isos.first).coerceIn(times.first.toDouble(), times.last.toDouble()); var i = (light * cut / t).coerceIn(isos.first.toDouble(), top)
        if (light * cut / (t * i) > 1.6 && motion < .3f) { t = min(light * cut / i, S / 20).coerceIn(times.first.toDouble(), times.last.toDouble()) } // too dark for that shutter after all
        val gain = (light / (t * i)).coerceIn(1.0, 5.0).toFloat(); val n = when { i < 120 -> 4; i < 500 -> 6; else -> 8 }
        val open = (black / .25f).coerceIn(0f, 1f)
        return Recipe(Shot(t.roundToLong(), i.roundToInt(), n, gain), finish(Tone(gain, .06f + .45f * maxOf(burnt, open * .6f), .15f + .5f * burnt, 0f, 1.06f, contrast = .34f - .16f * burnt, relief = .5f), i, raw))
    }

    fun night(time: Long, iso: Int, times: LongRange, isos: IntRange, still: Boolean, black: Float, raw: Boolean = false): Recipe {
        val s = Exposure.night(time, iso, still, times, isos); return Recipe(s, finish(Tone(s.gain, .22f + .2f * black.coerceIn(0f, 1f), .5f, 0f, 1.08f, contrast = .28f, relief = .42f), s.iso.toDouble(), raw), true, 1.12f)
    }
    fun portrait(time: Long, iso: Int, times: LongRange, isos: IntRange, white: Float, raw: Boolean = false): Recipe = auto(time, iso, times, isos, .05f, white, .14f, false, raw).let { it.copy(tone = it.tone.copy(sharpen = it.tone.sharpen * .7f, contrast = .24f, relief = .22f)) }

    /**
     * Grain and sharpness. The numbers come from measures on real photos put through a pretend sensor: beyond them the picture
     * looks painted. The frames of FUSION are asked with as little cleaning as the phone allows: joining them does it better.
     */
    private fun finish(t: Tone, iso: Double, raw: Boolean): Tone { val g = ln(iso / 100.0).coerceIn(0.0, 4.6).toFloat(); return if (raw) t.copy(clean = .02f + .078f * g, chroma = .18f + .09f * g, sharpen = (.50f - .05f * g)) else t.copy(clean = .03f * g, chroma = .10f + .07f * g, sharpen = .34f - .03f * g) }
}

/** Colour styles: three rows of four numbers, red green blue and what is added, on 0..255. The same in the viewfinder and in the photo. Pure. */
enum class Style(private val sat: Float, private val con: Float, private val r: Float, private val g: Float, private val b: Float, private val lift: Float) {
    NATURAL(1f, 1f, 1f, 1f, 1f, 0f), VIVID(1.32f, 1.07f, 1f, 1f, 1f, 0f), SOFT(.86f, .92f, 1.02f, 1f, .99f, 9f), WARM(1.06f, 1.02f, 1.07f, 1f, .9f, 0f), COOL(1.0f, 1.03f, .94f, 1f, 1.07f, 0f), FILM(.82f, 1.05f, 1.05f, 1.0f, .92f, 12f), BLACK_WHITE(0f, 1.12f, 1f, 1f, 1f, 0f);

    fun matrix(): FloatArray { val l = floatArrayOf(.299f, .587f, .114f); val k = floatArrayOf(r, g, b); val add = 127.5f * (1 - con) + lift; return FloatArray(12) { i -> val row = i / 4; val c = i % 4; if (c == 3) add else ((if (row == c) sat else 0f) + (1 - sat) * l[c]) * con * k[row] } }
}
