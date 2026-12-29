// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.lab

import android.graphics.Bitmap
import android.media.Image
import java.nio.ByteBuffer

/** The photo lab in C++. Every long is a pointer: use [Frame] and [Stack], which free it once. */
internal object Native {
    init { System.loadLibrary("lab") }

    @JvmStatic external fun frame(w: Int, h: Int, y: ByteBuffer, u: ByteBuffer, v: ByteBuffer, ys: Int, us: Int, vs: Int, up: Int, vp: Int): Long
    @JvmStatic external fun frameFree(f: Long)
    @JvmStatic external fun frameSize(f: Long): IntArray
    @JvmStatic external fun frameBytes(f: Long): ByteArray?
    @JvmStatic external fun frameSharp(f: Long): Float
    @JvmStatic external fun frameThumb(f: Long, turn: Int, w: Int, h: Int): ByteArray?
    @JvmStatic external fun frameScan(f: Long)
    @JvmStatic external fun framePortrait(f: Long, mask: FloatArray, mw: Int, mh: Int, strength: Float)
    @JvmStatic external fun stack(w: Int, h: Int, mix: Int): Long
    @JvmStatic external fun stackAdd(s: Long, f: Long)
    @JvmStatic external fun stackKept(s: Long): Float
    @JvmStatic external fun stackFinish(s: Long, gain: Float, shadows: Float, highlights: Float, sharpen: Float, colour: Float, chroma: Int): Long
    @JvmStatic external fun stackFree(s: Long)
    @JvmStatic external fun sphere(): Long
    @JvmStatic external fun sphereAdd(s: Long, f: Long, turn: Int, w: Int, h: Int, fx: Float, fy: Float, r: FloatArray)
    @JvmStatic external fun sphereSettle(s: Long): Float
    @JvmStatic external fun sphereRender(s: Long, b: Bitmap): Float
    @JvmStatic external fun sphereBand(b: Bitmap): IntArray
    @JvmStatic external fun sphereFill(b: Bitmap)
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
    fun scan() = Native.frameScan(p)
    fun portrait(mask: FloatArray, mw: Int, mh: Int, strength: Float) = Native.framePortrait(p, mask, mw, mh, strength)
    override fun close() { if (p != 0L) { Native.frameFree(p); p = 0 } }

    companion object {
        /** Copies the image, which can be closed at once. */
        fun of(i: Image): Frame { val (y, u, v) = i.planes; val p = Native.frame(i.width, i.height, y.buffer, u.buffer, v.buffer, y.rowStride, u.rowStride, v.rowStride, u.pixelStride, v.pixelStride); check(p != 0L); return Frame(p) }
        internal fun own(p: Long) = Frame(p)
    }
}

internal data class Tone(val gain: Float = 1f, val shadows: Float = 0f, val highlights: Float = 0f, val sharpen: Float = 0f, val colour: Float = 1f, val chroma: Int = 0)

internal class Stack(w: Int, h: Int, mix: Mix) : AutoCloseable {
    enum class Mix { MERGE, MEAN, LIGHTEN }
    private var p = Native.stack(w, h, mix.ordinal)
    var count = 0; private set
    val kept: Float get() = Native.stackKept(p)
    fun add(f: Frame) { Native.stackAdd(p, f.p); count++ }
    fun finish(t: Tone) = Frame.own(Native.stackFinish(p, t.gain, t.shadows, t.highlights, t.sharpen, t.colour, t.chroma))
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
