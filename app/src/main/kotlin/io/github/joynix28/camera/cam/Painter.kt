// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.util.Log
import android.view.Surface
import io.github.joynix28.camera.core.Back
import io.github.joynix28.camera.core.Bokeh
import io.github.joynix28.camera.core.Face
import io.github.joynix28.camera.core.Looks
import io.github.joynix28.camera.core.Mask
import io.github.joynix28.camera.core.Trick
import io.github.joynix28.camera.lab.Native
import io.github.joynix28.camera.lab.Person
import io.github.joynix28.camera.lab.Thing
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** What is painted over the picture of the camera. The table comes from [Looks]; null leaves the colours alone. */
internal class Brush(val table: ByteArray? = null, val vignette: Float = 0f, val grain: Float = 0f, val blur: Float = 0f, val bokeh: Bokeh = Bokeh.ROUND, val smooth: Float = 0f, val glow: Float = 0f, val even: Float = 0f, val bars: Boolean = false, val bloom: Float = 0f, val trick: Int = 0, /** On the screen only. */ val falseColour: Boolean = false, /** What is done to a face, apart from its skin. */ val mask: Mask = Mask(), /** What is behind somebody, then what is made of the whole picture: see [Scene]. */ val back: Back = Back.NONE, val scene: Trick = Trick.NONE, val tint: Int = 0) {
    fun sharp() = Brush(table, vignette, grain, 0f, bokeh, smooth, glow, even, bars, bloom, trick, falseColour, mask, back, scene, tint)
    /** Somebody is looked for in each picture: thirty a second are enough, in time rather than late. */
    val slow get() = people || faces || scenes.isNotEmpty()
    /** The programs of the scenes, in order. */
    val scenes: List<String> = listOfNotNull(back.scene, scene.scene)
    /** Things will do when there is nobody. */
    val things get() = blur > 0 || back != Back.NONE || scene.who
    val people get() = blur > 0 || face || back != Back.NONE || scene.who; val face get() = smooth > 0 || glow > 0 || even > 0; val masked = !mask.none; /** Faces are looked for. */ val faces get() = face || masked
    val colours get() = table != null || vignette > 0 || grain > 0 || bloom > 0 || trick > 0
    val none get() = !people && !masked && scenes.isEmpty() && !colours && !bars && !falseColour
}

/**
 * Stands between the camera and the screen: the graphics chip paints the style, blurs what is behind people, smooths the skin,
 * and hands the same picture to the screen, to the film and to the moving photo.
 * Coordinates are those of the phone held upright, from the bottom left.
 */
internal class Painter(private val person: Person) {
    private val h = Handler(HandlerThread("paint", android.os.Process.THREAD_PRIORITY_DISPLAY).apply { start() }.looper); private val mind = Handler(HandlerThread("people").apply { start() }.looper)
    @Volatile var brush = Brush()
    /** The picture enlarged beyond what the lens can do. */
    @Volatile var beyond = 1f
    /** How the phone is held: people are looked for with their head up. */
    @Volatile var held = 0
    /** What is shown will be turned over in the file: a film of the front camera, or a photo as others see it. */
    @Volatile var flip = false
    /** Faces in the last picture. */
    @Volatile var met = 0; private set
    /** How they are found, for the check-up. */
    val facing: String get() = listOfNotNull(if (cost == 0f) null else "faces $met in ${ms(cost)} ms${if (late) ", late" else ""}${if (mirrorless) ", refused" else ""}", if (load == 0f) null else "people in ${ms(load)} ms", if (dead.isEmpty()) null else "refused $dead").joinToString()
    private fun ms(v: Float) = "%.1f".format(java.util.Locale.ROOT, v)
    /** Luma alone, lying like the sensor, ten times a second. */
    @Volatile var peek: ((ByteBuffer, Int, Int) -> Unit)? = null
    /** Time of the last picture, on the clock of the microphone. */
    @Volatile var now = 0L; private set

    /** Pictures painted since the camera was last opened. */
    @Volatile var count = 0; private set
    @Volatile var frozen = false
    /** The first picture of the camera that was just opened is on the screen. */
    @Volatile var began: (() -> Unit)? = null
    /** The chip would not draw: an error, or black where the camera sees something. By itself it says nothing, and the screen stays black. */
    @Volatile var refused: ((String) -> Unit)? = null
    /** Light of the last picture that was checked, 0..255: as painted, and as the camera gave it. */
    @Volatile var shown = -1; private set
    @Volatile var given = -1; private set
    private val proved = HashSet<Int>(); private var doubts = 0; private var proveAt = 0; private var misses = 0; private var tiny: Pad? = null

