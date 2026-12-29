// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** A direction to photograph, in radians. Yaw grows to the right. */
data class Aim(val yaw: Float, val pitch: Float) {
    /** World direction: x east, y north, z up. */
    fun vector() = floatArrayOf(sin(yaw) * cos(pitch), cos(yaw) * cos(pitch), sin(pitch))
}

/** Which photos make a whole sphere, and where they are from here. Pure. */
object Targets {
    /** Fields of view of the upright picture, in radians. Neighbours share about a third. */
    fun sphere(fovX: Float, fovY: Float): List<Aim> {
        val row = fovY * .68f; val rows = ceil((PI.toFloat() / 2 - fovY * .42f) / row).toInt().coerceAtLeast(1)
        val out = ArrayList<Aim>(); out += ring(0f, fovX, fovY, 0f)
        for (r in 1..rows) { val p = (r * row); if (p + fovY * .3f > PI / 2 && p > 1.2f) break; out += ring(p, fovX, fovY, .5f * (r % 2)); out += ring(-p, fovX, fovY, .5f * (r % 2)) }
        out += Aim(0f, (PI / 2).toFloat() - .01f); out += Aim(0f, -(PI / 2).toFloat() + .01f)
        return out
    }

    /** One row all around. It can be stopped at any time. */
    fun row(fovX: Float): List<Aim> = List(ceil(2 * PI / (fovX * .62f)).toInt()) { it }.let { l -> l.map { Aim(wrap(it * (2 * PI / l.size).toFloat()), 0f) } }

    private fun ring(pitch: Float, fovX: Float, fovY: Float, shift: Float): List<Aim> {
        // Seen from the edge nearest to the horizon, where the row is the longest.
        val edge = cos((abs(pitch) - fovY * .3f).coerceAtLeast(0f)); val n = ceil(2 * PI * edge / (fovX * .68f)).toInt().coerceAtLeast(3)
        return List(n) { Aim(wrap(((it + shift) * 2 * PI / n).toFloat()), pitch) }
    }

    fun wrap(a: Float): Float { var x = a; while (x > PI) x -= (2 * PI).toFloat(); while (x <= -PI) x += (2 * PI).toFloat(); return x }

    /** Where the back camera looks. r: Android's rotation matrix, phone to world. */
    fun ahead(r: FloatArray) = floatArrayOf(-r[2], -r[5], -r[8])
    fun aim(v: FloatArray) = Aim(atan2(v[0], v[1]), asin(v[2].coerceIn(-1f, 1f)))
    fun angle(a: FloatArray, b: FloatArray): Float = acos((a[0] * b[0] + a[1] * b[1] + a[2] * b[2]).coerceIn(-1f, 1f))

    /** Turns the world so that yaw 0 is where the phone looked at the start. */
    fun level(r: FloatArray, yaw: Float): FloatArray { val c = cos(yaw); val s = sin(yaw); return FloatArray(9) { i -> when (i / 3) { 0 -> c * r[i] - s * r[i + 3]; 1 -> s * r[i - 3] + c * r[i]; else -> r[i] } } }

    /** Where a world direction falls on the screen: 0..1 from the left and the top of the viewfinder, or null when it is behind. */
    fun onScreen(v: FloatArray, r: FloatArray, fovX: Float, fovY: Float): Pair<Float, Float>? {
        val z = -(r[2] * v[0] + r[5] * v[1] + r[8] * v[2]); if (z < .15f) return null
        val x = r[0] * v[0] + r[3] * v[1] + r[6] * v[2]; val y = r[1] * v[0] + r[4] * v[1] + r[7] * v[2]
        return (.5f + x / z * .5f / tan(fovX / 2)) to (.5f - y / z * .5f / tan(fovY / 2))
    }

    /** @param size of the sensor in millimetres along that side */
    fun fov(size: Float, focal: Float) = 2 * atan(size / (2 * focal))
}
