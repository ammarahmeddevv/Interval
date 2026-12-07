package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.domain.model.WatchedItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TitleHistoryTest {
    @Test
    fun `counts episodes and finds the latest watch across the title's ids`() {
        val items = listOf(
            WatchedItem("tt1", "series", "Show", season = 1, episode = 1, watchedAt = 10),
            WatchedItem("tmdb:5", "series", "Show", season = 1, episode = 2, watchedAt = 30),
            WatchedItem("tt9", "movie", "Other", watchedAt = 99)
        )
        assertEquals(TitleHistory(2, 30), titleHistory(items, setOf("tt1", "tmdb:5")))
        assertEquals(TitleHistory(0, 99), titleHistory(items, setOf("tt9")))
        assertNull(titleHistory(items, setOf("tt2")))
    }
}
