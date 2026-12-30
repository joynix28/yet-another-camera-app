// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.hunt

import android.annotation.SuppressLint
import android.graphics.BitmapRegionDecoder
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.HardwareBuffer
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Range
import android.util.Size
import android.view.Surface
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Asks a camera for one thing at a time, in the way it is told to, and looks at what comes: a photo, a film, or the effect of a setting.
 * It works in the app, and in the helper that Shizuku runs with the rights of the debugging shell. Every call waits: never on the main thread.
 */
internal class Prober(private val cm: CameraManager, private val note: (String) -> Unit) : AutoCloseable {
    private val thread = HandlerThread("prober").apply { start() }; private val h = Handler(thread.looper); private val ex = Executor { h.post(it) }
    private val eyes = HandlerThread("prober eyes").apply { start() }; private val eh = Handler(eyes.looper)
    @Volatile var stop = false; private val unknown = HashSet<String>()

    /** What came of it. @param detail 1 for a picture sharp down to its smallest points, about .5 for one that was enlarged */
    class Got(val ok: Boolean, val why: String, val ms: Long = 0, val light: Float = 0f, val detail: Float = 0f, val fps: Float = 0f) {
        fun json(): JSONObject = JSONObject().put("ok", ok).put("why", why).put("ms", ms).put("light", light.toDouble()).put("detail", detail.toDouble()).put("fps", fps.toDouble())
        override fun toString() = if (!ok) "no, $why${if (fps > 0) " %.1f/s".format(fps) else ""}" else if (fps > 0) "yes, %.1f/s".format(fps) else "yes, $ms ms, light ${light.toInt()}, detail %.2f".format(detail)
        companion object { fun of(o: JSONObject) = Got(o.getBoolean("ok"), o.optString("why"), o.optLong("ms"), o.optDouble("light").toFloat(), o.optDouble("detail").toFloat(), o.optDouble("fps").toFloat()) }
    }

    // ---------------------------------------------------------------- opening

    private class Held(val d: CameraDevice, val c: CameraCharacteristics) { @Volatile var dead: String? = null; val closed = CountDownLatch(1) }

    @SuppressLint("MissingPermission")
    private fun open(id: String, times: Int = 3): Held? {
        val c = runCatching { cm.getCameraCharacteristics(id) }.getOrNull() ?: return null
        for (n in 1..times) {
            if (stop) return null; val got = CountDownLatch(1); var x: Held? = null; var why = "no answer"; var late = false
            try {
                cm.openCamera(id, object : CameraDevice.StateCallback() {
                    override fun onOpened(d: CameraDevice) { if (late) { d.close(); return }; x = Held(d, c); got.countDown() }
                    override fun onDisconnected(d: CameraDevice) { why = "disconnected"; x?.dead = why; d.close(); got.countDown() }
                    override fun onError(d: CameraDevice, e: Int) { why = "the driver fell, error $e"; x?.dead = why; d.close(); got.countDown() }
                    override fun onClosed(d: CameraDevice) { x?.closed?.countDown() }
                }, h)
                got.await(4, TimeUnit.SECONDS)
            } catch (e: Exception) { why = short(e) }
            x?.takeIf { it.dead == null }?.let { return it }; late = true
            if (n == times) note("camera $id does not open: $why") else Thread.sleep(500L * n)
        }
        return null
    }
    private fun shut(x: Held) { runCatching { x.d.close() }; x.closed.await(2500, TimeUnit.MILLISECONDS); if (x.dead != null) Thread.sleep(1500) else Thread.sleep(40) }
    fun opens(id: String): Boolean = open(id, 1)?.also(::shut) != null

