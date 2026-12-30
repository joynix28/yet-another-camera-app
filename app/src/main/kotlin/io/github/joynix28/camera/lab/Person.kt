// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.lab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import io.github.joynix28.camera.cam.Brush
import io.github.joynix28.camera.core.Back
import io.github.joynix28.camera.core.Face
import io.github.joynix28.camera.core.Kit
import io.github.joynix28.camera.core.Mask
import io.github.joynix28.camera.core.Pose
import io.github.joynix28.camera.core.Trick
import org.tensorflow.lite.Interpreter
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/** Tells the people from the rest, and knows their faces. MediaPipe's models, on the phone, nothing is sent anywhere. */
internal class Person(private val ctx: Context) {
    /** What was found in a picture: [n] by [n], 1 on it, 0 behind it, and in between where hair lets the light through. */
    class Cut(val a: FloatArray, val n: Int, /** Somebody, or else an animal or a thing. */ val somebody: Boolean) { /** How much of the picture it takes. */ val share: Float = a.average().toFloat() }

    private var wide: Matte? = null; private var calm: Matte? = null; private val thing by lazy { Thing(ctx) }; private val quick by lazy { Matte(ctx, N) }
    /** The first and smallest network, for phones where the good one is too slow for the viewfinder. */
    private val small by lazy { Interpreter(ctx.assets.openFd("person.tflite").use { a -> FileInputStream(a.fileDescriptor).use { it.channel.map(FileChannel.MapMode.READ_ONLY, a.startOffset, a.declaredLength) } }, Interpreter.Options().setNumThreads(4)) }
    private val big = Any()

    /** Who is in a photo, or what when there is nobody. Laid out like the picture, not turned. Null when nothing stands out. @param things nobody will do too */
    fun cut(f: Frame, turn: Int, things: Boolean): Cut? = synchronized(big) {
        // It was taught on films: the same picture seen several times is better understood. From afar first, to know what is somebody, then closely, for the hair.
        val y = calm ?: Matte(ctx, N).also { calm = it }; val x = wide ?: Matte(ctx, 512).also { wide = it }; val n = x.n
        fun see(m: Matte, times: Int): FloatArray { val rgb = f.thumb(turn, m.n, m.n); val all = FloatArray(rgb.size) { (rgb[it].toInt() and 255) / 255f }; var a = all; for (k in 0 until times) { m.given.put(all); a = m.look() }; return a }
        y.forget(); see(y, if (poor) 2 else 3); x.learn(y); val a = see(x, if (poor) 1 else 2)
        val c = Cut(a, n, true); if (c.share >= FEW) return Cut(Turns.back(a, n, turn), n, true); if (!things) return null
        val m = f.thumb(turn, Thing.N, Thing.N); thing.look { m[it].toInt() and 255 }?.let { Cut(Turns.back(it, Thing.N, turn), Thing.N, false) }
    }
    /** The large networks are given back while nobody takes photos. */
    fun rest() = synchronized(big) { wide?.close(); wide = null; calm?.close(); calm = null }

