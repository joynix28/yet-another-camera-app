// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.hunt

import android.annotation.SuppressLint
import android.content.AttributionSource
import android.content.Context
import android.content.ContextWrapper
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Process
import androidx.annotation.Keep
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * The helper Shizuku starts, when the user has it and agrees. It has the rights of the debugging shell, those of a computer plugged into the phone:
 * enough to see how the maker's own camera app talks to the driver, which no app may. It only reads, and only what is written here.
 */
@Keep
class ShellService @Keep constructor(ctx: Context) : IShell.Stub() {
    private val ctx = Shell(ctx); private val said = StringBuilder()
    private val cm by lazy { CameraManager::class.java.getDeclaredConstructor(Context::class.java).apply { isAccessible = true }.newInstance(this.ctx) }
    @Volatile private var prober: Prober? = null; @Volatile private var eye: Thread? = null
    private val sessions = LinkedHashMap<String, Dump.Seen>(); private val changes = LinkedHashSet<String>()
    /** Forgotten, it leaves by itself. */
    @Volatile private var last = System.nanoTime()
    init { Thread { while (System.nanoTime() - last < 20 * 60_000_000_000L) Thread.sleep(20_000); destroy() }.apply { isDaemon = true }.start() }

    /** In the shell's process, the shell's name: Android checks that the two go together. */
    private class Shell(c: Context) : ContextWrapper(c) {
        override fun getPackageName() = NAME; override fun getOpPackageName() = NAME; override fun getApplicationContext(): Context = this
        @SuppressLint("NewApi") override fun getAttributionSource(): AttributionSource = AttributionSource.Builder(Process.myUid()).setPackageName(NAME).build()
    }

    override fun destroy() { eye = null; prober?.close(); System.exit(0) }
    private fun note(s: String) { android.util.Log.i("ShellService", s); synchronized(said) { said.appendLine(s) } }

    /** One of the phone's own tools, with a limit to what it may say and how long it may take. */
    private fun tool(vararg words: String, most: Int = 3_000_000, seconds: Long = 8): String = runCatching {
        val p = ProcessBuilder(*words).redirectErrorStream(true).start(); p.outputStream.close(); val o = java.io.ByteArrayOutputStream(); val t = Thread { runCatching { val b = ByteArray(65536); while (true) { val n = p.inputStream.read(b); if (n < 0) break; if (o.size() < most) o.write(b, 0, n) } } }.apply { start() }
        if (!p.waitFor(seconds, TimeUnit.SECONDS)) p.destroyForcibly(); t.join(1500); o.toString("UTF-8")
    }.getOrElse { "failed: $it" }

    override fun facts(): String { last = System.nanoTime(); return buildString {
        appendLine("uid ${Process.myUid()}, Android ${Build.VERSION.RELEASE}")
        runCatching { val all = (0..127).map(Int::toString).filter { runCatching { cm.getCameraCharacteristics(it) }.isSuccess }; appendLine("cameras: listed ${cm.cameraIdList.toList()}, answering $all"); for (id in all) { val c = cm.getCameraCharacteristics(id); val a = c[CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES]?.toList().orEmpty(); if (14 in a) appendLine("camera $id is for the system only: abilities $a") } }.onFailure { appendLine("cameras: $it") }
        appendLine(tool("getprop").lines().filter { l -> l.contains("camera", true) && WORDS.none { l.contains(it, true) } }.joinToString("\n"))
        for (d in listOf("/odm/etc/camera", "/vendor/etc/camera", "/odm/etc/camera/videofilter", "/vendor/etc/camera/videofilter")) File(d).list()?.sorted()?.let { appendLine("$d: ${it.size} files: ${it.take(140).joinToString(" ")}") }
        appendLine(tool("dumpsys", "media.camera").let { t -> t.substring(0, t.indexOf("== Camera Provider").takeIf { it > 0 } ?: minOf(t.length, 4000)).take(6000) })
    }.take(120_000) }

