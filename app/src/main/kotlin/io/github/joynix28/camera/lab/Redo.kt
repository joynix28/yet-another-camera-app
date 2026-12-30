// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.lab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.exifinterface.media.ExifInterface
import io.github.joynix28.camera.cam.Brush
import io.github.joynix28.camera.cam.Journal
import io.github.joynix28.camera.cam.Painter
import io.github.joynix28.camera.core.Border
import io.github.joynix28.camera.save.Borders
import io.github.joynix28.camera.save.Facts
import io.github.joynix28.camera.save.Store
import java.nio.ByteBuffer

/** Paints what was already taken, with the same brush as the viewfinder. What is given is never touched: something new is written. */
internal class Redo(private val ctx: Context, private val store: Store, private val person: Person) {

    /** Reads a photo head up, no larger than asked. */
    private fun read(u: Uri, most: Int): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ctx.contentResolver, u)) { d, i, _ -> d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE; val m = maxOf(i.size.width, i.size.height); if (m > most) { val k = most / m.toFloat(); d.setTargetSize((i.size.width * k).toInt(), (i.size.height * k).toInt()) } }

    /** What the photo would become, small. */
    fun taste(b: Bitmap, brush: Brush, border: Border, facts: Facts, name: String): Bitmap = Frame.of(b).use { f -> person.dress(f, 0, brush, true, known = if (brush.faces) faces(b, f) else null); person.scene(f, brush, 0); f.dress(brush, 0); Borders.draw(f.bitmap(), border, facts, name.ifBlank { Borders.phone }) }
    /** The faces of the photo that is being tried: they do not move from one try to the next. */
    private var looked: Pair<java.lang.ref.WeakReference<Bitmap>, List<io.github.joynix28.camera.core.Face>>? = null
    private fun faces(b: Bitmap, f: Frame) = looked?.takeIf { it.first.get() === b }?.second ?: person.faces(f, 0).also { looked = java.lang.ref.WeakReference(b) to it }
    /** What was written beside a photo when it was taken. */
    fun facts(u: Uri, time: Long): Facts { val was = runCatching { ctx.contentResolver.openInputStream(u)!!.use { ExifInterface(it) } }.getOrNull(); fun n(t: String) = was?.getAttributeDouble(t, 0.0) ?: 0.0
        return Facts(time, 0, false, n(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY).toInt(), (n(ExifInterface.TAG_EXPOSURE_TIME) * 1e9).toLong(), n(ExifInterface.TAG_F_NUMBER).toFloat(), n(ExifInterface.TAG_FOCAL_LENGTH).toFloat(), n(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM).toInt()) }

    fun photo(u: Uri, brush: Brush, quality: Int, shines: Boolean, border: Border = Border.NONE, name: String = ""): Uri {
        val f = read(u, if (brush.scenes.isEmpty()) 9000 else 6000).let { b -> Frame.of(b).also { b.recycle() } }; val now = System.currentTimeMillis()
        val facts = facts(u, now)
        return f.use { person.dress(it, 0, brush, true); check(person.scene(it, brush, 0)) { "the scene could not be painted" }; it.dress(brush, 0); store.frame(it, store.name("IMG_", now, "_EDIT"), quality, facts, shines, border, name) }
    }

    /** One picture of a film, to choose by. */
    fun still(u: Uri, most: Int): Bitmap? = MediaMetadataRetriever().let { m -> try { ctx.contentResolver.openFileDescriptor(u, "r")!!.use { m.setDataSource(it.fileDescriptor) }; val ms = m.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0; m.getScaledFrameAtTime(ms * 400, MediaMetadataRetriever.OPTION_CLOSEST, most, most)?.let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) } } finally { m.release() } }

    /**
     * Picture by picture: read, painted, written. The sound is copied as it is.
     * @return null when it was stopped
     */
    fun film(u: Uri, brush: Brush, progress: (Float) -> Unit, stopped: () -> Boolean): Uri? {
        val eyes = MediaExtractor(); val ears = MediaExtractor(); var dec: MediaCodec? = null; var enc: MediaCodec? = null; var mux: MediaMuxer? = null; var into: android.view.Surface? = null; val painter = Painter(person); val reel = store.reel("_EDIT"); var good = false; val from = SystemClock.uptimeMillis(); var n = 0
        try {
            for (x in listOf(eyes, ears)) x.setDataSource(ctx, u, null)
            fun find(x: MediaExtractor, kind: String) = (0 until x.trackCount).firstOrNull { x.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith(kind) == true }
            val v = find(eyes, "video/") ?: throw java.io.IOException("no picture in it"); val f = eyes.getTrackFormat(v); eyes.selectTrack(v); val a = find(ears, "audio/"); a?.let(ears::selectTrack)
            fun MediaFormat.int(k: String, d: Int) = if (containsKey(k)) runCatching { getInteger(k) }.getOrDefault(d) else d
            val w = f.getInteger(MediaFormat.KEY_WIDTH); val h = f.getInteger(MediaFormat.KEY_HEIGHT); val turn = f.int(MediaFormat.KEY_ROTATION, 0); val long = (if (f.containsKey(MediaFormat.KEY_DURATION)) f.getLong(MediaFormat.KEY_DURATION) else 1L).coerceAtLeast(1); val fps = f.int(MediaFormat.KEY_FRAME_RATE, 30).coerceIn(10, 240)
            val size = runCatching { ctx.contentResolver.openFileDescriptor(u, "r")!!.use { it.statSize } }.getOrDefault(0L); val bits = maxOf(f.int(MediaFormat.KEY_BIT_RATE, 0).toLong(), size * 8_000_000L / long, 6_000_000L).coerceAtMost(120_000_000L).toInt()
            // Painted head up by us, whatever the decoder would do by itself; and in ordinary light, since the brush is.
            f.setInteger(MediaFormat.KEY_ROTATION, 0); if (Build.VERSION.SDK_INT >= 31 && f.int(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO) != MediaFormat.COLOR_TRANSFER_SDR_VIDEO) f.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
            fun coder(mime: String): MediaCodec { val c = MediaCodec.createEncoderByType(mime); try { c.configure(MediaFormat.createVideoFormat(mime, w, h).apply { setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); setInteger(MediaFormat.KEY_BIT_RATE, bits); setInteger(MediaFormat.KEY_FRAME_RATE, fps); setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1); setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709); setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED); setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO) }, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE); return c } catch (e: Exception) { c.release(); throw e } }
            val e = if (f.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_VIDEO_HEVC) runCatching { coder(MediaFormat.MIMETYPE_VIDEO_HEVC) }.getOrElse { coder(MediaFormat.MIMETYPE_VIDEO_AVC) } else coder(MediaFormat.MIMETYPE_VIDEO_AVC); enc = e
            painter.brush = brush; val screen = painter.open(w, h, turn, false, true); painter.film(e.createInputSurface().also { into = it }, w, h).getOrThrow(); e.start()
            val d = MediaCodec.createDecoderByType(f.getString(MediaFormat.KEY_MIME)!!); dec = d; d.configure(f, screen, null, 0); d.start()
            val m = MediaMuxer(reel.fd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4); mux = m; m.setOrientationHint(turn); var pictures = -1; var sound = -1; val info = MediaCodec.BufferInfo(); val said = MediaCodec.BufferInfo(); val cup = ByteBuffer.allocateDirect(1 shl 18); var fed = false; var drawn = false; var ended = false; var heard = a == null
            /** The sound goes along with the pictures, so that the film can be read from the start. */
            fun sound(until: Long) { while (!heard && sound >= 0) { val t = ears.sampleTime; if (t < 0) { heard = true; return }; if (t > until) return; cup.clear(); val k = ears.readSampleData(cup, 0); if (k < 0) { heard = true; return }; info.set(0, k, t, if (ears.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0); m.writeSampleData(sound, cup, info); ears.advance() } }
            fun write(wait: Long) { while (true) { val i = e.dequeueOutputBuffer(info, wait); if (i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) { pictures = m.addTrack(e.outputFormat); if (a != null) sound = runCatching { m.addTrack(ears.getTrackFormat(a)) }.getOrDefault(-1); if (sound < 0) heard = true; m.start(); continue }; if (i < 0) return
                val b = e.getOutputBuffer(i)!!; if (info.size > 0 && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0 && pictures >= 0) { val t = info.presentationTimeUs; m.writeSampleData(pictures, b, info); progress((t / long.toFloat()).coerceIn(0f, .99f)); if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) ended = true; e.releaseOutputBuffer(i, false); sound(t); if (ended) return; continue }
                if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) ended = true; e.releaseOutputBuffer(i, false); if (ended) return } }
            var still = SystemClock.uptimeMillis()
            while (!ended) {
                if (stopped()) return null; if (SystemClock.uptimeMillis() - still > 15_000) throw java.io.IOException("the film no longer moves, after $n pictures")
                if (!fed) { val i = d.dequeueInputBuffer(2_000); if (i >= 0) { val k = eyes.readSampleData(d.getInputBuffer(i)!!, 0); if (k < 0) { d.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fed = true } else { d.queueInputBuffer(i, 0, k, eyes.sampleTime, 0); eyes.advance() } } }
                if (!drawn) { val i = d.dequeueOutputBuffer(said, 2_000); if (i >= 0) { val last = said.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0; val had = painter.count; d.releaseOutputBuffer(i, said.size > 0)
                    // One at a time: the next is not shown before this one is painted, or it would be lost.
                    if (said.size > 0) { val t = SystemClock.uptimeMillis(); while (painter.count == had && SystemClock.uptimeMillis() - t < 1500) Thread.sleep(1); if (painter.count > had) n++; still = SystemClock.uptimeMillis() }; if (last) { drawn = true; e.signalEndOfInputStream() } } }
                write(if (drawn) 10_000 else 0)
            }
            sound(Long.MAX_VALUE); m.stop(); good = n > 0; Journal.note("painted again: $n pictures of ${w}x$h turned $turn in ${SystemClock.uptimeMillis() - from} ms"); progress(1f)
        } finally {
            runCatching { dec?.stop() }; dec?.release(); runCatching { painter.quit() }; runCatching { enc?.stop() }; enc?.release(); into?.release(); runCatching { mux?.release() }; eyes.release(); ears.release(); if (!good) store.drop(reel)
        }
        return store.keep(reel)
    }
}
