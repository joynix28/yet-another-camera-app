// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera

import io.github.joynix28.camera.lab.Matte
import org.junit.Assert.assertEquals
import org.junit.Test

class MatteTest {
    /** What the first look remembers is laid over the second one: corners on corners, straight lines still straight. */
    @Test fun twiceAsLarge() {
        val n = 16; val d = 3; val s = FloatArray(n * n * d) { i -> val k = i % d; val x = i / d % n; val y = i / d / n; when (k) { 0 -> 5f; 1 -> x * 2f - y; else -> y * 3f } }
        val o = Matte.twice(s, n, d); val m = n * 2; assertEquals(m * m * d, o.size); val r = (n - 1f) / (m - 1)
        for (y in 0 until m) for (x in 0 until m) { val i = (y * m + x) * d; assertEquals(5f, o[i], 1e-4f); assertEquals(x * r * 2 - y * r, o[i + 1], 1e-3f); assertEquals(y * r * 3, o[i + 2], 1e-3f) }
    }
}
