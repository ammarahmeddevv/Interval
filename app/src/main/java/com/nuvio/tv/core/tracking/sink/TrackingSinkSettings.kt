package com.nuvio.tv.core.tracking.sink

import android.content.Context
import com.nuvio.tv.core.tracking.TrackingProviderId
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/** Playback progress (percent) at which a title counts as watched, matching Nuvio's stop-scrobble rule. */
const val SINK_WATCHED_THRESHOLD_PERCENT = 80.0

/** A write queue plus the runner that keeps it moving; one per tracking site. */
open class SinkSync(val queue: SinkWriteQueue, val runner: SinkRunner)

/** Per-site switches for Letterboxd / Serializd, shared by every profile. */
@Singleton
class TrackingSinkSettings @Inject constructor(
    @ApplicationContext context: Context
) {
    private val preferences = context.getSharedPreferences("tracking_sink_settings", Context.MODE_PRIVATE)
    private val flows = ConcurrentHashMap<String, MutableStateFlow<Boolean>>()

    /** Mark titles watched automatically (playback past the threshold, and manual marks). Default on. */
    fun autoMark(provider: TrackingProviderId): StateFlow<Boolean> = flow("autoMark", provider)

    /** Offer a star rating after a title is marked watched. Default on. */
    fun askRating(provider: TrackingProviderId): StateFlow<Boolean> = flow("askRating", provider)

    fun setAutoMark(provider: TrackingProviderId, enabled: Boolean) = set("autoMark", provider, enabled)

    fun setAskRating(provider: TrackingProviderId, enabled: Boolean) = set("askRating", provider, enabled)

    private fun key(name: String, provider: TrackingProviderId) = "${provider.storageId}.$name"

    private fun flow(name: String, provider: TrackingProviderId): MutableStateFlow<Boolean> {
        val key = key(name, provider)
        return flows.getOrPut(key) { MutableStateFlow(preferences.getBoolean(key, true)) }
    }

    private fun set(name: String, provider: TrackingProviderId, enabled: Boolean) {
        preferences.edit().putBoolean(key(name, provider), enabled).apply()
        flow(name, provider).value = enabled
    }
}
