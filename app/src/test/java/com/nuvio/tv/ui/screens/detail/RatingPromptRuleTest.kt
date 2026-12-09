package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.domain.model.Video
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RatingPromptRuleTest {
    @Test
    fun `prompts only when the same title goes from unwatched to watched`() {
        val ids = "tt0993846" to null
        assertTrue(shouldPromptRating(Triple("tt0993846", null, false), ids, watched = true))
        // First answer for a title that was already watched: no prompt.
        assertFalse(shouldPromptRating(null, ids, watched = true))
        // Ids resolved differently (e.g. the IMDb id arrived): a fresh baseline, not a change.
        assertFalse(shouldPromptRating(Triple("tmdb:106646", null, false), ids, watched = true))
        assertFalse(shouldPromptRating(Triple("tt0993846", null, true), ids, watched = true))
        assertFalse(shouldPromptRating(Triple("tt0993846", null, true), ids, watched = false))
    }

    @Test
    fun `an episode prompts only when it alone became watched`() {
        assertEquals(1 to 3, newlyWatchedEpisode(setOf(1 to 1, 1 to 2), setOf(1 to 1, 1 to 2, 1 to 3)))
        // First answer for the show, or a whole season marked at once: no prompt.
        assertNull(newlyWatchedEpisode(null, setOf(1 to 1)))
        assertNull(newlyWatchedEpisode(emptySet(), setOf(2 to 1, 2 to 2)))
        assertNull(newlyWatchedEpisode(setOf(1 to 1), setOf(1 to 1)))
    }

    @Test
    fun `the show prompt follows only the last episode of a show that has ended`() {
        fun v(s: Int, e: Int) = Video(id = "x:$s:$e", title = "", released = null, thumbnail = null, season = s, episode = e, overview = null)
        val videos = listOf(v(0, 1), v(1, 1), v(2, 1), v(2, 2))
        assertTrue(isSeriesFinale("Ended", videos, 2, 2))
        assertTrue(isSeriesFinale("Canceled", videos, 2, 2))
        assertFalse(isSeriesFinale("Returning Series", videos, 2, 2))
        assertFalse(isSeriesFinale("Ended", videos, 2, 1))
        assertFalse(isSeriesFinale(null, videos, 2, 2))
    }

    @Test
    fun `the season prompt follows the last episode of a regular season`() {
        fun v(s: Int, e: Int) = Video(id = "x:$s:$e", title = "", released = null, thumbnail = null, season = s, episode = e, overview = null)
        val videos = listOf(v(0, 3), v(1, 1), v(1, 2), v(2, 1))
        assertTrue(isSeasonFinale(videos, 1, 2))
        assertTrue(isSeasonFinale(videos, 2, 1))
        assertFalse(isSeasonFinale(videos, 1, 1))
        assertFalse(isSeasonFinale(videos, 0, 3))
    }
}
