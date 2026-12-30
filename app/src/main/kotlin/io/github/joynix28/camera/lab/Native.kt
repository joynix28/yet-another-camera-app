// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.lab

import android.graphics.Bitmap
import android.media.Image
import io.github.joynix28.camera.core.Tone
import java.nio.ByteBuffer

/** The photo lab in C++. Every long is a pointer: use [Frame] and [Stack], which free it once. */
internal object Native {
    init { System.loadLibrary("lab") }

    @JvmStatic external fun frame(w: Int, h: Int, y: ByteBuffer, u: ByteBuffer, v: ByteBuffer, ys: Int, us: Int, vs: Int, up: Int, vp: Int): Long
    @JvmStatic external fun frameOf(b: Bitmap): Long
    @JvmStatic external fun frameFree(f: Long)
    @JvmStatic external fun frameSize(f: Long): IntArray
    @JvmStatic external fun frameBytes(f: Long): ByteArray?
    @JvmStatic external fun frameSharp(f: Long): Float
    @JvmStatic external fun frameThumb(f: Long, turn: Int, w: Int, h: Int): ByteArray?
    @JvmStatic external fun frameScan(f: Long)
    @JvmStatic external fun framePortrait(f: Long, mask: FloatArray, mw: Int, mh: Int, strength: Float, shape: Int)
    @JvmStatic external fun stack(w: Int, h: Int, mix: Int): Long
    @JvmStatic external fun stackAdd(s: Long, f: Long)
    @JvmStatic external fun stackKept(s: Long): Float
    @JvmStatic external fun stackFinish(s: Long, tone: FloatArray): Long
    @JvmStatic external fun frameCrop(f: Long, zoom: Float, ratio: Float, side: Int): Long
    @JvmStatic external fun frameFollow(f: Long, seen: Long, tone: Float, colour: Float)
    @JvmStatic external fun framePaint(f: Long, table: ByteArray, n: Int)
    @JvmStatic external fun frameFinishing(f: Long, vignette: Float, grain: Float)
    @JvmStatic external fun frameQuiet(f: Long, k: Float, black: Float)
    @JvmStatic external fun frameBloom(f: Long, k: Float)
    @JvmStatic external fun frameTrick(f: Long, kind: Int, turn: Int)
    @JvmStatic external fun frameBeauty(f: Long, mask: FloatArray, mw: Int, mh: Int, smooth: Float, glow: Float, even: Float, flat: ByteBuffer?, faces: FloatArray?)
    @JvmStatic external fun frameGrey(y: ByteBuffer, w: Int, h: Int, stride: Int): Long
    @JvmStatic external fun frameMemory(f: Long): ByteBuffer
    @JvmStatic external fun frameTake(f: Long, px: ByteBuffer, y: Int, lines: Int)
    @JvmStatic external fun frameRefine(f: Long, mask: FloatArray, n: Int): ByteArray?
    @JvmStatic external fun frameCut(f: Long, cx: Float, cy: Float, side: Float, angle: Float, n: Int, into: ByteBuffer)
    @JvmStatic external fun pixelsCut(px: ByteBuffer, w: Int, h: Int, cx: Float, cy: Float, side: Float, angle: Float, n: Int, into: ByteBuffer)
    @JvmStatic external fun frameBend(f: Long, x: Float, y: Float, w: Float, h: Float, n: Int, d: FloatArray)
    @JvmStatic external fun frameMakeup(f: Long, points: FloatArray, flat: ByteBuffer, kit: FloatArray, light: Float, paint: Bitmap?)
    @JvmStatic external fun frameWear(f: Long, sheet: Bitmap, corners: FloatArray, bright: Float)
    @JvmStatic external fun frameShine(f: Long): ByteArray?
    @JvmStatic external fun frameInto(f: Long, b: Bitmap): Boolean
    @JvmStatic external fun raw(w: Int, h: Int, cfa: Int, black: FloatArray, white: Float): Long
    @JvmStatic external fun rawAdd(r: Long, b: ByteBuffer, stride: Int)
    @JvmStatic external fun rawFinish(r: Long, gain: FloatArray, ccm: FloatArray, shade: FloatArray?, sw: Int, sh: Int, goal: Float, tone: FloatArray, zoom: Float, want: Int): Long
    @JvmStatic external fun rawFree(r: Long)
    @JvmStatic external fun stackFree(s: Long)
    @JvmStatic external fun sphere(): Long
    @JvmStatic external fun sphereAdd(s: Long, f: Long, turn: Int, w: Int, h: Int, fx: Float, fy: Float, r: FloatArray)
    @JvmStatic external fun sphereSettle(s: Long): Float
    @JvmStatic external fun sphereRender(s: Long, b: Bitmap): Float
    @JvmStatic external fun sphereBand(b: Bitmap): IntArray
    @JvmStatic external fun sphereFill(b: Bitmap)
    @JvmStatic external fun bitmapPaint(b: Bitmap, table: ByteArray, n: Int)
    @JvmStatic external fun sphereFree(s: Long)
    @JvmStatic external fun look(y: ByteBuffer, w: Int, h: Int, stride: Int, overlay: Bitmap?, edges: Boolean, burnt: Boolean): FloatArray
}