    override fun names(): String { last = System.nanoTime(); return Dump.names(tool("dumpsys", "media.camera", most = 8_000_000)).entries.joinToString("\n") { "${it.key} ${it.value}" }.take(300_000) }

    override fun ask(jobs: String): String { last = System.nanoTime(); synchronized(said) { said.clear() }; val p = Prober(cm, ::note); prober = p; return try { p.answer(jobs) } catch (e: Throwable) { note("$e"); "[]" } finally { p.close(); prober = null } }
    override fun halt() { prober?.stop = true }

    override fun watch(on: Boolean) {
        last = System.nanoTime(); if (!on) { eye = null; tool("dumpsys", "media.camera", "-m", "clear"); return }
        synchronized(sessions) { sessions.clear(); changes.clear() }; tool("dumpsys", "media.camera", "-m", TAGS.joinToString(","))
        eye = Thread { val me = Thread.currentThread(); val from = System.nanoTime(); while (eye === me && System.nanoTime() - from < 6 * 60_000_000_000L) { last = System.nanoTime(); look(); Thread.sleep(700) }; if (eye === me) { eye = null; tool("dumpsys", "media.camera", "-m", "clear") } }.apply { isDaemon = true; start() }
    }
    private fun look() {
        val t = tool("dumpsys", "media.camera"); val l = runCatching { Dump.read(t) }.getOrElse { note("dump: $it"); emptyList() }
        // The settings that were watched, one line each time one changes: it is how what comes with a photo only is seen.
        val c = t.lineSequence().filter { l2 -> TAGS.any { l2.contains(it) } && l2.contains("REQ:") }.map { it.trim().replace(Regex("""\s+"""), " ").take(300) }.toList()
        synchronized(sessions) { for (s in l) if (s.app != MINE && sessions.size < 40) { val old = sessions[s.sign]; sessions[s.sign] = if (old == null) s else s.copy(tags = old.tags + s.tags) }; for (x in c) if (changes.size < 300) changes += x }
    }
    override fun seen(): String { last = System.nanoTime(); return synchronized(sessions) { Dump.write(sessions.values.toList()) } }
    override fun changed(): String = synchronized(sessions) { changes.joinToString("\n").take(60_000) }
    override fun log(): String { last = System.nanoTime(); return synchronized(said) { said.toString() } + tool("logcat", "-d", "-t", "4000", "-v", "time", most = 6_000_000).lines().filter { l -> (l.getOrNull(19) ?: ' ') in "EWF" && l.drop(21).substringBefore('(').let { t -> LOG.any { t.contains(it, true) } } }.distinctBy { it.drop(19) }.takeLast(200).joinToString("\n") { it.take(240) } }

    private companion object {
        const val NAME = "com.android.shell"; const val MINE = "io.github.joynix28.camera"
        /** Never read, even though they are about the camera of this phone and no more. */
        val WORDS = listOf("serial", "imei", "token", "key", "sn]")
        val LOG = listOf("camx", "chi", "camera", "mivi", "gralloc")
        val TAGS = listOf("xiaomi.remosaic.enabled", "com.xiaomi.qcfa.expectSize", "com.xiaomi.control.qcfa.isSuperRemosaic", "xiaomi.app.module", "com.xiaomi.sessionparams.clientName", "com.xiaomi.sessionparams.operation", "com.xiaomi.sessionparams.customizeFunctionMask", "com.xiaomi.sessionparams.stylizationType", "com.xiaomi.camera.stylizationType", "xiaomi.videofilter.enabled", "xiaomi.videofilter.filterApplied", "com.xiaomi.sessionparams.EnableVideoHDR", "xiaomi.pro.video.log.enabled", "xiaomi.pro.video.movie.enabled", "xiaomi.video.cinelook.enabled", "xiaomi.superResolution.enabled", "xiaomi.mfnr.enabled", "xiaomi.hdr.enabled", "xiaomi.supernight.enabled")
    }
}
