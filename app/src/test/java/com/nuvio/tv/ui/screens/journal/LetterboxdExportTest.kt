package com.nuvio.tv.ui.screens.journal

import com.nuvio.tv.data.local.LocalRating
import com.nuvio.tv.domain.model.WatchedItem
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class LetterboxdExportTest {
    private fun at(year: Int, month: Int, day: Int) =
        LocalDate.of(year, month, day).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli() + 3_600_000

    @Test
    fun `films go out with ids, dates and ratings, shows stay home`() {
        val journal = buildJournal(
            watched = listOf(
                WatchedItem("tt13238346", "movie", "Past Lives", watchedAt = at(2026, 3, 1)),
                WatchedItem("tmdb:655", "movie", "Paris, Texas \"1984\"", watchedAt = at(2025, 6, 1)),
                WatchedItem("tt9", "series", "Dexter", season = 1, episode = 1, watchedAt = at(2026, 4, 1))
            ),
            ratings = listOf(
                LocalRating(value = 9, ratedAt = 1, title = "Past Lives", kind = "movie", contentId = "tt13238346", contentType = "movie"),
                LocalRating(value = 7, ratedAt = 2, title = "Heat", kind = "movie", contentId = "tt0113277", contentType = "movie"),
                LocalRating(value = 8, ratedAt = 3, title = "Dexter", kind = "show", contentId = "tt9", contentType = "series")
            ),
            zone = ZoneOffset.UTC
        )
        assertEquals(
            """
            imdbID,tmdbID,Title,WatchedDate,Rating10
            tt13238346,,Past Lives,2026-03-01,9
            ,655,"Paris, Texas \"1984\"",2025-06-01,
            tt0113277,,Heat,,7

            """.trimIndent(),
            letterboxdCsv(journal, ZoneOffset.UTC)
        )
    }
}
