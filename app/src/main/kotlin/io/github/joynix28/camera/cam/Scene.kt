// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.content.res.AssetManager
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * The effects that live on the graphics chip alone, one small program each: see assets/scene. The same ones paint the viewfinder, from [Painter], and the photo, from the darkroom.
 * A picture here is a texture whose first line is the bottom one, except a photo. All of it runs on the thread of one graphics context, and belongs to it.
 */
internal class Scene(private val assets: AssetManager) {
    class Pad(val fbo: Int, val tex: Int, val w: Int, val h: Int)
    /** A picture to work from. [chroma]: not 0 for a photo, which comes in two textures, the top line first. */
    class Sight(val tex: Int, val w: Int, val h: Int, val chroma: Int = 0)
    /** What the programs are told besides the picture. [who]: the mask, 0 when there is nobody. */
    class Say(val who: Int, /** How the mask lies in the picture: cosine, sine, and 1 when its top line comes first. */ val lay: FloatArray, /** How the picture lies: cosine and sine. */ val head: FloatArray, val time: Float, /** Hue, how strong, how light. */ val pick: FloatArray, val own: Bitmap?)

    private val programs = HashMap<String, Int>(); private var first: Pad? = null; private var second: Pad? = null; private var black = 0; private var ownTex = 0; private var ownOf: Bitmap? = null
    private val start by lazy { text("start") }
    private fun text(name: String) = assets.open("scene/$name.glsl").bufferedReader().use { it.readText() }

