package com.nuvio.tv.core.tracking.sink

import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.domain.model.WatchedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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

    @Test fun ratingsGoFilmsToLetterboxdAndSeasonsToSerializd() {
        val filmMedia = DiaryMapping.media(film)
        val season = DiaryMapping.media(ep.copy(episode = 0))
        val episode = DiaryMapping.media(ep)
        assertEquals(TrackingProviderId.LETTERBOXD, DiaryMapping.rateTarget(filmMedia, letterboxd = true, serializd = true))
        assertEquals(TrackingProviderId.SERIALIZD, DiaryMapping.rateTarget(season, letterboxd = true, serializd = true))
        // An episode's rating must not reach Serializd's season call, which would overwrite the season's.
        assertNull(DiaryMapping.rateTarget(episode, letterboxd = true, serializd = true))
        assertNull(DiaryMapping.rateTarget(filmMedia, letterboxd = false, serializd = true))
        assertNull(DiaryMapping.rateTarget(season, letterboxd = true, serializd = false))
    }

    @Test fun backfillKeyIsStablePerEpisode() {
        assertEquals("tt0944947|1|2", DiaryMapping.backfillKey(ep))
        assertEquals("tt1375666||", DiaryMapping.backfillKey(film))
    }
}
