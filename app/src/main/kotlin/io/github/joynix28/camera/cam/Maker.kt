// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.annotation.SuppressLint
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraExtensionCharacteristics
import android.hardware.camera2.CameraExtensionSession
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.ExtensionSessionConfiguration
import android.hardware.camera2.params.OutputConfiguration
import android.os.Build
import android.util.Log
import android.util.Size
import android.view.Surface
import androidx.annotation.RequiresApi
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.Ratio
import java.util.concurrent.Executor
import kotlin.math.abs

/**
 * The maker's own processing, by the door Android made for it (camera extensions): the phone takes the frames it wants, joins them
 * its own way and gives back a finished photo. What it does inside is the maker's business, and so is the quality.
 */
@RequiresApi(31)
internal class Maker(private val d: CameraDevice, cm: CameraManager, private val ext: Int, private val screen: Surface, private val photo: Surface, private val exec: Executor, private val ready: (Maker) -> Unit, private val failed: () -> Unit, private val read: (TotalCaptureResult) -> Unit) {
    private val x = cm.getCameraExtensionCharacteristics(d.id); private var s: CameraExtensionSession? = null; @Volatile private var over = false
    /** What this processing listens to; the rest it decides by itself. */
    private val keys: Set<String> = if (Build.VERSION.SDK_INT >= 33) runCatching { x.getAvailableCaptureRequestKeys(ext).map { it.name }.toSet() }.getOrDefault(emptySet()) else setOf(CaptureRequest.CONTROL_ZOOM_RATIO.name, CaptureRequest.CONTROL_AF_MODE.name, CaptureRequest.CONTROL_AF_REGIONS.name, CaptureRequest.CONTROL_AF_TRIGGER.name)
    fun hears(k: CaptureRequest.Key<*>) = k.name in keys
    fun <T : Any> CaptureRequest.Builder.ask(k: CaptureRequest.Key<T>, v: T) { if (hears(k) || k == CaptureRequest.JPEG_ORIENTATION || k == CaptureRequest.JPEG_QUALITY) runCatching { set(k, v) } }

    init {
        d.createExtensionSession(ExtensionSessionConfiguration(ext, listOf(OutputConfiguration(screen), OutputConfiguration(photo)), exec, object : CameraExtensionSession.StateCallback() {
            override fun onConfigured(v: CameraExtensionSession) { if (over) { runCatching { v.close() }; return }; s = v; ready(this@Maker) }
            override fun onConfigureFailed(v: CameraExtensionSession) { if (!over) failed() }
        }))
    }

    private open inner class Hear : CameraExtensionSession.ExtensionCaptureCallback() { override fun onCaptureResultAvailable(v: CameraExtensionSession, q: CaptureRequest, r: TotalCaptureResult) = read(r) }

    fun show(set: Maker.(CaptureRequest.Builder) -> Unit) { val v = s ?: return; val b = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW); b.addTarget(screen); set(b); v.setRepeatingRequest(b.build(), exec, Hear()) }
    /** Once, without a photo: focus here. */
    fun once(set: Maker.(CaptureRequest.Builder) -> Unit) { val v = s ?: return; val b = d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW); b.addTarget(screen); set(b); v.capture(b.build(), exec, Hear()) }
    fun shoot(set: Maker.(CaptureRequest.Builder) -> Unit, taken: () -> Unit, progress: (Int) -> Unit, lost: () -> Unit) {
        val v = s ?: return lost(); val b = d.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE); b.addTarget(photo); set(b)
        v.capture(b.build(), exec, object : Hear() {
            override fun onCaptureStarted(v: CameraExtensionSession, q: CaptureRequest, t: Long) = taken()
            override fun onCaptureFailed(v: CameraExtensionSession, q: CaptureRequest) = lost()
            override fun onCaptureProcessProgressed(v: CameraExtensionSession, q: CaptureRequest, p: Int) = progress(p)
        })
    }
    fun close() { over = true; s?.let { runCatching { it.stopRepeating() }; runCatching { it.close() } }; s = null }

    companion object {
        fun wants(m: Mode): Int? = when (m) { Mode.AUTO, Mode.MACRO -> CameraExtensionCharacteristics.EXTENSION_AUTOMATIC; Mode.NIGHT -> CameraExtensionCharacteristics.EXTENSION_NIGHT; Mode.PORTRAIT -> CameraExtensionCharacteristics.EXTENSION_BOKEH; else -> null }
        /** The strength of its blur can be chosen. */
        fun adjustable(cm: CameraManager, id: String) = Build.VERSION.SDK_INT >= 34 && runCatching { cm.getCameraExtensionCharacteristics(id).getAvailableCaptureRequestKeys(CameraExtensionCharacteristics.EXTENSION_BOKEH).any { it.name == CaptureRequest.EXTENSION_STRENGTH.name } }.getOrDefault(false)
        private fun fits(s: Size, r: Ratio) = abs(s.width.toFloat() / s.height - r.w.toFloat() / r.h) < .02f
        fun view(cm: CameraManager, id: String, ext: Int, r: Ratio): Size? = runCatching { val l = cm.getCameraExtensionCharacteristics(id).getExtensionSupportedSizes(ext, SurfaceTexture::class.java); l.filter { it.width <= 1920 && fits(it, r) }.maxByOrNull { it.width } ?: l.filter { it.width <= 1920 }.maxByOrNull { it.width * it.height } }.getOrNull()
        fun photo(cm: CameraManager, id: String, ext: Int, r: Ratio, format: Int): Size? = runCatching { val l = cm.getCameraExtensionCharacteristics(id).getExtensionSupportedSizes(ext, format); (l.filter { fits(it, r) }.ifEmpty { l }).maxByOrNull { it.width.toLong() * it.height } }.getOrNull()
        /** For the check-up: what it can do and what it listens to. */
        @SuppressLint("NewApi") fun describe(cm: CameraManager, id: String): List<String> = runCatching { val x = cm.getCameraExtensionCharacteristics(id); x.supportedExtensions.map { e -> val n = mapOf(0 to "auto", 1 to "face", 2 to "bokeh", 3 to "hdr", 4 to "night")[e] ?: "$e"
            fun sizes(f: Int) = runCatching { x.getExtensionSupportedSizes(e, f).sortedByDescending { it.width * it.height }.take(3).toString() }.getOrDefault("-")
            "extension $n: view ${runCatching { x.getExtensionSupportedSizes(e, SurfaceTexture::class.java).take(4) }.getOrNull()} jpeg ${sizes(256)} yuv ${sizes(35)} jpeg_r ${sizes(0x1005)}" + (if (Build.VERSION.SDK_INT >= 33) " keys ${runCatching { x.getAvailableCaptureRequestKeys(e).map { it.name.removePrefix("android.") }.sorted() }.getOrNull()} results ${runCatching { x.getAvailableCaptureResultKeys(e).size }.getOrNull()}" else "") } }.getOrElse { listOf("extensions failed: $it") }
    }
}
