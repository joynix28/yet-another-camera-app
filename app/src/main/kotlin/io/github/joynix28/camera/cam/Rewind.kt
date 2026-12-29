// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.view.Surface
import java.io.File
import java.nio.ByteBuffer

/** Films all the time and forgets all but the last seconds: what a moving photo needs, since it begins before the button is pressed. */
internal class Rewind(val w: Int, val h: Int) {
    private class Bit(val d: ByteArray, val at: Long, val key: Boolean)
    private val thread = HandlerThread("rewind").apply { start() }; private val bits = ArrayDeque<Bit>(); private var format: MediaFormat? = null; private var keyAt = 0L
    private val codec: MediaCodec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC); val input: Surface

    init {
        val f = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, w, h).apply { setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); setInteger(MediaFormat.KEY_BIT_RATE, 9_000_000); setInteger(MediaFormat.KEY_FRAME_RATE, 30); setFloat(MediaFormat.KEY_I_FRAME_INTERVAL, .5f) }
        codec.setCallback(object : MediaCodec.Callback() {
            override fun onInputBufferAvailable(c: MediaCodec, i: Int) = Unit
            override fun onOutputBufferAvailable(c: MediaCodec, i: Int, x: MediaCodec.BufferInfo) {
                try { val b = c.getOutputBuffer(i); if (b != null && x.size > 0 && x.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) { val d = ByteArray(x.size); b.position(x.offset); b.get(d); synchronized(bits) { bits.addLast(Bit(d, x.presentationTimeUs, x.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0)); while (bits.size > 2 && x.presentationTimeUs - bits.first().at > KEPT) bits.removeFirst() } }; c.releaseOutputBuffer(i, false)
                    // The encoder counts pictures, not time: when they come slowly, it must be asked for one that stands alone.
                    if (x.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME != 0) keyAt = x.presentationTimeUs else if (x.presentationTimeUs - keyAt > 600_000) { keyAt = x.presentationTimeUs; c.setParameters(android.os.Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) }) } } catch (_: IllegalStateException) { }
            }
            override fun onError(c: MediaCodec, e: MediaCodec.CodecException) { Log.w("Rewind", e) }
            override fun onOutputFormatChanged(c: MediaCodec, f: MediaFormat) { synchronized(bits) { format = f } }
        }, Handler(thread.looper))
        try { codec.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); input = codec.createInputSurface(); codec.start() } catch (e: Exception) { codec.release(); thread.quitSafely(); throw e }
    }

    /** Waits for what follows the button, then writes it all. Never on the main thread. @return where the photo stands in the film, in microseconds, or -1 */
    fun write(at: Long, to: File): Long {
        val end = at + AFTER; for (i in 0 until 60) { if (synchronized(bits) { (bits.lastOrNull()?.at ?: 0) >= end }) break; Thread.sleep(50) }
        val f: MediaFormat; val l: List<Bit>; synchronized(bits) { f = format ?: return (-1L).also { Log.w("Rewind", "no format, ${bits.size} pictures") }; val all = bits.toList(); val from = all.indexOfLast { it.key && it.at <= at - BEFORE }.takeIf { it >= 0 } ?: all.indexOfFirst { it.key }; if (from < 0) { Log.w("Rewind", "no key among ${all.size}"); return -1 }; l = all.drop(from).filter { it.at <= end } }
        Log.i("Rewind", "${l.size} pictures, ${(l.last().at - l[0].at) / 1000} ms"); if (l.size < 3) return -1
        val m = MediaMuxer(to.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); try { val t = m.addTrack(f); m.start(); val x = MediaCodec.BufferInfo(); for (b in l) { x.set(0, b.d.size, b.at - l[0].at, if (b.key) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0); m.writeSampleData(t, ByteBuffer.wrap(b.d), x) }; m.stop() } finally { m.release() }
        return (at - l[0].at).coerceAtLeast(0)
    }
    fun close() { runCatching { codec.stop() }; codec.release(); input.release(); thread.quitSafely() }

    companion object { private const val BEFORE = 1_500_000L; private const val AFTER = 1_200_000L; private const val KEPT = 5_000_000L }
}
