// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.lab

import android.content.Context
import io.github.joynix28.camera.core.Face
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Finds the faces, then 478 points on each. MediaPipe's models, on the phone, nothing is sent anywhere.
 * One network says where the faces are, one lays its points, and three smaller ones look again at the lips and at each eye: see tools/models/face.py.
 */
internal class Faces(private val ctx: Context) {
    /** Gives a square of the picture, n by n, the top line first, so many bytes a point. [angle]: where the right side of the square points in the picture. */
    fun interface Eye { fun cut(cx: Float, cy: Float, side: Float, angle: Float, n: Int): ByteBuffer }

    private class Net(ctx: Context, name: String, vararg out: Pair<String, Int>) {
        private val i = ctx.assets.openFd(name).use { a -> FileInputStream(a.fileDescriptor).use { it.channel.map(FileChannel.MapMode.READ_ONLY, a.startOffset, a.declaredLength) } }.let { Interpreter(it, Interpreter.Options().setNumThreads(3)) }
        /** What goes in, to be filled from its start. */
        val given: FloatBuffer; private val raw: ByteBuffer; private val slots = HashMap<Int, Any>(); /** Each answer is known by its size. */ private val got = HashMap<String, FloatBuffer>()
        init { raw = floats(i.getInputTensor(0).numElements()); given = raw.asFloatBuffer(); for (n in 0 until i.outputTensorCount) { val t = i.getOutputTensor(n); val b = floats(t.numElements()); slots[n] = b; out.find { it.second == t.numElements() }?.let { got[it.first] = b.asFloatBuffer() } } }
        fun run() { raw.rewind(); slots.values.forEach { (it as ByteBuffer).rewind() }; i.runForMultipleInputsOutputs(arrayOf(raw), slots) }
        fun read(k: String, o: FloatArray) { val b = got.getValue(k); b.rewind(); b.get(o) }
        private fun floats(n: Int) = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
    }
    private val near by lazy { Net(ctx, "find_near.tflite", "box" to 896 * 16, "sure" to 896) }; private val far by lazy { Net(ctx, "find_far.tflite", "box" to 2304 * 16, "sure" to 2304) }
    private val mesh by lazy { Net(ctx, "face.tflite", "points" to 1404, "layer" to 48 * 48 * 32, "sure" to 1) }; private val lips by lazy { Net(ctx, "lips.tflite", "points" to 160) }; private val left by lazy { Net(ctx, "eye_left.tflite", "points" to 142, "iris" to 10) }; private val right by lazy { Net(ctx, "eye_right.tflite", "points" to 142, "iris" to 10) }
    private var turn = 0
    /** Reads every network and runs it once: the first time is long. */
    @Synchronized fun warm() { for (n in listOf(near, far, mesh, lips, left, right)) n.run() }