    private var dpy: EGLDisplay = EGL14.EGL_NO_DISPLAY; private var glc: EGLContext = EGL14.EGL_NO_CONTEXT; private var conf: EGLConfig? = null; private var idle: EGLSurface = EGL14.EGL_NO_SURFACE
    private var all = 0; private var small = 0; private var spread = 0; private var luma = 0; /** The same two, reading [stage] instead of the camera. */ private var whole = 0; private var low = 0
    // Faces: the picture where they are made up, 0 for none; where their skin is; and how long they take to be found, since they must be there before the picture is shown.
    private var mirror: Mirror? = null; private var said = 0; private var mirrorless = false; private var stage = 0; private var area = 0; private var seen: List<Face> = emptyList(); private var warm = 0; private var late = false; private var busy = false; private var cost = 0f; private var beat = 33f; private var was = 0L; private var beats = 0; private var album: Pad? = null; private var albumPx: ByteBuffer? = null
    // Scenes: the camera laid on a sheet when the mirror did not do it, then one sheet after the other.
    private var scene: Scene? = null; private val dead = HashSet<String>(); private var floor: Pad? = null; private var set = arrayOfNulls<Scene.Pad>(2); private val kinds = ArrayList<List<String>>(); private var playing: List<String> = emptyList()
    private class Sheet(val s: Surface, val egl: EGLSurface, val w: Int, val h: Int)
    private class Pad(val fbo: Int, val tex: Int, val w: Int, val h: Int)
    private var screen: Sheet? = null; private var film: Sheet? = null; private var tape: Sheet? = null
    private var tex = 0; private var st: SurfaceTexture? = null; private var input: Surface? = null; private var iw = 0; private var ih = 0; /** The same, head up on the screen. */ private var across = 0; private var down = 0; private var turn = 90; private var front = false; private var still = false; private val m = FloatArray(16)
    private var lut = 0; private var lutOf: ByteArray? = null; private var a: Pad? = null; private var b: Pad? = null; private var c: Pad? = null; private val eyes = HashMap<Int, Pad>(); private var note: Pad? = null
    private var mask = 0; private var maskNow = FloatArray(0); private var maskNew: Person.Cut? = null; private var maskTurn = 0; private var awake = 0; private var alone = 0; private var load = 0f; @Volatile private var thinking = false; private var hasMask = false; private var nobody = false; private var peeked = 0L; private var snap: Snap? = null; private var lost = 0
    private class Snap(val w: Int, val h: Int, val turn: Int, val done: (Bitmap?) -> Unit)

    /** On the painter's thread, and back only when it is done: the caller is about to give the surface away. */
    private fun <T> wait(f: () -> T): Result<T> { var r: Result<T> = Result.failure(IllegalStateException("painter is late")); val l = CountDownLatch(1); h.post { r = runCatching(f); l.countDown() }; l.await(3, TimeUnit.SECONDS); return r }

