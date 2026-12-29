// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

/** Where two cameras go in one picture. Everything from 0 to 1, from the top left. Pure. */
object Panes {
    /** [r]: round corner, as a part of the width of the whole. */
    data class Box(val x: Float, val y: Float, val w: Float, val h: Float, val r: Float) {
        /** A little larger on every side: the thin line around the small picture. */
        fun grown(k: Float, shape: Float) = Box(x - k / shape, y - k, w + 2 * k / shape, h + 2 * k, r + k / shape)
    }
    data class Cut(val x0: Float, val y0: Float, val x1: Float, val y1: Float)

    fun of(look: DuoLook, ix: Float, iy: Float): Pair<Box, Box> = when (look) {
        DuoLook.STACKED -> Box(0f, 0f, 1f, .5f, 0f) to Box(0f, .5f, 1f, .5f, 0f)
        DuoLook.SIDE -> Box(0f, 0f, .5f, 1f, 0f) to Box(.5f, 0f, .5f, 1f, 0f)
        DuoLook.INSET -> { val w = .32f; val h = .25f; Box(0f, 0f, 1f, 1f, 0f) to Box((1 - w) * ix, (1 - h) * iy, w, h, .045f) }
    }

    /** The part of a picture to show so that it fills a box without being stretched. Shapes are width over height. */
    fun cut(picture: Float, box: Float): Cut = if (box > picture) { val k = picture / box / 2; Cut(0f, .5f - k, 1f, .5f + k) } else { val k = box / picture / 2; Cut(.5f - k, 0f, .5f + k, 1f) }
}
