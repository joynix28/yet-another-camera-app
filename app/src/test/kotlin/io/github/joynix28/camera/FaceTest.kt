// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera

import io.github.joynix28.camera.core.Face
import io.github.joynix28.camera.core.Glam
import io.github.joynix28.camera.core.Kit
import io.github.joynix28.camera.core.Mask
import io.github.joynix28.camera.core.Pose
import io.github.joynix28.camera.core.Shape
import io.github.joynix28.camera.core.Worn
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.InflaterInputStream
import kotlin.math.abs
import kotlin.math.hypot

/** The flat face of the assets, stood up: enough to try all that is computed on one. */
class FaceTest {
    private val file: ByteBuffer = ByteBuffer.wrap(InflaterInputStream(File("src/main/assets/face.bin").inputStream()).readBytes()).order(ByteOrder.LITTLE_ENDIAN)
    private fun face(x: Float = 500f, y: Float = 600f, size: Float = 400f): Face { val at = 20 + file.getInt(8) * 7; val p = FloatArray(Face.POINTS * 3)
        for (i in 0 until 468) { val u = file.getFloat(at + i * 8) - .5f; val v = file.getFloat(at + i * 8 + 4) - .5f; p[i * 3] = x + u * size; p[i * 3 + 1] = y + v * size; p[i * 3 + 2] = (u * u + v * v) * size }
        for ((k, e) in listOf(33 to 133, 362 to 263).withIndex()) { val cx = (p[e.first * 3] + p[e.second * 3]) / 2; val cy = (p[e.first * 3 + 1] + p[e.second * 3 + 1]) / 2; val r = abs(p[e.second * 3] - p[e.first * 3]) * .21f; for (i in 0 until 5) { val q = (468 + k * 5 + i) * 3; p[q] = cx + (if (i == 1) r else if (i == 3) -r else 0f); p[q + 1] = cy + (if (i == 2) -r else if (i == 4) r else 0f) } }
        return Face(p, .6f) }

    @Test fun theFileIsTheOneTheCodeExpects() { assertEquals("FACE", String(ByteArray(4) { file.get(it) })); assertEquals(468, file.getInt(4)); assertEquals(12, file.getInt(16)); val n = file.getInt(12); assertEquals(20 + file.getInt(8) * 7 + 468 * 8 + n * n * 12, file.capacity()) }

    @Test fun nothingAskedNothingDone() { assertTrue(Mask().none); assertNull(Shape().bend(face())); assertTrue(Glam.kit(Glam.NONE, 1f, 0, 0f, 0f, 0).none); assertEquals(30, Kit().numbers().size) }

    @Test fun aSlimmerFaceIsNarrowerAndItsPointsFollow() {
        val f = face(); val b = Shape(slim = 1f).bend(f)!!; val g = b.move(f); assertTrue(g.far(172, 397) < f.far(172, 397) * .97f); assertEquals(f.far(33, 263), g.far(33, 263), 6f)
        // A point that moved shows what was where it came from.
        val o = FloatArray(2); for (i in 0 until 468) { b.at(g.x(i), g.y(i), o); assertEquals(f.x(i), g.x(i) + o[0], .6f); assertEquals(f.y(i), g.y(i) + o[1], .6f) }
        for (k in 0 until b.n) for (q in intArrayOf(k, (b.n - 1) * b.n + k, k * b.n, k * b.n + b.n - 1)) { assertEquals(0f, b.d[q * 2], 0f); assertEquals(0f, b.d[q * 2 + 1], 0f) }
    }

    @Test fun everyShapeGoesTheRightWay() { val f = face()
        fun with(s: Shape) = s.bend(f)!!.move(f)
        assertTrue(with(Shape(eyes = 1f)).far(159, 145) > f.far(159, 145) * 1.05f); assertTrue(with(Shape(nose = 1f)).far(48, 278) < f.far(48, 278)); assertTrue(with(Shape(lips = 1f)).far(0, 17) > f.far(0, 17) * 1.03f); assertTrue(with(Shape(smile = 1f)).y(61) < f.y(61) - 1); assertTrue(with(Shape(chin = 1f)).y(152) > f.y(152) + 1)
        assertTrue(with(Shape(smile = 1f)).smile > f.smile) }

    @Test fun nothingFoldsOver() { // even with everything at its most
        val f = face(); for (s in listOf(1f, -1f)) { val b = Shape(s, s, s, s, s, s).bend(f)!!; val step = b.w / (b.n - 1); for (y in 0 until b.n) for (x in 0 until b.n - 1) { val q = (y * b.n + x) * 2; assertTrue(step + b.d[q + 2] - b.d[q] > 0); val r = (x * b.n + y) * 2; assertTrue(step + b.d[r + b.n * 2 + 1] - b.d[r + 1] > 0) } } }

    @Test fun twoFacesCheekToCheek() { val a = face(400f); val b = face(760f); val all = Shape(slim = 1f, eyes = 1f).bends(listOf(a, b)); assertEquals(2, all.all.size); val one = FloatArray(2); val two = FloatArray(2); val sum = FloatArray(2); all.all[0].at(580f, 640f, one); all.all[1].at(580f, 640f, two); all.at(580f, 640f, sum); assertEquals(one[0] + two[0], sum[0], 1e-4f); val n = all.move(a); assertTrue(n.far(172, 397) < a.far(172, 397)) }

    @Test fun whatIsWornIsStraightAndCanBeTurnedOver() { val f = face(); val p = Pose(f); assertEquals(1f, p.right[0], .02f); assertEquals(1f, p.down[1], .02f); val part = Worn.YEAR.parts[0]; val c = part.corners(f, p, .5f); assertTrue(c[2] > c[0] && c[5] > c[1]); assertEquals((c[0] + c[2]) / 2, f.x(168), 12f); val t = part.corners(f, p, .5f, true); assertEquals(c[0], t[2], .01f); assertEquals(c[2], t[0], .01f)
        for (w in Worn.entries) for (x in w.parts) assertTrue(File("src/main/assets/worn/${x.sheet}.webp").exists()); for (w in Worn.entries) w.paint?.let { assertTrue(File("src/main/assets/worn/$it.webp").exists()) } }

    @Test fun whatTremblesIsHeldWhatMovesIsFollowed() { val f = face()
        fun by(d: Float) = Face(FloatArray(f.p.size) { if (it % 3 == 0) f.p[it] + d else f.p[it] }, f.light)
        assertEquals(.35f, by(1f).calm(f).x(4) - f.x(4), .15f); assertEquals(60f, by(60f).calm(f).x(4) - f.x(4), 3f); assertEquals(300f, by(300f).calm(f).x(4) - f.x(4), .01f) }

    @Test fun aPieceOfThePicture() { val f = face(); val g = f.moved(300f, 400f, .5f); assertEquals((f.x(4) - 300) / 2, g.x(4), .01f); assertEquals((f.y(4) - 400) / 2, g.y(4), .01f); assertEquals(f.half / 2, g.half, .05f); assertArrayEquals(floatArrayOf(0f), floatArrayOf(hypot(g.roll - f.roll, 0f)), 1e-3f) }
}
