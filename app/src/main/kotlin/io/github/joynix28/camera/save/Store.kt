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
            done(u); return u
        } catch (e: Exception) { r.delete(u, null, null); throw e }
    }

    fun stream(name: String, ext: String, mime: String, time: Long, write: (java.io.OutputStream) -> Unit): Uri {
        val u = open(false, "$name.$ext", mime, time)
        try { r.openOutputStream(u)!!.use(write); done(u); return u } catch (e: Exception) { r.delete(u, null, null); throw e }
    }

    internal fun frame(p: Frame, name: String, quality: Int, f: Facts): Uri {
        val o = ByteArrayOutputStream(p.w * p.h / 3)
        check(YuvImage(p.bytes(), ImageFormat.NV21, p.w, p.h, null).compressToJpeg(android.graphics.Rect(0, 0, p.w, p.h), quality, o))
        return file(o.toByteArray(), name, "jpg", "image/jpeg", f, true)
    }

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

    companion object { const val FOLDER = "DCIM/Camera" }
}

/** The label that tells galleries to show a picture as a sphere. Pure. */
object Xmp {
    fun sphere(fullW: Int, fullH: Int, left: Int, top: Int, w: Int, h: Int) = """<?xpacket begin="﻿" id="W5M0MpCehiHzreSzNTczkc9d"?><x:xmpmeta xmlns:x="adobe:ns:meta/"><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#"><rdf:Description rdf:about="" xmlns:GPano="http://ns.google.com/photos/1.0/panorama/" GPano:UsePanoramaViewer="True" GPano:ProjectionType="equirectangular" GPano:StitchingSoftware="Yet Another Camera" GPano:FullPanoWidthPixels="$fullW" GPano:FullPanoHeightPixels="$fullH" GPano:CroppedAreaLeftPixels="$left" GPano:CroppedAreaTopPixels="$top" GPano:CroppedAreaImageWidthPixels="$w" GPano:CroppedAreaImageHeightPixels="$h"/></rdf:RDF></x:xmpmeta><?xpacket end="r"?>"""

    /** Puts it right after the start of a JPEG. */
    fun into(jpeg: ByteArray, xmp: String): ByteArray {
        require(jpeg.size > 4 && jpeg[0] == 0xFF.toByte() && jpeg[1] == 0xD8.toByte()) { "not a JPEG" }
        val body = "http://ns.adobe.com/xap/1.0/\u0000".toByteArray(Charsets.ISO_8859_1) + xmp.toByteArray(Charsets.UTF_8); val n = body.size + 2; require(n < 65536)
        // The JFIF segment, when there is one, must stay first.
        var at = 2; if (jpeg[2] == 0xFF.toByte() && jpeg[3] == 0xE0.toByte()) at = 4 + ((jpeg[4].toInt() and 255) shl 8 or (jpeg[5].toInt() and 255))
        return jpeg.copyOfRange(0, at) + byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (n shr 8).toByte(), n.toByte()) + body + jpeg.copyOfRange(at, jpeg.size)
    }
}