    /** Which of these settings the driver knows. */
    fun known(id: String, names: List<String>): Set<String> { val x = open(id) ?: return emptySet(); return try { val b = x.d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW); names.filter { Vendor.kind(b, it) != null }.toSet() } catch (e: Exception) { note("known: ${short(e)}"); emptySet() } finally { shut(x) } }

    private fun out(s: Surface, lens: String?) = OutputConfiguration(s).also { if (lens != null) it.setPhysicalCameraId(lens) }
    private fun session(x: Held, mode: Int, outs: List<OutputConfiguration>, first: CaptureRequest.Builder): CameraCaptureSession? {
        val got = CountDownLatch(1); var s: CameraCaptureSession? = null
        val conf = SessionConfiguration(mode, outs, ex, object : CameraCaptureSession.StateCallback() { override fun onConfigured(q: CameraCaptureSession) { s = q; got.countDown() }; override fun onConfigureFailed(q: CameraCaptureSession) = got.countDown() })
        conf.sessionParameters = first.build(); x.d.createCaptureSession(conf); got.await(7, TimeUnit.SECONDS); return s
    }

    /** A viewfinder that nobody looks at. */
    private fun view(c: CameraCharacteristics, wide: Boolean): ImageReader {
        val all = c[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]?.getOutputSizes(SurfaceTexture::class.java)?.toList().orEmpty(); val shape = if (wide) 16f / 9 else 4f / 3
        val z = all.filter { abs(it.width.toFloat() / it.height - shape) < .02f && it.width <= 1920 && it.height <= 1440 }.maxByOrNull { it.width } ?: all.filter { it.width <= 1920 }.maxByOrNull { it.width * it.height } ?: Size(1280, 720)
        return ImageReader.newInstance(z.width, z.height, ImageFormat.PRIVATE, 4, HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_COMPOSER_OVERLAY).apply { setOnImageAvailableListener({ r -> runCatching { r.acquireLatestImage()?.close() } }, eh) }
    }

    private fun request(x: Held, template: Int, session: Map<String, String>, fps: Int): CaptureRequest.Builder {
        val b = x.d.createCaptureRequest(template); val film = template == CameraDevice.TEMPLATE_RECORD; b.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO); b.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_ON)
        val af = if (film) CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO else CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE; if (x.c[CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES]?.contains(af) == true) b.set(CaptureRequest.CONTROL_AF_MODE, af)
        val all = x.c[CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES]?.toList().orEmpty()
        b.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, if (film) Range(fps, fps) else all.filter { it.upper == fps }.minByOrNull { it.lower } ?: all.firstOrNull() ?: Range(fps, fps)); b.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF)
        val no = Vendor.put(b, session).filter(unknown::add); if (no.isNotEmpty()) note("not known here: ${no.joinToString()}"); return b
    }

    private fun film(x: Held, w: Way) = request(x, CameraDevice.TEMPLATE_RECORD, w.session, w.fps).also { if (w.steady) it.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON) }

    /** Follows a session: how many pictures came, and whether the light has settled. */
    private class Eye : CameraCaptureSession.CaptureCallback() {
        @Volatile var n = 0; @Volatile var ae: Int? = null; @Volatile var failed: String? = null; private val first = CountDownLatch(1)
        override fun onCaptureCompleted(s: CameraCaptureSession, q: CaptureRequest, r: TotalCaptureResult) { n++; ae = r[CaptureResult.CONTROL_AE_STATE]; first.countDown() }
        override fun onCaptureFailed(s: CameraCaptureSession, q: CaptureRequest, f: CaptureFailure) { failed = "the photo failed, reason ${f.reason}" }
        fun settle(least: Int, most: Long): Boolean {
            if (!first.await(4500, TimeUnit.MILLISECONDS)) return false; val end = SystemClock.uptimeMillis() + most
            while (SystemClock.uptimeMillis() < end) { val a = ae; if (n >= least && (a == null || a == CaptureResult.CONTROL_AE_STATE_CONVERGED || a == CaptureResult.CONTROL_AE_STATE_FLASH_REQUIRED || a == CaptureResult.CONTROL_AE_STATE_LOCKED)) break; Thread.sleep(30) }
            return true
        }
        fun more(k: Int, most: Long) { val to = n + k; val end = SystemClock.uptimeMillis() + most; while (n < to && SystemClock.uptimeMillis() < end) Thread.sleep(15) }
    }

    // ---------------------------------------------------------------- the three questions

    /** One photo asked in that way. */
    fun photo(w: Way): Got {
        val x = open(w.camera) ?: return Got(false, "camera ${w.camera} does not open"); var s: CameraCaptureSession? = null; val old = ArrayList<ImageReader>()
        try {
            val v = view(x.c, w.w > w.h * 1.5f).also(old::add); val big = ImageReader.newInstance(w.w, w.h, w.format, 2, if (w.usage != 0L) w.usage else HardwareBuffer.USAGE_CPU_READ_OFTEN).also(old::add); val came = ArrayBlockingQueue<Image>(1)
            big.setOnImageAvailableListener({ r -> runCatching { r.acquireNextImage() }.getOrNull()?.let { if (!came.offer(it)) it.close() } }, eh)
            s = session(x, w.mode, listOf(out(v.surface, w.lens), out(big.surface, w.lens)), request(x, CameraDevice.TEMPLATE_PREVIEW, w.session, 30)) ?: return Got(false, x.dead ?: "session refused")
            val eye = Eye(); s.setRepeatingRequest(request(x, CameraDevice.TEMPLATE_PREVIEW, w.session, 30).also { it.addTarget(v.surface) }.build(), eye, h); if (!eye.settle(12, 1800)) return Got(false, x.dead ?: "nothing in the viewfinder")
            val b = request(x, CameraDevice.TEMPLATE_STILL_CAPTURE, w.session + w.still, 30); b.addTarget(big.surface); b.set(CaptureRequest.JPEG_QUALITY, 95.toByte()); val shot = Eye(); val t = SystemClock.uptimeMillis(); s.capture(b.build(), shot, h)
            var i: Image? = null; while (i == null && SystemClock.uptimeMillis() - t < 9000 && x.dead == null && shot.failed == null && !stop) i = came.poll(200, TimeUnit.MILLISECONDS)
            if (i == null) return Got(false, x.dead ?: shot.failed ?: "no photo"); val ms = SystemClock.uptimeMillis() - t
            return i.use { p -> val a = middle(p) ?: return Got(false, "a photo nobody can read, ${p.width}x${p.height}", ms); val light = a.average().toFloat(); val spread = a.maxOrNull()!! - a.minOrNull()!!
                if (p.width != w.w || p.height != w.h) Got(false, "another size, ${p.width}x${p.height}", ms) else if (light < 2 || spread < 3) Got(false, "an empty photo, light ${light.toInt()}", ms, light) else Got(true, "", ms, light, detail(a)) }
        } catch (e: Exception) { return Got(false, x.dead ?: short(e)) } finally { runCatching { s?.close() }; shut(x); old.forEach { r -> eh.post { runCatching { r.close() } } } }
    }

    /** A film asked in that way, a second and a half of it, counted. */
    fun film(w: Way): Got {
        val x = open(w.camera) ?: return Got(false, "camera ${w.camera} does not open"); var s: CameraCaptureSession? = null; val old = ArrayList<ImageReader>()
        try {
            val v = view(x.c, w.w > w.h * 1.5f).also(old::add); val times = ArrayList<Long>(); val tape = ImageReader.newInstance(w.w, w.h, ImageFormat.PRIVATE, 8, HardwareBuffer.USAGE_VIDEO_ENCODE).also(old::add)
            tape.setOnImageAvailableListener({ r -> runCatching { r.acquireNextImage()?.use { i -> synchronized(times) { times += i.timestamp } } } }, eh)
            s = session(x, w.mode, listOf(out(v.surface, w.lens), out(tape.surface, w.lens)), film(x, w)) ?: return Got(false, x.dead ?: "session refused")
            val eye = Eye(); s.setRepeatingRequest(film(x, w).also { it.addTarget(v.surface); it.addTarget(tape.surface) }.build(), eye, h); if (!eye.settle(w.fps / 2, 1200)) return Got(false, x.dead ?: "nothing in the viewfinder")
            synchronized(times) { times.clear() }; Thread.sleep(1500); val l = synchronized(times) { times.distinct().sorted() }; if (x.dead != null) return Got(false, x.dead!!); if (l.size < 5) return Got(false, "no picture for the film")
            val fps = ((l.size - 1) * 1e9 / (l.last() - l.first())).toFloat(); return Got(fps > w.fps * .93f, if (fps > w.fps * .93f) "" else "too slow", fps = fps)
        } catch (e: Exception) { return Got(false, x.dead ?: short(e)) } finally { runCatching { s?.close() }; shut(x); old.forEach { r -> eh.post { runCatching { r.close() } } } }
    }

    /**
     * The picture, measured after each of these settings in the same session. Null: nothing came.
     * @param hold light and white stay as they were at first, so that only the setting can make a difference
     */
    fun looks(w: Way, each: List<Map<String, String>>, hold: Boolean): List<FloatArray?> {
        val none = each.map { null }; val x = open(w.camera) ?: return none; var s: CameraCaptureSession? = null; val old = ArrayList<ImageReader>()
        try {
            val v = view(x.c, false).also(old::add); val all = x.c[CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP]?.getOutputSizes(ImageFormat.YUV_420_888)?.toList().orEmpty()
            val z = all.filter { it.width in 480..1280 }.minByOrNull { abs(it.width - 640) + abs(it.width * 3 - it.height * 4) } ?: Size(640, 480); val r = ImageReader.newInstance(z.width, z.height, ImageFormat.YUV_420_888, 3).also(old::add); val seen = ArrayBlockingQueue<FloatArray>(4); val want = java.util.concurrent.atomic.AtomicBoolean(false)
            r.setOnImageAvailableListener({ q -> runCatching { q.acquireLatestImage()?.use { i -> if (want.get()) seen.offer(measure(i)) } } }, eh)
            s = session(x, w.mode, listOf(out(v.surface, w.lens), out(r.surface, w.lens)), request(x, CameraDevice.TEMPLATE_PREVIEW, w.session, 30)) ?: return none
            fun show(m: Map<String, String>, held: Boolean) = request(x, CameraDevice.TEMPLATE_PREVIEW, w.session + m, 30).also { it.addTarget(v.surface); it.addTarget(r.surface); if (held) { it.set(CaptureRequest.CONTROL_AE_LOCK, true); it.set(CaptureRequest.CONTROL_AWB_LOCK, true) } }.build()
            val eye = Eye(); s.setRepeatingRequest(show(emptyMap(), false), eye, h); if (!eye.settle(26, 2200)) return none
            return each.map { m -> if (stop || x.dead != null) null else { s!!.setRepeatingRequest(show(m, hold), eye, h); eye.more(12, 1500); seen.clear(); want.set(true); val l = List(4) { seen.poll(900, TimeUnit.MILLISECONDS) }.filterNotNull(); want.set(false); if (l.isEmpty()) null else FloatArray(l[0].size) { k -> l.map { it[k] }.average().toFloat() } } }
        } catch (e: Exception) { note("looks: ${short(e)}"); return none } finally { runCatching { s?.close() }; shut(x); old.forEach { q -> eh.post { runCatching { q.close() } } } }
    }

    // ---------------------------------------------------------------- looking

    /** The middle of a photo, 768 points each way, as light. */
    private fun middle(p: Image): IntArray? {
        val n = minOf(768, p.width, p.height); val x0 = (p.width - n) / 2; val y0 = (p.height - n) / 2; val b = p.planes[0].buffer
        return when (p.format) {
            ImageFormat.JPEG -> { val a = ByteArray(b.remaining()).also { b.get(it) }; val d = if (android.os.Build.VERSION.SDK_INT >= 31) BitmapRegionDecoder.newInstance(a, 0, a.size) else @Suppress("DEPRECATION") BitmapRegionDecoder.newInstance(a, 0, a.size, false); d ?: return null; val m = d.decodeRegion(Rect(x0, y0, x0 + n, y0 + n), null); val px = IntArray(n * n); m.getPixels(px, 0, n, 0, 0, n, n); m.recycle(); d.recycle(); IntArray(n * n) { val c = px[it]; ((c shr 16 and 255) * 77 + (c shr 8 and 255) * 150 + (c and 255) * 29) shr 8 } }
            ImageFormat.YUV_420_888 -> { val row = p.planes[0].rowStride; val step = p.planes[0].pixelStride; IntArray(n * n) { b.get((y0 + it / n) * row + (x0 + it % n) * step).toInt() and 255 } }
            // One colour out of the four, so that the mosaic does not pass for detail.
            ImageFormat.RAW_SENSOR -> { val row = p.planes[0].rowStride; val k = n / 2; val o = b.order(java.nio.ByteOrder.LITTLE_ENDIAN); val a = IntArray(k * k) { o.getShort(((y0 and 1.inv()) + it / k * 2) * row + ((x0 and 1.inv()) + it % k * 2) * 2).toInt() and 0xFFFF }; val top = a.maxOrNull()!!.coerceAtLeast(1); IntArray(k * k) { a[it] * 255 / top } }
            else -> null
        }
    }
    /** From one point to the next, against from one to the one after: an enlarged picture changes half as much. */
    private fun detail(a: IntArray): Float { val n = sqrt(a.size.toDouble()).toInt(); var one = 0L; var two = 0L; for (y in 0 until n) for (x in 0 until n - 2) { val i = y * n + x; one += abs(a[i + 1] - a[i]); two += abs(a[i + 2] - a[i]) }; return if (two == 0L) 0f else one.toFloat() / two }

    /** Light, spread, blacks, whites, blue, red, colour, edges. */
    private fun measure(i: Image): FloatArray {
        val y = i.planes[0]; val u = i.planes[1]; val v = i.planes[2]; val hist = IntArray(256); var m = 0.0; var q = 0.0; var e = 0.0; var n = 0
        for (r in 4 until i.height - 4 step 3) for (c in 4 until i.width - 6 step 3) { val a = y.buffer.get(r * y.rowStride + c * y.pixelStride).toInt() and 255; val b = y.buffer.get(r * y.rowStride + (c + 2) * y.pixelStride).toInt() and 255; hist[a]++; m += a; q += a * a; e += abs(a - b); n++ }
        var cu = 0.0; var cv = 0.0; var cc = 0.0; var k = 0; for (r in 2 until i.height / 2 - 2 step 3) for (c in 2 until i.width / 2 - 2 step 3) { val a = (u.buffer.get(r * u.rowStride + c * u.pixelStride).toInt() and 255) - 128; val b = (v.buffer.get(r * v.rowStride + c * v.pixelStride).toInt() and 255) - 128; cu += a; cv += b; cc += sqrt((a * a + b * b).toDouble()); k++ }
        fun part(p: Float): Float { var s = 0; for (x in 0..255) { s += hist[x]; if (s >= n * p) return x.toFloat() }; return 255f }
        m /= n; return floatArrayOf(m.toFloat(), sqrt((q / n - m * m).coerceAtLeast(0.0)).toFloat(), part(.05f), part(.95f), (cu / k).toFloat(), (cv / k).toFloat(), (cc / k).toFloat(), (e / n).toFloat())
    }

    // ---------------------------------------------------------------- from another process

    /** The same questions, written: for the helper. */
    fun answer(jobs: String): String { val a = JSONArray(jobs); val o = JSONArray(); for (n in 0 until a.length()) { val j = a.getJSONObject(n); val w = Way.of(j.getJSONObject("way")); if (stop) break; o.put((when (j.getString("ask")) { "photo" -> photo(w); "film" -> film(w); else -> Got(opens(w.camera), "") }).json()) }; return o.toString() }

    override fun close() { stop = true; thread.quitSafely(); eyes.quitSafely() }

    companion object {
        /**
         * Android cuts a size it was not told about down to the nearest one it knows, unless the pictures are also for Renderscript, which no longer exists:
         * then it lets the driver decide. The mark changes nothing else.
         */
        const val MARK = 1L shl 20
        fun short(e: Throwable) = "${e.javaClass.simpleName}: ${e.message?.take(140)}"
    }
}
