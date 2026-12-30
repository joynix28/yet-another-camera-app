// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.save

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.YuvImage
import android.location.Location
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import io.github.joynix28.camera.lab.Frame
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** A photo or a film this app made. */
data class Shotted(val uri: Uri, val film: Boolean, val time: Long, val name: String, val w: Int, val h: Int) { val sphere get() = name.contains("_360") }

/** What is written beside the picture. */
data class Facts(val time: Long = System.currentTimeMillis(), val turn: Int = 0, val flip: Boolean = false, val iso: Int = 0, val exposure: Long = 0, val aperture: Float = 0f, val focal: Float = 0f, val mm: Int = 0, val place: Location? = null, val note: String? = null)

/** Writes to the phone's gallery, in DCIM/Camera like any other camera, and reads back what this app wrote. */
class Store(private val ctx: Context) {
    private val r = ctx.contentResolver
    private val photos = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val films = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    fun name(prefix: String, time: Long, tail: String = "") = prefix + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date(time)) + tail

    private fun open(film: Boolean, name: String, mime: String, time: Long): Uri {
        val v = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name); put(MediaStore.MediaColumns.MIME_TYPE, mime); put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
            put(MediaStore.MediaColumns.DATE_TAKEN, time); put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        return r.insert(if (film) films else photos, v) ?: throw java.io.IOException("MediaStore refused $name")
    }
    private fun done(u: Uri) { r.update(u, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null) }

    /** Bytes that are already a file: JPEG, HEIC or DNG. */
    fun file(bytes: ByteArray, name: String, ext: String, mime: String, f: Facts, exif: Boolean): Uri {
        val u = open(false, "$name.$ext", mime, f.time)
        try {
            r.openOutputStream(u)!!.use { it.write(bytes) }
            if (exif || f.flip) runCatching { r.openFileDescriptor(u, "rw")!!.use { write(it, f, exif) } }
            // The film of a moving photo comes later: its label is there from the start, empty, while nobody else can see the file.
            if (ext == "jpg" && name.endsWith("_MP")) runCatching { Xmp.into(r.openInputStream(u)!!.use { it.readBytes() }, Xmp.moving(0, 0)) }.getOrNull()?.let { o -> r.openOutputStream(u, "rwt")!!.use { it.write(o) } }
            done(u); return u
        } catch (e: Exception) { r.delete(u, null, null); throw e }
    }

    fun stream(name: String, ext: String, mime: String, time: Long, write: (java.io.OutputStream) -> Unit): Uri {
        val u = open(false, "$name.$ext", mime, time)
        try { r.openOutputStream(u)!!.use(write); done(u); return u } catch (e: Exception) { r.delete(u, null, null); throw e }
    }

    /** @param hdr also writes how much the lights may shine: a screen that can shows them brighter, the others see the same photo as before */
    internal fun frame(p: Frame, name: String, quality: Int, f: Facts, hdr: Boolean = false, border: io.github.joynix28.camera.core.Border = io.github.joynix28.camera.core.Border.NONE, signature: String = ""): Uri {
        if (border != io.github.joynix28.camera.core.Border.NONE && p.w.toLong() * p.h < 30_000_000) { // around the photo as one looks at it: stood up first
            val b = p.bitmap(); val up = if (f.turn == 0 && !f.flip) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postRotate(f.turn.toFloat()); if (f.flip) postScale(-1f, 1f) }, true).also { if (it !== b) b.recycle() }
            val o = Borders.draw(up, border, f, signature.ifBlank { Borders.phone }); return bitmap(o, name, quality, f.copy(turn = 0, flip = false)).also { o.recycle() }
        }
        if (hdr && Build.VERSION.SDK_INT >= 34 && p.w.toLong() * p.h < 27_000_000) runCatching { shining(p, quality) }.onSuccess { return file(it, name, "jpg", "image/jpeg", f, true) }.onFailure { android.util.Log.w("Store", "hdr", it) }
        val o = ByteArrayOutputStream(p.w * p.h / 3)
        check(YuvImage(p.bytes(), ImageFormat.NV21, p.w, p.h, null).compressToJpeg(android.graphics.Rect(0, 0, p.w, p.h), quality, o))
        return file(o.toByteArray(), name, "jpg", "image/jpeg", f, true)
    }

    @androidx.annotation.RequiresApi(34)
    private fun shining(p: Frame, quality: Int): ByteArray {
        val b = p.bitmap(); val w = p.w / 4; val h = p.h / 4; val s = p.shine(); val g = Bitmap.createBitmap(w, h, Bitmap.Config.ALPHA_8)
        val row = java.nio.ByteBuffer.allocate(g.rowBytes * h); for (y in 0 until h) { row.position(y * g.rowBytes); row.put(s, y * w, w) }; row.rewind(); g.copyPixelsFromBuffer(row)
        b.gainmap = android.graphics.Gainmap(g).apply { setRatioMin(1f, 1f, 1f); setRatioMax(SHINE, SHINE, SHINE); setGamma(1f, 1f, 1f); displayRatioForFullHdr = SHINE; minDisplayRatioForHdrTransition = 1f }
        val o = ByteArrayOutputStream(p.w * p.h / 3); check(b.compress(Bitmap.CompressFormat.JPEG, quality, o)); b.recycle(); g.recycle(); return o.toByteArray()
    }

    /**
     * Turns a photo already saved into a moving one: the film goes at the end of the file, then the label kept for it is filled.
     * Nothing is moved nor cut: at any moment, for whoever reads it and whatever happens, the file is a whole photo.
     * @return false when the photo has no such label
     */
    fun animate(u: Uri, film: java.io.File, at: Long): Boolean = r.openFileDescriptor(u, "rw")!!.use { p ->
        val c = java.io.FileInputStream(p.fileDescriptor).channel; val size = c.size(); val head = java.nio.ByteBuffer.allocate(minOf(size, HEAD).toInt()); while (head.hasRemaining()) if (c.read(head, head.position().toLong()) <= 0) break
        val label = Xmp.place(head.array(), head.position()); if (label < 0) return false
        val o = java.io.FileOutputStream(p.fileDescriptor).channel; val v = java.nio.ByteBuffer.wrap(film.readBytes()); val n = v.remaining(); while (v.hasRemaining()) o.write(v, size + v.position()); o.force(false)
        val t = java.nio.ByteBuffer.wrap(Xmp.moving(n, at).toByteArray(Charsets.UTF_8)); while (t.hasRemaining()) o.write(t, label + t.position().toLong()); true
    }
    /** The film is in it. */
    fun moves(u: Uri): Boolean = runCatching { r.openInputStream(u)!!.use { s -> val b = ByteArray(HEAD.toInt()); var n = 0; while (n < b.size) { val k = s.read(b, n, b.size - n); if (k < 0) break; n += k }; String(b, 0, n, Charsets.ISO_8859_1).contains("GCamera:MotionPhoto=\"1\"") } }.getOrDefault(false)

    fun bitmap(b: Bitmap, name: String, quality: Int, f: Facts, xmp: String? = null): Uri {
        val o = ByteArrayOutputStream(b.width * b.height / 3); check(b.compress(Bitmap.CompressFormat.JPEG, quality, o))
        return file(xmp?.let { Xmp.into(o.toByteArray(), it) } ?: o.toByteArray(), name, "jpg", "image/jpeg", f, xmp == null)
    }

    private fun write(p: ParcelFileDescriptor, f: Facts, all: Boolean) {
        val e = ExifInterface(p.fileDescriptor)
        if (all) {
            val t = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).format(Date(f.time)); val zone = SimpleDateFormat("XXX", Locale.US).format(Date(f.time))
            e.setAttribute(ExifInterface.TAG_DATETIME, t); e.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, t); e.setAttribute(ExifInterface.TAG_DATETIME_DIGITIZED, t); e.setAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL, zone)
            e.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER); e.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL); e.setAttribute(ExifInterface.TAG_SOFTWARE, "Yet Another Camera")
            if (f.iso > 0) e.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, "${f.iso}"); if (f.exposure > 0) e.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, "${f.exposure / 1e9}")
            if (f.aperture > 0) e.setAttribute(ExifInterface.TAG_F_NUMBER, "${f.aperture}"); if (f.focal > 0) e.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "${(f.focal * 1000).toInt()}/1000"); if (f.mm > 0) e.setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, "${f.mm}")
            e.setAttribute(ExifInterface.TAG_ORIENTATION, "${when (f.turn) { 90 -> ExifInterface.ORIENTATION_ROTATE_90; 180 -> ExifInterface.ORIENTATION_ROTATE_180; 270 -> ExifInterface.ORIENTATION_ROTATE_270; else -> ExifInterface.ORIENTATION_NORMAL }}")
            f.place?.let(e::setGpsInfo); f.note?.let { e.setAttribute(ExifInterface.TAG_USER_COMMENT, it) }
        }
        if (f.flip) e.flipHorizontally()
        e.saveAttributes()
    }

    /** A film being written. Close it with [keep] or [drop]. */
    class Reel internal constructor(val uri: Uri, val fd: ParcelFileDescriptor)
    fun reel(tail: String = ""): Reel { val t = System.currentTimeMillis(); val u = open(true, name("VID_", t, tail) + ".mp4", "video/mp4", t); return Reel(u, r.openFileDescriptor(u, "rw")!!) }
    fun keep(x: Reel): Uri { runCatching { x.fd.close() }; done(x.uri); return x.uri }
    fun drop(x: Reel) { runCatching { x.fd.close() }; r.delete(x.uri, null, null) }

    /** What this app wrote, the newest first. Android shows an app its own files without any permission. */
    fun list(most: Int = 300): List<Shotted> {
        fun read(film: Boolean): List<Shotted> {
            val out = ArrayList<Shotted>(); val base = if (film) films else photos
            val cols = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_TAKEN, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.WIDTH, MediaStore.MediaColumns.HEIGHT, MediaStore.MediaColumns.DATE_ADDED)
            r.query(base, cols, "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME}=?", arrayOf(ctx.packageName), "${MediaStore.MediaColumns._ID} DESC")?.use { c -> while (c.moveToNext() && out.size < most) { val n = c.getString(2) ?: ""; if (n.endsWith(".dng", true)) continue; out += Shotted(ContentUris.withAppendedId(base, c.getLong(0)), film, c.getLong(1).takeIf { it > 0 } ?: (c.getLong(5) * 1000), n, c.getInt(3), c.getInt(4)) } }
            return out
        }
        return runCatching { (read(false) + read(true)).sortedByDescending { it.time }.take(most) }.getOrDefault(emptyList())
    }
    fun delete(u: Uri) = runCatching { r.delete(u, null, null) > 0 }.getOrDefault(false)

    companion object { const val FOLDER = "DCIM/Camera"; /** Labels stand at the start of the file. */ private const val HEAD = 262_144L; /** About one stop and a half above paper white. */ private const val SHINE = 2.8f }
}