    /** One program. [name]: "back/SKY", "trick/COMIC" or "soft". */
    private fun program(name: String, photo: Boolean): Int = programs.getOrPut(if (photo) "$name photo" else name) {
        val s = if (name == "fill") text(name) else (if (photo) "#define PHOTO 1\n" else "") + start + text(name) + when { name.startsWith("trick/") -> TRICK; name.startsWith("back/") -> BACK; else -> "" }
        fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it); val ok = IntArray(1); GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, ok, 0); check(ok[0] == 1) { "$name: ${GLES20.glGetShaderInfoLog(it)}" } }
        GLES20.glCreateProgram().also { GLES20.glAttachShader(it, sh(GLES20.GL_VERTEX_SHADER, "attribute vec2 p; attribute vec2 t; varying vec2 q; void main(){ gl_Position = vec4(p, 0., 1.); q = t; }")); GLES20.glAttachShader(it, sh(GLES20.GL_FRAGMENT_SHADER, s)); GLES20.glLinkProgram(it); val ok = IntArray(1); GLES20.glGetProgramiv(it, GLES20.GL_LINK_STATUS, ok, 0); check(ok[0] == 1) { "$name: ${GLES20.glGetProgramInfoLog(it)}" }
            GLES20.glUseProgram(it); PLUGS.forEachIndexed { i, n -> val l = GLES20.glGetUniformLocation(it, n); if (l >= 0) GLES20.glUniform1i(l, i) } }
    }

    /** What is behind somebody, out of focus, and what is hidden by them guessed from what is around. */
    private fun soft(from: Sight, say: Say): Int {
        val k = 480f / maxOf(from.w, from.h); val w = (from.w * k).toInt().coerceAtLeast(2); val h = (from.h * k).toInt().coerceAtLeast(2); var a = pad(first, w, h).also { first = it }; var b = pad(second, w, h).also { second = it }
        val p = program("soft", from.chroma != 0); use(p, from, say, 0); GLES20.glUniform2f(at(p, "px"), .25f / w, .25f / h); onto(a); draw(p, WHOLE)
        val f = program("fill", false); val s = minOf(w, h); for ((r, keep) in STEPS) { GLES20.glUseProgram(f); bind("stage", a.tex); GLES20.glUniform2f(at(f, "r"), r * s / w, r * s / h); GLES20.glUniform1f(at(f, "keep"), keep); onto(b); draw(f, WHOLE); val t = a; a = b; b = t }
        return a.tex
    }

    /** Paints [name] from [from] onto what is bound by [target], which says its size. @param q the corners: bottom left, bottom right, top left, top right; where each looks in the picture */
    fun paint(name: String, from: Sight, say: Say, q: FloatArray = WHOLE, target: () -> Unit) {
        val behind = if (name in NEEDS || name.startsWith("back/")) soft(from, say) else 0; val mine = if (name == OWN) own(say.own) else 0
        val p = program(name, from.chroma != 0); use(p, from, say, behind); GLES20.glUniform2f(at(p, "head"), say.head[0], say.head[1]); GLES20.glUniform2f(at(p, "size"), from.w.toFloat(), from.h.toFloat()); GLES20.glUniform1f(at(p, "time"), say.time); val o = say.own; GLES20.glUniform4f(at(p, "pick"), say.pick[0], say.pick[1], say.pick[2], if (o == null) 1f else o.width / o.height.toFloat()); if (mine != 0) bind("own", mine)
        target(); draw(p, q)
    }
    fun ready(name: String, photo: Boolean) { program(name, photo); if (name in NEEDS || name.startsWith("back/")) { program("soft", photo); program("fill", false) } }

    /** A texture is made before any is plugged in: making one takes the first plug. */
    private fun use(p: Int, from: Sight, say: Say, behind: Int) { val who = if (say.who != 0) say.who else none(); GLES20.glUseProgram(p); bind("stage", from.tex); if (from.chroma != 0) bind("chroma", from.chroma); bind("who", who); if (behind != 0) bind("soft", behind); GLES20.glUniform3f(at(p, "lay"), say.lay[0], say.lay[1], say.lay[2]) }
    /** Nobody anywhere. */
    private fun none(): Int { if (black == 0) { val t = IntArray(1); GLES20.glGenTextures(1, t, 0); black = t[0]; GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, black); smooth(); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_LUMINANCE, 2, 2, 0, GLES20.GL_LUMINANCE, GLES20.GL_UNSIGNED_BYTE, ByteBuffer.allocateDirect(4)) }; return black }
    private fun own(b: Bitmap?): Int { if (b == null) return none(); if (b !== ownOf) { if (ownTex == 0) { val t = IntArray(1); GLES20.glGenTextures(1, t, 0); ownTex = t[0] }; GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, ownTex); smooth(); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); ownOf = b }; return ownTex }

    fun onto(p: Pad) { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, p.fbo); GLES20.glViewport(0, 0, p.w, p.h) }
    fun pad(old: Pad?, w: Int, h: Int): Pad {
        if (old != null && old.w == w && old.h == h) return old; old?.let(::drop)
        val t = IntArray(2); GLES20.glGenTextures(1, t, 0); GLES20.glGenFramebuffers(1, t, 1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null); smooth()
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, t[1]); GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, t[0], 0); val s = GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); check(s == GLES20.GL_FRAMEBUFFER_COMPLETE) { "a sheet of ${w}x$h: ${s.toString(16)}" }; return Pad(t[1], t[0], w, h)
    }
    fun drop(p: Pad) { GLES20.glDeleteFramebuffers(1, intArrayOf(p.fbo), 0); GLES20.glDeleteTextures(1, intArrayOf(p.tex), 0) }
    fun smooth() { for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, v) }
    private fun bind(n: String, t: Int) { GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + PLUGS.indexOf(n)); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t); GLES20.glActiveTexture(GLES20.GL_TEXTURE0) }
    private fun at(p: Int, n: String) = GLES20.glGetUniformLocation(p, n)
    private val verts = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private fun draw(p: Int, q: FloatArray) {
        verts.rewind(); for (i in 0..3) { verts.put((i and 1) * 2f - 1); verts.put((i shr 1) * 2f - 1); verts.put(q[i * 2]); verts.put(q[i * 2 + 1]) }
        val a = GLES20.glGetAttribLocation(p, "p"); val t = GLES20.glGetAttribLocation(p, "t"); verts.position(0); GLES20.glVertexAttribPointer(a, 2, GLES20.GL_FLOAT, false, 16, verts); GLES20.glEnableVertexAttribArray(a); verts.position(2); GLES20.glVertexAttribPointer(t, 2, GLES20.GL_FLOAT, false, 16, verts); GLES20.glEnableVertexAttribArray(t); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    companion object {
        val WHOLE = floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f); private val PLUGS = listOf("stage", "chroma", "who", "soft", "own"); private const val OWN = "back/OWN"
        /** Out of focus first, then twice further into what is hidden. */
        private val STEPS = listOf(.045f to 0f, .15f to 1f, .42f to 1f)
        /** Those that look at what is behind somebody. */
        private val NEEDS = setOf("trick/HOLO", "trick/GHOST", "trick/CLOAK")
        private const val TRICK = "void main() { gl_FragColor = vec4(clamp(paint(place()), 0., 1.), 1.); }\n"
        /** What was behind is taken off the edges, hair by hair, before the new one is put there. */
        private const val BACK = "void main() { float a = person(q); vec3 f = min(max(see(q) - (1. - a) * texture2D(soft, q).rgb, 0.), vec3(a)); gl_FragColor = vec4(clamp(f + (1. - a) * back(place()), 0., 1.), 1.); }\n"
    }
}
