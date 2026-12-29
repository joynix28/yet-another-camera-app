// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.view.OrientationEventListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/** How the phone is held, and how still. Listens only while the viewfinder is on. */
class Motion(ctx: Context, private val handler: Handler) : SensorEventListener {
    private val sm = ctx.getSystemService(SensorManager::class.java)
    /** Quarter turns, in degrees: 0, 90, 180, 270. */
    private val _turn = MutableStateFlow(0); val turn: StateFlow<Int> = _turn
    /** How far from level, in degrees, whatever the way it is held. */
    private val _roll = MutableStateFlow(0f); val roll: StateFlow<Float> = _roll
    /** Speed in degrees a second, smoothed. */
    @Volatile var shake = 0f; private set
    /** Phone to world. A new one each time: it can be kept. */
    private val _r = MutableStateFlow<FloatArray?>(null); val rotation: StateFlow<FloatArray?> = _r
    private var spinning = false

    private val held = object : OrientationEventListener(ctx) {
        override fun onOrientationChanged(o: Int) { if (o == ORIENTATION_UNKNOWN) return; val now = _turn.value; val d = abs(((o - now + 540) % 360) - 180); if (d > 55) _turn.value = ((o + 45) / 90 * 90) % 360 }
    }

    fun start() {
        held.enable()
        sm.getDefaultSensor(Sensor.TYPE_GRAVITY)?.let { sm.registerListener(this, it, 60_000, handler) }
        sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { sm.registerListener(this, it, 20_000, handler) }
    }
    fun stop() { held.disable(); sm.unregisterListener(this); spinning = false; _r.value = null }

    /** Only the sphere needs it. */
    fun spin(on: Boolean) {
        if (on == spinning) return; spinning = on
        val s = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: return
        if (on) sm.registerListener(this, s, 10_000, handler) else { sm.unregisterListener(this, s); _r.value = null }
    }
    val canSpin get() = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) != null || sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_GRAVITY -> { val (x, y) = e.values; if (sqrt(x * x + y * y) < 3f) _roll.value = 0f /* flat: nothing is level */ else { val a = Math.toDegrees(atan2(x, y).toDouble()).toFloat(); val o = a - 90f * Math.round(a / 90f); _roll.value = _roll.value * .6f + o * .4f } }
            Sensor.TYPE_GYROSCOPE -> { val (x, y, z) = e.values; shake = shake * .85f + Math.toDegrees(sqrt(x * x + y * y + z * z).toDouble()).toFloat() * .15f }
            else -> { val m = FloatArray(9); SensorManager.getRotationMatrixFromVector(m, e.values); _r.value = m }
        }
    }
    override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
}
