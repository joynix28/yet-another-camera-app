// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

import kotlin.math.abs

/** What the viewfinder says about the scene, several times a second. */
data class Scene(
    val mean: Float, val black: Float, val white: Float, val sharp: Float, val ev: Float, val time: Long,
    val faces: Int, val faceSize: Float, val faceEdge: Boolean, val roll: Float, val shake: Float, val front: Boolean, val zoom: Float, val near: Boolean,
)

enum class Tip(val mode: Mode? = null) { COVERED, DARK(Mode.NIGHT), AGAINST_LIGHT(Mode.BACKLIGHT), CROOKED, SHAKY, FACE_CUT, STEP_CLOSER, ZOOM_LESS, TOO_NEAR, FACE_PORTRAIT(Mode.PORTRAIT), WIPE }

/** The advice that needs neither network nor key. One at a time, and only once it is sure. Pure. */
class Advice {
    private var last: Tip? = null; private var since = 0L; private var shown: Tip? = null; private var until = 0L
    private val said = HashMap<Tip, Long>()

    /** @param now in milliseconds. @return what to show, or nothing */
    fun hear(s: Scene, mode: Mode, now: Long): Tip? {
        val t = think(s, mode)
        if (t != last) { last = t; since = now }
        shown?.let { up -> if (now < until && (t == up || now - since < 700)) return up; shown = null }
        if (t == null || now - since < wait(t)) return null
        if (now - (said[t] ?: -QUIET) < QUIET && t !in setOf(Tip.CROOKED, Tip.FACE_CUT, Tip.COVERED)) return null
        said[t] = now; shown = t; until = now + 5000
        return t
    }

    private fun wait(t: Tip) = when (t) { Tip.CROOKED -> 900L; Tip.FACE_PORTRAIT, Tip.STEP_CLOSER, Tip.WIPE -> 2500L; else -> 1200L }

    companion object {
        private const val QUIET = 25_000L

        fun think(s: Scene, mode: Mode): Tip? = when {
            s.mean < .035f && s.black > .97f && s.ev > 1.5f -> Tip.COVERED
            s.faces > 0 && s.faceEdge -> Tip.FACE_CUT
            mode == Mode.AUTO && s.ev < 2.2f -> Tip.DARK
            s.near && s.sharp < 60 -> Tip.TOO_NEAR
            mode == Mode.AUTO && s.white > .06f && s.black > .16f -> Tip.AGAINST_LIGHT
            s.shake > 6f && s.time > 25_000_000 && mode != Mode.TRAILS -> Tip.SHAKY
            abs(s.roll) in 1.8f..9f && s.shake < 4f && !s.front -> Tip.CROOKED
            s.zoom > 6f && s.ev < 7f -> Tip.ZOOM_LESS
            mode == Mode.AUTO && s.faces in 1..2 && s.faceSize in .012f..0.2f && s.ev > 4f -> Tip.FACE_PORTRAIT
            s.faces in 1..3 && s.faceSize < .003f && s.zoom <= 1.1f && s.faceSize > 0 -> Tip.STEP_CLOSER
            s.white > .02f && s.black < .002f && s.sharp < 25 && s.shake < 3f && s.ev > 9f -> Tip.WIPE
            else -> null
        }
    }
}
