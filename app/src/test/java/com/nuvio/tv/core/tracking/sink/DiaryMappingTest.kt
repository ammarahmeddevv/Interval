package com.nuvio.tv.core.tracking.sink

import com.nuvio.tv.domain.model.WatchedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiaryMappingTest {
    private val film = WatchedItem("tt1375666", "movie", "Inception, The \"Dream\"", null, null, 1_760_000_000_000L, releaseInfo = "2010")
    private val ep = WatchedItem("tt0944947", "series", "Game of Thrones", 1, 2, 1_760_000_000_000L)

    @Test fun filmsAreSeparatedFromEpisodes() {
        assertTrue(DiaryMapping.isFilm(film))
        assertFalse(DiaryMapping.isFilm(ep))
    }

    @Test fun mediaCarriesIdsYearAndEpisode() {
        val m = DiaryMapping.media(film)
        assertEquals("tt1375666", m.imdb)
        assertEquals(2010, m.year)
        assertTrue(m.isMovie)
        val e = DiaryMapping.media(ep)
        assertEquals(1, e.season); assertEquals(2, e.episode)
    }

    @Test fun backfillKeyIsStablePerEpisode() {
        assertEquals("tt0944947|1|2", DiaryMapping.backfillKey(ep))
        assertEquals("tt1375666||", DiaryMapping.backfillKey(film))
    }
}
