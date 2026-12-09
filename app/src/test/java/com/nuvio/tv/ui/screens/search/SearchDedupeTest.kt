package com.nuvio.tv.ui.screens.search

import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import org.junit.Assert.assertEquals
import org.junit.Test

class SearchDedupeTest {
    private fun item(id: String, name: String = "Heat", poster: String? = null, imdbId: String? = null, type: ContentType = ContentType.MOVIE) =
        MetaPreview(
            id = id, type = type, name = name, poster = poster, posterShape = PosterShape.POSTER,
            background = null, logo = null, description = null, releaseInfo = null, imdbRating = null,
            genres = emptyList(), imdbId = imdbId
        )

    private fun row(addon: String, vararg items: MetaPreview, loading: Boolean = false) = CatalogRow(
        addonId = addon, addonName = addon, addonBaseUrl = "", catalogId = "search", catalogName = "Search",
        type = ContentType.MOVIE, items = items.toList(), isLoading = loading
    )

    @Test
    fun `keys use imdb, then typed tmdb, never the title`() {
        assertEquals("imdb:tt0113277", canonicalKey(item("tt0113277")))
        assertEquals("imdb:tt0113277", canonicalKey(item("tmdb:949", imdbId = "tt0113277")))
        assertEquals("imdb:tt0944947", canonicalKey(item("tt0944947:1:1", type = ContentType.SERIES)))
        assertEquals("tmdb:movie:949", canonicalKey(item("tmdb:949")))
        assertEquals("tmdb:series:949", canonicalKey(item("tmdb:949", type = ContentType.SERIES)))
        assertEquals("movie:kitsu:1", canonicalKey(item("kitsu:1")))
    }

    @Test
    fun `a title from several addons shows once, where it first appears, filled from the richest copy`() {
        val plain = item("tt0113277")
        val rich = item("tmdb:949", poster = "p.jpg", imdbId = "tt0113277")
        val other = item("tt0099999", name = "Heat") // same name, different film
        val rows = dedupeAcrossRows(
            listOf(
                row("cinemeta", plain, other),
                row("tmdb", rich),
                row("anime", item("kitsu:1"))
            )
        )
        assertEquals(listOf("cinemeta", "anime"), rows.map { it.addonId })
        // Keeps Cinemeta's id so Cinemeta can open it; takes the poster from the TMDB copy.
        assertEquals(listOf(plain.copy(poster = "p.jpg", imdbId = "tt0113277"), other), rows[0].items)
    }

    @Test
    fun `placeholder rows are left alone and unchanged rows keep their instance`() {
        val placeholder = row("slow", item("__placeholder_1"), loading = true)
        val untouched = row("cinemeta", item("tt1"))
        val rows = dedupeAcrossRows(listOf(untouched, placeholder)) { it.isLoading }
        assertEquals(listOf(untouched, placeholder), rows)
        assert(rows[0] === untouched)
    }
}
