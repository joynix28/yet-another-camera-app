// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.lab

import android.content.Context
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** Tells the people from the rest. MediaPipe's selfie model, on the phone, nothing is sent anywhere. */
internal class Person(private val ctx: Context) {
    private val net by lazy {
        val map = ctx.assets.openFd("person.tflite").use { a -> FileInputStream(a.fileDescriptor).use { it.channel.map(FileChannel.MapMode.READ_ONLY, a.startOffset, a.declaredLength) } }
        Interpreter(map, Interpreter.Options().setNumThreads(4))
    }

    /** @return [N] by [N], 1 on a person, laid out like the picture: not turned */
    @Synchronized fun mask(f: Frame, turn: Int): FloatArray {
        val rgb = f.thumb(turn, N, N)
        val i = ByteBuffer.allocateDirect(N * N * 3 * 4).order(ByteOrder.nativeOrder()); for (b in rgb) i.putFloat((b.toInt() and 255) / 255f); i.rewind()
        val o = ByteBuffer.allocateDirect(N * N * 4).order(ByteOrder.nativeOrder()); net.run(i, o); o.rewind()
        val up = FloatArray(N * N); o.asFloatBuffer().get(up)
        return Turns.back(up, N, turn)
    }

    /** What is behind them out of focus, their skin smoothed. @return false when nobody is there */
    fun dress(f: Frame, turn: Int, b: io.github.joynix28.camera.cam.Brush, blur: Boolean): Boolean {
        if (!b.face && !(blur && b.blur > 0)) return true; val m = mask(f, turn); if (m.average() < .02) return false
        if (b.face) f.beauty(m, N, b.smooth, b.glow, b.even)
        if (blur && b.blur > 0) f.portrait(m, N, b.blur, when (b.bokeh) { io.github.joynix28.camera.core.Bokeh.ROUND -> 0; io.github.joynix28.camera.core.Bokeh.HEXAGON -> 1; io.github.joynix28.camera.core.Bokeh.CINEMA -> if (turn % 180 == 0) 2 else 3; io.github.joynix28.camera.core.Bokeh.SWIRL -> 4 })
        return true
    }

    /** For the viewfinder: four bytes a point, the bottom line first, and the answer in the same order. */
    @Synchronized fun live(px: ByteBuffer): FloatArray {
        val i = ByteBuffer.allocateDirect(N * N * 3 * 4).order(ByteOrder.nativeOrder()); for (y in N - 1 downTo 0) for (x in 0 until N) { val q = (y * N + x) * 4; for (k in 0..2) i.putFloat((px.get(q + k).toInt() and 255) / 255f) }; i.rewind()
        val o = ByteBuffer.allocateDirect(N * N * 4).order(ByteOrder.nativeOrder()); net.run(i, o); o.rewind(); val f = o.asFloatBuffer()
        return FloatArray(N * N) { k -> f.get((N - 1 - k / N) * N + k % N) }
    }

    companion object { const val N = 256 }
}

/** Pure. */
internal object Turns {
    /** Undoes a clockwise turn of a square. */
    fun back(a: FloatArray, n: Int, turn: Int): FloatArray = if (turn == 0) a else FloatArray(a.size) { i ->
        val x = i % n; val y = i / n // where in the picture that was not turned
        val (ux, uy) = when (turn) { 90 -> (n - 1 - y) to x; 180 -> (n - 1 - x) to (n - 1 - y); else -> y to (n - 1 - x) }
        a[uy * n + ux]
    }
}
