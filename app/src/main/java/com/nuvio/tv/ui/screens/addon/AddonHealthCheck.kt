package com.nuvio.tv.ui.screens.addon

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.CacheControl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Named

/** Spec 4.12: pings an addon's manifest and reports how long it took, or null when it did not answer. */
class AddonHealthCheck @Inject constructor(
    @param:Named("addonPermissive") okHttpClient: OkHttpClient
) {
    private val client = okHttpClient.newBuilder().callTimeout(8, TimeUnit.SECONDS).build()

    suspend fun responseTimeMs(baseUrl: String): Long? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(addonManifestUrl(baseUrl))
            .cacheControl(CacheControl.FORCE_NETWORK)
            .build()
        val started = System.nanoTime()
        runCatching {
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) (System.nanoTime() - started) / 1_000_000 else null
            }
        }.getOrNull()
    }
}

/** The manifest URL for an installed addon's base URL, keeping any query a configured addon carries. */
internal fun addonManifestUrl(baseUrl: String): String {
    val trimmed = baseUrl.trim().trimEnd('/')
    val queryStart = trimmed.indexOf('?')
    val path = (if (queryStart >= 0) trimmed.substring(0, queryStart) else trimmed).trimEnd('/')
    val query = if (queryStart >= 0) trimmed.substring(queryStart) else ""
    val base = if (path.endsWith("/manifest.json", ignoreCase = true)) path.dropLast("/manifest.json".length) else path
    return "$base/manifest.json$query"
}
