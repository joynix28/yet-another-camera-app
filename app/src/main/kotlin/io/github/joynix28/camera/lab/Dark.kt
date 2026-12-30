// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.lab

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.GLES20
import android.opengl.GLUtils
import android.os.Handler
import android.os.HandlerThread
import io.github.joynix28.camera.cam.Journal
import io.github.joynix28.camera.cam.Scene
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.cos
import kotlin.math.sin

/** The darkroom: what the graphics chip paints on the viewfinder it paints on the photo, with the same programs. Its own thread, and its own corner of the chip. */
internal class Dark(private val ctx: Context) {
    private val h by lazy { Handler(HandlerThread("dark").apply { start() }.looper) }; private var dpy: EGLDisplay = EGL14.EGL_NO_DISPLAY; private var scene: Scene? = null; private var most = 0

    private fun <T> inside(f: (Scene) -> T): Result<T> { var r: Result<T> = Result.failure(IllegalStateException("the darkroom is late")); val l = CountDownLatch(1); h.post { r = runCatching { f(open()) }; l.countDown() }; l.await(40, TimeUnit.SECONDS); return r }
    private fun open(): Scene { scene?.let { return it }
        val d = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY); val v = IntArray(2); check(EGL14.eglInitialize(d, v, 0, v, 1)); val c = arrayOfNulls<EGLConfig>(1); val n = IntArray(1)
        check(EGL14.eglChooseConfig(d, intArrayOf(EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8, EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT, EGL14.EGL_NONE), 0, c, 0, 1, n, 0) && n[0] > 0)
        val x: EGLContext = EGL14.eglCreateContext(d, c[0], EGL14.EGL_NO_CONTEXT, intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0); check(x != EGL14.EGL_NO_CONTEXT); val s = EGL14.eglCreatePbufferSurface(d, c[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0); check(EGL14.eglMakeCurrent(d, s, s, x)); dpy = d
        GLES20.glPixelStorei(GLES20.GL_UNPACK_ALIGNMENT, 1); GLES20.glPixelStorei(GLES20.GL_PACK_ALIGNMENT, 1); val m = IntArray(1); GLES20.glGetIntegerv(GLES20.GL_MAX_TEXTURE_SIZE, m, 0); most = m[0]; return Scene(ctx.assets).also { scene = it }
    }

    /**
     * Paints these scenes on a photo, one after the other. @param turn how it must be turned to stand head up @param cut who is in it
     * @return false when the chip would not: the photo is then as it was
     */
    fun paint(f: Frame, names: List<String>, cut: Person.Cut?, turn: Int, time: Float, pick: FloatArray, own: Bitmap?): Boolean {
        val mask = cut?.let(f::refine); return inside { s -> val w = f.w; val hh = f.h; check(maxOf(w, hh) <= most) { "${w}x$hh is too large, $most at most" }; val made = ArrayList<Int>(); var whole: Scene.Pad? = null; var tile: Scene.Pad? = null
            fun texture(kind: Int, tw: Int, th: Int, b: ByteBuffer): Int { val t = IntArray(1); GLES20.glGenTextures(1, t, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]); s.smooth(); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, kind, tw, th, 0, kind, GLES20.GL_UNSIGNED_BYTE, b); made += t[0]; return t[0] }
            try {
                val m = f.memory(); m.position(0); val luma = texture(GLES20.GL_LUMINANCE, w, hh, m); m.position(w * hh); var from = Scene.Sight(luma, w, hh, texture(GLES20.GL_LUMINANCE_ALPHA, w / 2, hh / 2, m.slice()))
                val who = if (mask == null) 0 else texture(GLES20.GL_LUMINANCE, mask.w, mask.h, ByteBuffer.allocateDirect(mask.a.size).put(mask.a).apply { rewind() }); val a = Math.toRadians(turn.toDouble()); val say = Scene.Say(who, floatArrayOf(1f, 0f, 1f), floatArrayOf(cos(a).toFloat(), sin(a).toFloat()), time, pick, own)
                for (n in names.dropLast(1)) { val p = s.pad(null, w, hh); s.paint(n, from, say) { s.onto(p) }; whole?.let(s::drop); whole = p; from = Scene.Sight(p.tex, w, hh) }
                // Strip by strip, or the photo would be there four times over. The first line read back is the top one.
                val th = minOf(1024, hh); val t = s.pad(null, w, th).also { tile = it }; val px = ByteBuffer.allocateDirect(w * th * 4).order(ByteOrder.nativeOrder()); var y = 0; val last = names.last(); val strips = ArrayList<Int>()
                while (y < hh) { val n = minOf(th, hh - y); val hi = 1 - y / hh.toFloat(); val lo = 1 - (y + n) / hh.toFloat(); s.paint(last, from, say, floatArrayOf(0f, hi, 1f, hi, 0f, lo, 1f, lo)) { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, t.fbo); GLES20.glViewport(0, 0, w, n) }
                    px.rewind(); GLES20.glReadPixels(0, 0, w, n, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px); val e = GLES20.glGetError(); check(e == GLES20.GL_NO_ERROR) { "error ${e.toString(16)}" }; f.take(px, y, n); strips += n; y += n }
            } finally { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); whole?.let(s::drop); tile?.let(s::drop); GLES20.glDeleteTextures(made.size, made.toIntArray(), 0); for (i in 0 until 8) if (GLES20.glGetError() == GLES20.GL_NO_ERROR) break } }.onFailure { Journal.note("! darkroom", it) }.isSuccess
    }

    /** A small picture, standing head up, in each of these scenes. [each] is told as soon as one is ready. */
    fun tries(b: Bitmap, names: List<String>, cut: Person.Cut?, time: Float, pick: FloatArray, own: Bitmap?, stopped: () -> Boolean, each: (String, Bitmap) -> Unit) {
        val up = Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postScale(1f, -1f) }, false).let { if (it.config == Bitmap.Config.ARGB_8888) it else it.copy(Bitmap.Config.ARGB_8888, false) }; val w = up.width; val hh = up.height; val t = IntArray(2)
        inside { s -> GLES20.glGenTextures(2, t, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]); s.smooth(); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, up, 0); if (cut != null) { GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[1]); s.smooth(); val m = ByteBuffer.allocateDirect(cut.a.size); for (v in cut.a) m.put((v * 255).toInt().coerceIn(0, 255).toByte()); m.rewind(); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, cut.n, cut.n, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, m) } }.onFailure { return }
        for (n in names) { if (stopped()) break; inside { s -> val p = s.pad(null, w, hh); try { s.paint(n, Scene.Sight(t[0], w, hh), Scene.Say(if (cut != null) t[1] else 0, floatArrayOf(1f, 0f, 1f), floatArrayOf(1f, 0f), time, pick, own), floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f)) { s.onto(p) }
            val px = ByteBuffer.allocateDirect(w * hh * 4).order(ByteOrder.nativeOrder()); GLES20.glReadPixels(0, 0, w, hh, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, px); px.rewind(); Bitmap.createBitmap(w, hh, Bitmap.Config.ARGB_8888).also { it.copyPixelsFromBuffer(px) } } finally { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); s.drop(p) } }.onSuccess { each(n, it) }.onFailure { Journal.note("! scene $n", it) } }
        inside { GLES20.glDeleteTextures(2, t, 0) }
    }
}
