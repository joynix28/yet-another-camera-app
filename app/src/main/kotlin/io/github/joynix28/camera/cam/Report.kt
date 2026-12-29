// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.content.ContentValues
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraExtensionCharacteristics
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import io.github.joynix28.camera.core.Lenses

/** Everything the phone says about its cameras, in a file the user can read and send. Nothing in it is about the user. */
object Report {
    fun text(ctx: Context, rig: Rig): String = buildString {
        appendLine("${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE}), Android ${Build.VERSION.RELEASE}, SDK ${Build.VERSION.SDK_INT}"); appendLine(Build.DISPLAY)
        appendLine("listed: ${rig.listed}   answering: ${rig.all.map { it.id }}   together: ${rig.together}"); appendLine("steps: ${rig.steps}")
        val common = rig.all.map { it.keys }.reduceOrNull { a, b -> a intersect b }.orEmpty()
        for (c in rig.all) runCatching {
            appendLine(); appendLine("=== camera ${c.id}${if (c.listed) "" else " (hidden)"} ${if (c.front) "front" else if (c.back) "back" else "other"}  usable=${c.usable}")
            val roles = XiaomiTags.roles(c.c); if (roles.isNotEmpty()) appendLine("xiaomi roles: " + roles.joinToString { "$it ${Lenses.roles[it] ?: ""}" })
            appendLine("level ${c.level}, abilities ${c.abilities.sorted()}, physical ${c.physical}, turn ${c.turn}")
            appendLine("focal ${c.focal} mm (${c.mm.toInt()} mm eq.), f/${c.aperture}, zoom ${c.zoom}, array ${c.array.width()}x${c.array.height()}, nearest ${c.nearest}")
            appendLine("time ${c.times}, iso ${c.isos}, flash ${c.hasFlash}, stabilisation ${c.steady}, hlg ${c.hlg}, rates ${c.rates}")
            val st = c.streams; if (st != null) {
                for ((n, f) in listOf("jpeg" to ImageFormat.JPEG, "yuv" to ImageFormat.YUV_420_888, "raw" to ImageFormat.RAW_SENSOR, "raw10" to ImageFormat.RAW10, "heic" to ImageFormat.HEIC, "jpeg_r" to 0x1005)) { val s = runCatching { st.getOutputSizes(f)?.toList() }.getOrNull().orEmpty(); val h = runCatching { st.getHighResolutionOutputSizes(f)?.toList() }.getOrNull().orEmpty(); if (s.isNotEmpty() || h.isNotEmpty()) appendLine("$n: ${s.sortedByDescending { it.width * it.height }.take(8)}${if (h.isNotEmpty()) " high: $h" else ""}") }
                appendLine("film: ${c.films.map { "${it.w}x${it.h}@${it.fps}" }}"); appendLine("recorder sizes: ${st.getOutputSizes(MediaRecorder::class.java)?.take(12)}"); appendLine("high speed: ${st.highSpeedVideoSizes?.map { s -> "$s ${st.getHighSpeedVideoFpsRangesFor(s).toList()}" }}")
            }
            if (Build.VERSION.SDK_INT >= 31) c.c[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION]?.let { appendLine("full sensor: jpeg ${it.getOutputSizes(ImageFormat.JPEG)?.toList()} yuv ${it.getOutputSizes(ImageFormat.YUV_420_888)?.toList()} raw ${it.getOutputSizes(ImageFormat.RAW_SENSOR)?.toList()}") }
            if (Build.VERSION.SDK_INT >= 31 && c.listed) runCatching { val x = rig.cm.getCameraExtensionCharacteristics(c.id).supportedExtensions; val names = mapOf(CameraExtensionCharacteristics.EXTENSION_AUTOMATIC to "auto", 1 to "face", CameraExtensionCharacteristics.EXTENSION_BOKEH to "bokeh", CameraExtensionCharacteristics.EXTENSION_HDR to "hdr", CameraExtensionCharacteristics.EXTENSION_NIGHT to "night"); appendLine("extensions: ${x.map { names[it] ?: it }}") }
            appendLine("known xiaomi switches: ${XiaomiTags.here(c).map { it.name }}")
            appendLine("own request keys: ${c.keys.filter { !it.startsWith("android.") && it !in common }.sorted()}"); appendLine("own session keys: ${c.sessionKeys.filter { !it.startsWith("android.") }.sorted()}")
        }.onFailure { appendLine("failed: $it") }
        appendLine(); appendLine("vendor request keys on every camera: ${common.filter { !it.startsWith("android.") }.sorted()}")
    }

    /** @return where it is, in Downloads */
    fun save(ctx: Context, text: String): Uri? = runCatching {
        val v = ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, "camera-${Build.DEVICE}-${System.currentTimeMillis() / 1000}.txt"); put(MediaStore.MediaColumns.MIME_TYPE, "text/plain"); put(MediaStore.MediaColumns.RELATIVE_PATH, "Download") }
        ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!.also { u -> ctx.contentResolver.openOutputStream(u)!!.use { it.write(text.toByteArray()) } }
    }.getOrNull()
}
