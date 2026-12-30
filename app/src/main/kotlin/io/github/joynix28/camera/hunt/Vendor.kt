// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.hunt

import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureRequest
import android.util.Size

/**
 * The maker's own settings, by name. Android lets any app read and write them when the driver has them; what is missing is the names,
 * and they are in assets/driver.txt. A value is written as a letter for its kind and its numbers: i[1], b[99,97], f[1.5], l[0], d[1.0].
 * With "?" every kind is tried, until the driver takes one.
 */
internal object Vendor {
    private val kinds = listOf('b' to ByteArray::class.java, 'i' to IntArray::class.java, 'f' to FloatArray::class.java, 'l' to LongArray::class.java, 'd' to DoubleArray::class.java)
    /** The driver knows the name and says nothing about it. */
    const val MUTE = "-"

    /** @return null when the driver does not know that name */
    fun read(c: CameraCharacteristics, name: String): String? {
        for ((k, t) in kinds) try { return c.get(CameraCharacteristics.Key(name, t))?.let { write(k, it) } ?: MUTE } catch (_: IllegalArgumentException) { return null } catch (_: UnsupportedOperationException) { } catch (_: RuntimeException) { return MUTE }
        return MUTE
    }
    private fun write(k: Char, v: Any) = "$k[" + when (v) { is IntArray -> v.joinToString(","); is ByteArray -> v.joinToString(","); is FloatArray -> v.joinToString(","); is LongArray -> v.joinToString(","); is DoubleArray -> v.joinToString(","); else -> "" } + "]"

    /** What a template already says about it, with its kind. */
    fun kind(b: CaptureRequest.Builder, name: String): String? {
        for ((k, t) in kinds) try { return b.get(CaptureRequest.Key(name, t))?.let { write(k, it) } ?: MUTE } catch (_: IllegalArgumentException) { return null } catch (_: UnsupportedOperationException) { } catch (_: RuntimeException) { return MUTE }
        return MUTE
    }

    /** @return false when the driver would not have it */
    fun put(b: CaptureRequest.Builder, name: String, v: String): Boolean {
        val n = numbers(v)
        for ((k, _) in kinds) if (v[0] == k || v[0] == '?') try {
            when (k) {
                'i' -> b.set(CaptureRequest.Key(name, IntArray::class.java), IntArray(n.size) { n[it].toInt() })
                'b' -> b.set(CaptureRequest.Key(name, ByteArray::class.java), ByteArray(n.size) { n[it].toInt().toByte() })
                'f' -> b.set(CaptureRequest.Key(name, FloatArray::class.java), FloatArray(n.size) { n[it].toFloat() })
                'l' -> b.set(CaptureRequest.Key(name, LongArray::class.java), LongArray(n.size) { n[it].toLong() })
                else -> b.set(CaptureRequest.Key(name, DoubleArray::class.java), DoubleArray(n.size) { n[it] })
            }
            return true
        } catch (_: IllegalArgumentException) { return false } catch (_: UnsupportedOperationException) { } catch (_: RuntimeException) { return false }
        return false
    }
    /** @return the names that were refused */
    fun put(b: CaptureRequest.Builder, all: Map<String, String>): List<String> = all.filter { !put(b, it.key, it.value) }.keys.toList()

    fun numbers(v: String): List<Double> = v.substringAfter('[').substringBefore(']').split(',').mapNotNull { it.trim().toDoubleOrNull() }
    fun words(s: String) = "b[" + (s.toByteArray(Charsets.US_ASCII) + 0).joinToString(",") + "]"

    /** Lists of sizes, written by four: format, width, height, 0 for a picture that comes out. */
    data class Offer(val format: Int, val size: Size)
    fun offers(v: String?): List<Offer> = if (v == null || v == MUTE) emptyList() else numbers(v).map { it.toInt() }.chunked(4).filter { it.size == 4 && it[3] == 0 && it[1] > 0 && it[2] > 0 }.map { Offer(it[0], Size(it[1], it[2])) }.distinct()
    val lists = listOf("org.codeaurora.qcamera3.quadra_cfa.availableStreamConfigurations", "xiaomi.scaler.availableStreamConfigurations", "com.xiaomi.scaler.availableStreamConfigurations", "xiaomi.scaler.availableSuperResolutionStreamConfigurations", "com.xiaomi.scaler.availableSuperResolutionStreamConfigurations", "xiaomi.scaler.availableHeicStreamConfigurations")
}
