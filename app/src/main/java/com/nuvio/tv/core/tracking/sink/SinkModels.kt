package com.nuvio.tv.core.tracking.sink

import com.nuvio.tv.core.tracking.TrackingMediaReference
import kotlinx.serialization.Serializable

/** Writes that a write-only tracking site (Letterboxd, Serializd) can receive. */
enum class SinkOperation { MARK_WATCHED, UNMARK_WATCHED, RATE }

/** Compact, persistable view of a [TrackingMediaReference]. */
@Serializable
data class SinkMedia(
    val kind: String,
    val title: String? = null,
    val year: Int? = null,
    val tmdb: Long? = null,
    val imdb: String? = null,
    val tvdb: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val stableKey: String
) {
    val isMovie: Boolean get() = kind == "MOVIE"
    val isEpisode: Boolean get() = episode != null
}

fun TrackingMediaReference.toSinkMedia() = SinkMedia(
    kind = kind.name,
    title = title,
    year = year,
    tmdb = ids.tmdb,
    imdb = ids.imdb,
    tvdb = ids.tvdb,
    season = episode?.season,
    episode = episode?.number,
    stableKey = stableKey
)

@Serializable
data class SinkJob(
    val slot: String,
    /** Nuvio profile whose connected account this write belongs to. */
    val profileId: Int = 0,
    val operation: SinkOperation,
    val media: SinkMedia,
    val watchedAtEpochMs: Long? = null,
    /** Star rating, 0.5..5.0 in half-star steps. Only for [SinkOperation.RATE]. */
    val rating: Double? = null,
    val enqueuedAtEpochMs: Long,
    val attempts: Int = 0,
    val nextAttemptAtEpochMs: Long = 0
)

sealed interface SinkResult {
    data object Success : SinkResult

    /** Transient problem (offline, 5xx, rate limit). Try again later. */
    data class Retry(val reason: String) : SinkResult

    /** Permanent problem for this item (no match, rejected). Never retried. */
    data class Drop(val reason: String) : SinkResult

    /** Session rejected. Repeated occurrences pause the whole queue. */
    data class AuthRequired(val reason: String) : SinkResult
}

@Serializable
data class SinkQueueSnapshot(
    val jobs: List<SinkJob> = emptyList(),
    /** slot -> UTC epoch day of the last confirmed MARK_WATCHED. */
    val completedMarks: Map<String, Long> = emptyMap(),
    val paused: Boolean = false,
    val authFailures: Int = 0,
    val lastSuccessAtEpochMs: Long? = null,
    val attentionCount: Int = 0,
    val attentionMessages: List<String> = emptyList(),
    /** What happened to the most recent write, e.g. "RATE tt0111161 -> ok"; shown in Settings so a failure is never silent. */
    val lastResult: String? = null
)

data class SinkQueueState(
    val pending: Int = 0,
    val paused: Boolean = false,
    val lastSuccessAtEpochMs: Long? = null,
    val attentionCount: Int = 0,
    val attentionMessages: List<String> = emptyList(),
    val lastResult: String? = null
)

interface SinkJobStorage {
    suspend fun load(): SinkQueueSnapshot
    suspend fun save(snapshot: SinkQueueSnapshot)
}
