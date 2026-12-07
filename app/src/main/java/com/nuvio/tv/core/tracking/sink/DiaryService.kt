package com.nuvio.tv.core.tracking.sink

import android.content.Context
import com.nuvio.tv.core.tracking.TrackingProviderId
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
    private val watchProgressProvider: dagger.Lazy<WatchProgressRepository>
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
                serializd.queue.enqueue(SinkOperation.RATE, media, rating = stars, profileId = serializdAuth.activeProfileId)
                serializd.runner.kick()
            }
            else -> Unit
        }
    }

    private fun providerFor(media: SinkMedia): TrackingProviderId? = when {
        media.isMovie && letterboxdAuth.state.value.isAuthenticated -> TrackingProviderId.LETTERBOXD
        !media.isMovie && media.season != null && serializdAuth.state.value.isAuthenticated -> TrackingProviderId.SERIALIZD
        else -> null
    }

    /** Watched items not yet pushed to the connected sites. */
    suspend fun pendingBackfill(): List<WatchedItem> {
        val done = prefs.getStringSet(BACKFILLED, emptySet()).orEmpty()
        return watchProgress.watchedItems.first().filter { DiaryMapping.backfillKey(it) !in done && targetFor(it) != null }
    }

    /** Sends everything already watched, with its original date, once. Returns how many were queued. */
    suspend fun backfill(): Int {
        val items = pendingBackfill()
        val done = prefs.getStringSet(BACKFILLED, emptySet()).orEmpty().toMutableSet()
        var queued = 0
        for (item in items) {
            val media = DiaryMapping.media(item)
            when (targetFor(item)) {
                TrackingProviderId.LETTERBOXD ->
                    letterboxd.queue.enqueue(SinkOperation.MARK_WATCHED, media, watchedAtEpochMs = item.watchedAt, profileId = letterboxdAuth.activeProfileId)
                TrackingProviderId.SERIALIZD ->
                    serializd.queue.enqueue(SinkOperation.MARK_WATCHED, media, watchedAtEpochMs = item.watchedAt, profileId = serializdAuth.activeProfileId)
                else -> continue
            }
            done += DiaryMapping.backfillKey(item)
            queued++
        }
        prefs.edit().putStringSet(BACKFILLED, done).apply()
        if (queued > 0) {
            letterboxd.runner.kick()
            serializd.runner.kick()
        }
        return queued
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

    fun media(item: WatchedItem): SinkMedia = buildTrackingMediaReference(
        contentType = item.contentType,
        parentMetaId = item.contentId,
        title = item.title,
        releaseInfo = item.releaseInfo,
        seasonNumber = item.season,
        episodeNumber = item.episode
    ).toSinkMedia()

    fun backfillKey(item: WatchedItem) =
        "${item.contentId}|${item.season ?: ""}|${item.episode ?: ""}"
}