    fun screen(s: Surface?, w: Int, hh: Int) = wait { if (s == null) { screen = drop(screen) } else if (screen?.let { it.s === s && it.w == w && it.h == hh } != true) { gl(); screen = drop(screen); screen = Sheet(s, window(s), w, hh) } }
    fun film(s: Surface?, w: Int = 0, hh: Int = 0) = wait { film = drop(film); if (s != null) { gl(); film = Sheet(s, window(s), w, hh) } }
    fun tape(s: Surface?, w: Int = 0, hh: Int = 0) = wait { tape = drop(tape); if (s != null) { gl(); tape = Sheet(s, window(s), w, hh) } }
    /** Where the camera must write. [w] by [hh] lying, like every camera. */
    fun open(w: Int, hh: Int, turn: Int, front: Boolean, /** The pictures come from a film and not from a camera: Android has not stood them up. */ still: Boolean = false): Surface = wait {
        this.still = still;
        gl(); shutHere(); count = 0; proved.clear(); doubts = 0; proveAt = 0; misses = 0; shown = -1; given = -1; this.turn = turn; this.front = front; iw = w; ih = hh; val flat = still && turn % 180 == 0; across = if (flat) w else hh; down = if (flat) hh else w; hasMask = false; maskNew = null; lost = 0; seen = emptyList(); met = 0; stage = 0; area = 0; was = 0
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); tex = t[0]; GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex); soft(GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        val x = SurfaceTexture(tex).apply { setDefaultBufferSize(w, hh) }; st = x; x.setOnFrameAvailableListener({ if (it === st) frame() }, h); Surface(x).also { input = it }
    }.getOrThrow()
    fun shut() = wait { shutHere() }
    /** For good: only the painter of a film being done again leaves before the app. */
    fun quit() { wait { screen = drop(screen); film = drop(film); tape = drop(tape); st?.setOnFrameAvailableListener(null); input?.release(); st?.release(); input = null; st = null; if (dpy != EGL14.EGL_NO_DISPLAY) { EGL14.eglMakeCurrent(dpy, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT); EGL14.eglDestroySurface(dpy, idle); EGL14.eglDestroyContext(dpy, glc); EGL14.eglReleaseThread() } }; h.looper.quitSafely(); mind.looper.quitSafely() }
    /** The camera may still have pictures on their way: what they are written to stays a little longer than its use. */
    private fun shutHere() { val i = input; val s = st; val t = tex; if (s != null) { s.setOnFrameAvailableListener(null); h.postDelayed({ i?.release(); s.release(); if (t != 0) { EGL14.eglMakeCurrent(dpy, idle, idle, glc); GLES20.glDeleteTextures(1, intArrayOf(t), 0) } }, 1200) }; input = null; st = null; tex = 0; snap?.done?.invoke(null); snap = null }
    /** What is seen now, without the paint, head up. */
    fun snap(w: Int, hh: Int, turn: Int, done: (Bitmap?) -> Unit) { h.post { if (st == null) done(null) else { snap?.done?.invoke(null); snap = Snap(w, hh, turn, done) } } }

    // ---- once
    private fun gl() {
        if (dpy != EGL14.EGL_NO_DISPLAY) { EGL14.eglMakeCurrent(dpy, idle, idle, glc); return }
        val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); val v = IntArray(2); check(EGL14.eglInitialize(d, v, 0, v, 1)); val c = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        check(EGL14.eglChooseConfig(d, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, 0x3142 /* recordable */, 1, EGL14.EGL_NONE), 0, c, 0, 1, n, 0) && n[0] > 0)
        conf = c[0]; glc = EGL14.eglCreateContext(d, conf, EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0); check(glc != EGL14.EGL_NO_CONTEXT); idle = EGL14.eglCreatePbufferSurface(d, conf, intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        dpy = d; EGL14.eglMakeCurrent(dpy, idle, idle, glc)
        try { small = make(DOWN); spread = make(SPREAD); luma = make(LUMA); all = make(ALL) } catch (e: Exception) { Log.w(TAG, "shaders", e); throw e }
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1); GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1)
    }
    private fun window(s: Surface): EGLSurface = EGL14.eglCreateWindowSurface(dpy, conf, s, intArrayOf(EGL14.EGL_NONE), 0).also { check(it != null && it != EGL14.EGL_NO_SURFACE) { "surface ${EGL14.eglGetError()}" }; EGL14.eglMakeCurrent(dpy, it, it, glc); EGL14.eglSwapInterval(dpy, 0); EGL14.eglMakeCurrent(dpy, idle, idle, glc) /* never waits for a screen that has gone */ }
    private fun drop(x: Sheet?): Sheet? { if (x != null) { EGL14.eglMakeCurrent(dpy, idle, idle, glc); EGL14.eglDestroySurface(dpy, x.egl) }; return null }
    private fun soft(kind: Int) { GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR); GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE); GLES20.glTexParameteri(kind, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE) }
    private fun make(fs: String): Int {
        fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it); val ok = IntArray(1); GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, ok, 0); check(ok[0] == 1) { GLES20.glGetShaderInfoLog(it) } }
        return GLES20.glCreateProgram().also { GLES20.glAttachShader(it, sh(GLES20.GL_VERTEX_SHADER, "attribute vec2 p; attribute vec2 t; varying vec2 q; void main(){ gl_Position = vec4(p, 0., 1.); q = t; }")); GLES20.glAttachShader(it, sh(GLES20.GL_FRAGMENT_SHADER, fs)); GLES20.glLinkProgram(it); val ok = IntArray(1); GLES20.glGetProgramiv(it, GLES20.GL_LINK_STATUS, ok, 0); check(ok[0] == 1) { GLES20.glGetProgramInfoLog(it) }
            // Each texture has its own plug from the start, used or not. Two kinds of textures on one plug, and a true graphics chip draws nothing at all: a black screen, and no word about it. Emulators let it pass.
            GLES20.glUseProgram(it); PLUGS.forEachIndexed { i, n -> val l = GLES20.glGetUniformLocation(it, n); if (l >= 0) GLES20.glUniform1i(l, i) } }
    }
    private fun pad(old: Pad?, w: Int, hh: Int): Pad {
        if (old != null && old.w == w && old.h == hh) return old; old?.let { GLES20.glDeleteFramebuffers(1, intArrayOf(it.fbo), 0); GLES20.glDeleteTextures(1, intArrayOf(it.tex), 0) }
        val t = IntArray(2); GLES20.glGenTextures(1, t, 0); GLES20.glGenFramebuffers(1, t, 1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, hh, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null); soft(GLES20.GL_TEXTURE_2D)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, t[1]); GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, t[0], 0); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); return Pad(t[1], t[0], w, hh)
    }

    // ---- each picture
    private fun frame() {
        val x = st ?: return; if (frozen) return
        try {
            EGL14.eglMakeCurrent(dpy, idle, idle, glc); x.updateTexImage(); x.getTransformMatrix(m); if (still && turn != 0) stand()
            // Some sensors count the time the phone slept, the microphone never does.
            val raw = x.timestamp; val slept = SystemClock.elapsedRealtimeNanos() - System.nanoTime(); now = if (slept > 50_000_000 && kotlin.math.abs(SystemClock.elapsedRealtimeNanos() - raw) < kotlin.math.abs(System.nanoTime() - raw)) raw - slept else raw
            if (was != 0L) beat += (((now - was) / 1e6f).coerceIn(4f, 100f) - beat) * .1f; was = now
            val br = brush; table(br.table); stage = 0; area = 0; if (br.faces && !mirrorless) meet(br) else { seen = emptyList(); met = 0 }; if (br.people) look(br) else hasMask = false; playing = emptyList(); if (br.scenes.isNotEmpty()) scenes(br)
            val blurred = br.blur > 0 && hasMask && !nobody; if (blurred) blur(br); if (br.bloom > 0) halo()
            // Each kind of paint is looked at once, before it is shown.
            val kind = (if (br.table != null) 1 else 0) or (if (blurred) 2 else 0) or (if (hasMask && br.face) 4 else 0) or (if (br.bloom > 0) 8 else 0) or (br.trick shl 4) or (if (br.falseColour) 256 else 0) or (if (stage != 0) MIRROR else 0) or (if (area != 0) MIRROR * 2 else 0) or (if (playing.isEmpty()) 0 else { if (playing !in kinds) kinds += playing; (kinds.indexOf(playing) + 1) * SCENE })
            screen?.let { sheet(it, br, UP, blurred, beyond, 0, br.falseColour, if (kind !in proved && count >= proveAt) kind else -1) }; film?.let { sheet(it, br, lying(false), blurred, 1f, now) }; tape?.let { sheet(it, br, UP, blurred, 1f, now) }
            EGL14.eglMakeCurrent(dpy, idle, idle, glc); val t = SystemClock.uptimeMillis(); val p = peek; if (p != null && t - peeked > 95) { peeked = t; peekNow(p) }; snap?.let { snap = null; it.done(snapNow(it)) }; lost = 0; if (count++ == 0) { Journal.note("first picture painted"); began?.invoke() }
        } catch (e: RuntimeException) { if (lost++ < 3) Journal.note("! picture", e) }
    }

    /** From where one looks, head up, to where it is in a picture that lies: the way back of [lying]. */
    private fun stand() { val r = FloatArray(16); r[10] = 1f; r[15] = 1f; when (turn) { 90 -> { r[4] = -1f; r[12] = 1f; r[1] = 1f }; 270 -> { r[4] = 1f; r[1] = -1f; r[13] = 1f }; else -> { r[0] = -1f; r[12] = 1f; r[5] = -1f; r[13] = 1f } }; val o = FloatArray(16); android.opengl.Matrix.multiplyMM(o, 0, m, 0, r, 0); o.copyInto(m) }

    /** Red fastest, then green, then blue: laid flat, one square after the other for each blue. */
    private fun table(t: ByteArray?) { if (t === lutOf) return; lutOf = t; if (t != null) lut = flat(lut, t) }

    /** The faces of this picture, made up on a sheet of their own; everything else is then painted from that sheet. */
    private fun meet(br: Brush) {
        try {
            val x = mirror ?: Mirror(person.flat, person::sheet).also { mirror = it }; find(x); val had = met; met = seen.size; if (had == 0 && met > 0 && said++ < 30) Journal.note("$facing, a picture every ${beat.toInt()} ms"); if (met == 0) return
            if (br.masked) { if (whole == 0) { low = make(LOW); whole = make(WHOLE) }; stage = x.show(tex, m, across, down, seen, br.mask, flip) }
            if (br.face) area = x.area(across, down, if (br.masked) x.seen else seen)
        } catch (e: RuntimeException) { mirrorless = true; stage = 0; area = 0; Journal.note("! mirror", e); for (i in 0 until 8) if (GLES20.glGetError() == GLES20.GL_NO_ERROR) break }
    }
    /** What is behind somebody is replaced, then the whole is painted again; everything else is then painted from that. */
    private fun scenes(br: Brush) {
        val there = hasMask && !nobody; val names = br.scenes.filter { it !in dead && (there || !it.startsWith("back/")) }; if (names.isEmpty()) return
        try {
            val s = scene ?: Scene(person.assets).also { scene = it }; if (whole == 0) { low = make(LOW); whole = make(WHOLE) }
            var from = stage; if (from == 0) { val f = pad(floor, across, down).also { floor = it }; GLES20.glUseProgram(small); camera(small); uni(small, "k", 1f); uni(small, "px", 0f, 0f); uni(small, "on", 0f); draw(small, UP, f); from = f.tex }
            val lie = lie(maskTurn); val say = Scene.Say(if (there) mask else 0, floatArrayOf(lie.first, lie.second, 0f), lie(if (still) 0 else held).toList().toFloatArray(), if (still) now / 1_000_000 % 1_000_000 / 1000f else SystemClock.uptimeMillis() % 1_000_000 / 1000f, Back.pick(br.tint), if (br.back == Back.OWN) person.backdrop() else null)
            for ((i, n) in names.withIndex()) { val o = s.pad(set[i], across, down).also { set[i] = it }; playing = names.subList(0, i + 1); s.paint(n, Scene.Sight(from, across, down), say) { s.onto(o) }; from = o.tex }
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); stage = from
        } catch (e: RuntimeException) { dead += playing.lastOrNull() ?: names.last(); playing = emptyList(); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); Journal.note("! scene", e); for (i in 0 until 8) if (GLES20.glGetError() == GLES20.GL_NO_ERROR) break }
    }
    /** How a picture held this way lies on the screen: cosine and sine. */
    private fun lie(t: Int) = when (t) { 90 -> 0f to 1f; 180 -> -1f to 0f; 270 -> 0f to -1f; else -> 1f to 0f }
    /** In time for this very picture when the phone can: make-up that comes late slides on the face. Else a little behind, on another thread. */
    private fun find(x: Mirror) {
        val eye = io.github.joynix28.camera.lab.Faces.Eye { cx, cy, side, angle, n -> x.cut(tex, m, across, down, cx, cy, side, angle, n) }
        if (still) { seen = person.follow(eye, across, down, 0, seen, MOST, true); return }
        if (warm < 2) { if (warm == 0) { warm = 1; mind.post { person.warm(); h.post { warm = 2 } } }; return }; if (busy) return; beats++; val look = beats % (if (seen.isEmpty()) 3 else 8) == 0; val from = System.nanoTime()
        if (!late) { seen = person.follow(eye, across, down, held, seen, MOST, look); tired((System.nanoTime() - from) / 1e6f); return }
        busy = true; val long = 640; val w = long * across / down; val e = pad(album, w, long).also { album = it }; plain(e, UP); val px = albumPx?.takeIf { it.capacity() == w * long * 4 } ?: ByteBuffer.allocateDirect(w * long * 4).order(ByteOrder.nativeOrder()).also { albumPx = it }; px.rewind()
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, e.fbo); GLES20.glReadPixels(0, 0, w, long, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); val k = w / across.toFloat(); val a = across; val d = down; val t = held; val before = seen
        mind.post { val go = System.nanoTime(); val r = runCatching { person.follow({ cx, cy, side, angle, n -> ByteBuffer.allocateDirect(n * n * 4).also { Native.pixelsCut(px, w, long, cx * k, cy * k, side * k, angle, n, it) } }, a, d, t, before, MOST, look) }.onFailure { Log.w(TAG, "faces", it) }.getOrNull(); val ms = (System.nanoTime() - go) / 1e6f; h.post { busy = false; if (r != null && across == a && down == d) seen = r; tired(ms) } }
    }
    private fun tired(ms: Float) { cost += (ms - cost) * .07f; val most = minOf(15f, beat * .5f); late = cost > if (late) most * .6f else most }

    /** Who is in this very picture, when the phone is quick enough; else a moment ago, on another thread. With nobody around, whatever stands out will do for a blur. */
    private fun look(br: Brush) {
        maskNew?.let { new -> maskNew = null; wear(new) }
        if (thinking) return; if (held != maskTurn) { maskTurn = held; hasMask = false }
        if (awake < 2 && !still) { if (awake == 0) { awake = 1; mind.post { person.wake(); h.post { awake = 2 } } }; return }
        val px = view(N); val other = if (br.things && alone > 8) view(Thing.N) else null; val t = maskTurn; val from = System.nanoTime()
        fun seen() = runCatching { person.live(px, t, other) }.onFailure { Log.w(TAG, "people", it) }.getOrNull()
        // A film being painted again has all the time it wants: the people are those of this very picture.
        if (still || other == null && load + (if (br.faces) cost else 0f) < minOf(20f, beat * .6f)) { seen()?.let(::wear); load += ((System.nanoTime() - from) / 1e6f - load) * .07f; return }
        thinking = true; mind.post { val r = seen(); val ms = (System.nanoTime() - from) / 1e6f; h.post { thinking = r == null; if (other == null) load += (ms * .7f - load) * .07f; if (r != null && t == maskTurn) maskNew = r } }
    }
    /** The picture head up, small and square, in memory: the bottom line first. */
    private fun view(n: Int): ByteBuffer { val e = pad(eyes[n], n, n).also { eyes[n] = it }; plain(e, turned(maskTurn)); val px = ByteBuffer.allocateDirect(n * n * 4).order(ByteOrder.nativeOrder()); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, e.fbo); GLES20.glReadPixels(0, 0, n, n, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); return px }
    private fun wear(c: Person.Cut) {
        // A thing trembles more from one answer to the next: it is followed gently.
        if (c.somebody || !hasMask || maskNow.size != c.a.size) maskNow = c.a else for (i in maskNow.indices) maskNow[i] = maskNow[i] * .5f + c.a[i] * .5f; hasMask = true; nobody = c.share < Person.FEW; if (c.somebody) alone = if (nobody) alone + 1 else 0 // as in the photo: nobody, no blur
        val n = c.n; val p = ByteBuffer.allocateDirect(n * n); for (v in maskNow) p.put((v * 255).toInt().coerceIn(0, 255).toByte()); p.rewind(); if (mask == 0) { val x = IntArray(1); GLES20.glGenTextures(1, x, 0); mask = x[0]; GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mask); soft(GLES20.GL_TEXTURE_2D) } else GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, mask)
        GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, n, n, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, p)
    }

    /** @param raw as the camera sees it, whatever was made of the faces */
    private fun plain(o: Pad, corners: FloatArray, raw: Boolean = false) { val pr = if (stage != 0 && !raw) low else small; GLES20.glUseProgram(pr); camera(pr); uni(pr, "k", 1f); uni(pr, "px", 1f / o.w, 1f / o.h); uni(pr, "on", 0f); draw(pr, corners, o) }

    private fun blur(br: Brush) {
        val long = 480; val w = long * across / down; val x = pad(a, w, long).also { a = it }; val y = pad(b, w, long).also { b = it }
        val pr = if (stage != 0) low else small; GLES20.glUseProgram(pr); camera(pr); uni(pr, "k", 1f); uni(pr, "px", 1f / w, 1f / long); uni(pr, "on", 1f); masked(pr); draw(pr, UP, x)
        GLES20.glUseProgram(spread); bind("s", GLES20.GL_TEXTURE_2D, x.tex); val r = br.blur * .032f; uni(spread, "r", r * long / w * (if (br.bokeh == Bokeh.CINEMA && maskTurn % 180 == 0) .52f else 1f), r * (if (br.bokeh == Bokeh.CINEMA && maskTurn % 180 != 0) .52f else 1f)); uni(spread, "six", if (br.bokeh == Bokeh.HEXAGON) 1f else 0f); uni(spread, "swirl", if (br.bokeh == Bokeh.SWIRL) 1f else 0f, w.toFloat() / long); draw(spread, UP, y)
    }
    /** The whole picture out of focus, for the lights to come from. */
    private fun halo() {
        val long = 240; val w = long * across / down; val x = pad(d, w, long).also { d = it }; val y = pad(c, w, long).also { c = it }; plain(x, UP)
        GLES20.glUseProgram(spread); bind("s", GLES20.GL_TEXTURE_2D, x.tex); uni(spread, "r", .045f * long / w, .045f); uni(spread, "six", 0f); uni(spread, "swirl", 0f, 1f); draw(spread, UP, y)
    }
    private var d: Pad? = null

    private fun sheet(o: Sheet, br: Brush, corners: FloatArray, blurred: Boolean, k: Float, time: Long, alarm: Boolean = false, proof: Int = -1) {
        if (!EGL14.eglMakeCurrent(dpy, o.egl, o.egl, glc)) return; val all = if (stage != 0) whole else all; GLES20.glUseProgram(all); camera(all); val people = br.face && (hasMask || area != 0); if (area != 0) bind("area", GLES20.GL_TEXTURE_2D, area); uni(all, "known", if (area != 0) 1f else 0f)
        if (lut != 0) bind("lut", GLES20.GL_TEXTURE_2D, lut); if (blurred) bind("far", GLES20.GL_TEXTURE_2D, b!!.tex); masked(all); if (br.bloom > 0) bind("halo", GLES20.GL_TEXTURE_2D, c!!.tex); uni(all, "more", br.bloom, br.trick.toFloat(), if (alarm) 1f else 0f)
        uni(all, "k", k); uni(all, "tone", if (br.table != null) 1f else 0f); uni(all, "blur", if (blurred) 1f else 0f); uni(all, "face", if (people) br.smooth else 0f, if (people) br.glow else 0f, if (people) br.even else 0f); uni(all, "last", br.vignette, br.grain, if (br.bars) 1f else 0f); uni(all, "size", across.toFloat(), down.toFloat()); uni(all, "time", (now / 1_000_000 % 9973) / 9973f)
        GLES20.glViewport(0, 0, o.w, o.h); if (proof >= 0) for (i in 0 until 8) if (GLES20.glGetError() == GLES20.GL_NO_ERROR) break; quad(all, corners); if (proof >= 0) prove(o, proof)
        if (time != 0L) EGLExt.eglPresentationTimeANDROID(dpy, o.egl, time); if (!EGL14.eglSwapBuffers(dpy, o.egl) && misses++ < 3) Journal.note("! shown nowhere: ${EGL14.eglGetError()}")
    }

    /** Sixteen points of what was just drawn, against what the camera sees. */
    private fun prove(o: Sheet, kind: Int) {
        val e = GLES20.glGetError(); val p = ByteBuffer.allocateDirect(4); var most = 0; var sum = 0; fun top(b: ByteBuffer, i: Int) = maxOf(b.get(i).toInt() and 255, b.get(i + 1).toInt() and 255, b.get(i + 2).toInt() and 255)
        for (y in 0 until 4) for (x in 0 until 4) { GLES20.glReadPixels((o.w * (.2f + x * .2f)).toInt(), (o.h * (.14f + y * .24f)).toInt(), 1, 1, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, p); val l = top(p, 0); most = maxOf(most, l); sum += l }
        val t = pad(tiny, 8, 8).also { tiny = it }; plain(t, UP, true); val q = ByteBuffer.allocateDirect(256); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, t.fbo); GLES20.glReadPixels(0, 0, 8, 8, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, q); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); val e2 = GLES20.glGetError(); var real = 0; for (i in 0 until 64) real += top(q, i * 4); real /= 64
        shown = sum / 16; given = real
        if (e != 0 || e2 != 0 || most < 3 && real > 24) { proveAt = count + 3; if (++doubts >= 3) { doubts = 0; proved += kind; val why = "error ${e.toString(16)} ${e2.toString(16)}, shown $shown, camera $real, paint $kind"; if (kind >= SCENE) { dead += playing; Journal.note("! scene $playing refused: $why") } else if (kind >= MIRROR) { mirrorless = true; Journal.note("! mirror refused: $why") } else refused?.invoke(why) } }
        else { doubts = 0; if (real > 10) proved += kind else proveAt = count + 30 } // in the dark nothing is proved
    }

    private fun peekNow(f: (ByteBuffer, Int, Int) -> Unit) {
        val w = 640; val hh = (640 * ih / iw) and 1.inv(); val n = pad(note, w / 4, hh).also { note = it }; GLES20.glUseProgram(luma); camera(luma); val c = lying(true); uni(luma, "k", 1f); uni(luma, "d", (c[2] - c[0]) / w, (c[3] - c[1]) / w); draw(luma, c, n)
        val px = ByteBuffer.allocateDirect(w * hh).order(ByteOrder.nativeOrder()); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, n.fbo); GLES20.glReadPixels(0, 0, w / 4, hh, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); px.rewind(); f(px, w, hh)
    }
    private fun snapNow(s: Snap): Bitmap? = runCatching {
        val p = pad(null, s.w, s.h); plain(p, turned(s.turn, true), true); val px = ByteBuffer.allocateDirect(s.w * s.h * 4).order(ByteOrder.nativeOrder()); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, p.fbo); GLES20.glReadPixels(0, 0, s.w, s.h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
        GLES20.glDeleteFramebuffers(1, intArrayOf(p.fbo), 0); GLES20.glDeleteTextures(1, intArrayOf(p.tex), 0); px.rewind(); Bitmap.createBitmap(s.w, s.h, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(px) }
    }.getOrNull()

    // ---- where each corner of the sheet looks, in the order: bottom left, bottom right, top left, top right
    /** Lying like the sensor: what a film expects, since the file says by itself how to turn it. [flip]: the first line read back is the top one. */
    private fun lying(flip: Boolean) = corners { x, y0 -> val y = if (flip) 1 - y0 else y0; val (u, v) = when (turn) { 90 -> y to 1 - x; 270 -> 1 - y to x; 180 -> 1 - x to 1 - y; else -> x to y }; (if (front) 1 - u else u) to v }
    /** Head up, however the phone is held. The first line read back is the bottom one, unless [flip]. */
    private fun turned(t: Int, flip: Boolean = false) = corners { x, y0 -> val a = x - .5f; val b = (if (flip) 1 - y0 else y0) - .5f; val (u, v) = when (t) { 90 -> -b to a; 180 -> -a to -b; 270 -> b to -a; else -> a to b }; u + .5f to v + .5f }
    private inline fun corners(f: (Float, Float) -> Pair<Float, Float>): FloatArray { val o = FloatArray(8); var i = 0; for ((x, y) in PLACES) { val (u, v) = f(x, y); o[i++] = u; o[i++] = v }; return o }

    private val verts = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private fun quad(pr: Int, c: FloatArray) {
        verts.rewind(); for (i in 0..3) { verts.put(PLACES[i].first * 2 - 1); verts.put(PLACES[i].second * 2 - 1); verts.put(c[i * 2]); verts.put(c[i * 2 + 1]) }
        val p = GLES20.glGetAttribLocation(pr, "p"); val t = GLES20.glGetAttribLocation(pr, "t"); verts.position(0); GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 16, verts); GLES20.glEnableVertexAttribArray(p); verts.position(2); GLES20.glVertexAttribPointer(t, 2, GLES20.GL_FLOAT, false, 16, verts); GLES20.glEnableVertexAttribArray(t); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
    private fun draw(pr: Int, c: FloatArray, o: Pad) { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, o.fbo); GLES20.glViewport(0, 0, o.w, o.h); quad(pr, c); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0) }
    private fun at(pr: Int, n: String) = GLES20.glGetUniformLocation(pr, n)
    private fun uni(pr: Int, n: String, a: Float) = GLES20.glUniform1f(at(pr, n), a)
    private fun uni(pr: Int, n: String, a: Float, b: Float) = GLES20.glUniform2f(at(pr, n), a, b)
    private fun uni(pr: Int, n: String, a: Float, b: Float, c: Float) = GLES20.glUniform3f(at(pr, n), a, b, c)
    private fun bind(n: String, kind: Int, t: Int) { GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + PLUGS.indexOf(n)); GLES20.glBindTexture(kind, t); GLES20.glActiveTexture(GLES20.GL_TEXTURE0) }
    private fun camera(pr: Int) { if (stage != 0 && (pr == whole || pr == low)) { bind("stage", GLES20.GL_TEXTURE_2D, stage); return }; bind("cam", GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex); GLES20.glUniformMatrix4fv(at(pr, "m"), 1, false, m, 0) }
    private fun masked(pr: Int) { if (mask != 0) bind("who", GLES20.GL_TEXTURE_2D, mask); val (a, b) = lie(maskTurn); uni(pr, "head", a, b) }

    companion object {
        private const val TAG = "Painter"; const val N = 256; /** Faces at once in the viewfinder. */ private const val MOST = 4; /** Kinds of paint from here on go through the [Mirror], */ private const val MIRROR = 512; /** and from here on through a [Scene]. */ private const val SCENE = 4096
        /** A table of colours as a picture, which is all the chip can read. @param old the one to replace, 0 for none */
        fun flat(old: Int, t: ByteArray): Int {
            val n = Looks.N; val f = ByteBuffer.allocateDirect(t.size); for (g in 0 until n) for (b in 0 until n) f.put(t, (b * n * n + g * n) * 3, n * 3); f.rewind(); var lut = old
            if (lut == 0) { val x = IntArray(1); GLES20.glGenTextures(1, x, 0); lut = x[0]; GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lut); for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, v) } else GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, lut)
            GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGB, n * n, n, 0, GLES20.GL_RGB, GLES20.GL_UNSIGNED_BYTE, f); return lut
        }
        /** Reads that table: between two blues by hand, the rest by the chip. Wants "lut". */
        const val TABLE = "vec3 table(vec3 c){ c = clamp(c, 0., 1.) * 32.; float b = min(floor(c.b), 31.); float y = (c.g + .5) / 33.; float x = (c.r + .5) / 1089.; vec3 a = texture2D(lut, vec2(x + b / 33., y)).rgb; vec3 z = texture2D(lut, vec2(x + (b + 1.) / 33., y)).rgb; return mix(a, z, c.b - b); } "
        /** Where each texture is plugged, the same in every program. */
        private val PLUGS = listOf("cam", "lut", "far", "who", "halo", "s", "stage", "area")
        private val PLACES = listOf(0f to 0f, 1f to 0f, 0f to 1f, 1f to 1f); private val UP = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f)
        private const val HEAD = "#extension GL_OES_EGL_image_external : require\nprecision highp float; varying vec2 q; uniform mat4 m; uniform samplerExternalOES cam; uniform float k; vec3 see(vec2 p){ return texture2D(cam, (m * vec4((p - .5) / k + .5, 0., 1.)).xy).rgb; } "
        /** From the sheet of the [Mirror] instead of the camera. */
        private const val LAID = "precision highp float; varying vec2 q; uniform sampler2D stage; uniform float k; vec3 see(vec2 p){ return texture2D(stage, (p - .5) / k + .5).rgb; } "
        /** From the picture to the mask, which was made head up. */
        private const val WHO = "uniform sampler2D who; uniform vec2 head; float person(vec2 p){ vec2 d = (p - .5) / k; return texture2D(who, vec2(d.x * head.x + d.y * head.y, d.y * head.x - d.x * head.y) + .5).r; } "
        private const val LESS = WHO + "uniform vec2 px; uniform float on; void main(){ vec3 c = (see(q + px * vec2(-.25, -.25)) + see(q + px * vec2(.25, -.25)) + see(q + px * vec2(-.25, .25)) + see(q + px * vec2(.25, .25))) * .25; float a = 1.; if (on > .5) a = 1. - smoothstep(0., .5, person(q)); gl_FragColor = vec4(c, a); }"
        private const val DOWN = HEAD + LESS
        private const val LOW = LAID + LESS
        /** Discs of light: bright points weigh more, people weigh nothing. */
        private const val SPREAD = "precision highp float; varying vec2 q; uniform sampler2D s; uniform vec2 r; uniform float six; uniform vec2 swirl; void main(){ vec2 e = (q - .5) * vec2(swirl.y, 1.); float far = length(e); e = far > .001 ? e / far : vec2(1., 0.); float z0 = min(1.2, far * 2.);  vec3 c = vec3(0.); float w = 1e-4; for (int i = 0; i < 56; i++) { float f = float(i) + .5; float d = sqrt(f / 56.); float a = f * 2.39996; float z = 1.; if (six > .5) { float e = mod(a, 1.0472) - .5236; z = .866 / cos(e); } vec2 o = vec2(cos(a), sin(a)) * d * z; if (swirl.x > .5) { float n = o.x / (1. + 1.6 * z0); float g = o.y * (1. + 1.3 * z0); o = vec2(e.x * n - e.y * g, e.y * n + e.x * g); } vec4 t = texture2D(s, q + o * r); float l = dot(t.rgb, vec3(.299, .587, .114)); l *= l; l *= l; l *= l; float g = (t.a * t.a + 1e-4) * (1. + 7. * l); c += t.rgb * g; w += g; } gl_FragColor = vec4(c / w, 1.); }"
        private const val LUMA = HEAD + "uniform vec2 d; float y(float i){ return dot(see(q + d * i), vec3(.299, .587, .114)); } void main(){ gl_FragColor = vec4(y(-1.5), y(-.5), y(.5), y(1.5)); }"
        private const val REST = WHO + "uniform sampler2D area; uniform float known; uniform sampler2D lut; uniform sampler2D far; uniform sampler2D halo; uniform vec3 more; uniform float tone; uniform float blur; uniform vec3 face; uniform vec3 last; uniform vec2 size; uniform float time; " +
            "const vec3 L = vec3(.299, .587, .114); float in2(float x, float a, float b, float s){ return clamp((x - a) / s, 0., 1.) * clamp((b - x) / s, 0., 1.); } " +
            // The same rule as in effects.hpp.
            "float skin(vec3 c){ float y = dot(c, L); float v = (c.r - y) * 181.8; float u = (c.b - y) * 143.8; return in2(v * .82 - u * .57, 5., 62., 7.) * in2(v * .57 + u * .82, -22., 24., 8.) * in2(y * 255., 18., 252., 22.); } " +
            TABLE +
            // The same bends as in tricks.hpp, where the first line is the top one.
            "float noise(float a){ return fract(sin(a * 12.9898) * 43758.547); } vec2 fold(vec2 a){ return 1. - abs(1. - mod(a, 2.)); } " +
            // However the phone is held, up is where the head of the photo will be.
            "vec2 rise(vec2 d){ return vec2(d.x * head.x + d.y * head.y, d.y * head.x - d.x * head.y); } vec2 lie(vec2 d){ return vec2(d.x * head.x - d.y * head.y, d.y * head.x + d.x * head.y); } " +
            "vec2 warp(vec2 q){ float t = more.y; float asp = abs(head.y) > .5 ? size.x / size.y : size.y / size.x; if (t < .5) return q; if (t < 1.5) return vec2(.5 - abs(q.x - .5), q.y); if (t < 2.5) return fold(q * 2.); " +
            "if (t < 3.5) { vec2 p = (q - .5) * vec2(1., asp); float r = length(p); float a = abs(mod(atan(p.y, p.x), 1.0471976) - .5235988); return fold(vec2(r * cos(a) + .5, .5 - r * sin(a) / asp)); } " +
            "if (t < 4.5) { vec2 p = q - .5; float r = min(1., length(p * vec2(1., asp)) * 2.); return .5 + p * (.42 + .58 * r * r); } if (t < 5.5) { vec2 n = vec2(44., floor(44. * asp)); return (floor(q * n) + .5) / n; } " +
            "if (t < 6.5) { float w = floor((1. - q.y) * 46.); return vec2(noise(w) > .72 ? clamp(q.x + (noise(w + 7.) - .5) * .09, 0., 1.) : q.x, q.y); } return q; } " +
            "void main(){ vec2 real = q; vec2 up = rise(real - .5) + .5; vec2 q = more.y > .5 ? lie(warp(up) - .5) + .5 : real; vec3 c = see(q); " +
            "if (more.y > 5.5 && more.y < 6.5) { vec2 d = lie(vec2(.012, 0.)); c.r = see(q + d).r; c.b = see(q - d).b; c *= fract((1. - up.y) * 260.) < .5 ? .9 : 1.03; } if (more.y > 6.5) { vec2 d = vec2(1. / 1100. * size.y / size.x, 1. / 1100.) / k; float g = length(vec2(dot(see(q + vec2(d.x, 0.)) - see(q - vec2(d.x, 0.)), L), dot(see(q + vec2(0., d.y)) - see(q - vec2(0., d.y)), L))); c = vec3(.98 - min(.9, g * 3.4) - max(0., .275 - dot(c, L)) * .9); } " +
            "if (face.x + face.y + face.z > 0.) { vec2 a = known > .5 ? texture2D(area, (q - .5) / k + .5).rg : vec2(0.); float f = skin(c) * mix(person(q), a.r, a.g); if (f > .02) { vec3 o = c; if (face.x > 0.) { float l = dot(c, L); vec3 s = c; float w = 1.; vec2 r = vec2(size.y / size.x, 1.) * .0085 / k; for (int i = 0; i < 14; i++) { float a = float(i) * 2.39996; vec3 t = see(q + vec2(cos(a), sin(a)) * r * sqrt((float(i) + 1.) / 14.)); float d = (dot(t, L) - l) * 16.; float g = exp(-d * d); s += t * g; w += g; } o = mix(c, s / w, face.x * .85); } float y = dot(o, L); o += face.y * .18 * y * (1. - y) * (1.25 - .5 * y); o = mix(o, vec3(y) + vec3(.083, -.022, -.105) * (.4 + y), face.z * .3); c = mix(c, o, f); } } " +
            "if (blur > .5) c = mix(texture2D(far, (q - .5) / k + .5).rgb, c, person(q)); if (more.x > 0.) { vec3 h = texture2D(halo, (q - .5) / k + .5).rgb; c = 1. - (1. - c) * (1. - h * h * more.x * .6); } if (tone > .5) c = table(c); " +
            "vec2 p = (real - .5) * size; float z = dot(p, p) / (dot(size, size) * .25); c *= 1. - last.x * z * z * .85; if (last.y > 0.) { vec2 g = floor(real * size / 1.6); float n = fract(sin(dot(g + time * 61., vec2(12.9898, 78.233))) * 43758.5453) + fract(sin(dot(g + time * 37., vec2(39.346, 11.135))) * 24634.6345) - 1.; float l = dot(c, L); c += n * last.y * .13 * (.25 + 3. * l * (1. - l)); } " +
            "if (more.z > .5) { float l = dot(c, L); c = l < .03 ? vec3(.45, .1, .6) : l < .1 ? vec3(.1, .35, .9) : l > .97 ? vec3(1., .1, .1) : l > .9 ? vec3(1., .85, .1) : (l > .38 && l < .47) ? vec3(.2, .75, .3) : (l > .52 && l < .62) ? vec3(1., .55, .7) : vec3(l); } if (last.z > .5 && abs(real.x - .5) > .372) c = vec3(0.); gl_FragColor = vec4(c, 1.); }"
        private const val ALL = HEAD + REST
        private const val WHOLE = LAID + REST
    }
}
