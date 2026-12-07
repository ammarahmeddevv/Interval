package com.nuvio.tv.ui.screens.profile

import com.nuvio.tv.domain.model.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ContinueTitleTest {
    private fun progress(name: String, season: Int? = null, episode: Int? = null) = WatchProgress(
        contentId = "tt1", contentType = if (season == null) "movie" else "series", name = name,
        poster = null, backdrop = null, logo = null, videoId = "tt1", season = season, episode = episode,
        episodeTitle = null, position = 1L, duration = 10L, lastWatched = 1L
    )

    @Test
    fun `episodes carry season and episode, films just the name`() {
        assertEquals("The Bear S3 E4", continueTitle(progress("The Bear", 3, 4)))
        assertEquals("Se7en", continueTitle(progress("Se7en")))
        assertNull(continueTitle(progress(" ")))
    }
}
