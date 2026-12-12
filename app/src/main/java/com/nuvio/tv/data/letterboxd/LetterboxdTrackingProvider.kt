package com.nuvio.tv.data.letterboxd

import com.nuvio.tv.core.tracking.TrackingCapability
import com.nuvio.tv.core.tracking.TrackingHistoryItem
import com.nuvio.tv.core.tracking.TrackingHistoryWriter
import com.nuvio.tv.core.tracking.TrackingMediaKind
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
import com.nuvio.tv.core.tracking.sink.SinkRunner
import com.nuvio.tv.core.tracking.sink.SinkSync
import com.nuvio.tv.core.tracking.sink.SinkWriteQueue
import com.nuvio.tv.core.tracking.sink.TrackingSinkSettings
import com.nuvio.tv.core.tracking.sink.toSinkMedia
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/** The queue + runner for Letterboxd (a distinct type so Hilt can tell the two sites apart). */
class LetterboxdSync(queue: SinkWriteQueue, runner: SinkRunner) : SinkSync(queue, runner)

private fun TrackingMediaReference.isFilm() = kind == TrackingMediaKind.MOVIE && episode == null

@Singleton
class LetterboxdTrackingProvider @Inject constructor(
    auth: LetterboxdAuthStore,
    override val scrobbler: LetterboxdTrackingScrobbler
) : TrackingProvider {
    override val descriptor = TrackingProviderDescriptor(
        TrackingProviderId.LETTERBOXD,
        "Letterboxd",
        setOf(TrackingCapability.AUTHENTICATION, TrackingCapability.WATCHED_WRITE, TrackingCapability.SCROBBLE)
    )
    override val isAuthenticated = auth.state.map { it.isAuthenticated }.stateIn(
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        SharingStarted.Eagerly,
        auth.state.value.isAuthenticated
    )
}

/** Logs a film to the Letterboxd diary when playback ends past the watched threshold. */
@Singleton
class LetterboxdTrackingScrobbler @Inject constructor(
    private val sync: LetterboxdSync,
    private val auth: LetterboxdAuthStore,
    private val settings: TrackingSinkSettings
) : TrackingScrobbler {
    override val providerId = TrackingProviderId.LETTERBOXD

    override suspend fun scrobble(action: TrackingScrobbleAction, event: TrackingScrobbleEvent) {
        if (action != TrackingScrobbleAction.STOP || event.progressPercent < SINK_WATCHED_THRESHOLD_PERCENT) return
        if (!event.media.isFilm()) return
        if (!auth.state.value.isAuthenticated || !settings.autoMark(providerId).value) return
        sync.queue.enqueue(
            SinkOperation.MARK_WATCHED,
            event.media.toSinkMedia(),
            watchedAtEpochMs = System.currentTimeMillis(),
            profileId = auth.activeProfileId,
            // Held so the rating asked for after the film lands in the same diary entry; a rating sends it at once.
            // shortcut: a skipped rating waits out the hold, call queue.release() from the prompt if that matters.
            holdMs = RATING_HOLD_MS
        )
        sync.runner.kick()
    }

    private companion object {
        const val RATING_HOLD_MS = 10 * 60_000L
    }
}

/** Mirrors manual "mark watched" in Nuvio onto Letterboxd. Un-marking leaves the diary alone (the web API cannot delete entries). */
@Singleton
class LetterboxdTrackingHistoryWriter @Inject constructor(
    private val sync: LetterboxdSync,
    private val auth: LetterboxdAuthStore,
    private val settings: TrackingSinkSettings
) : TrackingHistoryWriter {
    override val providerId = TrackingProviderId.LETTERBOXD
    override val isStandaloneSink = true

    override suspend fun isEnabled() = auth.state.value.isAuthenticated && settings.autoMark(providerId).value

    override suspend fun addToHistory(profileId: Int, items: Collection<TrackingHistoryItem>): TrackingMutationResult {
        if (auth.session(profileId) == null) return TrackingMutationResult(0)
        val films = items.filter { it.media.isFilm() }
        films.forEach {
            sync.queue.enqueue(
                SinkOperation.MARK_WATCHED,
                it.media.toSinkMedia(),
                watchedAtEpochMs = it.watchedAtEpochMs,
                profileId = profileId
            )
        }
        if (films.isNotEmpty()) sync.runner.kick()
        return TrackingMutationResult(films.size)
    }

    override suspend fun removeFromHistory(profileId: Int, items: Collection<TrackingMediaReference>): TrackingMutationResult =
        TrackingMutationResult(0)
}