/** One picture held outside of Java's memory. */
internal class Frame private constructor(internal var p: Long) : AutoCloseable {
    val w: Int; val h: Int
    init { val s = Native.frameSize(p); w = s[0]; h = s[1] }

    val sharp: Float get() = Native.frameSharp(p)
    fun bytes(): ByteArray = Native.frameBytes(p) ?: throw OutOfMemoryError("frame")
    /** Reduced, upright, three bytes a point. */
    fun thumb(turn: Int, w: Int, h: Int): ByteArray = Native.frameThumb(p, turn, w, h) ?: throw OutOfMemoryError("thumb")
    fun bitmap(turn: Int, w: Int, h: Int): Bitmap {
        val t = thumb(turn, w, h); val px = IntArray(w * h) { val i = it * 3; (0xFF shl 24) or ((t[i].toInt() and 255) shl 16) or ((t[i + 1].toInt() and 255) shl 8) or (t[i + 2].toInt() and 255) }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }
    /** The middle, in another shape, larger or smaller. A new frame: both must be closed. */
    fun crop(zoom: Float, ratio: Float, side: Int) = own(Native.frameCrop(p, zoom, ratio, side))
    /** Takes the light and the colours of the same scene as the phone showed it. */
    fun follow(seen: Frame, tone: Float, colour: Float) = Native.frameFollow(p, seen.p, tone, colour)
    /** @param table see [io.github.joynix28.camera.core.Looks] */
    fun paint(table: ByteArray) = Native.framePaint(p, table, io.github.joynix28.camera.core.Looks.N)
    fun finishing(vignette: Float, grain: Float) = Native.frameFinishing(p, vignette, grain)
    /** The last of the grain, only where there is nothing to see; and blacks that are black. */
    fun quiet(k: Float, black: Float) = Native.frameQuiet(p, k, black)
    /** Lights that spread, 0..1. */
    fun bloom(k: Float) = Native.frameBloom(p, k)
    fun trick(kind: Int, turn: Int) = Native.frameTrick(p, kind, turn)
    /** @param faces those that are known point by point */
    fun beauty(mask: FloatArray, n: Int, smooth: Float, glow: Float, even: Float, flat: Flat? = null, faces: List<io.github.joynix28.camera.core.Face> = emptyList()) = Native.frameBeauty(p, mask, n, n, smooth, glow, even, flat?.raw, if (faces.isEmpty()) null else FloatArray(faces.size * 478 * 3).also { o -> faces.forEachIndexed { i, f -> f.p.copyInto(o, i * 478 * 3) } })
    /** The photo itself, as long as it is open: its light, then its colours. */
    fun memory(): ByteBuffer = Native.frameMemory(p)
    /** Some of its lines, painted anew: four bytes a point, the top one first. */
    fun take(px: ByteBuffer, y: Int, lines: Int) = Native.frameTake(p, px, y, lines)
    class Fine(val a: ByteArray, val w: Int, val h: Int)
    /** Who is in it, with the very edges of the photo. */
    fun refine(c: Person.Cut) = Fine(Native.frameRefine(p, c.a, c.n) ?: throw OutOfMemoryError("mask"), w / 4, h / 4)
    /** A square of the picture, n by n, three bytes a point. See [Faces.Eye]. */
    fun cut(cx: Float, cy: Float, side: Float, angle: Float, n: Int): ByteBuffer = ByteBuffer.allocateDirect(n * n * 3).also { Native.frameCut(p, cx, cy, side, angle, n, it) }
    fun bend(b: io.github.joynix28.camera.core.Shape.Bend) = Native.frameBend(p, b.x, b.y, b.w, b.h, b.n, b.d)
    fun makeup(f: io.github.joynix28.camera.core.Face, flat: Flat, kit: io.github.joynix28.camera.core.Kit, paint: Bitmap?) = Native.frameMakeup(p, f.p, flat.raw, kit.numbers(), f.light, paint)
    fun wear(sheet: Bitmap, corners: FloatArray, bright: Float) = Native.frameWear(p, sheet, corners, bright)
    /** How much each part may shine above paper white, four times smaller. */
    fun shine(): ByteArray = Native.frameShine(p) ?: throw OutOfMemoryError("shine")
    /** As it is stored, not turned. */
    fun bitmap(): Bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { check(Native.frameInto(p, it)) }
    fun scan() = Native.frameScan(p)
    /** The paint of a style, in the order of the viewfinder. The people are dressed apart: see [Person.dress]. */
    fun dress(b: io.github.joynix28.camera.cam.Brush, turn: Int) { if (b.trick > 0) trick(b.trick, turn); bloom(b.bloom); b.table?.let(::paint); finishing(b.vignette, b.grain) }
    /** @param shape 0 round, 1 hexagon, 2 and 3 ovals, 4 swirl */
    fun portrait(mask: FloatArray, n: Int, strength: Float, shape: Int) = Native.framePortrait(p, mask, n, n, strength, shape)
    override fun close() { if (p != 0L) { Native.frameFree(p); p = 0 } }

