// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.cam

import android.graphics.Bitmap
import io.github.joynix28.camera.core.Aim
import io.github.joynix28.camera.core.Mode
import io.github.joynix28.camera.core.Settings
import io.github.joynix28.camera.core.Targets
import io.github.joynix28.camera.lab.Native
import io.github.joynix28.camera.lab.Sphere
import io.github.joynix28.camera.save.Facts
import io.github.joynix28.camera.save.Store
import io.github.joynix28.camera.save.Xmp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update

data class Globed(val running: Boolean = false, val aims: List<Aim> = emptyList(), val done: Set<Int> = emptySet(), val fovX: Float = 1f, val fovY: Float = 1.25f, val yaw: Float = 0f, val building: Boolean = false)

/** Photos all around: says where to look, takes each one by itself when the phone is there and still, joins them. */
class Globe(private val engine: Engine, private val motion: Motion, private val settings: Settings, private val store: Store) {
    private val _s = MutableStateFlow(Globed()); val state: StateFlow<Globed> = _s
    private var sphere: Sphere? = null; private var mode = Mode.SPHERE; private var began = 0L
    @Volatile private var taking = false; private var calm = 0

    fun begin(m: Mode) {
        val r = motion.rotation.value ?: return; val c = engine.state.value.camera ?: return; if (_s.value.running || _s.value.building) return
        mode = m; val (fx, fy) = c.fov(4, 3); val yaw = Targets.aim(Targets.ahead(r)).yaw
        engine.inLab { sphere?.close(); sphere = Sphere() }
        began = System.currentTimeMillis(); _s.value = Globed(true, if (m == Mode.SPHERE) Targets.sphere(fx, fy) else Targets.row(fx), emptySet(), fx, fy, yaw)
    }

    /** Called at each movement of the phone. */
    fun moved(raw: FloatArray) {
        val s = _s.value; if (!s.running || taking) return
        val r = Targets.level(raw, s.yaw); val a = Targets.ahead(r)
        val (i, d) = s.aims.withIndex().filter { it.index !in s.done }.map { it.index to Targets.angle(a, it.value.vector()) }.minByOrNull { it.second } ?: run { end(); return }
        // The first photo is wherever one looks: nothing to aim at.
        if (d < NEAR && motion.shake < 5f) { if (++calm > 14) { calm = 0; take(i, r) } } else calm = 0
    }

    private fun take(i: Int, r: FloatArray) {
        taking = true; val c = engine.state.value.camera ?: run { taking = false; return }
        engine.sphereShot({ f ->
            f.use {
                val side = c.turn % 180 != 0; val w = if (side) f.h else f.w; val h = if (side) f.w else f.h; val k = minOf(1f, 1200f / w)
                sphere?.add(f, c.turn, (w * k).toInt(), (h * k).toInt(), _s.value.fovX, _s.value.fovY, r)
            }
            _s.update { it.copy(done = it.done + i) }; taking = false
            if (_s.value.done.size == _s.value.aims.size) end()
        }) { taking = false }
    }

    fun cancel() { if (!_s.value.running) return; _s.value = Globed(); engine.sphereOver(); engine.inLab { sphere?.close(); sphere = null } }

    fun end() {
        val s = _s.value; if (!s.running) return; if (s.done.size < 2) { cancel(); return }
        _s.value = s.copy(running = false, building = true); engine.sphereOver()
        engine.inLab {
            try {
                val sp = sphere ?: return@inLab; sp.settle()
                val W = settings.sphereWidth.value; val H = W / 2; val b = Bitmap.createBitmap(W, H, Bitmap.Config.ARGB_8888); val part = sp.render(b); sp.close(); sphere = null; if (mode == Mode.SPHERE || part > .8f) Native.sphereFill(b); val limits = if (mode == Mode.SPHERE || part > .8f) null else Native.sphereBand(b); engine.taste.table?.let { Native.bitmapPaint(b, it, io.github.joynix28.camera.core.Looks.N) }
                val time = began; val facts = Facts(time)
                val uri = if (mode == Mode.SPHERE || part > .8f) { store.bitmap(b, store.name("PANO_", time, "_360"), 92, facts, Xmp.sphere(W, H, 0, 0, W, H)) }
                else {
                    val (l, t, r, bo) = limits!!; val w = (r - l).coerceAtMost(W); val cut = Bitmap.createBitmap(w, bo - t, Bitmap.Config.ARGB_8888); val cv = android.graphics.Canvas(cut); val p = android.graphics.Paint()
                    cv.drawBitmap(b, -l.toFloat(), -t.toFloat(), p); if (r > W) cv.drawBitmap(b, (W - l).toFloat(), -t.toFloat(), p)
                    store.bitmap(cut, store.name("PANO_", time), 94, facts, Xmp.sphere(W, H, l, t, w, bo - t)).also { cut.recycle() }
                }
                b.recycle(); engine.saved(uri)
            } catch (e: OutOfMemoryError) { engine.trouble.value = Trouble.MEMORY } catch (e: Exception) { android.util.Log.w("Globe", "end", e); engine.trouble.value = Trouble.SAVE }
            finally { sphere?.close(); sphere = null; _s.value = Globed() }
        }
    }

    companion object { /** Close enough to the point, in radians. */ const val NEAR = .055f }
}
