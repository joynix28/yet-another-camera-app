// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.save

import io.github.joynix28.camera.BuildConfig
import java.net.HttpURLConnection
import java.net.URL

/** Asks GitHub which build is the last one, and only when the user asks. */
internal object Update {
    private const val PLACE = "https://github.com/joynix28/yet-another-camera-app/releases/download/latest-build"
    const val APK = "$PLACE/ya-camera.apk"
    /** A small file beside the app. The other way counts questions by address, and thousands of phones on mobile data share one. */
    private val ways = listOf("$PLACE/build.txt", "https://api.github.com/repos/joynix28/yet-another-camera-app/releases/tags/latest-build")
    /** @return the number of the last build. Never on the main thread. */
    fun last(): Int { var e: Exception? = null; for (w in ways) try { return ask(w) } catch (x: Exception) { e = x }; throw e!! }
    private fun ask(way: String): Int { val c = URL(way).openConnection() as HttpURLConnection; try { c.connectTimeout = 8000; c.readTimeout = 8000; return number(c.inputStream.bufferedReader().use { it.readText() }) ?: throw java.io.IOException("no number") } finally { c.disconnect() } }
    /** Pure. */
    fun number(answer: String): Int? = Regex("build (\\d+)").find(answer)?.groupValues?.get(1)?.toIntOrNull()
    fun newer(last: Int) = last > BuildConfig.MADE
}