    companion object {
        /** Copies the image, which can be closed at once. */
        fun of(i: Image): Frame { val (y, u, v) = i.planes; val p = Native.frame(i.width, i.height, y.buffer, u.buffer, v.buffer, y.rowStride, u.rowStride, v.rowStride, u.pixelStride, v.pixelStride); check(p != 0L); return Frame(p) }
        /** Light alone. */
        fun grey(y: ByteBuffer, w: Int, h: Int, stride: Int): Frame { val p = Native.frameGrey(y, w, h, stride); check(p != 0L); return Frame(p) }
        fun of(b: Bitmap): Frame { val c = if (b.config == Bitmap.Config.ARGB_8888) b else b.copy(Bitmap.Config.ARGB_8888, false); val p = Native.frameOf(c); check(p != 0L); return Frame(p) }
        internal fun own(p: Long) = Frame(p)
    }
}

/** What the raw frames cannot say by themselves: the balance and the colours the camera had found. */
internal class Colours(val gain: FloatArray, val ccm: FloatArray, val shade: FloatArray?, val sw: Int, val sh: Int)

/** Raw frames, from the sensor to the photo. */
internal class RawStack(val w: Int, val h: Int, cfa: Int, black: FloatArray, white: Float) : AutoCloseable {
    private var p = Native.raw(w, h, cfa, black, white)
    fun add(i: Image) { val a = i.planes[0]; Native.rawAdd(p, a.buffer, a.rowStride) }
    /** @param goal how bright the viewfinder was, 0..1. @param zoom only the middle, on a finer grid. @param want points asked along the width, 0: as many as the sensor has */
    fun finish(c: Colours, goal: Float, t: Tone, zoom: Float = 1f, want: Int = 0) = Frame.own(Native.rawFinish(p, c.gain, c.ccm, c.shade, c.sw, c.sh, goal, t.numbers(), zoom, want))
    override fun close() { if (p != 0L) { Native.rawFree(p); p = 0 } }
}

private fun Tone.numbers() = floatArrayOf(gain, shadows, highlights, sharpen, colour, chroma, clean, contrast, relief)

internal class Stack(w: Int, h: Int, mix: Mix) : AutoCloseable {
    enum class Mix { MERGE, MEAN, LIGHTEN }
    private var p = Native.stack(w, h, mix.ordinal)
    var count = 0; private set
    val kept: Float get() = Native.stackKept(p)
    fun add(f: Frame) { Native.stackAdd(p, f.p); count++ }
    fun finish(t: Tone) = Frame.own(Native.stackFinish(p, t.numbers()))
    override fun close() { if (p != 0L) { Native.stackFree(p); p = 0 } }
}

internal class Sphere : AutoCloseable {
    private var p = Native.sphere()
    var count = 0; private set
    /** @param r nine numbers: the phone's axes in the world, as Android's rotation vector gives them */
    fun add(f: Frame, turn: Int, w: Int, h: Int, fovX: Float, fovY: Float, r: FloatArray) { Native.sphereAdd(p, f.p, turn, w, h, fovX, fovY, r); count++ }
    fun settle() = Native.sphereSettle(p)
    fun render(b: Bitmap) = Native.sphereRender(p, b)
    override fun close() { if (p != 0L) { Native.sphereFree(p); p = 0 } }
}
