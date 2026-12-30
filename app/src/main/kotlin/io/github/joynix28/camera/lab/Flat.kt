// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.lab

import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.InflaterInputStream

/** A face laid flat: its triangles, and where each kind of make-up goes. Drawn once by tools/face/atlas.py, read as it is by the graphics chip and by face.hpp. */
internal class Flat(ctx: Context) {
    /** The whole file, unpacked, outside of Java's memory. */
    val raw: ByteBuffer = InflaterInputStream(ctx.assets.open("face.bin")).use { it.readBytes() }.let { b -> ByteBuffer.allocateDirect(b.size).order(ByteOrder.nativeOrder()).apply { put(b); rewind() } }
    val triangles = raw.getInt(8); val side = raw.getInt(12); private val kinds = 20 + triangles * 6; private val places = kinds + triangles; private val pictures = places + raw.getInt(4) * 8
    fun corner(t: Int, k: Int) = raw.getShort(20 + (t * 3 + k) * 2).toInt()
    /** 0 skin, 1 the inside of the mouth, 2 an eye. */
    fun kind(t: Int) = raw.get(kinds + t).toInt()
    fun u(i: Int) = raw.getFloat(places + i * 8); fun v(i: Int) = raw.getFloat(places + i * 8 + 4)
    /** Four areas in one picture, side by side, four bytes a point. */
    fun four(k: Int): ByteBuffer = raw.duplicate().apply { position(pictures + k * side * side * 4); limit(pictures + (k + 1) * side * side * 4) }.slice()
}
