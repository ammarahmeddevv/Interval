package com.nuvio.tv.ui.screens.journal

import com.nuvio.tv.data.local.LocalRating
import com.nuvio.tv.domain.model.WatchedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class BuildJournalTest {
    private fun at(year: Int, month: Int, day: Int) =
        LocalDate.of(year, month, day).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()

    private val watched = listOf(
        WatchedItem("tt1", "movie", "Past Lives", watchedAt = at(2026, 3, 1)),
        WatchedItem("tt2", "movie", "Heat", watchedAt = at(2025, 6, 1)),
        WatchedItem("tt9", "series", "Dexter", season = 1, episode = 1, watchedAt = at(2026, 4, 1)),
        WatchedItem("tt9", "series", "Dexter", season = 1, episode = 2, watchedAt = at(2026, 4, 2)),
        WatchedItem("tt8", "series", "Severance", season = 1, episode = 1, watchedAt = at(2026, 5, 1))
    )
    private val ratings = listOf(
        LocalRating(value = 9, ratedAt = 5, title = "Past Lives", contentId = "tt1", contentType = "movie"),
        LocalRating(value = 7, ratedAt = 6, title = "Dexter", contentId = "tt9", contentType = "series", season = 1, episode = 2),
        LocalRating(value = 9, ratedAt = 4, title = "Heat", contentId = "tt2", contentType = "movie")
    )

    @Test
    fun `diary is newest first and carries the rating for that exact watch`() {
        val journal = buildJournal(watched, ratings, now = at(2026, 12, 7), zone = ZoneOffset.UTC)
        assertEquals(listOf("Severance", "Dexter", "Dexter", "Past Lives", "Heat"), journal.diary.map { it.title })
        assertEquals(7, journal.diary[1].rating)
        assertNull(journal.diary[2].rating)
        assertEquals(listOf(6L, 5L, 4L), journal.ratings.map { it.ratedAt })
    }

    @Test
    fun `to rate holds watched films with no rating, not episodes`() {
        val journal = buildJournal(
            watched + WatchedItem("tt3", "movie", "Aftersun", watchedAt = at(2026, 6, 1)),
            ratings,
            now = at(2026, 12, 7),
            zone = ZoneOffset.UTC
        )
        assertEquals(listOf("Aftersun"), journal.toRate.map { it.title })
    }

    @Test
    fun `stats count this year apart and pick the show by episodes`() {
        val stats = buildJournal(watched, ratings, now = at(2026, 12, 7), zone = ZoneOffset.UTC).stats
        assertEquals(JournalCounts(films = 1, episodes = 3, shows = 2), stats.thisYear)
        assertEquals(JournalCounts(films = 2, episodes = 3, shows = 2), stats.allTime)
        assertEquals("Dexter" to 2, stats.topShow)
        assertEquals(2, stats.ratingSpread[8])
        assertEquals(1, stats.ratingSpread[6])
    }

    @Test
    fun `episode average leaves out whole-season ratings and other shows`() {
        val journal = buildJournal(
            watched,
            ratings + listOf(
                LocalRating(value = 4, ratedAt = 7, contentId = "tt9", contentType = "series", season = 1, episode = 3),
                LocalRating(value = 10, ratedAt = 8, contentId = "tt9", contentType = "series", season = 1, episode = 0),
                LocalRating(value = 2, ratedAt = 9, contentId = "tt9", contentType = "series")
            ),
            now = at(2026, 12, 7),
            zone = ZoneOffset.UTC
        )
        // (7 + 4) / 2 = 5.5 rounds to 6, i.e. three stars
        assertEquals(mapOf("tt9" to 6), journal.episodeAverages)
    }
}
