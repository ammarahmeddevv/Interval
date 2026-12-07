package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.data.local.LocalRating
import com.nuvio.tv.domain.model.LibraryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeEditorialRowsTest {
    private fun entry(id: String, listedAt: Long) = LibraryEntry(
        id = id, type = "movie", name = id, poster = null, background = null, logo = null,
        description = null, releaseInfo = null, imdbRating = null, genres = emptyList(),
        addonBaseUrl = null, listedAt = listedAt
    )

    @Test
    fun `watchlist skips watched titles, newest first, capped`() {
        val library = (1..20).map { entry("tt$it", it.toLong()) }
        val picks = watchlistPicks(library, watchedIds = setOf("tt20", "tt18"))
        assertEquals(EDITORIAL_MAX_ITEMS, picks.size)
        assertEquals(listOf("tt19", "tt17", "tt16"), picks.take(3).map { it.id })
    }

    @Test
    fun `follows the latest whole-title rating of four stars or more`() {
        val ratings = listOf(
            LocalRating(10, ratedAt = 1, title = "Old", contentId = "tt1"),
            LocalRating(9, ratedAt = 5, title = "Past Lives", contentId = "tt2"),
            LocalRating(6, ratedAt = 9, title = "Meh", contentId = "tt3"),
            LocalRating(10, ratedAt = 9, title = "Show", contentId = "tt4", season = 1, episode = 2)
        )
        assertEquals("tt2", ratingToFollow(ratings)?.contentId)
        assertNull(ratingToFollow(ratings.filter { it.value < 8 }))
        assertEquals("4.5", starsText(9))
        assertEquals("4", starsText(8))
    }
}
