// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * A face: 478 points, three numbers each. Across, down (from the top left) and depth, all in points of the picture; what is nearer has the smaller depth.
 * The first 468 are MediaPipe's, then the middle and the edge of each iris. [light]: how bright this face is, 0..1. Pure.
 */
class Face(val p: FloatArray, val light: Float = .5f, /** How sure it is that this is a face, 0..1. */ val sure: Float = 1f) {
    fun x(i: Int) = p[i * 3]; fun y(i: Int) = p[i * 3 + 1]; fun z(i: Int) = p[i * 3 + 2]
    fun far(a: Int, b: Int) = hypot(x(a) - x(b), y(a) - y(b))
    /** Where its right side points in the picture, in radians: 0 when the head is straight. */
    val roll: Float get() = atan2(y(263) - y(33), x(263) - x(33))
    /** Half its width, or what it would be if it were not turned away. */
    val half: Float get() = max(far(234, 454) / 2, far(10, 152) * .37f)
    val box: FloatArray by lazy { var a = 1e9f; var b = 1e9f; var c = -1e9f; var d = -1e9f; for (i in 0 until 468) { a = min(a, x(i)); c = max(c, x(i)); b = min(b, y(i)); d = max(d, y(i)) }; floatArrayOf(a, b, c, d) }

    /** 0 closed, about 1 open wide: the height of the eye against its width, the more open of the two. */
    val eyes: Float get() = (max(open(159, 145, 158, 153, 33, 133), open(386, 374, 385, 380, 263, 362)) / .30f).coerceIn(0f, 1.3f)
    private fun open(u: Int, v: Int, w: Int, q: Int, a: Int, b: Int) = (far(u, v) + far(w, q)) / 2 / max(1e-3f, far(a, b))
    /** 0 serious, 1 a true smile: corners of the mouth apart and raised. */
    val smile: Float get() {
        val w = far(61, 291) / max(1f, far(33, 263)); val c = kotlin.math.cos(roll); val s = kotlin.math.sin(roll)
        fun down(i: Int) = -x(i) * s + y(i) * c
        val lift = ((down(13) + down(14)) / 2 - (down(61) + down(291)) / 2) / max(1f, far(33, 263)); return ((w - .56f) * 3.2f + lift * 5.5f + .12f).coerceIn(0f, 1f)
    }

    /** The same one, moved a little of the way from an [older] answer: what trembles is held, what moves is followed at once. */
    fun calm(older: Face?): Face {
        if (older == null) return this; val s = half; val o = FloatArray(p.size); var move = 0f; for (i in RIGID) move += hypot(x(i) - older.x(i), y(i) - older.y(i)); move /= RIGID.size * max(1f, s)
        if (move > .35f) return this; val k = (.28f + move * 22f).coerceIn(.28f, 1f); for (i in p.indices) o[i] = older.p[i] + (p[i] - older.p[i]) * k; return Face(o, older.light + (light - older.light) * .15f, sure)
    }

    /** The same face in a picture cut out of this one, or enlarged: what was at [x], [y] is now the corner. */
    fun moved(x: Float, y: Float, k: Float): Face { val q = FloatArray(p.size) { (when (it % 3) { 0 -> p[it] - x; 1 -> p[it] - y; else -> p[it] }) * k }; return Face(q, light, sure) }

    companion object { const val POINTS = 478; /** Points that no expression moves. */ private val RIGID = intArrayOf(33, 133, 362, 263, 168, 6, 10, 234, 454) }
}

/** What is changed in a face: -1..1 or 0..1, zero changes nothing. */
data class Shape(val slim: Float = 0f, val chin: Float = 0f, val eyes: Float = 0f, val nose: Float = 0f, val lips: Float = 0f, val smile: Float = 0f) {
    val none get() = this == Shape()

    /** A rectangle of the picture and where each knot of its grid comes from: shifts in points, across and down, none on the border. */
    class Bend(val x: Float, val y: Float, val w: Float, val h: Float, val n: Int, val d: FloatArray) {
        /** The shift at a point of the picture. */
        fun at(px: Float, py: Float, o: FloatArray) {
            val u = (px - x) / w * (n - 1); val v = (py - y) / h * (n - 1); if (u <= 0 || v <= 0 || u >= n - 1 || v >= n - 1) { o[0] = 0f; o[1] = 0f; return }
            val i = u.toInt(); val j = v.toInt(); val a = u - i; val b = v - j; val k = (j * n + i) * 2; for (c in 0..1) o[c] = (d[k + c] * (1 - a) + d[k + 2 + c] * a) * (1 - b) + (d[k + n * 2 + c] * (1 - a) + d[k + n * 2 + 2 + c] * a) * b
        }
        /** The face once it has been bent: what is painted on it goes where its points went. */
        fun move(f: Face): Face = Bends(listOf(this)).move(f)
    }

    /** Several faces at once: what moves one moves its neighbour a little, or a line would show between them. */
    class Bends(val all: List<Bend>) {
        private val one = FloatArray(2)
        fun at(px: Float, py: Float, o: FloatArray) { var a = 0f; var b = 0f; for (x in all) { x.at(px, py, one); a += one[0]; b += one[1] }; o[0] = a; o[1] = b }
        fun move(f: Face): Face { if (all.isEmpty()) return f; val q = f.p.copyOf(); val o = FloatArray(2); for (i in 0 until f.p.size / 3) { var a = f.x(i); var b = f.y(i); for (t in 0 until 5) { at(a, b, o); a = f.x(i) - o[0]; b = f.y(i) - o[1] }; q[i * 3] = a; q[i * 3 + 1] = b }; return Face(q, f.light, f.sure) }
    }
    fun bends(l: List<Face>) = Bends(if (none) emptyList() else l.mapNotNull(::bend))

