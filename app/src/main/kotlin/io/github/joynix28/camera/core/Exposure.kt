// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** What the sensor is asked for, and what is left to do afterwards. */
data class Shot(val time: Long, val iso: Int, val frames: Int, val gain: Float)

/** Pure. Times are in nanoseconds. */
object Exposure {
    private const val S = 1_000_000_000L

    /** How much light reaches the lens, on photographers' scale: 15 is the sun, 0 a dark street. Aperture f. */
    fun ev100(time: Long, iso: Int, f: Float): Float = (ln(f * f / (time / S.toDouble()) * 100 / iso) / ln(2.0)).toFloat()

    /**
     * A night photo in the hand or on a support. Many short frames instead of a long one: each is sharp, together they are clean.
     * @param time what the camera had chosen for the viewfinder, with [iso]
     */
    fun night(time: Long, iso: Int, still: Boolean, times: LongRange, isos: IntRange): Shot {
        val light = time.toDouble() * iso
        val dark = (ln(light / (S / 30.0 * 400)) / ln(2.0)).coerceIn(0.0, 5.0)       // 0 indoors, 5 in the black
        val want = light * (1.25 + .28 * dark)                                         // not day: a night must stay one
        val longest = if (still) S / 3 else S / 13
        val best = if (still) 400 else 1600
        // Time first as long as the noise is what hurts, sensitivity only when the time has run out.
        var t = min(longest.toDouble(), want / max(isos.first, 100)).coerceIn(times.first.toDouble(), times.last.toDouble())
        var i = (want / t).coerceIn(isos.first.toDouble(), min(isos.last, max(best, 6400)).toDouble())
        if (t > longest * .99 && i < 100) t = want / i
        val got = t * i
        return Shot(t.roundToLong(), i.roundToInt(), if (still) 10 else (8 + dark).roundToInt(), (want / got).coerceIn(1.0, 3.5).toFloat())
    }

    /** A child or a dog: the shutter must be fast, the rest follows. */
    fun action(time: Long, iso: Int, times: LongRange, isos: IntRange): Shot {
        val light = time.toDouble() * iso; val top = min(isos.last, 3200)
        // From 1/1000 s in the sun down to 1/160 s when there is no light for more.
        val t = min(time.toDouble(), (light / top).coerceIn(S / 1000.0, S / 160.0)).coerceIn(times.first.toDouble(), times.last.toDouble())
        val i = (light / t).coerceIn(isos.first.toDouble(), top.toDouble())
        return Shot(t.roundToLong(), i.roundToInt(), 8, (light / (t * i)).coerceIn(1.0, 3.0).toFloat())
    }

    /** Light trails: long frames one after the other, and no more light than needed. */
    fun trails(time: Long, iso: Int, times: LongRange, isos: IntRange): Shot {
        val light = time.toDouble() * iso; val i = max(isos.first, 50).toDouble()
        val t = (light / i).coerceIn(times.first.toDouble(), min(times.last, S / 3).toDouble())
        return Shot(t.roundToLong(), (light / t).coerceIn(isos.first.toDouble(), isos.last.toDouble()).roundToInt(), 0, 1f)
    }

    /** "1/250" or "0,5 s". */
    fun words(time: Long): String = if (time <= 0) "–" else if (time < S * .3) "1/${(S / time.toDouble()).roundToInt()}" else { val t = (time / 1e8).roundToInt(); if (t % 10 == 0) "${t / 10} s" else "${t / 10}.${t % 10} s" }

    private val stops = listOf(8000, 4000, 2000, 1000, 500, 250, 125, 60, 30, 15, 8, 4, 2)
    /** What the wheel of the Pro mode offers. */
    fun times(r: LongRange): List<Long> = (stops.map { S / it } + listOf(1L, 2, 4, 8, 15, 30).map { it * S }).filter { it in r }
    fun isos(r: IntRange): List<Int> = listOf(50, 100, 200, 400, 800, 1600, 3200, 6400, 12800, 25600).filter { it in r }
}