    // The viewfinder: what it saw a moment ago helps, unless the world has changed.
    private var seenAt = 0L; private var seenTurn = 0; private val paces = FloatArray(12); private var looks = 0; @Volatile private var poor = false; private val top = FloatArray(N * N); private val bytes = ByteArray(N * N * 4); private val reds = FloatArray(N * N * 3)
    /** The first look takes a while: the network is read. */
    @Synchronized fun wake() { runCatching { quick.look(top); quick.forget() }.onFailure { poor = true; io.github.joynix28.camera.cam.Journal.note("! people", it) } }
    /**
     * Who is in the viewfinder. Four bytes a point, the bottom line first, head up; the answer is in the same order.
     * @param another the same picture, [Thing.N] by [Thing.N], when an animal or a thing will do
     */
    @Synchronized fun live(px: ByteBuffer, turn: Int, another: ByteBuffer?): Cut {
        val now = System.nanoTime(); if ((now - seenAt > 700_000_000L || turn != seenTurn) && !poor) quick.forget(); seenTurn = turn
        if (poor) little { i -> val p = i / 3; px.get(((N - 1 - p / N) * N + p % N) * 4 + i % 3).toInt() and 255 }
        else { px.rewind(); px.get(bytes); var o = 0; for (y in N - 1 downTo 0) { var q = y * N * 4; for (x in 0 until N) { reds[o++] = (bytes[q].toInt() and 255) / 255f; reds[o++] = (bytes[q + 1].toInt() and 255) / 255f; reds[o++] = (bytes[q + 2].toInt() and 255) / 255f; q += 4 } }; quick.given.put(reds); quick.look(top); if (looks < paces.size) paced((System.nanoTime() - now) / 1e6f) }
        seenAt = System.nanoTime(); val c = Cut(FloatArray(N * N) { k -> top[(N - 1 - k / N) * N + k % N] }, N, true); if (c.share >= FEW) return c
        another?.let { q -> val n = Thing.N; thing.look { i -> val p = i / 3; q.get(((n - 1 - p / n) * n + p % n) * 4 + i % 3).toInt() and 255 }?.let { a -> return Cut(FloatArray(n * n) { k -> a[(n - 1 - k / n) * n + k % n] }, n, false) } }
        return c
    }
    /** A phone that starts an app has much to do: what counts is what it can do, not how long it took once. */
    private fun paced(ms: Float) { paces[looks++] = ms; val all = paces.take(looks).sorted(); poor = looks == 3 && all[0] > 160f || looks == paces.size && all[looks / 2] > 55f; if (poor || looks == paces.size) io.github.joynix28.camera.cam.Journal.note("people: ${all.joinToString(" ") { it.toInt().toString() }} ms${if (poor) ", the small network from now on" else ""}") }
    /** The small network, its edges made as clear as they can be. */
    private inline fun little(rgb: (Int) -> Int): FloatArray { val i = ByteBuffer.allocateDirect(N * N * 12).order(ByteOrder.nativeOrder()); for (k in 0 until N * N * 3) i.putFloat(rgb(k) / 255f); i.rewind(); val o = ByteBuffer.allocateDirect(N * N * 4).order(ByteOrder.nativeOrder()); small.run(i, o); o.rewind(); o.asFloatBuffer().get(top); for (k in top.indices) { val v = ((top[k] - .3f) / .4f).coerceIn(0f, 1f); top[k] = v * v * (3 - 2 * v) }; return top }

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
    // Those of the viewfinder again, when nothing is painted on them: only to know when everybody smiles.
    private val grin by lazy { Faces(ctx) }; private var grinned: List<Face> = emptyList()
    /** @return how much the most serious of them smiles, 0..1; null when there is nobody */
    fun smile(f: Frame, turn: Int): Float? { grinned = grin.follow({ x, y, side, angle, n -> f.cut(x, y, side, angle, n) }, f.w, f.h, up(turn), 3, grinned, 4, true); return grinned.filter { it.half > maxOf(f.w, f.h) * .025f }.minOfOrNull { it.smile } }
    /** Somebody has both eyes closed. Those who are far away are not looked at. */
    fun asleep(f: Frame): Boolean = faces(f, 0).any { it.half > maxOf(f.w, f.h) * .03f && it.eyes < .42f }
    /** The first look takes a while: the networks are read. */
    fun warm() { runCatching { watch.warm(); flat }.onFailure { io.github.joynix28.camera.cam.Journal.note("! faces", it) } }

    /** The shape first, then the colours, then what is worn; those behind first. @param flip the picture will be turned over @return the faces, where they are now */
    private fun adorn(f: Frame, all: List<Face>, k: Mask, flip: Boolean): List<Face> {
        var l = all.sortedBy { it.half }; if (!k.shape.none) for (i in l.indices) { val b = k.shape.bend(l[i]) ?: continue; f.bend(b); l = l.map(b::move) }
        val paint = k.worn.paint?.let(::sheet); if (!k.kit.none || paint != null) for (x in l) f.makeup(x, flat, k.kit, paint)
        for (x in l) { val p = Pose(x); for (w in k.worn.parts) sheet(w.sheet)?.let { b -> f.wear(b, w.corners(x, p, b.height / b.width.toFloat(), flip), bright(x)) } }; return l
    }

    /**
     * What is behind them out of focus, their skin smoothed, their faces as they are wanted. @return false when nothing stands out
     * @param flip the picture will be turned over before it is seen @param known the faces, when somebody has already looked for them
     */
    fun dress(f: Frame, turn: Int, b: Brush, blur: Boolean, flip: Boolean = false, known: List<Face>? = null): Boolean {
        var l = if (b.faces) known ?: runCatching { faces(f, turn) }.onFailure { io.github.joynix28.camera.cam.Journal.note("! faces", it) }.getOrDefault(emptyList()) else emptyList(); if (b.masked) l = adorn(f, l, b.mask, flip); met = l.size
        val far = blur && b.blur > 0; if (!b.face && !far) return true; val c = cut(f, turn, far)
        if (b.face && (c?.somebody == true || l.isNotEmpty())) f.beauty(c?.a ?: FloatArray(16), if (c == null) 4 else c.n, b.smooth, b.glow, b.even, flat, l); if (c == null) return !far
        if (far) f.portrait(c.a, c.n, b.blur, when (b.bokeh) { io.github.joynix28.camera.core.Bokeh.ROUND -> 0; io.github.joynix28.camera.core.Bokeh.HEXAGON -> 1; io.github.joynix28.camera.core.Bokeh.CINEMA -> if (turn % 180 == 0) 2 else 3; io.github.joynix28.camera.core.Bokeh.SWIRL -> 4 })
        return true
    }