/** The label that tells galleries to show a picture as a sphere. Pure. */
object Xmp {
    fun sphere(fullW: Int, fullH: Int, left: Int, top: Int, w: Int, h: Int) = """<?xpacket begin="﻿" id="W5M0MpCehiHzreSzNTczkc9d"?><x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:GPano="http://ns.google.com/photos/1.0/panorama/" GPano:UsePanoramaViewer="True" GPano:ProjectionType="equirectangular" GPano:StitchingSoftware="Yet Another Camera" GPano:FullPanoWidthPixels="$fullW" GPano:FullPanoHeightPixels="$fullH" GPano:CroppedAreaLeftPixels="$left" GPano:CroppedAreaTopPixels="$top" GPano:CroppedAreaImageWidthPixels="$w" GPano:CroppedAreaImageHeightPixels="$h"/></rdf:RDF></x:xmpmeta><?xpacket end="r"?>"""

    /** The label of a moving photo, as Google describes it. @param size of the film, 0 when it is still to come, @param at where the photo stands in it, in microseconds */
    fun moving(size: Int, at: Long) = wide("""<?xpacket begin="\uFEFF" id="W5M0MpCehiHzreSzNTczkc9d"?><x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:GCamera="http://ns.google.com/photos/1.0/camera/" xmlns:Container="http://ns.google.com/photos/1.0/container/" xmlns:Item="http://ns.google.com/photos/1.0/container/item/" GCamera:MotionPhoto="${if (size > 0) 1 else 0}" GCamera:MotionPhotoVersion="1" GCamera:MotionPhotoPresentationTimestampUs="$at" GCamera:MicroVideo="${if (size > 0) 1 else 0}" GCamera:MicroVideoVersion="1" GCamera:MicroVideoOffset="$size" GCamera:MicroVideoPresentationTimestampUs="$at"><Container:Directory><rdf:Seq><rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="image/jpeg" Item:Semantic="Primary" Item:Length="0" Item:Padding="0"/></rdf:li><rdf:li rdf:parseType="Resource"><Container:Item Item:Mime="video/mp4" Item:Semantic="MotionPhoto" Item:Length="$size" Item:Padding="0"/></rdf:li></rdf:Seq></Container:Directory></rdf:Description></rdf:RDF></x:xmpmeta><?xpacket end="w"?>""".replace("\\uFEFF", "\uFEFF"))

