// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.graphics.Bitmap
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLUtils
import io.github.joynix28.camera.core.Face
import io.github.joynix28.camera.core.Kit
import io.github.joynix28.camera.core.Mask
import io.github.joynix28.camera.core.Pose
import io.github.joynix28.camera.core.Shape
import io.github.joynix28.camera.lab.Flat
import io.github.joynix28.camera.lab.Person
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * In front of a mirror: on the graphics chip, the same as face.hpp does to a photo. The shape of a face, its make-up, its eyes and teeth, and what it wears.
 * The picture of the camera is first laid head up on a sheet; the painter then works from that sheet. Everything here runs on the painter's thread.
 */
internal class Mirror(private val flat: Flat, private val sheets: (String) -> Bitmap?) {
    private class Pad(val fbo: Int, val tex: Int, val w: Int, val h: Int)
    private var bend = 0; private var make = 0; private var wear = 0; private var bare = 0
    private var one: Pad? = null; private var two: Pad? = null; private var low: Pad? = null; private val small = HashMap<Int, Pad>(); private val planes = IntArray(3); private val worn = HashMap<String, Triple<Int, Int, Int>>()
    /** The faces of the last picture that was shown, where they are now that they have been bent. */
    var seen: List<Face> = emptyList(); private set

    private fun ready() {
        if (bend != 0) return; bend = program(BEND); make = program(MAKE); wear = program(WEAR); bare = program(BARE)
        // Twelve areas, four in each picture.
        val n = flat.side; GLES20.glGenTextures(3, planes, 0); for (k in 0 until 3) { GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, planes[k]); soft(); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, n, n, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, flat.four(k)) }
    }

    /** A square of the picture for the networks to look at, n by n, the top line first, four bytes a point. */
    fun cut(cam: Int, m: FloatArray, across: Int, down: Int, cx: Float, cy: Float, side: Float, angle: Float, n: Int): ByteBuffer {
        ready(); val p = small.getOrPut(n) { pad(null, n, n) }; val c = kotlin.math.cos(angle); val s = kotlin.math.sin(angle); var i = 0
        // The first line read back is the bottom one: the square is drawn upside down.
        for (y in 0..1) for (x in 0..1) { val u = (x - .5f) * side; val v = (y - .5f) * side; quad[i++] = x * 2f - 1; quad[i++] = y * 2f - 1; quad[i++] = (cx + u * c - v * s) / across; quad[i++] = 1 - (cy + u * s + v * c) / down }
        GLES20.glUseProgram(bend); camera(cam, m); val o = side / n * .25f; GLES20.glUniform2f(at(bend, "px"), o / across, o / down); onto(p); strip(bend); val b = cuts.getOrPut(n) { ByteBuffer.allocateDirect(n * n * 4).order(ByteOrder.nativeOrder()) }; b.rewind(); GLES20.glReadPixels(0, 0, n, n, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, b); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); return b
    }

    private val cuts = HashMap<Int, ByteBuffer>()

    /** @return the picture head up, w by h, with these faces as they are wanted. The faces are where the camera sees them, in points of [w] by [h]. @param flip see [Painter.flip] */
    fun show(cam: Int, m: FloatArray, w: Int, h: Int, faces: List<Face>, look: Mask, flip: Boolean): Int {
        ready(); val a = pad(one, w, h).also { one = it }; GLES20.glUseProgram(bend); camera(cam, m); GLES20.glUniform2f(at(bend, "px"), 0f, 0f); onto(a); full(); strip(bend)
        val sorted = faces.sortedBy { it.half }; val bends = look.shape.bends(sorted); for (b in bends.all) grid(b, bends, w, h); seen = sorted.map(bends::move)
        var out = a
        if (!look.kit.none || look.worn.paint != null) { val b = pad(two, w, h).also { two = it }; copy(a, b); for (f in seen) paint(f, look.kit, a, b, look.worn.paint); out = b }
        for (part in look.worn.parts) sheet(part.sheet)?.let { (t, tw, th) -> onto(out); GLES20.glUseProgram(wear); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); bind("s", t)
            for (f in seen) { val c = part.corners(f, Pose(f), th / tw.toFloat(), flip); var i = 0; for (k in 0 until 4) { quad[i++] = c[k * 2] / w * 2 - 1; quad[i++] = 1 - c[k * 2 + 1] / h * 2; quad[i++] = (k and 1).toFloat(); quad[i++] = (k shr 1).toFloat() }; GLES20.glUniform1f(at(wear, "light"), Person.bright(f)); strip(wear) }; GLES20.glDisable(GLES20.GL_BLEND) }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); return out.tex
    }

    /** Where the skin of these faces is bare, a third as large, and in the second colour where there is a face at all. */
    fun area(w: Int, h: Int, faces: List<Face>): Int {
        ready(); val l = pad(low, w / 3, h / 3).also { low = it }; onto(l); GLES20.glClearColor(0f, 0f, 0f, 0f); GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT); GLES20.glUseProgram(bare); bind("c", planes[2]); for (f in faces) { corners(f, w, h); for (k in 0..2) { GLES20.glUniform1f(at(bare, "kind"), k.toFloat()); triangles(bare, k, f) } }
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); return l.tex
    }

    private fun paint(f: Face, k: Kit, from: Pad, to: Pad, paint: String?) {
        onto(to); GLES20.glUseProgram(make); bind("pic", from.tex); bind("a", planes[0]); bind("b", planes[1]); bind("c", planes[2]); val p = paint?.let(::sheet); if (p != null) bind("p", p.first); val n = k.numbers()
        GLES20.glUniform2f(at(make, "size"), from.w.toFloat(), from.h.toFloat()); GLES20.glUniform1fv(at(make, "k"), n.size, n, 0); GLES20.glUniform2f(at(make, "face"), f.light.coerceAtLeast(.06f), if (p != null) 1f else 0f)
        for (e in 0..1) { val c = 468 + e * 5; val r = (1..4).map { f.far(c, c + it) }.average().toFloat().coerceAtLeast(1f); GLES20.glUniform3f(at(make, if (e == 0) "left" else "right"), f.x(c), from.h - f.y(c), r) }
        corners(f, from.w, from.h); for (t in 0..2) { GLES20.glUniform1f(at(make, "kind"), t.toFloat()); if (t == 0 || (if (t == 1) k.teeth else k.eyes + k.irisK) > 0) triangles(make, t, f) }
    }

    // ---- what is drawn, and with what
    private val quad = FloatArray(16); private val verts = ByteBuffer.allocateDirect(64).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private fun full() { var i = 0; for (y in 0..1) for (x in 0..1) { quad[i++] = x * 2f - 1; quad[i++] = y * 2f - 1; quad[i++] = x.toFloat(); quad[i++] = y.toFloat() } }
    private fun strip(pr: Int) { verts.rewind(); verts.put(quad); points(pr, verts); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4) }
    private fun points(pr: Int, b: java.nio.FloatBuffer) { val p = GLES20.glGetAttribLocation(pr, "p"); val t = GLES20.glGetAttribLocation(pr, "t"); b.position(0); GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 16, b); GLES20.glEnableVertexAttribArray(p); b.position(2); GLES20.glVertexAttribPointer(t, 2, GLES20.GL_FLOAT, false, 16, b); GLES20.glEnableVertexAttribArray(t) }

    private val knots = Shape.N; private val shift = FloatArray(2); private val net = ByteBuffer.allocateDirect(knots * knots * 16).order(ByteOrder.nativeOrder()).asFloatBuffer(); private val line = FloatArray(knots * 4)
    private val weave = ByteBuffer.allocateDirect((knots - 1) * (knots - 1) * 12).order(ByteOrder.nativeOrder()).asShortBuffer().apply { for (y in 0 until knots - 1) for (x in 0 until knots - 1) { val i = y * knots + x; for (k in intArrayOf(i, i + 1, i + knots, i + 1, i + knots + 1, i + knots)) put(k.toShort()) } }
    /** The place of a face again, each knot showing what was a little further. Same program, same camera. */
    private fun grid(b: Shape.Bend, all: Shape.Bends, w: Int, h: Int) {
        net.rewind(); for (y in 0 until knots) { for (x in 0 until knots) { val px = b.x + b.w * x / (knots - 1); val py = b.y + b.h * y / (knots - 1); all.at(px, py, shift); line[x * 4] = px / w * 2 - 1; line[x * 4 + 1] = 1 - py / h * 2; line[x * 4 + 2] = (px + shift[0]) / w; line[x * 4 + 3] = 1 - (py + shift[1]) / h }; net.put(line) }
        points(bend, net); weave.rewind(); GLES20.glDrawElements(GLES20.GL_TRIANGLES, weave.capacity(), GLES20.GL_UNSIGNED_SHORT, weave)
    }

    private val mesh = ByteBuffer.allocateDirect(468 * 16).order(ByteOrder.nativeOrder()).asFloatBuffer(); private val way = ByteBuffer.allocateDirect(flat.triangles * 6).order(ByteOrder.nativeOrder()).asShortBuffer(); private val keys = IntArray(flat.triangles); private val spot = FloatArray(468 * 4)
    private fun corners(f: Face, w: Int, h: Int) { for (i in 0 until 468) { spot[i * 4] = f.x(i) / w * 2 - 1; spot[i * 4 + 1] = 1 - f.y(i) / h * 2; spot[i * 4 + 2] = flat.u(i); spot[i * 4 + 3] = flat.v(i) }; mesh.rewind(); mesh.put(spot) }
    /** Those of one kind, far ones first: what is nearer is drawn over. */
    private fun triangles(pr: Int, kind: Int, f: Face) {
        var n = 0; val s = 400 / f.half.coerceAtLeast(1f); for (t in 0 until flat.triangles) if (flat.kind(t) == kind) keys[n++] = (((f.z(flat.corner(t, 0)) + f.z(flat.corner(t, 1)) + f.z(flat.corner(t, 2))) * -s).toInt() + 1_000_000 shl 10) or t
        java.util.Arrays.sort(keys, 0, n); way.rewind(); for (i in 0 until n) { val t = keys[i] and 1023; for (k in 0..2) way.put(flat.corner(t, k).toShort()) }; way.rewind(); points(pr, mesh); GLES20.glDrawElements(GLES20.GL_TRIANGLES, n * 3, GLES20.GL_UNSIGNED_SHORT, way)
    }

    private fun copy(a: Pad, b: Pad) { onto(b); GLES20.glUseProgram(wear); bind("s", a.tex); GLES20.glUniform1f(at(wear, "light"), 1f); full(); strip(wear) }
    private fun onto(p: Pad) { GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, p.fbo); GLES20.glViewport(0, 0, p.w, p.h) }
    private fun camera(t: Int, m: FloatArray) { GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + PLUGS.indexOf("cam")); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, t); GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glUniformMatrix4fv(at(bend, "m"), 1, false, m, 0) }
    private fun bind(n: String, t: Int) { GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + PLUGS.indexOf(n)); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t); GLES20.glActiveTexture(GLES20.GL_TEXTURE0) }
    private fun at(pr: Int, n: String) = GLES20.glGetUniformLocation(pr, n)
    private fun soft() { for ((k, v) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, v) }
    /** A sheet of what can be worn: its texture, its width and its height. Read once. */
    private fun sheet(name: String): Triple<Int, Int, Int>? = worn[name] ?: sheets(name)?.let { b -> val t = IntArray(1); GLES20.glGenTextures(1, t, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]); soft(); GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0); Triple(t[0], b.width, b.height).also { worn[name] = it } }
    private fun pad(old: Pad?, w: Int, h: Int): Pad {
        if (old != null && old.w == w && old.h == h) return old; if (old != null) { GLES20.glDeleteFramebuffers(1, intArrayOf(old.fbo), 0); GLES20.glDeleteTextures(1, intArrayOf(old.tex), 0) }
        val t = IntArray(2); GLES20.glGenTextures(1, t, 0); GLES20.glGenFramebuffers(1, t, 1); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0]); GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, w, h, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null); soft()
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, t[1]); GLES20.glFramebufferTexture2D(GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, t[0], 0); GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0); return Pad(t[1], t[0], w, h)
    }
    private fun program(fs: String): Int {
        fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it); val ok = IntArray(1); GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, ok, 0); check(ok[0] == 1) { GLES20.glGetShaderInfoLog(it) } }
        return GLES20.glCreateProgram().also { GLES20.glAttachShader(it, sh(GLES20.GL_VERTEX_SHADER, "attribute vec2 p; attribute vec2 t; varying vec2 q; void main(){ gl_Position = vec4(p, 0., 1.); q = t; }")); GLES20.glAttachShader(it, sh(GLES20.GL_FRAGMENT_SHADER, fs)); GLES20.glLinkProgram(it); val ok = IntArray(1); GLES20.glGetProgramiv(it, GLES20.GL_LINK_STATUS, ok, 0); check(ok[0] == 1) { GLES20.glGetProgramInfoLog(it) }
            GLES20.glUseProgram(it); PLUGS.forEachIndexed { i, n -> val l = GLES20.glGetUniformLocation(it, n); if (l >= 0) GLES20.glUniform1i(l, i) } }
    }

    companion object {
        private val PLUGS = listOf("cam", "pic", "a", "b", "c", "p", "s")
        /** The camera, head up. Four looks at each point when a large piece becomes a small one, and black around it. */
        private const val BEND = "#extension GL_OES_EGL_image_external : require\nprecision highp float; varying vec2 q; uniform mat4 m; uniform samplerExternalOES cam; uniform vec2 px; vec3 see(vec2 p){ return texture2D(cam, (m * vec4(p, 0., 1.)).xy).rgb; } void main(){ vec3 c = px.x > 0. ? (see(q + px) + see(q - px) + see(q + vec2(px.x, -px.y)) + see(q + vec2(-px.x, px.y))) * .25 : see(q); if (px.x > 0. && (q.x < 0. || q.y < 0. || q.x > 1. || q.y > 1.)) c = vec3(0.); gl_FragColor = vec4(c, 1.); }"
        private const val WEAR = "precision mediump float; varying vec2 q; uniform sampler2D s; uniform float light; void main(){ vec4 c = texture2D(s, q); gl_FragColor = vec4(c.rgb * light, c.a); }"
        private const val BARE = "precision mediump float; varying vec2 q; uniform sampler2D c; uniform float kind; void main(){ gl_FragColor = vec4(kind < .5 ? texture2D(c, q).a : 0., 1., 0., 1.); }"
        // The same mixes as in face.hpp, in the same order. k: the numbers of Kit.
        private const val MAKE = "precision highp float; varying vec2 q; uniform sampler2D pic; uniform sampler2D a; uniform sampler2D b; uniform sampler2D c; uniform sampler2D p; uniform vec2 size; uniform float k[30]; uniform vec2 face; uniform vec3 left; uniform vec3 right; uniform float kind; const vec3 L = vec3(.299, .587, .114); " +
            "vec3 pigment(vec3 o, vec3 t, float x, float lm, float gloss){ float l = dot(o, L) / lm; return mix(o, min(t * pow(clamp(l, .0001, 2.2), .8) + gloss * clamp((l - 1.05) * 1.6, 0., 1.), 1.), min(x, 1.)); } " +
            "vec3 white(vec3 o){ float l = dot(o, L); float hi = max(o.r, max(o.g, o.b)); float sat = hi > 0. ? (hi - min(o.r, min(o.g, o.b))) / hi : 0.; float w = smoothstep(.45 * face.x, .9 * face.x, l) * (1. - smoothstep(.34, .58, sat)) * k[24]; o = mix(o, vec3(l), .7 * w); return o + (1. - o) * .16 * w; } " +
            "vec3 look(vec3 o){ vec2 f = gl_FragCoord.xy; float d = min(distance(f, left.xy) / left.z, distance(f, right.xy) / right.z); float l = dot(o, L); float ring = smoothstep(.30, .46, d) * (1. - smoothstep(.88, 1.06, d)); " +
            "if (k[29] > 0.) { float t = l / face.x; vec3 i = vec3(k[26], k[27], k[28]) * (.30 + 1.5 * min(t, 1.2)) * (1. - .5 * smoothstep(.72, 1., d)); o = mix(o, min(i + max(0., t - 1.15), 1.), ring * k[29] * .82); l = dot(o, L); } " +
            "float w = smoothstep(.95, 1.15, d) * smoothstep(.35 * face.x, .8 * face.x, l) * k[25]; o = mix(o, vec3(l), .5 * w); return o + (1. - o) * (.13 * w + .20 * ring * k[25] * l); } " +
            "void main(){ vec3 o = texture2D(pic, gl_FragCoord.xy / size).rgb; if (kind > 1.5) o = look(o); else if (kind > .5) o = white(o); else { vec4 x = texture2D(a, q); vec4 y = texture2D(b, q); vec4 z = texture2D(c, q); " +
            "float g = z.x * k[21]; o *= vec3(1. - .24 * g, 1. - .32 * g, 1. - .38 * g); o = pigment(o, vec3(k[5], k[6], k[7]), x.y * k[8], face.x, 0.); g = z.y * k[22] * (.10 + .34 * dot(o, L)); o += (1. - o) * vec3(g, g * .97, g * .88); g = z.z * k[23]; o *= vec3(1. - .34 * g, 1. - .48 * g, 1. - .56 * g); " +
            "o = pigment(o, vec3(k[9], k[10], k[11]), x.z * k[12], face.x, 0.); o = pigment(o, vec3(k[13], k[14], k[15]), x.w * k[16], face.x, 0.); o = pigment(o, vec3(.16, .10, .08), y.w * k[20] * .8, face.x, 0.); o = pigment(o, vec3(k[0], k[1], k[2]), x.x * k[3], face.x * .82, k[4]); " +
            "o = mix(o, vec3(.045, .035, .04), max(max(y.x * k[17], y.y * k[18]), y.z * k[19]) * .94); if (face.y > .5) { vec4 t = texture2D(p, q); o = o * (1. - t.a) + t.rgb * clamp(dot(o, L) / face.x, .4, 1.5) * min(1., .35 + face.x); } } gl_FragColor = vec4(o, 1.); }"
    }
}
