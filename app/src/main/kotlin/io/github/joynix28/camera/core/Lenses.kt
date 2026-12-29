// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** What matters of a camera to choose a lens. [mm]: focal length as on a 24 x 36 camera. */
data class Lens(val id: String, val mm: Float, val minZoom: Float = 1f, val maxZoom: Float = 1f, val inside: List<Float> = emptyList(), val listed: Boolean = true)

/** A button above the shutter: which camera, how much zoom, and what is written on it. */
data class Step(val label: String, val camera: String, val zoom: Float, val factor: Float)

/** Pure. */
object Lenses {
    /**
     * The buttons for the back. A camera that joins several lenses changes lens by itself when it zooms: nothing blinks.
     * The others are opened one by one when it does not reach that far.
     */
    fun steps(main: Lens, others: List<Lens>): List<Step> {
        val out = ArrayList<Step>(); fun add(f: Float, id: String, z: Float) { if (out.none { abs(it.factor - f) / f < .12f }) out += Step(label(f), id, z, f) }
        add(1f, main.id, 1f)
        if (main.minZoom < .95f) add(main.minZoom, main.id, main.minZoom)
        for (m in main.inside.sorted()) { val f = m / main.mm; if (f > 1.4f && f <= main.maxZoom) add(tidy(f), main.id, tidy(f)) }
        for (o in others.filter { it.id != main.id && it.mm > 0 }.sortedByDescending { it.listed }) { val f = o.mm / main.mm; if (f < .8f || f > 1.4f) add(tidy(f), o.id, 1f) }
        if (main.maxZoom >= 2f && out.none { it.factor in 1.6f..2.6f }) add(2f, main.id, 2f)
        return out.sortedBy { it.factor }
    }

    /**
     * Which camera sees best at this zoom. Going back and forth around the limit must not make it hesitate.
     * @param all what each camera covers: its id, and its zoom of 1 as written on the screen
     */
    fun route(z: Float, all: List<Reach>, now: String?): Reach {
        val fit = all.filter { z >= it.factor * it.min * (if (it.id == now) .97f else 1f) }
        return fit.maxByOrNull { it.factor } ?: all.minBy { it.factor * it.min }
    }
    data class Reach(val id: String, val factor: Float, val min: Float, val max: Float)

    private fun tidy(f: Float) = if (f < 1) (f * 10).roundToInt() / 10f else (f * 5).roundToInt() / 5f
    fun label(f: Float): String { val t = (f * 10).roundToInt(); return if (t % 10 == 0) "${t / 10}" else if (t < 10) ".$t" else "${t / 10}.${t % 10}" }

    fun equivalent(focal: Float, w: Float, h: Float): Float = if (focal <= 0 || w <= 0) 0f else focal * 43.27f / hypot(w, h)

    /** Xiaomi numbers what each camera is for. Read in its own camera app (com.xiaomi.cameraid.role). */
    val roles = mapOf(
        0 to "main", 1 to "front", 20 to "telephoto", 21 to "ultra wide", 22 to "macro", 23 to "periscope", 24 to "macro 2x", 40 to "front, second",
        60 to "all lenses, photo", 61 to "portrait, two lenses", 62 to "all lenses, video", 63 to "portrait, ultra wide", 65 to "portrait, second", 66 to "three lenses, video", 67 to "two lenses, video",
        80 to "front, all lenses", 81 to "portrait, front", 100 to "virtual, back", 101 to "virtual, front", 300 to "offline, back", 301 to "offline, front",
    )
}
