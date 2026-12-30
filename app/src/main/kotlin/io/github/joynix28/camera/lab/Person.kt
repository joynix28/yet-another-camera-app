// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.lab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.joynix28.camera.cam.Brush
import io.github.joynix28.camera.core.Face
import io.github.joynix28.camera.core.Kit
import io.github.joynix28.camera.core.Mask
import io.github.joynix28.camera.core.Pose
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** Tells the people from the rest, and knows their faces. MediaPipe's models, on the phone, nothing is sent anywhere. */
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

    // ---- faces
    val flat by lazy { Flat(ctx) }
    /** Two sets of networks: a photo being finished does not hold the viewfinder back. */
    private val faces by lazy { Faces(ctx) }; private val watch by lazy { Faces(ctx) }
    private val sheets = HashMap<String, Bitmap?>()
    /** Something that is worn, see tools/face/worn.py. */
    fun sheet(name: String): Bitmap? = synchronized(sheets) { sheets.getOrPut(name) { runCatching { ctx.assets.open("worn/$name.webp").use { BitmapFactory.decodeStream(it) } }.getOrNull()?.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) } } }
    /** Every face of a photo, in its points. @param turn how it must be turned to stand head up */
    fun faces(f: Frame, turn: Int): List<Face> = faces.all({ x, y, side, angle, n -> f.cut(x, y, side, angle, n) }, f.w, f.h, up(turn), 3)
    /** The faces of the viewfinder, one picture after the other. The square cuts have four bytes a point. */
    fun follow(eye: Faces.Eye, w: Int, h: Int, turn: Int, before: List<Face>, most: Int, look: Boolean): List<Face> = watch.follow(eye, w, h, up(turn), 4, before, most, look)
    /** The first look takes a while: the networks are read. */
    fun warm() { runCatching { watch.warm(); flat }.onFailure { io.github.joynix28.camera.cam.Journal.note("! faces", it) } }

    /** The shape first, then the colours, then what is worn; those behind first. @param flip the picture will be turned over @return the faces, where they are now */
    private fun adorn(f: Frame, all: List<Face>, k: Mask, flip: Boolean): List<Face> {
        var l = all.sortedBy { it.half }; if (!k.shape.none) for (i in l.indices) { val b = k.shape.bend(l[i]) ?: continue; f.bend(b); l = l.map(b::move) }
        val paint = k.worn.paint?.let(::sheet); if (!k.kit.none || paint != null) for (x in l) f.makeup(x, flat, k.kit, paint)
        for (x in l) { val p = Pose(x); for (w in k.worn.parts) sheet(w.sheet)?.let { b -> f.wear(b, w.corners(x, p, b.height / b.width.toFloat(), flip), bright(x)) } }; return l
    }

    /**
     * What is behind them out of focus, their skin smoothed, their faces as they are wanted. @return false when nobody is there
     * @param flip the picture will be turned over before it is seen @param known the faces, when somebody has already looked for them
     */
    fun dress(f: Frame, turn: Int, b: Brush, blur: Boolean, flip: Boolean = false, known: List<Face>? = null): Boolean {
        var l = if (b.faces) known ?: runCatching { faces(f, turn) }.onFailure { io.github.joynix28.camera.cam.Journal.note("! faces", it) }.getOrDefault(emptyList()) else emptyList(); if (b.masked) l = adorn(f, l, b.mask, flip); met = l.size
        if (!b.face && !(blur && b.blur > 0)) return true; val m = mask(f, turn); val some = m.average() >= .02
        if (b.face && (some || l.isNotEmpty())) f.beauty(m, N, b.smooth, b.glow, b.even, flat, l); if (!some) return false
        if (blur && b.blur > 0) f.portrait(m, N, b.blur, when (b.bokeh) { io.github.joynix28.camera.core.Bokeh.ROUND -> 0; io.github.joynix28.camera.core.Bokeh.HEXAGON -> 1; io.github.joynix28.camera.core.Bokeh.CINEMA -> if (turn % 180 == 0) 2 else 3; io.github.joynix28.camera.core.Bokeh.SWIRL -> 4 })
        return true
    }

    /** For the viewfinder: four bytes a point, the bottom line first, and the answer in the same order. */
    @Synchronized fun live(px: ByteBuffer): FloatArray {
        val i = ByteBuffer.allocateDirect(N * N * 3 * 4).order(ByteOrder.nativeOrder()); for (y in N - 1 downTo 0) for (x in 0 until N) { val q = (y * N + x) * 4; for (k in 0..2) i.putFloat((px.get(q + k).toInt() and 255) / 255f) }; i.rewind()
        val o = ByteBuffer.allocateDirect(N * N * 4).order(ByteOrder.nativeOrder()); net.run(i, o); o.rewind(); val f = o.asFloatBuffer()
        return FloatArray(N * N) { k -> f.get((N - 1 - k / N) * N + k % N) }
    }

    /** How many faces were made up in the last photo. */
    @Volatile var met = 0; private set

    /** The largest face of a picture with each of these, side by side in small pictures. Null when there is none. */
    fun tries(b: Bitmap, kits: List<Kit>, n: Int = 176): List<Bitmap>? {
        val g = Frame.of(b).use { f -> val x = faces(f, 0).maxByOrNull { it.half } ?: return null; val side = x.half * 3f; val u = x.x(168) - side / 2; val v = x.y(168) - side * .42f; val px = f.cut(u + side / 2, v + side / 2, side, 0f, n); val c = IntArray(n * n) { i -> (255 shl 24) or ((px.get(i * 3).toInt() and 255) shl 16) or ((px.get(i * 3 + 1).toInt() and 255) shl 8) or (px.get(i * 3 + 2).toInt() and 255) }; Bitmap.createBitmap(c, n, n, Bitmap.Config.ARGB_8888) to x.moved(u, v, n / side) }
        return kits.map { k -> if (k.none) g.first else Frame.of(g.first).use { f -> f.makeup(g.second, flat, k, null); f.bitmap() } }
    }

    companion object {
        const val N = 256
        /** Where the right side of a picture that stands head up points in the one that does not. */
        private fun up(turn: Int) = -turn * (Math.PI / 180).toFloat()
        /** What is worn takes the light of the scene, but never disappears. The same in Mirror. */
        fun bright(f: Face) = (.45f + f.light * .75f).coerceAtMost(1f)
    }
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
