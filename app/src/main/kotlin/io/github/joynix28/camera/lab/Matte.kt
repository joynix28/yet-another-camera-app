// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.lab

import android.content.Context
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.channels.FileChannel
import java.util.zip.InflaterInputStream
import kotlin.math.sqrt

/**
 * Cuts people out of a picture, hair included: Robust Video Matting, on the phone, nothing is sent anywhere.
 * It remembers what it saw: what was found in one picture helps with the next. See tools/models/matte.py.
 * @param n the square it works on, 256 or 512
 */
internal class Matte(ctx: Context, val n: Int) {
    private val net = Interpreter(if (n == 256) ctx.assets.openFd("matte.tflite").use { a -> FileInputStream(a.fileDescriptor).use { it.channel.map(FileChannel.MapMode.READ_ONLY, a.startOffset, a.declaredLength) } } else large(ctx), Interpreter.Options().setNumThreads(4))
    /** Three numbers a point, 0..1, the top line first: to be filled from its start before each [look]. */
    val given: FloatBuffer get() = picture.asFloatBuffer()
    private val picture = floats(n * n * 3); private val answer = floats(n * n)
    // Each tensor is known by its depth: 3 the picture, 1 the answer, the others what it remembers.
    private val ins = IntArray(net.inputTensorCount) { net.getInputTensor(it).shape()[3] }; private val outs = IntArray(net.outputTensorCount) { net.getOutputTensor(it).shape()[3] }
    private var before = HashMap<Int, ByteBuffer>(); private var after = HashMap<Int, ByteBuffer>()
    init { for (i in ins.indices) if (ins[i] != 3) for (m in listOf(before, after)) m[ins[i]] = floats(net.getInputTensor(i).numElements()) }

    fun close() = net.close()
    /** What [other] remembers, which looked at the same picture in a square half as large: it saw better what is somebody, this one sees better where they end. */
    fun learn(other: Matte) { for ((d, o) in before) { val i = other.before.getValue(d); i.rewind(); o.rewind(); val s = FloatArray(i.capacity() / 4).also { i.asFloatBuffer().get(it) }; o.asFloatBuffer().put(twice(s, Math.round(sqrt(s.size.toDouble() / d)).toInt(), d)); o.rewind() } }
    fun forget() { for (b in before.values) { b.rewind(); while (b.remaining() >= 8) b.putLong(0); b.rewind() } }
    /** @return 1 on somebody, 0 elsewhere, and in between where hair lets the light through */
    fun look(o: FloatArray = FloatArray(n * n)): FloatArray {
        picture.rewind(); answer.rewind(); for (m in listOf(before, after)) for (b in m.values) b.rewind()
        net.runForMultipleInputsOutputs(Array(ins.size) { if (ins[it] == 3) picture else before.getValue(ins[it]) }, HashMap<Int, Any>().apply { for (i in outs.indices) put(i, if (outs[i] == 1) answer else after.getValue(outs[i])) })
        val t = before; before = after; after = t; answer.rewind(); answer.asFloatBuffer().get(o); for (i in o.indices) o[i] = o[i].coerceIn(0f, 1f); return o
    }

    internal companion object {
        /** A square of [n] by [n] points of [d] numbers each, twice as large. Pure. */
        fun twice(s: FloatArray, n: Int, d: Int): FloatArray {
            val m = n * 2; val o = FloatArray(m * m * d); val at = IntArray(m); val k = FloatArray(m); for (i in 0 until m) { val p = i * (n - 1f) / (m - 1); at[i] = p.toInt().coerceAtMost(n - 2); k[i] = p - at[i] }
            for (y in 0 until m) { val t = at[y] * n; val b = t + n; val v = k[y]; for (x in 0 until m) { val u = k[x]; var a = (t + at[x]) * d; var c = (b + at[x]) * d; var q = (y * m + x) * d; val w0 = (1 - v) * (1 - u); val w1 = (1 - v) * u; val w2 = v * (1 - u); val w3 = v * u; for (j in 0 until d) { o[q++] = s[a] * w0 + s[a + d] * w1 + s[c] * w2 + s[c + d] * w3; a++; c++ } } }
            return o
        }
        fun floats(n: Int): ByteBuffer = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder())
        /** The same network for a square four times as large: a few numbers are changed in it. */
        fun large(ctx: Context): ByteBuffer {
            val b = ctx.assets.openFd("matte.tflite").use { a -> FileInputStream(a.fileDescriptor).use { f -> ByteBuffer.allocateDirect(a.declaredLength.toInt()).order(ByteOrder.LITTLE_ENDIAN).also { b -> f.channel.position(a.startOffset); while (b.hasRemaining() && f.channel.read(b) > 0) Unit } } }
            val c = ByteBuffer.wrap(InflaterInputStream(ctx.assets.open("matte.512")).use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN); val k = c.getInt(0); for (i in 0 until k) b.putInt(c.getInt(4 + i * 4), c.getInt(4 + (k + i) * 4)); b.rewind(); return b
        }
    }
}

/** Finds whatever stands out of a picture, an animal or a thing: U2-Net, the small one. Slower, and less fine than [Matte] on hair: only when there is nobody. */
internal class Thing(ctx: Context) {
    private val net = Interpreter(ctx.assets.openFd("thing.tflite").use { a -> FileInputStream(a.fileDescriptor).use { it.channel.map(FileChannel.MapMode.READ_ONLY, a.startOffset, a.declaredLength) } }, Interpreter.Options().setNumThreads(4))
    private val picture = ByteBuffer.allocateDirect(N * N * 12).order(ByteOrder.nativeOrder()); private val answer = ByteBuffer.allocateDirect(N * N * 4).order(ByteOrder.nativeOrder())
    /** @param rgb three bytes a point, the top line first @return 1 on it. Null when nothing stands out. One at a time: the viewfinder and a photo share it. */
    @Synchronized fun look(rgb: (Int) -> Int): FloatArray? {
        var top = 1; for (i in 0 until N * N * 3) top = maxOf(top, rgb(i)); picture.rewind(); for (i in 0 until N * N) for (k in 0..2) picture.putFloat((rgb(i * 3 + k) / top.toFloat() - MEAN[k]) / SPAN[k])
        picture.rewind(); answer.rewind(); net.run(picture, answer); answer.rewind(); val o = FloatArray(N * N); answer.asFloatBuffer().get(o); var hi = 0f; var share = 0f; for (v in o) { hi = maxOf(hi, v); if (v > .5f) share++ }; share /= N * N
        return if (hi < .6f || share < .012f || share > .85f) null else o
    }
    companion object { const val N = 320; private val MEAN = floatArrayOf(.485f, .456f, .406f); private val SPAN = floatArrayOf(.229f, .224f, .225f) }
}
