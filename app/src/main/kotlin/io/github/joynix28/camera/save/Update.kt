// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.save

import io.github.joynix28.camera.BuildConfig
import java.net.HttpURLConnection
import java.net.URL

/** Asks GitHub which build is the last one, and only when the user asks. */
internal object Update {
    const val APK = "https://github.com/joynix28/yet-another-camera-app/releases/download/latest-build/ya-camera.apk"
    private const val LAST = "https://api.github.com/repos/joynix28/yet-another-camera-app/releases/tags/latest-build"
    /** @return the number of the last build. Never on the main thread. */
    fun last(): Int { val c = URL(LAST).openConnection() as HttpURLConnection; try { c.connectTimeout = 8000; c.readTimeout = 8000; c.setRequestProperty("Accept", "application/vnd.github+json"); return number(c.inputStream.bufferedReader().use { it.readText() }) ?: throw java.io.IOException("no number") } finally { c.disconnect() } }
    /** Pure. */
    fun number(answer: String): Int? = Regex("build (\\d+)").find(answer)?.groupValues?.get(1)?.toIntOrNull()
    fun newer(last: Int) = last > BuildConfig.MADE
}
