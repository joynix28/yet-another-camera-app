// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

/** A colour, 0..1. */
data class Hue(val r: Float, val g: Float, val b: Float) { companion object { fun of(rgb: Int) = Hue((rgb shr 16 and 255) / 255f, (rgb shr 8 and 255) / 255f, (rgb and 255) / 255f) } }

/** Make-up: each colour with how much of it, 0..1. Mixed the same way by face.hpp and by the graphics chip, see Mirror. */
data class Kit(
    val lips: Hue = NO, val lipsK: Float = 0f, val gloss: Float = 0f, val blush: Hue = NO, val blushK: Float = 0f, val lid: Hue = NO, val lidK: Float = 0f, /** The outer corner of the eye. */ val smoky: Hue = NO, val smokyK: Float = 0f,
    val liner: Float = 0f, /** The line that goes on past the eye. */ val wing: Float = 0f, val lashes: Float = 0f, val brows: Float = 0f, val contour: Float = 0f, val shine: Float = 0f, val freckles: Float = 0f, val teeth: Float = 0f, val eyes: Float = 0f, val iris: Hue = NO, val irisK: Float = 0f,
) {
    val none get() = lipsK + blushK + lidK + smokyK + liner + wing + lashes + brows + contour + shine + freckles + teeth + eyes + irisK <= 0f
    /** All of it, more or less strong. */
    fun of(k: Float) = copy(lipsK = lipsK * k, gloss = gloss * k, blushK = blushK * k, lidK = lidK * k, smokyK = smokyK * k, liner = liner * k, wing = wing * k, lashes = lashes * k, brows = brows * k, contour = contour * k, shine = shine * k, freckles = freckles * k)
    /** In the order of struct Kit in face.hpp. */
    fun numbers() = floatArrayOf(lips.r, lips.g, lips.b, lipsK, gloss, blush.r, blush.g, blush.b, blushK, lid.r, lid.g, lid.b, lidK, smoky.r, smoky.g, smoky.b, smokyK, liner, wing, lashes, brows, contour, shine, freckles, teeth, eyes, iris.r, iris.g, iris.b, irisK)
    companion object { val NO = Hue(0f, 0f, 0f) }
}

/** Ready-made faces. The names are saved on phones and must not change. */
enum class Glam(val kit: Kit) {
    NONE(Kit()),
    /** Hardly there: better skin, brows and lips. */
    BARE(Kit(lips = Hue(.80f, .46f, .44f), lipsK = .30f, gloss = .15f, blush = Hue(.95f, .60f, .54f), blushK = .16f, lashes = .28f, brows = .30f, shine = .30f, contour = .12f)),
    SOFT(Kit(lips = Hue(.80f, .40f, .40f), lipsK = .55f, gloss = .15f, blush = Hue(.95f, .55f, .50f), blushK = .32f, lid = Hue(.70f, .50f, .42f), lidK = .35f, lashes = .45f, brows = .25f, shine = .45f, contour = .20f)),
    FRESH(Kit(lips = Hue(.92f, .46f, .38f), lipsK = .45f, gloss = .60f, blush = Hue(1f, .58f, .45f), blushK = .45f, lashes = .45f, shine = .85f, freckles = .55f)),
    NUDE(Kit(lips = Hue(.76f, .52f, .45f), lipsK = .70f, blush = Hue(.85f, .55f, .46f), blushK = .28f, lid = Hue(.62f, .46f, .36f), lidK = .50f, smoky = Hue(.36f, .24f, .18f), smokyK = .40f, liner = .45f, lashes = .70f, brows = .35f, contour = .45f, shine = .60f)),
    RED(Kit(lips = Hue(.74f, .04f, .10f), lipsK = .90f, gloss = .10f, blush = Hue(.90f, .50f, .46f), blushK = .20f, lid = Hue(.80f, .66f, .54f), lidK = .30f, wing = .90f, lashes = .75f, brows = .40f, contour = .25f, shine = .45f)),
    GLAM(Kit(lips = Hue(.70f, .05f, .12f), lipsK = .85f, gloss = .25f, blush = Hue(.88f, .45f, .42f), blushK = .32f, lid = Hue(.72f, .55f, .40f), lidK = .50f, smoky = Hue(.28f, .17f, .14f), smokyK = .60f, liner = .60f, wing = .95f, lashes = .90f, brows = .45f, contour = .55f, shine = .75f)),
    SMOKY(Kit(lips = Hue(.72f, .45f, .40f), lipsK = .60f, blush = Hue(.80f, .48f, .42f), blushK = .25f, lid = Hue(.30f, .27f, .30f), lidK = .75f, smoky = Hue(.10f, .09f, .12f), smokyK = .90f, liner = 1f, lashes = 1f, brows = .50f, contour = .60f, shine = .55f)),
    GOLD(Kit(lips = Hue(.78f, .42f, .32f), lipsK = .65f, gloss = .60f, blush = Hue(.94f, .56f, .36f), blushK = .35f, lid = Hue(.98f, .76f, .34f), lidK = .75f, smoky = Hue(.48f, .26f, .12f), smokyK = .55f, wing = .60f, lashes = .80f, brows = .35f, contour = .35f, shine = 1f)),
    PLUM(Kit(lips = Hue(.42f, .08f, .22f), lipsK = .90f, blush = Hue(.78f, .36f, .46f), blushK = .28f, lid = Hue(.55f, .30f, .48f), lidK = .65f, smoky = Hue(.24f, .10f, .24f), smokyK = .65f, liner = .80f, lashes = .85f, brows = .45f, contour = .45f, shine = .50f)),
    POP(Kit(lips = Hue(.93f, .20f, .52f), lipsK = .75f, gloss = .50f, blush = Hue(1f, .50f, .62f), blushK = .50f, lid = Hue(.35f, .45f, .95f), lidK = .70f, smoky = Hue(.55f, .25f, .80f), smokyK = .50f, liner = .90f, lashes = .70f, brows = .20f, shine = .70f)),
    DOLL(Kit(lips = Hue(.96f, .42f, .52f), lipsK = .60f, gloss = .75f, blush = Hue(1f, .52f, .58f), blushK = .75f, lid = Hue(1f, .74f, .78f), lidK = .60f, liner = .70f, lashes = 1f, brows = .15f, shine = .80f)),
    NIGHT(Kit(lips = Hue(.10f, .05f, .08f), lipsK = .92f, gloss = .20f, lid = Hue(.12f, .10f, .13f), lidK = .90f, smoky = Hue(.05f, .04f, .06f), smokyK = 1f, liner = 1f, wing = 1f, lashes = 1f, brows = .75f, contour = .75f, shine = .35f));