    fun bend(f: Face): Bend? {
        if (none) return null; val r = f.half; if (r < 8) return null; val c = kotlin.math.cos(f.roll); val s = kotlin.math.sin(f.roll); val ox = (f.x(234) + f.x(454)) / 2; val oy = (f.y(234) + f.y(454)) / 2
        // In the frame of the face: across and down, in halves of its width.
        fun across(i: Int) = ((f.x(i) - ox) * c + (f.y(i) - oy) * s) / r
        fun down(i: Int) = (-(f.x(i) - ox) * s + (f.y(i) - oy) * c) / r
        val mid = (across(172) + across(397)) / 2; val eye = (down(33) + down(263)) / 2; val mouth = (down(61) + down(291)) / 2; val end = down(152)
        val irises = listOf(468 to f.far(33, 133), 473 to f.far(263, 362)).map { (i, w) -> Triple(across(i), down(i), max(w / r * 1.12f, .2f)) }
        val na = across(4) * .5f + across(6) * .5f; val nb = (down(6) + down(2)) / 2 + .12f; val la = (across(61) + across(291)) / 2; val lb = (down(0) + down(17)) / 2; val lw = max(.3f, abs(across(291) - across(61)) / 2 * 1.45f); val lh = max(.26f, (down(17) - down(0)) * 1.15f)
        val corners = listOf(Triple(across(61), down(61), -1f), Triple(across(291), down(291), 1f))
        val size = r * 4.7f; val x0 = ox - size / 2 - s * r * .1f; val y0 = oy - size / 2 + c * r * .1f; val d = FloatArray(N * N * 2)
        for (j in 0 until N) for (i in 0 until N) {
            val px = x0 + size * i / (N - 1) - ox; val py = y0 + size * j / (N - 1) - oy; val a = (px * c + py * s) / r; val b = (-px * s + py * c) / r; var da = 0f; var db = 0f
            if (slim != 0f) { val q = abs(a - mid); da += (a - mid) * slim * .17f * ramp(eye + .05f, mouth, b) * (1 - ramp(end + .05f, end + .75f, b)) * ramp(.1f, .75f, q) * (1 - ramp(.95f, 2.1f, q)) }
            if (chin != 0f) db -= chin * .17f * ramp(mouth + .12f, end, b) * (1 - ramp(end, end + .95f, b)) * (1 - ramp(.3f, 1.1f, abs(a - mid)))
            if (eyes != 0f) for ((ea, eb, w) in irises) { val t = ((a - ea) * (a - ea) + (b - eb) * (b - eb)) / (w * w); if (t < 1) { val k = eyes * .24f * (1 - t) * (1 - t); da -= (a - ea) * k; db -= (b - eb) * k } }
            if (nose != 0f) { val t = (a - na) * (a - na) / (.46f * .46f) + (b - nb) * (b - nb) / (.62f * .62f); if (t < 1) da += (a - na) * nose * .34f * (1 - t) * (1 - t) }
            if (lips != 0f) { val t = (a - la) * (a - la) / (lw * lw) + (b - lb) * (b - lb) / (lh * lh); if (t < 1) { val k = lips * (1 - t) * (1 - t); da -= (a - la) * k * .10f; db -= (b - lb) * k * .30f } }
            if (smile != 0f) for ((ca, cb, side) in corners) { val t = ((a - ca) * (a - ca) + (b - cb) * (b - cb)) / (.42f * .42f); if (t < 1) { val k = smile * (1 - t) * (1 - t); da -= side * .035f * k; db += .085f * k } }
            // Nothing moves on the border, or it would show.
            val u = min(i, N - 1 - i) / (N * .12f); val v = min(j, N - 1 - j) / (N * .12f); val k = min(1f, u) * min(1f, v) * r; val n = (j * N + i) * 2; d[n] = (da * c - db * s) * k; d[n + 1] = (da * s + db * c) * k
        }
        return Bend(x0, y0, size, size, N, d)
    }

    companion object { const val N = 57; private fun ramp(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) } }
}

/** A flat thing on a face that is not: which way is right, down and forward for this head, in points of the picture. */
class Pose(f: Face) {
    val right: FloatArray; val down: FloatArray; val front: FloatArray; /** Half the width of the face, whichever way it looks. */ val half: Float
    init {
        val r = from(f, 234, 454); half = len(r) / 2; right = unit(r); val d = from(f, 10, 152); front = unit(cross(d, right)); down = unit(cross(right, front))
    }
    private companion object {
        fun from(f: Face, a: Int, b: Int) = floatArrayOf(f.x(b) - f.x(a), f.y(b) - f.y(a), f.z(b) - f.z(a))
        fun len(v: FloatArray) = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])
        fun unit(v: FloatArray) = len(v).let { l -> FloatArray(3) { v[it] / max(l, 1e-3f) } }
        fun cross(a: FloatArray, b: FloatArray) = floatArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
    }
}
