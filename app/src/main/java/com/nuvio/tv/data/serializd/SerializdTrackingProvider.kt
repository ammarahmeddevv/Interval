package com.nuvio.tv.data.serializd

import com.nuvio.tv.core.tracking.TrackingCapability
import com.nuvio.tv.core.tracking.TrackingHistoryItem
import com.nuvio.tv.core.tracking.TrackingHistoryWriter
import com.nuvio.tv.core.tracking.TrackingMediaReference
import com.nuvio.tv.core.tracking.TrackingMutationResult
import com.nuvio.tv.core.tracking.TrackingProvider
import com.nuvio.tv.core.tracking.TrackingProviderDescriptor
import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.core.tracking.TrackingScrobbleAction
import com.nuvio.tv.core.tracking.TrackingScrobbleEvent
import com.nuvio.tv.core.tracking.TrackingScrobbler
import com.nuvio.tv.core.tracking.sink.SINK_WATCHED_THRESHOLD_PERCENT
import com.nuvio.tv.core.tracking.sink.SinkOperation
import com.nuvio.tv.core.tracking.sink.TrackingSinkSettings
import com.nuvio.tv.core.tracking.sink.SinkRunner
import com.nuvio.tv.core.tracking.sink.SinkSync
import com.nuvio.tv.core.tracking.sink.SinkWriteQueue
import com.nuvio.tv.core.tracking.sink.toSinkMedia
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The queue + runner for Serializd (a distinct type so Hilt can tell the two sites apart). */
class SerializdSync(queue: SinkWriteQueue, runner: SinkRunner) : SinkSync(queue, runner)

private fun TrackingMediaReference.isEpisode() = episode != null && kind != com.nuvio.tv.core.tracking.TrackingMediaKind.MOVIE

@Singleton
class SerializdTrackingProvider @Inject constructor(
    auth: SerializdAuthStore,
    override val scrobbler: SerializdTrackingScrobbler
) : TrackingProvider {
    override val descriptor = TrackingProviderDescriptor(
        TrackingProviderId.SERIALIZD,
        "Serializd",
        setOf(TrackingCapability.AUTHENTICATION, TrackingCapability.WATCHED_WRITE, TrackingCapability.SCROBBLE)
    )
    override val isAuthenticated = auth.state.map { it.isAuthenticated }.stateIn(
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        SharingStarted.Eagerly,
        auth.state.value.isAuthenticated
    )
}

/** Logs an episode on Serializd when playback ends past the watched threshold. */
@Singleton
class SerializdTrackingScrobbler @Inject constructor(
    private val sync: SerializdSync,
    private val auth: SerializdAuthStore,
    private val settings: TrackingSinkSettings
) : TrackingScrobbler {
    override val providerId = TrackingProviderId.SERIALIZD

    override suspend fun scrobble(action: TrackingScrobbleAction, event: TrackingScrobbleEvent) {
        if (action != TrackingScrobbleAction.STOP || event.progressPercent < SINK_WATCHED_THRESHOLD_PERCENT) return
        if (!event.media.isEpisode()) return
        if (!auth.state.value.isAuthenticated || !settings.autoMark(providerId).value) return
        sync.queue.enqueue(
            SinkOperation.MARK_WATCHED,
            event.media.toSinkMedia(),
            watchedAtEpochMs = System.currentTimeMillis(),
            profileId = auth.activeProfileId,
            // Held so the rating asked for after the episode lands in the same diary entry; a rating sends it at once.
            holdMs = RATING_HOLD_MS
        )
        sync.runner.kick()
    }

    private companion object {
        const val RATING_HOLD_MS = 10 * 60_000L
    }
}

/** Mirrors manual "mark watched / unwatched" in Nuvio onto Serializd. */
@Singleton
class SerializdTrackingHistoryWriter @Inject constructor(
    private val sync: SerializdSync,
    private val auth: SerializdAuthStore,
    private val settings: TrackingSinkSettings
) : TrackingHistoryWriter {
    override val providerId = TrackingProviderId.SERIALIZD
    override val isStandaloneSink = true

    override suspend fun isEnabled() = auth.state.value.isAuthenticated && settings.autoMark(providerId).value

    override suspend fun addToHistory(profileId: Int, items: Collection<TrackingHistoryItem>): TrackingMutationResult {
        if (auth.session(profileId) == null) return TrackingMutationResult(0)
        val episodes = items.filter { it.media.isEpisode() }
        episodes.forEach {
            sync.queue.enqueue(
                SinkOperation.MARK_WATCHED,
                it.media.toSinkMedia(),
                watchedAtEpochMs = it.watchedAtEpochMs,
                profileId = profileId
            )
        }
        if (episodes.isNotEmpty()) sync.runner.kick()
        return TrackingMutationResult(episodes.size)
    }

    override suspend fun removeFromHistory(profileId: Int, items: Collection<TrackingMediaReference>): TrackingMutationResult {
        if (auth.session(profileId) == null) return TrackingMutationResult(0)
        val episodes = items.filter { it.isEpisode() }
        episodes.forEach {
            sync.queue.enqueue(SinkOperation.UNMARK_WATCHED, it.toSinkMedia(), profileId = profileId)
        }
        if (episodes.isNotEmpty()) sync.runner.kick()
        return TrackingMutationResult(episodes.size)
    }
}