    private val ID = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1)
    /** Every label of a moving photo takes as many bytes, spaces included: it can be written again without moving the photo. */
    private const val ROOM = 1600
    private fun wide(x: String): String { val end = "<?xpacket end="; val n = ROOM - x.toByteArray(Charsets.UTF_8).size; require(n >= 0) { "the label is too long" }; return x.replace(end, " ".repeat(n) + end) }
    /** Where the empty label of a photo starts, or -1. @param n how much of [head] was read */
    fun place(head: ByteArray, n: Int): Int {
        for (i in 0..n - ID.size - ROOM) { var k = 0; while (k < ID.size && head[i + k] == ID[k]) k++; if (k == ID.size && String(head, i + k, ROOM, Charsets.ISO_8859_1).contains("GCamera:MotionPhoto=\"0\"")) return i + k }
        return -1
    }

    /** Puts it at the start of a JPEG, after what must come first: the JFIF segment, then the Exif one. */
    fun into(jpeg: ByteArray, xmp: String): ByteArray {
        require(jpeg.size > 4 && jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte()) { "not a JPEG" }
        val body = ID + xmp.toByteArray(Charsets.UTF_8); val n = body.size + 2; require(n < 65536); var at = 2
        for (m in intArrayOf(0xE0, 0xE1)) if (at + 8 < jpeg.size && jpeg[at] == 0xFF.toByte() && jpeg[at + 1] == m.toByte() && (m == 0xE0 || String(jpeg, at + 4, 4, Charsets.ISO_8859_1) == "Exif")) at += 2 + ((jpeg[at + 2].toInt() and 255) shl 8 or (jpeg[at + 3].toInt() and 255))
        require(at <= jpeg.size) { "not a whole JPEG" }
        return jpeg.copyOfRange(0, at) + byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (n shr 8).toByte(), n.toByte()) + body + jpeg.copyOfRange(at, jpeg.size)
    }
}
