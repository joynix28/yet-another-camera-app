// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.core

import kotlin.math.roundToInt

/** Reads a .cube file, the format every editing program writes its colour tables in, and brings it to our size. Pure. */
object Cube {
    /** @return a table as in [Looks], or null when this is not one */
    fun read(text: Sequence<String>): ByteArray? {
        var n = 0; var v: FloatArray? = null; var i = 0; val lo = floatArrayOf(0f, 0f, 0f); val hi = floatArrayOf(1f, 1f, 1f)
        for (raw in text) {
            val l = raw.trim(); if (l.isEmpty() || l[0] == '#') continue; val w = l.split(' ', '\t').filter { it.isNotEmpty() }
            when (w[0].uppercase()) {
                "TITLE" -> Unit; "LUT_1D_SIZE" -> return null
                "LUT_3D_SIZE" -> { n = w.getOrNull(1)?.toIntOrNull() ?: return null; if (n !in 2..129) return null; v = FloatArray(n * n * n * 3) }
                "DOMAIN_MIN" -> for (k in 0..2) lo[k] = w.getOrNull(k + 1)?.toFloatOrNull() ?: return null
                "DOMAIN_MAX" -> for (k in 0..2) hi[k] = w.getOrNull(k + 1)?.toFloatOrNull() ?: return null
                else -> { val t = v ?: continue; if (w.size < 3 || i + 3 > t.size) return null; for (k in 0..2) t[i++] = w[k].toFloatOrNull() ?: return null }
            }
        }
        val t = v ?: return null; if (i != t.size) return null; val o = ByteArray(Looks.N * Looks.N * Looks.N * 3); var q = 0; val m = Looks.N - 1f
        for (b in 0 until Looks.N) for (g in 0 until Looks.N) for (r in 0 until Looks.N) { val c = mix(n, (r / m - lo[0]) / (hi[0] - lo[0]), (g / m - lo[1]) / (hi[1] - lo[1]), (b / m - lo[2]) / (hi[2] - lo[2])) { t[it] }; for (k in 0..2) o[q++] = (c[k] * 255).roundToInt().coerceIn(0, 255).toByte() }
        return o
    }
    /** The colour a table gives, 0..1. */
    fun at(t: ByteArray, r: Float, g: Float, b: Float) = mix(Looks.N, r, g, b) { (t[it].toInt() and 255) / 255f }

    private inline fun mix(n: Int, r: Float, g: Float, b: Float, v: (Int) -> Float): FloatArray {
        val x = r.coerceIn(0f, 1f) * (n - 1); val y = g.coerceIn(0f, 1f) * (n - 1); val z = b.coerceIn(0f, 1f) * (n - 1); val i = x.toInt().coerceAtMost(n - 2); val j = y.toInt().coerceAtMost(n - 2); val k = z.toInt().coerceAtMost(n - 2); val o = FloatArray(3)
        for (c in 0..7) { val a = c and 1; val d = c shr 1 and 1; val e = c shr 2; val w = (if (a == 1) x - i else 1 - x + i) * (if (d == 1) y - j else 1 - y + j) * (if (e == 1) z - k else 1 - z + k); if (w > 0f) { val p = (((k + e) * n + j + d) * n + i + a) * 3; for (q in 0..2) o[q] += w * v(p + q) } }
        return o
    }
}
