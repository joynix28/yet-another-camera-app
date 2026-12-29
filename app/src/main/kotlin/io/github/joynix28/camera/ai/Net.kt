// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.joynix28.camera.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import io.github.joynix28.camera.core.NetUse
import io.github.joynix28.camera.core.Settings

enum class Way { NONE, FREE, PAID }

/** Wi-Fi, or the mobile network when the user lets it. */
class Net(ctx: Context, private val settings: Settings) {
    private val cm = ctx.getSystemService(ConnectivityManager::class.java)
    fun way(): Way { val c = cm.getNetworkCapabilities(cm.activeNetwork ?: return Way.NONE) ?: return Way.NONE; return if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) Way.NONE else if (c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) Way.FREE else if (c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) Way.PAID else if (c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)) Way.FREE else Way.PAID }
    fun open() = when (way()) { Way.NONE -> false; Way.FREE -> true; Way.PAID -> settings.aiNet.value == NetUse.ANY }
}
