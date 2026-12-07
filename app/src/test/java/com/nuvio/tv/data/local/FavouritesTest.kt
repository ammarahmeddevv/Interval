package com.nuvio.tv.data.local

import org.junit.Assert.assertEquals
import org.junit.Test

class FavouritesTest {
    private fun film(id: String) = Favourite(id, "movie", id)
    private fun show(id: String) = Favourite(id, "series", id, isShow = true)

    @Test
    fun `four of each kind, toggling removes`() {
        val films = (1..4).map { film("tt$it") }
        val (full, outcome) = toggleFavourite(films, film("tt5"))
        assertEquals(FavouriteToggle.FULL, outcome)
        assertEquals(films, full)

        // Four films do not stop a show.
        val (withShow, added) = toggleFavourite(films, show("tt9"))
        assertEquals(FavouriteToggle.ADDED, added)
        assertEquals(5, withShow.size)

        val (removed, out) = toggleFavourite(withShow, film("tt2"))
        assertEquals(FavouriteToggle.REMOVED, out)
        assertEquals(listOf("tt1", "tt3", "tt4", "tt9"), removed.map { it.contentId })
    }
}