    // ---- scenes
    private val dark by lazy { Dark(ctx) }
    val assets: android.content.res.AssetManager get() = ctx.assets
    private val ownFile = java.io.File(ctx.filesDir, "back.jpg"); private var own: Bitmap? = null
    /** The picture the user puts behind people. */
    fun backdrop(): Bitmap? = synchronized(ownFile) { own ?: (if (ownFile.exists()) runCatching { BitmapFactory.decodeFile(ownFile.path) }.getOrNull() else null)?.also { own = it } }
    fun backdrop(b: Bitmap) { synchronized(ownFile) { ownFile.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 92, it) }; own = b } }
    /** What is behind somebody is replaced, then the whole is painted again, by the graphics chip. @return false when it could not */
    fun scene(f: Frame, b: Brush, turn: Int, time: Float = android.os.SystemClock.uptimeMillis() % 1_000_000 / 1000f): Boolean {
        if (b.scenes.isEmpty()) return true; val c = if (b.back != Back.NONE || b.scene.who) runCatching { cut(f, turn, true) }.onFailure { io.github.joynix28.camera.cam.Journal.note("! people", it) }.getOrNull() else null
        val names = if (c == null) b.scenes.filter { !it.startsWith("back/") } else b.scenes; return names.isEmpty() || dark.paint(f, names, c, turn, time, Back.pick(b.tint), if (b.back == Back.OWN) backdrop() else null)
    }
    /** The same for the tricks that the photo lab knows by itself. */
    fun tryTrick(b: Bitmap, kind: Int): Bitmap = Frame.of(b).use { f -> f.trick(kind, 0); f.bitmap() }
    /** A small picture with each of these scenes, told one by one. */
    fun tryScenes(b: Bitmap, names: List<String>, tint: Int, stopped: () -> Boolean, each: (String, Bitmap) -> Unit) {
        // Those that need nobody come at once.
        val (first, then) = names.partition { n -> n.startsWith("trick/") && Trick.entries.none { it.scene == n && it.who } }; if (first.isNotEmpty()) dark.tries(b, first, null, 4.4f, Back.pick(tint), null, stopped, each); if (then.isEmpty() || stopped()) return
        val c = glance(b); dark.tries(b, if (c == null) then.filter { !it.startsWith("back/") } else then, c, 4.4f, Back.pick(tint), backdrop(), stopped, each) }
    /** Who, or what, is in a small picture: less finely, and faster. */
    private fun glance(b: Bitmap): Cut? = Frame.of(b).use { f -> val rgb = f.thumb(0, N, N); val c = synchronized(this) { val a = if (poor) little { i -> rgb[i].toInt() and 255 } else { quick.forget(); for (k in 0 until 2) { val g = quick.given; for (x in rgb) g.put((x.toInt() and 255) / 255f); quick.look(top) }; quick.forget(); top }; Cut(a.copyOf(), N, true) }; if (c.share >= FEW) c else cut(f, 0, true) }

    /** How many faces were made up in the last photo. */
    @Volatile var met = 0; private set

    /** The largest face of a picture with each of these, side by side in small pictures. Null when there is none. */
    fun tries(b: Bitmap, kits: List<Kit>, n: Int = 176): List<Bitmap>? {
        val g = Frame.of(b).use { f -> val x = faces(f, 0).maxByOrNull { it.half } ?: return null; val side = x.half * 3f; val u = x.x(168) - side / 2; val v = x.y(168) - side * .42f; val px = f.cut(u + side / 2, v + side / 2, side, 0f, n); val c = IntArray(n * n) { i -> (255 shl 24) or ((px.get(i * 3).toInt() and 255) shl 16) or ((px.get(i * 3 + 1).toInt() and 255) shl 8) or (px.get(i * 3 + 2).toInt() and 255) }; Bitmap.createBitmap(c, n, n, Bitmap.Config.ARGB_8888) to x.moved(u, v, n / side) }
        return kits.map { k -> if (k.none) g.first else Frame.of(g.first).use { f -> f.makeup(g.second, flat, k, null); f.bitmap() } }
    }

    companion object {
        const val N = 256; /** Less of the picture than this is nobody. */ const val FEW = .02f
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