    companion object {
        /** Lipsticks to choose apart, the first being that of the look. */
        val sticks = listOf(0xC87A72, 0xE07A6A, 0xD9485A, 0xC8102E, 0x8E1030, 0xE8407A, 0xF06CA8, 0xB0509A, 0x5E1A3C, 0xB06A4A, 0x2A1018)
        /** Colours for the eyes. */
        val irises = listOf(0x4F8FD0, 0x86B8E8, 0x4F9A5A, 0x8CA85A, 0xB08040, 0x8A8F98, 0x8A5AC0, 0xC03A3A)

        fun kit(g: Glam, k: Float, stick: Int, teeth: Float, eyes: Float, iris: Int): Kit { var o = g.kit.of(k)
            if (stick in 1..sticks.size) o = o.copy(lips = Hue.of(sticks[stick - 1]), lipsK = (if (g.kit.lipsK > .4f) g.kit.lipsK else .78f) * k.coerceAtLeast(.25f), gloss = if (g == NONE) .22f else o.gloss)
            if (iris in 1..irises.size) o = o.copy(iris = Hue.of(irises[iris - 1]), irisK = .9f); return o.copy(teeth = teeth, eyes = eyes) }
    }
}

/**
 * Something worn. Each part is a sheet of assets/worn, held by points of the face, then moved to the right, down and forward, and so wide: all of it in halves of the width of the face.
 * A paint is laid on the skin instead.
 */
enum class Worn(val paint: String? = null, vararg val parts: Part) {
    NONE, YEAR(null, Part("year", GLASS, down = -.13f, front = .12f, wide = 2.12f)), SUN(null, Part("aviator", GLASS, down = .13f, front = .10f, wide = 2.02f)), ROUND(null, Part("round", GLASS, down = .13f, front = .10f, wide = 1.86f)), HEARTS(null, Part("hearts", GLASS, down = .10f, front = .12f, wide = 2f)),
    CAT(null, Part("cat", TOP, down = -.56f, front = -.45f, wide = 2.3f), Part("muzzle", NOSE, down = .10f, front = .02f, wide = 2.2f)), BUNNY(null, Part("bunny", TOP, down = -.92f, front = -.50f, wide = 2.2f), Part("muzzle", NOSE, down = .10f, front = .02f, wide = 2.2f)),
    CROWN(null, Part("crown", TOP, down = -.62f, front = -.25f, wide = 1.95f)), FLOWERS(null, Part("flowers", TOP, down = -.12f, front = -.05f, wide = 2.65f)), PARTY(null, Part("party", TOP, down = -1.10f, front = -.35f, wide = 1.25f)), BONNET(null, Part("bonnet", TOP, down = -.60f, front = -.20f, wide = 2.8f)),
    HORNS(null, Part("horns", TOP, down = -.46f, front = -.30f, wide = 1.9f)), HALO(null, Part("halo", TOP, down = -1.15f, front = -.50f, wide = 1.9f)), MOUSTACHE(null, Part("moustache", LIP, down = .02f, front = .03f, wide = 1.15f)),
    BUTTERFLY("paint_butterfly"), TIGER("paint_tiger"), GEMS("paint_gems");
    /** The glasses of the new year are only worth something for a while. */
    companion object { fun year(now: Long = System.currentTimeMillis()) = now < 1_830_294_000_000L }

    class Part(val sheet: String, val at: IntArray, val down: Float = 0f, val front: Float = 0f, val wide: Float = 2f) {
        /** Where the corners land: top left, top right, bottom left, bottom right, across then down. @param tall height of the sheet for a width of 1 @param flip the picture will be turned over: so is the sheet, or its words would read backwards */
        fun corners(f: Face, p: Pose, tall: Float, flip: Boolean = false): FloatArray { val h = p.half; var x = 0f; var y = 0f; for (i in at) { x += f.x(i) / at.size; y += f.y(i) / at.size }; x += (p.down[0] * down + p.front[0] * front) * h; y += (p.down[1] * down + p.front[1] * front) * h; val a = wide * h / 2; val b = a * tall; val o = FloatArray(8)
            for (k in 0 until 4) { val u = if ((k and 1 == 0) != flip) -a else a; val v = if (k < 2) -b else b; o[k * 2] = x + p.right[0] * u + p.down[0] * v; o[k * 2 + 1] = y + p.right[1] * u + p.down[1] * v }; return o }
    }
}
private val GLASS = intArrayOf(168, 6); private val TOP = intArrayOf(10); private val NOSE = intArrayOf(4, 4, 4, 1, 1); private val LIP = intArrayOf(164)

/** All that is done to a face, apart from its skin. */
class Mask(val kit: Kit = Kit(), val shape: Shape = Shape(), val worn: Worn = Worn.NONE) { val none get() = kit.none && shape.none && worn == Worn.NONE }