    /**
     * Those that were there [before] are followed; others are looked for when there is room, now and then.
     * @param up which way the head points, as the angle of the right side of an upright picture @param step bytes a point given by [eye]
     */
    @Synchronized fun follow(eye: Eye, w: Int, h: Int, up: Float, step: Int, before: List<Face>, most: Int, look: Boolean): List<Face> {
        val o = ArrayList<Face>(); for (f in before) again(eye, step, f)?.let { n -> if (o.none { same(it, n) }) o += n.calm(f) }
        if (look && o.size < most) for (b in find(eye, w / 2f, h / 2f, max(w, h).toFloat(), up, step, turn++ % 3 != 2)) { if (o.size >= most) break; if (o.any { abs(it.x(4) - b.x) < b.side * .5f && abs(it.y(4) - b.y) < b.side * .5f }) continue; first(eye, step, b)?.let { n -> if (o.none { same(it, n) }) o += n } }
        return o
    }
    /** Every face of a photo, even those far away: the whole picture first, then its parts. */
    @Synchronized fun all(eye: Eye, w: Int, h: Int, up: Float, step: Int, most: Int = 12): List<Face> {
        val o = ArrayList<Face>(); val s = max(w, h).toFloat(); val spots = ArrayList<Spot>()
        fun more(l: List<Spot>) { for (b in l) if (spots.none { abs(it.x - b.x) < max(it.side, b.side) * .5f && abs(it.y - b.y) < max(it.side, b.side) * .5f }) spots += b }
        more(find(eye, w / 2f, h / 2f, s, up, step, true)); if (spots.isEmpty()) more(find(eye, w / 2f, h / 2f, s, up, step, false)); val t = s * .5f; if (s > 1200) for (y in listOf(.27f, .5f, .73f)) for (x in listOf(.27f, .5f, .73f)) { val cx = w / 2f + (x - .5f) * s; val cy = h / 2f + (y - .5f) * s; if (cx + t / 2 > 0 && cy + t / 2 > 0 && cx - t / 2 < w && cy - t / 2 < h) more(find(eye, cx, cy, t, up, step, true)) }
        for (b in spots.sortedByDescending { it.side }) { if (o.size >= most) break; val f = first(eye, step, b) ?: continue; if (o.none { same(it, f) }) o += f }; return o
    }
    private fun same(a: Face, b: Face) = abs(a.x(4) - b.x(4)) < max(a.half, b.half) * .8f && abs(a.y(4) - b.y(4)) < max(a.half, b.half) * .8f

    private class Spot(val x: Float, val y: Float, val side: Float, val angle: Float, val sure: Float)
    private fun find(eye: Eye, cx: Float, cy: Float, side: Float, up: Float, step: Int, away: Boolean): List<Spot> {
        val net = if (away) far else near; val n = if (away) 192 else 128; load(net.given, eye.cut(cx, cy, side, up, n), n, step, 2f, -1f); net.run(); val count = if (away) 2304 else 896; val p = FloatArray(count).also { net.read("sure", it) }; val b = FloatArray(count * 16).also { net.read("box", it) }
        val best = p.indices.filter { p[it] > 0f }.sortedByDescending { p[it] }.take(60); val o = ArrayList<Spot>(); val c = cos(up); val s = sin(up)
        for (i in best) { val sure = 1 / (1 + exp(-p[i])); if (sure < (if (away) .6f else .5f)) break; val (ax, ay) = if (away) (i % 48 + .5f) / 48 to (i / 48 + .5f) / 48 else if (i < 512) (i / 2 % 16 + .5f) / 16 to (i / 32 + .5f) / 16 else ((i - 512) / 6 % 8 + .5f) / 8 to ((i - 512) / 48 + .5f) / 8
            fun at(k: Int): Pair<Float, Float> { val u = (b[i * 16 + k] / n + ax - .5f) * side; val v = (b[i * 16 + k + 1] / n + ay - .5f) * side; return cx + u * c - v * s to cy + u * s + v * c }
            val (x, y) = at(0); val big = max(b[i * 16 + 2], b[i * 16 + 3]) / n * side; if (o.any { abs(it.x - x) < max(it.side, big) * .5f && abs(it.y - y) < max(it.side, big) * .5f }) continue
            val (lx, ly) = at(4); val (rx, ry) = at(6); o += Spot(x, y, big, atan2(ry - ly, rx - lx), sure) }
        return o
    }

    /** From a rough place: laid once, then again where the points say the face is. */
    private fun first(eye: Eye, step: Int, b: Spot): Face? = lay(eye, step, b.x, b.y, b.side * 1.5f, b.angle)?.let { again(eye, step, it) }
    private fun again(eye: Eye, step: Int, f: Face): Face? { val (a, b, c, d) = f.box; return if (c - a < 12) null else lay(eye, step, (a + c) / 2, (b + d) / 2, max(c - a, d - b) * 1.5f, f.roll) }

