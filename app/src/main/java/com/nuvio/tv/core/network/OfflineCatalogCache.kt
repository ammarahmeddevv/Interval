package com.nuvio.tv.core.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import okhttp3.CacheControl
import okhttp3.Interceptor
import java.io.IOException

/**
 * Keeps Home usable offline (spec 5.3). OkHttp's cache already stores plain addon replies and
 * refetches them each time; when a GET cannot reach the network, the stored copy is served instead.
 * Replies sent with no-store are never kept, so those addons still fail offline.
 */
internal object OfflineCatalogCache {
    /** Application interceptor: falls back to the stored reply when the network cannot be reached. */
    val serveSavedWhenOffline = Interceptor { chain ->
        val request = chain.request()
        try {
            chain.proceed(request)
        } catch (e: IOException) {
            // Old stream lists can hold expired debrid links, so sources are never served stale.
            if (request.method != "GET" || "/stream/" in request.url.encodedPath || chain.call().isCanceled()) throw e
            val saved = chain.proceed(request.newBuilder().cacheControl(CacheControl.FORCE_CACHE).build())
            if (saved.code == 504) {
                saved.close()
                throw e
            }
            saved
        }
    }
}

/** True while the TV has no network that can reach the internet (VPNs count as online). */
@Composable
internal fun rememberIsOffline(): Boolean {
    val context = LocalContext.current
    var offline by remember { mutableStateOf(false) }
    DisposableEffect(context) {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        fun check() {
            offline = manager != null && runCatching {
                val caps = manager.activeNetwork?.let { manager.getNetworkCapabilities(it) }
                caps == null || !(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
            }.getOrDefault(false)
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = check()
            override fun onLost(network: Network) = check()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = check()
        }
        check()
        val registered = manager != null && runCatching { manager.registerDefaultNetworkCallback(callback) }.isSuccess
        onDispose { if (registered) runCatching { manager?.unregisterNetworkCallback(callback) } }
    }
    return offline
}
