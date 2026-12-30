// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.hunt

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import io.github.joynix28.camera.BuildConfig
import io.github.joynix28.camera.cam.Journal
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

/** The rights of the debugging shell, lent by Shizuku to who has it and agrees. The rest of the app works the same without. */
class Shell(private val ctx: Context) {
    /** ABSENT: Shizuku is not installed. ASLEEP: installed, not started. ASK: it has not been asked. NO: the user said no. READY. */
    enum class Step { ABSENT, ASLEEP, ASK, NO, READY }
    private val _step = MutableStateFlow(Step.ABSENT); val step: StateFlow<Step> = _step
    private var x: IShell? = null; private var link: ServiceConnection? = null; private var begun = false
    private val args by lazy { Shizuku.UserServiceArgs(ComponentName(ctx.packageName, ShellService::class.java.name)).tag("eyes").processNameSuffix("eyes").daemon(true).debuggable(false).version(BuildConfig.VERSION_CODE) }

    /** Listens to Shizuku from the first time somebody wants to know, never before. */
    fun look() {
        if (!begun) { begun = true; runCatching { Shizuku.addBinderReceivedListenerSticky { look() }; Shizuku.addBinderDeadListener { x = null; look() }; Shizuku.addRequestPermissionResultListener { _, r -> asked = true; if (r != PackageManager.PERMISSION_GRANTED) Journal.note("shizuku: no"); look() } }.onFailure { Journal.note("! shizuku", it) } }
        _step.value = runCatching { when { !Shizuku.pingBinder() -> if (here) Step.ASLEEP else Step.ABSENT; Shizuku.isPreV11() -> Step.ASLEEP; Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> Step.READY; asked -> Step.NO; else -> Step.ASK } }.getOrElse { Journal.note("! shizuku", it); Step.ABSENT }
    }
    private var asked = false
    private val here get() = runCatching { ctx.packageManager.getPackageInfo(NAME, 0) }.isSuccess
    /** Shizuku shows its own window: yes or no. */
    fun ask() { runCatching { if (Shizuku.shouldShowRequestPermissionRationale()) { asked = true; look() }; Shizuku.requestPermission(28) }.onFailure { Journal.note("! shizuku", it) } }
    fun openIt() { ctx.packageManager.getLaunchIntentForPackage(NAME)?.let { ctx.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } }

    private suspend fun reach(): IShell? {
        x?.takeIf { it.asBinder().pingBinder() }?.let { return it }; look(); if (_step.value != Step.READY) return null; val got = CompletableDeferred<IShell?>()
        val c = object : ServiceConnection { override fun onServiceConnected(n: ComponentName, b: IBinder?) { got.complete(b?.takeIf { it.pingBinder() }?.let(IShell.Stub::asInterface)) }; override fun onServiceDisconnected(n: ComponentName) { x = null } }
        link = c; runCatching { Shizuku.bindUserService(args, c) }.onFailure { Journal.note("! shizuku helper", it); return null }
        return withTimeoutOrNull(15_000) { got.await() }.also { x = it; if (it == null) Journal.note("! shizuku: the helper does not start") }
    }
    /** @return null when there is nobody to ask, or no answer */
    internal suspend fun <T> use(f: (IShell) -> T): T? = withContext(Dispatchers.IO) { val s = reach() ?: return@withContext null; runCatching { f(s) }.onFailure { Journal.note("! helper", it) }.getOrNull() }
    /** The helper goes away; Shizuku stays. */
    fun close() { val c = link ?: return; link = null; x = null; runCatching { Shizuku.unbindUserService(args, c, true) } }

    companion object { const val NAME = "moe.shizuku.privileged.api"; /** Shizuku for the newest Android versions. */ const val GET = "https://github.com/thedjchi/Shizuku/releases" }
}
