package com.nuvio.tv.ui.screens.journal

import com.nuvio.tv.data.local.LocalRating
import com.nuvio.tv.domain.model.WatchedItem
import java.time.Instant
import kotlin.math.roundToInt
import java.time.ZoneId

/** One watch in the diary; [rating] is the profile's 1..10 rating for exactly this film or episode. */
data class DiaryEntry(
    val contentId: String,
    val contentType: String,
    val title: String,
    val poster: String?,
    val season: Int?,
    val episode: Int?,
    val watchedAt: Long,
    val rating: Int?
)

data class JournalCounts(val films: Int = 0, val episodes: Int = 0, val shows: Int = 0)

data class JournalStats(
    val thisYear: JournalCounts = JournalCounts(),
    val allTime: JournalCounts = JournalCounts(),
    /** The show with the most episodes watched (spec 4.10: by episodes, not minutes), with that count. */
    val topShow: Pair<String, Int>? = null,
    /** How many ratings sit at each value 1..10, index 0 being 1. */
    val ratingSpread: List<Int> = List(10) { 0 }
)

data class Journal(
    val diary: List<DiaryEntry> = emptyList(),
    val ratings: List<LocalRating> = emptyList(),
    /** Spec 4.9's "later" queue: films watched but not rated yet, newest first. */
    val toRate: List<DiaryEntry> = emptyList(),
    /** Spec 4.10: per show id, the average of its episode ratings (1..10), shown beside the show's own rating. */
    val episodeAverages: Map<String, Int> = emptyMap(),
    val stats: JournalStats = JournalStats()
)

/** Spec 4.10: the diary, ratings and stats, built from what the profile watched and rated. */
fun buildJournal(
    watched: List<WatchedItem>,
    ratings: Collection<LocalRating>,
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault()
): Journal {
    val ratingByWatch = ratings.filter { it.contentId != null }
        .associateBy { Triple(it.contentId, it.season, it.episode) }
    val diary = watched.filter { it.watchedAt > 0 }
        .sortedByDescending { it.watchedAt }
        .map { item ->
            DiaryEntry(
                contentId = item.contentId,
                contentType = item.contentType,
                title = item.title,
                poster = item.poster,
                season = item.season,
                episode = item.episode,
                watchedAt = item.watchedAt,
                rating = ratingByWatch[Triple(item.contentId, item.season, item.episode)]?.value
            )
        }
    val year = Instant.ofEpochMilli(now).atZone(zone).year
    val thisYear = diary.filter { Instant.ofEpochMilli(it.watchedAt).atZone(zone).year == year }
    val topShow = diary.filter { it.episode != null }
        .groupBy { it.contentId }
        .maxByOrNull { it.value.size }
        ?.let { (_, episodes) -> episodes.first().title to episodes.size }
    return Journal(
        diary = diary,
        ratings = ratings.sortedByDescending { it.ratedAt },
        episodeAverages = ratings
            .filter { it.contentId != null && (it.episode ?: 0) > 0 }
            .groupBy { it.contentId!! }
            .mapValues { (_, episodes) -> episodes.map { it.value }.average().roundToInt() },
        toRate = diary.filter { it.episode == null && !it.contentType.isSeriesType() && it.rating == null }.distinctBy { it.contentId },
        stats = JournalStats(
            thisYear = thisYear.counts(),
            allTime = diary.counts(),
            topShow = topShow,
            ratingSpread = List(10) { index -> ratings.count { it.value == index + 1 } }
        )
    )
}

private fun List<DiaryEntry>.counts() = JournalCounts(
    films = count { it.episode == null && !it.contentType.isSeriesType() },
    episodes = count { it.episode != null },
    shows = filter { it.episode != null }.distinctBy { it.contentId }.size
)

private fun String.isSeriesType() = equals("series", ignoreCase = true) || equals("tv", ignoreCase = true)
