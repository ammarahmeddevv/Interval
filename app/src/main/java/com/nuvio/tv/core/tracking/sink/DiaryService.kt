package com.nuvio.tv.core.tracking.sink

import android.content.Context
import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.core.tracking.TrackingRatings
import com.nuvio.tv.data.local.LocalRatingsStore
import com.nuvio.tv.core.tracking.WHOLE_SEASON_EPISODE
import com.nuvio.tv.core.tracking.buildTrackingMediaReference
import com.nuvio.tv.data.letterboxd.LetterboxdAuthStore
import com.nuvio.tv.data.letterboxd.LetterboxdSync
import com.nuvio.tv.data.serializd.SerializdAuthStore
import com.nuvio.tv.data.serializd.SerializdSync
import com.nuvio.tv.domain.model.WatchedItem
import com.nuvio.tv.domain.repository.WatchProgressRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * What sits on top of the Letterboxd and Serializd write queues: ratings and the one-off backfill.
 * Ported from Kineo; Interval keeps its own rating prompt and CSV export, so those parts stay out.
 */
@Singleton
class DiaryService @Inject constructor(
    @ApplicationContext context: Context,
    private val letterboxd: LetterboxdSync,
    private val serializd: SerializdSync,
    private val letterboxdAuth: LetterboxdAuthStore,
    private val serializdAuth: SerializdAuthStore,
    private val settings: TrackingSinkSettings,
    private val watchProgressProvider: dagger.Lazy<WatchProgressRepository>,
    // Lazy: the ratings send through this service.
    private val ratings: dagger.Lazy<TrackingRatings>,
    private val localRatings: LocalRatingsStore
) {
    // Lazy: the repository reaches back into the tracking providers that use this service.
    private val watchProgress get() = watchProgressProvider.get()

    private val prefs = context.getSharedPreferences("interval_diary_sync", Context.MODE_PRIVATE)

    /** Sends a rating to the connected site: films to Letterboxd, episodes and seasons to Serializd. [stars] is 0.5..5.0. */
    suspend fun rate(media: SinkMedia, stars: Double) {
        when (providerFor(media)) {
            TrackingProviderId.LETTERBOXD -> {
                val profile = letterboxdAuth.activeProfileId
                // Best: the stars go into the diary entry that is still waiting to be logged.
                if (!letterboxd.queue.attachRating(media, profile, stars)) {
                    letterboxd.queue.enqueue(SinkOperation.RATE, media, rating = stars, profileId = profile)
                }
                letterboxd.runner.kick()
            }
            TrackingProviderId.SERIALIZD -> {
                val profile = serializdAuth.activeProfileId
                // An episode's stars go into its diary entry when that is still waiting to be sent.
                if (!serializd.queue.attachRating(media, profile, stars)) {
                    serializd.queue.enqueue(SinkOperation.RATE, media, rating = stars, profileId = profile)
                }
                serializd.runner.kick()
            }
            else -> Unit
        }
    }

    private fun providerFor(media: SinkMedia): TrackingProviderId? = DiaryMapping.rateTarget(
        media,
        letterboxd = letterboxdAuth.state.value.isAuthenticated,
        serializd = serializdAuth.state.value.isAuthenticated
    )

    private class BackfillJob(
        val provider: TrackingProviderId,
        val operation: SinkOperation,
        val media: SinkMedia,
        val key: String,
        val watchedAt: Long? = null,
        val stars: Double? = null
    )

    /** Earlier watches (films with their rating) and season ratings not yet sent to the connected sites. */
    private suspend fun pendingJobs(): List<BackfillJob> {
        val done = prefs.getStringSet(BACKFILLED, emptySet()).orEmpty()
        val watched = watchProgress.watchedItems.first().mapNotNull { item ->
            val provider = targetFor(item) ?: return@mapNotNull null
            val key = DiaryMapping.backfillKey(item)
            if (key in done) return@mapNotNull null
            val reference = DiaryMapping.reference(item)
            // The rating rides in the diary entry; season ratings are sent below.
            val stars = ratings.get().current(reference).rating?.div(2.0)
            BackfillJob(provider, SinkOperation.MARK_WATCHED, reference.toSinkMedia(), key, item.watchedAt, stars)
        }
        if (!serializdAuth.state.value.isAuthenticated) return watched
        val seasons = localRatings.ratings.value.values.mapNotNull { rating ->
            val contentId = rating.contentId ?: return@mapNotNull null
            val season = rating.season?.takeIf { it > 0 && rating.episode == WHOLE_SEASON_EPISODE } ?: return@mapNotNull null
            val key = "$contentId|$season|$WHOLE_SEASON_EPISODE"
            if (key in done) return@mapNotNull null
            val media = buildTrackingMediaReference(
                contentType = rating.contentType ?: "series",
                parentMetaId = contentId,
                title = rating.title,
                seasonNumber = season,
                episodeNumber = WHOLE_SEASON_EPISODE
            ).toSinkMedia()
            BackfillJob(TrackingProviderId.SERIALIZD, SinkOperation.RATE, media, key, stars = rating.value / 2.0)
        }
        return watched + seasons
    }

    /** How many earlier watches and ratings [provider] has not been sent yet. */
    suspend fun pendingBackfillCount(provider: TrackingProviderId): Int = pendingJobs().count { it.provider == provider }

    /** Sends everything already watched (with its original date and rating) and every season rating, once. Returns how many were queued. */
    suspend fun backfill(): Int {
        val jobs = pendingJobs()
        val done = prefs.getStringSet(BACKFILLED, emptySet()).orEmpty().toMutableSet()
        for (job in jobs) {
            val (sync, profile) = when (job.provider) {
                TrackingProviderId.LETTERBOXD -> letterboxd to letterboxdAuth.activeProfileId
                else -> serializd to serializdAuth.activeProfileId
            }
            sync.queue.enqueue(job.operation, job.media, watchedAtEpochMs = job.watchedAt, rating = job.stars, profileId = profile)
            done += job.key
        }
        prefs.edit().putStringSet(BACKFILLED, done).apply()
        if (jobs.isNotEmpty()) {
            letterboxd.runner.kick()
            serializd.runner.kick()
        }
        return jobs.size
    }

    /** Records [items] as already on the sites (e.g. imported from Letterboxd), so [backfill] skips them. */
    fun markSent(items: List<WatchedItem>) {
        if (items.isEmpty()) return
        val done = prefs.getStringSet(BACKFILLED, emptySet()).orEmpty() + items.map(DiaryMapping::backfillKey)
        prefs.edit().putStringSet(BACKFILLED, done).apply()
    }

    private fun targetFor(item: WatchedItem): TrackingProviderId? = when {
        DiaryMapping.isFilm(item) && letterboxdAuth.state.value.isAuthenticated && settings.autoMark(TrackingProviderId.LETTERBOXD).value -> TrackingProviderId.LETTERBOXD
        !DiaryMapping.isFilm(item) && item.episode != null && serializdAuth.state.value.isAuthenticated && settings.autoMark(TrackingProviderId.SERIALIZD).value -> TrackingProviderId.SERIALIZD
        else -> null
    }

    private companion object {
        const val BACKFILLED = "backfilled"
    }
}

/** Pure mapping helpers, kept apart so they can be tested without Android. */
internal object DiaryMapping {
    fun isFilm(item: WatchedItem) = item.season == null && item.episode == null &&
        !item.contentType.equals("series", true) && !item.contentType.equals("tv", true)

    fun reference(item: WatchedItem) = buildTrackingMediaReference(
        contentType = item.contentType,
        parentMetaId = item.contentId,
        title = item.title,
        releaseInfo = item.releaseInfo,
        seasonNumber = item.season,
        episodeNumber = item.episode
    )

    fun media(item: WatchedItem): SinkMedia = reference(item).toSinkMedia()

    /** Where a rating goes: films to Letterboxd; episodes and whole seasons (episode 0) to Serializd. A show's own rating has no home. */
    fun rateTarget(media: SinkMedia, letterboxd: Boolean, serializd: Boolean): TrackingProviderId? = when {
        media.isMovie -> TrackingProviderId.LETTERBOXD.takeIf { letterboxd }
        (media.season ?: 0) > 0 && media.episode != null -> TrackingProviderId.SERIALIZD.takeIf { serializd }
        else -> null
    }

    fun backfillKey(item: WatchedItem) =
        "${item.contentId}|${item.season ?: ""}|${item.episode ?: ""}"
}