    private val points = FloatArray(1404); private val layer = FloatArray(48 * 48 * 32); private val sure = FloatArray(1); private val lip = FloatArray(160); private val lid = FloatArray(142); private val iris = FloatArray(10)
    private fun lay(eye: Eye, step: Int, cx: Float, cy: Float, side: Float, angle: Float): Face? {
        load(mesh.given, eye.cut(cx, cy, side, angle, N), N, step, 1f, 0f); mesh.run(); mesh.read("sure", sure); if (sure[0] < 4f) return null; mesh.read("points", points); mesh.read("layer", layer)
        val p = FloatArray(Face.POINTS * 3); points.copyInto(p)
        val m = window(61, 291, LIPS); region(lips, m); lips.read("points", lip); put(p, LIPS, lip, m)
        for ((k, net) in listOf(left, right).withIndex()) { val who = if (k == 0) LEFT else RIGHT; val e = window(if (k == 0) 33 else 362, if (k == 0) 133 else 263, who); region(net, e); net.read("points", lid); net.read("iris", iris); put(p, who, lid, e); val z = who.take(16).sumOf { points[it * 3 + 2].toDouble() }.toFloat() / 16; for (i in 0 until 5) { val q = (468 + k * 5 + i) * 3; p[q] = e[0] * iris[i * 2] + e[1] * iris[i * 2 + 1] + 4 * e[2]; p[q + 1] = e[3] * iris[i * 2] + e[4] * iris[i * 2 + 1] + 4 * e[5]; p[q + 2] = z } }
        // How bright this face is: the middle one of ten places where skin is never hidden by an expression.
        val l = PLACES.map { i -> val x = p[i * 3].toInt().coerceIn(1, N - 2); val y = p[i * 3 + 1].toInt().coerceIn(1, N - 2); var t = 0f; for (b in -1..1) for (a in -1..1) { val q = ((y + b) * N + x + a) * step; t += .299f * (bytes[q].toInt() and 255) + .587f * (bytes[q + 1].toInt() and 255) + .114f * (bytes[q + 2].toInt() and 255) }; t / 9 }.sorted()[PLACES.size / 2] / 255
        val c = cos(angle); val s = sin(angle); val k = side / N; for (i in 0 until Face.POINTS) { val u = (p[i * 3] - N / 2f) * k; val v = (p[i * 3 + 1] - N / 2f) * k; p[i * 3] = cx + u * c - v * s; p[i * 3 + 1] = cy + u * s + v * c; p[i * 3 + 2] *= k }
        return Face(p, l, 1f)
    }
    private val bytes = ByteArray(N * N * 4); private val given = FloatArray(N * N * 3)
    private fun load(to: FloatBuffer, px: ByteBuffer, n: Int, step: Int, k: Float, add: Float) { px.rewind(); px.get(bytes, 0, n * n * step); val a = given; val s = k / 255; var o = 0; var q = 0; for (i in 0 until n * n) { a[o++] = (bytes[q].toInt() and 255) * s + add; a[o++] = (bytes[q + 1].toInt() and 255) * s + add; a[o++] = (bytes[q + 2].toInt() and 255) * s + add; q += step }; to.rewind(); to.put(a, 0, o) }

