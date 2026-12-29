// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.SessionConfiguration
import android.media.MediaCodec
import android.media.MediaActionSound
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import io.github.joynix28.camera.core.DuoFiles
import io.github.joynix28.camera.core.DuoLook
import io.github.joynix28.camera.core.Panes
import io.github.joynix28.camera.core.Settings
import io.github.joynix28.camera.save.Facts
import io.github.joynix28.camera.save.Store
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executor

data class DuoState(val running: Boolean = false, val ready: Boolean = false, val refused: Boolean = false, val filming: Boolean = false, val since: Long = 0, val swapped: Boolean = false, val pair: Pair<String, String>? = null, val shots: Int = 0, val insetX: Float = .96f, val insetY: Float = .14f)

/** Two cameras at once, drawn in one picture by the graphics chip, and filmed as one film, two, or all three. */
class Duo(private val ctx: Context, private val settings: Settings, private val store: Store, private val rig: Rig, private val motion: Motion) {
    private val h = Handler(HandlerThread("duo").apply { start() }.looper); private val exec = Executor { h.post(it) }
    private val _s = MutableStateFlow(DuoState()); val state: StateFlow<DuoState> = _s
    private val _last = MutableStateFlow<Uri?>(null); val last: StateFlow<Uri?> = _last
    val trouble = MutableStateFlow<Trouble?>(null)
    private val sounds by lazy { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK); load(MediaActionSound.START_VIDEO_RECORDING); load(MediaActionSound.STOP_VIDEO_RECORDING) } }

    // ---- pairs that make sense on this phone, the most useful first
    val pairs: List<Pair<String, String>> by lazy {
        val m = rig.main; val f = rig.front; val out = ArrayList<Pair<String, String>>(); if (m == null) return@lazy out
        if (f != null) out += m.id to f.id
        // Lenses hidden behind the main camera can be read side by side in one session.
        val inside = m.physical.mapNotNull(rig::cam).filter { it.mm > 0 }.sortedBy { it.mm }; val wide = inside.minByOrNull { kotlin.math.abs(it.mm - m.mm) }
        inside.filter { it.id != wide?.id }.forEach { if (wide != null) out += wide.id to it.id }
        val alone = rig.backs.filter { it.id != m.id && it.physical.isEmpty() && it.id !in m.physical }; alone.forEach { if (inside.isEmpty()) out += m.id to it.id }
        if (f != null) alone.forEach { out += it.id to f.id }
        out
    }

    // ---- graphics
    private var dpy: EGLDisplay = EGL14.EGL_NO_DISPLAY; private var glc: EGLContext = EGL14.EGL_NO_CONTEXT; private var conf: EGLConfig? = null; private var idle: EGLSurface = EGL14.EGL_NO_SURFACE
    private var program = 0; private var flat = 0
    private class Eye(val tex: Int, val st: SurfaceTexture, val surface: Surface, val size: Size) { val m = FloatArray(16); var fresh = false; var seen = false }
    private var eyes: List<Eye> = emptyList()
    /** Somewhere to draw. [who]: -1 both, 0 or 1 that camera alone. */
    private class Sheet(val egl: EGLSurface, val w: Int, val h: Int, val who: Int, val film: Boolean)
    private var screen: Sheet? = null; private val tapes = ArrayList<Tape1>()
    private class Tape1(val sheet: Sheet, val film: Film, val reel: Store.Reel, val input: Surface)
    private var devices = ArrayList<CameraDevice>(); private var sessions = ArrayList<CameraCaptureSession>(); private var age = 0
    private var photo = false
    /** The colours of the style; the rest of the paint is not for two pictures at once. */
    @Volatile internal var brush = Brush(); private var lut = 0; private var lutOf: ByteArray? = null; @Volatile private var wanted: CompletableDeferred<Bitmap?>? = null
    /** A small picture of the scene without any style. */
    suspend fun sample(): Bitmap? { val d = CompletableDeferred<Bitmap?>(); wanted = d; return withTimeoutOrNull(900) { d.await() }.also { if (wanted === d) wanted = null }?.let { Bitmap.createBitmap(it, 0, 0, it.width, it.height, android.graphics.Matrix().apply { postScale(1f, -1f) }, false) } }

    fun start(pair: Pair<String, String>, s: Surface, w: Int, hh: Int) = h.post {
        android.util.Log.i("Duo", "start $pair $w x $hh valid ${s.isValid}"); halt(); val mine = ++age; _s.update { it.copy(running = true, ready = false, refused = false, pair = pair) }
        try { graphics(); screen = Sheet(window(s), w, hh, -1, false); current(screen!!.egl); shaders(); eyes = listOf(pair.first, pair.second).map { eye(rig.cam(it)!!) }; cameras(pair, mine) }
        catch (e: Exception) { android.util.Log.w("Duo", "start", e); refused(mine) }
    }
    fun forget() { _last.value = null }
    fun stop() = h.post { halt() }
    suspend fun stopped() { val d = CompletableDeferred<Unit>(); h.post { halt(); d.complete(Unit) }; withTimeoutOrNull(2500) { d.await() } }
    fun swap() = _s.update { it.copy(swapped = !it.swapped) }
    fun inset(x: Float, y: Float) = _s.update { it.copy(insetX = x.coerceIn(0f, 1f), insetY = y.coerceIn(0f, 1f)) }
    fun shoot() = h.post { photo = true }

    private fun refused(mine: Int) { if (mine != age) return; halt(); _s.update { it.copy(running = true, refused = true) } }

    private fun halt() {
        if (_s.value.filming) endFilm(); age++
        sessions.forEach { runCatching { it.close() } }; sessions.clear(); devices.forEach { runCatching { it.close() } }; devices.clear()
        eyes.forEach { it.surface.release(); it.st.release() }; eyes = emptyList()
        if (dpy != EGL14.EGL_NO_DISPLAY) { EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); screen?.let { EGL14.eglDestroySurface(dpy, it.egl) }; EGL14.eglDestroySurface(dpy, idle); EGL14.eglDestroyContext(dpy, glc); EGL14.eglReleaseThread() }
        dpy = EGL14.EGL_NO_DISPLAY; glc = EGL14.EGL_NO_CONTEXT; screen = null; program = 0; lut = 0; lutOf = null
        _s.update { DuoState(swapped = it.swapped, insetX = it.insetX, insetY = it.insetY, shots = it.shots) }
    }

    @SuppressLint("MissingPermission")
    private fun cameras(pair: Pair<String, String>, mine: Int) {
        val main = rig.main!!; val a = rig.cam(pair.first)!!; val b = rig.cam(pair.second)!!
        if (a.id in main.physical && b.id in main.physical) { one(main, listOf(OutputConfiguration(eyes[0].surface).apply { setPhysicalCameraId(a.id) }, OutputConfiguration(eyes[1].surface).apply { setPhysicalCameraId(b.id) }), listOf(eyes[0].surface, eyes[1].surface), mine) { ready(mine) }; return }
        // One after the other: some phones refuse two openings at the same instant.
        one(a, listOf(OutputConfiguration(eyes[0].surface)), listOf(eyes[0].surface), mine) { one(b, listOf(OutputConfiguration(eyes[1].surface)), listOf(eyes[1].surface), mine) { ready(mine) } }
    }
    private fun ready(mine: Int) { android.util.Log.i("Duo", "ready $mine $age"); if (mine == age) _s.update { it.copy(ready = true) } }

    @SuppressLint("MissingPermission")
    private fun one(c: Cam, outs: List<OutputConfiguration>, to: List<Surface>, mine: Int, then: () -> Unit) {
        rig.cm.openCamera(c.id, object : CameraDevice.StateCallback() {
            override fun onOpened(d: CameraDevice) {
                if (mine != age) { d.close(); return }; devices += d
                val conf = SessionConfiguration(SessionConfiguration.SESSION_REGULAR, outs, exec, object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        if (mine != age) { s.close(); return }; sessions += s
                        try {
                            val q = d.createCaptureRequest(CameraDevice.TEMPLATE_RECORD); to.forEach(q::addTarget); q.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO)
                            c.rates.filter { it.upper == 30 }.maxByOrNull { it.lower }?.let { q.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, it) }
                            if (1 in c.steady) q.set(CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE, 1)
                            s.setRepeatingRequest(q.build(), null, h); then()
                        } catch (e: Exception) { refused(mine) }
                    }
                    override fun onConfigureFailed(s: CameraCaptureSession) = refused(mine)
                })
                try { d.createCaptureSession(conf) } catch (e: Exception) { refused(mine) }
            }
            override fun onDisconnected(d: CameraDevice) { d.close(); refused(mine) }
            override fun onError(d: CameraDevice, e: Int) { d.close(); android.util.Log.w("Duo", "camera ${d.id}: $e"); refused(mine) }
        }, h)
    }

    // ---- films
    /** Upright, the largest the encoder takes. */
    private val filmSize: Size by lazy {
        val all = runCatching { android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder }.flatMap { c -> listOf("video/hevc", "video/avc").mapNotNull { runCatching { c.getCapabilitiesForType(it).videoCapabilities }.getOrNull() } } }.getOrDefault(emptyList())
        listOf(Size(1080, 1920), Size(1088, 1920), Size(720, 1280), Size(480, 854)).firstOrNull { z -> all.any { runCatching { it.areSizeAndRateSupported(z.width, z.height, 30.0) }.getOrDefault(false) } } ?: Size(720, 1280)
    }
    fun filmStart() = h.post {
        if (_s.value.filming || !_s.value.ready) return@post
        val turn = motion.turn.value
        try {
            val size = filmSize; val which = when (settings.duoFiles.value) { DuoFiles.ONE -> listOf(-1); DuoFiles.TWO -> listOf(0, 1); DuoFiles.ALL -> listOf(-1, 0, 1) }
            which.forEachIndexed { i, who ->
                val t = Tape(size.width, size.height, 30, null, settings.hevc.value, mic = if (i == 0) settings.mic.value else io.github.joynix28.camera.core.Mic.NONE); val input = MediaCodec.createPersistentInputSurface(); val film = Film(ctx, t, input); val reel = store.reel(when (who) { 0 -> "_DUO_1"; 1 -> "_DUO_2"; else -> "_DUO" })
                try { film.begin(reel.fd.fileDescriptor, turn) { filmStop() }; film.start() } catch (e: Exception) { film.stop(); store.drop(reel); input.release(); throw e }
                tapes += Tape1(Sheet(window(input), size.width, size.height, who, true), film, reel, input)
            }
            if (settings.sound.value) sounds.play(MediaActionSound.START_VIDEO_RECORDING); _s.update { it.copy(filming = true, since = SystemClock.elapsedRealtime()) }
        } catch (e: Exception) { android.util.Log.w("Duo", "film", e); endFilm(); trouble.value = Trouble.FILM }
    }
    fun filmStop() = h.post { endFilm() }
    private fun endFilm() {
        val all = tapes.toList(); tapes.clear(); if (all.isEmpty()) { _s.update { it.copy(filming = false) }; return }
        for (t in all) { val ok = t.film.stop(); EGL14.eglDestroySurface(dpy, t.sheet.egl); t.input.release(); if (ok) _last.value = store.keep(t.reel) else store.drop(t.reel) }
        if (settings.sound.value) sounds.play(MediaActionSound.STOP_VIDEO_RECORDING); _s.update { it.copy(filming = false) }
    }

    // ---- drawing
    private fun graphics() {
        dpy = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); val v = IntArray(2); check(EGL14.eglInitialize(dpy, v, 0, v, 1))
        val c = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        check(EGL14.eglChooseConfig(dpy, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142 /* EGL_RECORDABLE_ANDROID */, 1, EGL14.EGL_NONE), 0, c, 0, 1, n, 0) && n[0] > 0)
        conf = c[0]; glc = EGL14.eglCreateContext(dpy, conf, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0); check(glc != EGL14.EGL_NO_CONTEXT)
        idle = EGL14.eglCreatePbufferSurface(dpy, conf, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
    }
    private fun window(s: Surface): EGLSurface = EGL14.eglCreateWindowSurface(dpy, conf, s, intArrayOf(EGL14.EGL_NONE), 0).also { check(it != null && it != EGL14.EGL_NO_SURFACE) { "surface ${EGL14.eglGetError()}" } }
    private fun current(e: EGLSurface) = EGL14.eglMakeCurrent(dpy, e, e, glc)

    private fun shaders() {
        fun make(fs: String): Int {
            fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it); val ok = IntArray(1); GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, ok, 0); check(ok[0] == 1) { GLES20.glGetShaderInfoLog(it) } }
            return GLES20.glCreateProgram().also { GLES20.glAttachShader(it, sh(GLES20.GL_VERTEX_SHADER, STAND)); GLES20.glAttachShader(it, sh(GLES20.GL_FRAGMENT_SHADER, fs)); GLES20.glLinkProgram(it)
                // Each texture on its own plug, used or not: see Painter.
                GLES20.glUseProgram(it); PLUGS.forEachIndexed { i, n -> val l = GLES20.glGetUniformLocation(it, n); if (l >= 0) GLES20.glUniform1i(l, i) } }
        }
        program = make(PANE); flat = make(EDGE)
    }

    private fun eye(c: Cam): Eye {
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t[0])
        for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE)) GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, v)
        val z = c.preview(io.github.joynix28.camera.core.Ratio.R169); val st = SurfaceTexture(t[0]).apply { setDefaultBufferSize(z.width, z.height) }
        return Eye(t[0], st, Surface(st), z).also { e -> st.setOnFrameAvailableListener({ e.fresh = true; frame(e) }, h) }
    }

    /** The first camera sets the pace: thirty pictures a second, whatever the other does. */
    private fun frame(e: Eye) {
        // A picture of the cameras just closed can still be waiting in line.
        val s = screen ?: return; if (eyes.none { it === e }) return; current(idle)
        if (e.fresh) { e.fresh = false; try { e.st.updateTexImage() } catch (x: RuntimeException) { android.util.Log.w("Duo", "picture lost", x); return }; e.st.getTransformMatrix(e.m); e.seen = true }
        if (e !== eyes[0] && eyes[0].seen) return
        // Some sensors count the time the phone slept, the microphone never does.
        val raw = eyes[0].st.timestamp; val slept = SystemClock.elapsedRealtimeNanos() - System.nanoTime(); val time = if (slept > 50_000_000 && kotlin.math.abs(SystemClock.elapsedRealtimeNanos() - raw) < kotlin.math.abs(System.nanoTime() - raw)) raw - slept else raw
        draw(s, 0); if (photo) { photo = false; keep() }; wanted?.let { wanted = null; it.complete(runCatching { back(96, 128, false) }.getOrNull()) }
        for (t in tapes) draw(t.sheet, time)
    }

    private fun draw(s: Sheet, time: Long) {
        if (!current(s.egl)) return
        paint(s); if (s.film) EGLExt.eglPresentationTimeANDROID(dpy, s.egl, time); EGL14.eglSwapBuffers(dpy, s.egl)
    }

    private var plain = false
    private fun paint(s: Sheet) {
        val st = _s.value; val t = brush.table; if (t != null && t !== lutOf) { lutOf = t; GLES20.glActiveTexture(GLES20.GL_TEXTURE1); lut = Painter.flat(lut, t) }; GLES20.glViewport(0, 0, s.w, s.h); GLES20.glClearColor(0f, 0f, 0f, 1f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
        if (s.who >= 0) { eyes.getOrNull(s.who)?.let { pane(it, Panes.Box(0f, 0f, 1f, 1f, 0f), s) }; return }
        val (a, b) = if (st.swapped) eyes[1] to eyes[0] else eyes[0] to eyes[1]; val (p, q) = Panes.of(settings.duoLook.value, st.insetX, st.insetY)
        pane(a, p, s); if (settings.duoLook.value == DuoLook.INSET) pane(null, q.grown(.006f * s.w / s.h.coerceAtLeast(1), s.w.toFloat() / s.h), s); pane(b, q, s)
    }

    private val verts = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private fun pane(e: Eye?, b: Panes.Box, s: Sheet) {
        if (e != null && !e.seen) return; val pr = if (e == null) flat else program; GLES20.glUseProgram(pr)
        // The picture of the sensor lies on its side: once upright its width is the short one.
        val cut = if (e == null) Panes.Cut(0f, 0f, 1f, 1f) else Panes.cut(e.size.height.toFloat() / e.size.width, b.w * s.w / (b.h * s.h))
        val x0 = b.x * 2 - 1; val x1 = (b.x + b.w) * 2 - 1; val y0 = 1 - (b.y + b.h) * 2; val y1 = 1 - b.y * 2
        verts.rewind(); verts.put(floatArrayOf(x0, y0, cut.x0, cut.y0, x1, y0, cut.x1, cut.y0, x0, y1, cut.x0, cut.y1, x1, y1, cut.x1, cut.y1)); val ap = GLES20.glGetAttribLocation(pr, "p"); val at = GLES20.glGetAttribLocation(pr, "t")
        verts.position(0); GLES20.glVertexAttribPointer(ap, 2, GLES20.GL_FLOAT, false, 16, verts); GLES20.glEnableVertexAttribArray(ap); verts.position(2); GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 16, verts); GLES20.glEnableVertexAttribArray(at)
        val m = e?.m ?: FloatArray(16).also { Matrix.setIdentityM(it, 0) }; GLES20.glUniformMatrix4fv(GLES20.glGetUniformLocation(pr, "m"), 1, false, m, 0)
        GLES20.glUniform2f(GLES20.glGetUniformLocation(pr, "box"), b.w * s.w, b.h * s.h); GLES20.glUniform1f(GLES20.glGetUniformLocation(pr, "r"), b.r * s.w); GLES20.glUniform2f(GLES20.glGetUniformLocation(pr, "a"), cut.x0, cut.y0); GLES20.glUniform2f(GLES20.glGetUniformLocation(pr, "b"), cut.x1, cut.y1)
        if (e != null) { GLES20.glActiveTexture(GLES20.GL_TEXTURE1); if (lut != 0) GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lut); GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, e.tex); GLES20.glUniform1f(GLES20.glGetUniformLocation(pr, "tone"), if (brush.table != null && !plain) 1f else 0f) }
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    /** Drawn again at another size, then read back, the bottom line first. */
    private fun back(w: Int, hh: Int, styled: Boolean): Bitmap {
        val e = EGL14.eglCreatePbufferSurface(dpy, conf, intArrayOf(EGL14.EGL_WIDTH, w, EGL14.EGL_HEIGHT, hh, EGL14.EGL_NONE), 0); val px = ByteBuffer.allocateDirect(w * hh * 4).order(ByteOrder.nativeOrder())
        try { current(e); plain = !styled; paint(Sheet(e, w, hh, -1, false)); GLES20.glReadPixels(0, 0, w, hh, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px) } finally { plain = false; current(idle); EGL14.eglDestroySurface(dpy, e) }
        return Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(px) }
    }
    /** The photo is drawn again, larger than the screen, then read back. */
    private fun keep() {
        val turn = motion.turn.value; val t = System.currentTimeMillis()
        try {
            val b = back(1440, 2560, true)
            if (settings.sound.value) sounds.play(MediaActionSound.SHUTTER_CLICK); _s.update { it.copy(shots = it.shots + 1) }
            Thread {
                try { val up = Bitmap.createBitmap(b, 0, 0, b.width, b.height, android.graphics.Matrix().apply { postScale(1f, -1f) }, false); _last.value = store.bitmap(up, store.name("IMG_", t, "_DUO"), settings.quality.value, Facts(t, turn)) }
                catch (x: Throwable) { trouble.value = Trouble.SAVE }
            }.start()
        } catch (x: Exception) { trouble.value = Trouble.SAVE }
    }

    private companion object {
        private val PLUGS = listOf("s", "lut")
        private const val STAND = "attribute vec2 p; attribute vec2 t; varying vec2 u; varying vec2 q; uniform mat4 m; void main(){ gl_Position = vec4(p, 0., 1.); q = t; u = (m * vec4(t, 0., 1.)).xy; }"
        /** Round corners, softened over a point or so. */
        private const val ROUND = "precision highp float; varying vec2 u; varying vec2 q; uniform vec2 box; uniform float r; uniform vec2 a; uniform vec2 b; float inside(){ vec2 c = (q - a) / (b - a); vec2 d = abs(c - .5) * box - (box * .5 - r); float e = length(max(d, 0.)) - r; return r > 0. ? clamp(.5 - e, 0., 1.) : 1.; } "
        private const val PANE = "#extension GL_OES_EGL_image_external : require\n" + ROUND + "uniform samplerExternalOES s; uniform sampler2D lut; uniform float tone; " + Painter.TABLE + "void main(){ vec3 c = texture2D(s, u).rgb; if (tone > .5) c = table(c); gl_FragColor = vec4(c, inside()); }"
        private const val EDGE = ROUND + "void main(){ gl_FragColor = vec4(1., 1., 1., inside() * .9); }"
    }
}
