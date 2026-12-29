// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ui

import android.content.Context
import android.graphics.Bitmap
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.joynix28.camera.core.Targets
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** Stands inside a sphere: turn the phone, or slide the finger. */
@Composable
fun SphereView(b: Bitmap, modifier: Modifier = Modifier) = AndroidView({ SphereSurface(it, b) }, modifier, onRelease = { it.onPause() })

private class SphereSurface(ctx: Context, private val b: Bitmap) : GLSurfaceView(ctx), GLSurfaceView.Renderer, SensorEventListener {
    private val sm = ctx.getSystemService(SensorManager::class.java); private var fov = 1.25f; private var yaw = 0f; private var pitch = 0f; private var x = 0f; private var y = 0f
    @Volatile private var gyro: FloatArray? = null; private var base = Float.NaN; private var program = 0; private var shape = 1f
    private val pinch = ScaleGestureDetector(ctx, object : ScaleGestureDetector.SimpleOnScaleGestureListener() { override fun onScale(d: ScaleGestureDetector): Boolean { fov = (fov / d.scaleFactor).coerceIn(.35f, 2f); requestRender(); return true } })
    private val quad = ByteBuffer.allocateDirect(32).order(ByteOrder.nativeOrder()).asFloatBuffer().put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f)).apply { rewind() }
    init { setEGLContextClientVersion(2); setRenderer(this); renderMode = RENDERMODE_WHEN_DIRTY }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
    override fun onDetachedFromWindow() { sm.unregisterListener(this); super.onDetachedFromWindow() }
    override fun onSensorChanged(e: SensorEvent) { val m = FloatArray(9); SensorManager.getRotationMatrixFromVector(m, e.values); if (base.isNaN()) base = Targets.aim(Targets.ahead(m)).yaw; gyro = Targets.level(m, base); requestRender() }
    override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit

    @Suppress("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        parent.requestDisallowInterceptTouchEvent(true); pinch.onTouchEvent(e)
        when (e.actionMasked) { MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_POINTER_DOWN -> { x = e.x; y = e.y }; MotionEvent.ACTION_MOVE -> { if (e.pointerCount == 1) { yaw = Targets.wrap(yaw - (e.x - x) / height * fov * 1.2f); if (gyro == null) pitch = (pitch + (e.y - y) / height * fov * 1.2f).coerceIn(-1.5f, 1.5f) }; x = e.x; y = e.y; requestRender() } }
        return true
    }

    override fun onSurfaceCreated(gl: GL10?, c: EGLConfig?) {
        fun sh(t: Int, s: String) = GLES20.glCreateShader(t).also { GLES20.glShaderSource(it, s); GLES20.glCompileShader(it) }
        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, sh(GLES20.GL_VERTEX_SHADER, "attribute vec2 p; varying vec2 v; uniform vec2 k; void main(){ v = p * k; gl_Position = vec4(p, 0., 1.); }"))
            GLES20.glAttachShader(it, sh(GLES20.GL_FRAGMENT_SHADER, "precision highp float; varying vec2 v; uniform mat3 r; uniform sampler2D s; void main(){ vec3 d = normalize(r * vec3(v, -1.)); vec2 t = vec2(atan(d.x, d.y) / 6.2831853 + .5, .5 - asin(clamp(d.z, -1., 1.)) / 3.1415927); gl_FragColor = texture2D(s, t); }")); GLES20.glLinkProgram(it)
        }
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, t[0])
        for ((k, w) in listOf(GLES20.GL_TEXTURE_MIN_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_MAG_FILTER to GLES20.GL_LINEAR, GLES20.GL_TEXTURE_WRAP_S to GLES20.GL_CLAMP_TO_EDGE, GLES20.GL_TEXTURE_WRAP_T to GLES20.GL_CLAMP_TO_EDGE)) GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, k, w)
        GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, b, 0)
    }
    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) { GLES20.glViewport(0, 0, w, h); shape = w.toFloat() / h }
    override fun onDrawFrame(gl: GL10?) {
        val c = cos(yaw); val s = sin(yaw); val cp = cos(pitch); val sp = sin(pitch)
        // Without a sensor: upright, looking at the horizon.
        val g = gyro ?: floatArrayOf(1f, 0f, 0f, 0f, -sp, -cp, 0f, cp, -sp); val m = FloatArray(9) { i -> when (i / 3) { 0 -> c * g[i] + s * g[i + 3]; 1 -> -s * g[i - 3] + c * g[i]; else -> g[i] } }
        GLES20.glUseProgram(program); val k = tan(fov / 2); GLES20.glUniform2f(GLES20.glGetUniformLocation(program, "k"), k * shape, k)
        GLES20.glUniformMatrix3fv(GLES20.glGetUniformLocation(program, "r"), 1, false, FloatArray(9) { m[it % 3 * 3 + it / 3] }, 0) // columns first
        val p = GLES20.glGetAttribLocation(program, "p"); GLES20.glVertexAttribPointer(p, 2, GLES20.GL_FLOAT, false, 0, quad); GLES20.glEnableVertexAttribArray(p); GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }
}