    // ---- what MediaPipe does between its networks, see landmarks_to_transform_matrix, transform_tensor_bilinear and transform_landmarks in its sources (Apache 2.0)
    /** Where, in the middle layer of the first network, the next one looks: from its 16 by 16 squares to the 48 by 48 of the layer. */
    private fun window(from: Int, to: Int, who: IntArray): FloatArray {
        val r = -atan2(points[to * 3 + 1] - points[from * 3 + 1], points[to * 3] - points[from * 3]); val c = cos(r); val s = sin(r); var x0 = 1e9f; var x1 = -1e9f; var y0 = 1e9f; var y1 = -1e9f
        for (i in who) { val a = points[i * 3] / 4; val b = points[i * 3 + 1] / 4; val x = a * c - b * s; val y = a * s + b * c; x0 = min(x0, x); x1 = max(x1, x); y0 = min(y0, y); y1 = max(y1, y) }
        val mx = (x0 + x1) / 2; val my = (y0 + y1) / 2; val cx = mx * c + my * s; val cy = -mx * s + my * c; val sx = 1.5f * (x1 - x0) / 16; val sy = 1.5f * (y1 - y0) / 16
        return floatArrayOf(c * sx, s * sy, cx - 8 * (c * sx + s * sy), -s * sx, c * sy, cy - 8 * (-s * sx + c * sy))
    }
    private fun region(net: Net, m: FloatArray) {
        val o = net.given; o.rewind(); val row = FloatArray(16 * 32); val tx = m[2] + (m[0] + m[1]) / 2 - .5f; val ty = m[5] + (m[3] + m[4]) / 2 - .5f
        for (y in 0 until 16) { for (x in 0 until 16) { val u = m[0] * x + m[1] * y + tx; val v = m[3] * x + m[4] * y + ty; val q = x * 32; if (u < 0 || v < 0 || u > 47 || v > 47) { row.fill(0f, q, q + 32); continue }
            val i = floor(u).toInt(); val j = floor(v).toInt(); val a = u - i; val b = v - j; val p = (j * 48 + i) * 32; val dx = if (i < 47) 32 else 0; val dy = if (j < 47) 48 * 32 else 0; val w0 = (1 - a) * (1 - b); val w1 = a * (1 - b); val w2 = (1 - a) * b; val w3 = a * b; for (k in 0 until 32) row[q + k] = layer[p + k] * w0 + layer[p + dx + k] * w1 + layer[p + dy + k] * w2 + layer[p + dx + dy + k] * w3 }; o.put(row) }
        net.run()
    }
    private fun put(p: FloatArray, who: IntArray, q: FloatArray, m: FloatArray) { for ((k, i) in who.withIndex()) { p[i * 3] = m[0] * q[k * 2] + m[1] * q[k * 2 + 1] + 4 * m[2]; p[i * 3 + 1] = m[3] * q[k * 2] + m[4] * q[k * 2 + 1] + 4 * m[5] } }

    private companion object {
        const val N = 192; val PLACES = intArrayOf(50, 280, 101, 330, 151, 9, 108, 337, 205, 425)
        // Which of the 468 points the smaller networks lay again, in their order.
        val LIPS = intArrayOf(61, 146, 91, 181, 84, 17, 314, 405, 321, 375, 291, 185, 40, 39, 37, 0, 267, 269, 270, 409, 78, 95, 88, 178, 87, 14, 317, 402, 318, 324, 308, 191, 80, 81, 82, 13, 312, 311, 310, 415, 76, 77, 90, 180, 85, 16, 315, 404, 320, 307, 306, 184, 74, 73, 72, 11, 302, 303, 304, 408, 62, 96, 89, 179, 86, 15, 316, 403, 319, 325, 292, 183, 42, 41, 38, 12, 268, 271, 272, 407)
        val LEFT = intArrayOf(33, 7, 163, 144, 145, 153, 154, 155, 133, 246, 161, 160, 159, 158, 157, 173, 130, 25, 110, 24, 23, 22, 26, 112, 243, 247, 30, 29, 27, 28, 56, 190, 226, 31, 228, 229, 230, 231, 232, 233, 244, 113, 225, 224, 223, 222, 221, 189, 35, 124, 46, 53, 52, 65, 143, 111, 117, 118, 119, 120, 121, 128, 245, 156, 70, 63, 105, 66, 107, 55, 193)
        val RIGHT = intArrayOf(263, 249, 390, 373, 374, 380, 381, 382, 362, 466, 388, 387, 386, 385, 384, 398, 359, 255, 339, 254, 253, 252, 256, 341, 463, 467, 260, 259, 257, 258, 286, 414, 446, 261, 448, 449, 450, 451, 452, 453, 464, 342, 445, 444, 443, 442, 441, 413, 265, 353, 276, 283, 282, 295, 372, 340, 346, 347, 348, 349, 350, 357, 465, 383, 300, 293, 334, 296, 336, 285, 417)
    }
}
