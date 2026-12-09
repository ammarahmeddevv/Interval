package com.nuvio.tv.ui.screens.home

import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.PosterShape
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CatalogEditorialRowsTest {
    private fun item(id: String, released: String? = null, runtime: String? = null, type: ContentType = ContentType.MOVIE) =
        MetaPreview(
            id = id, type = type, name = id, poster = null, posterShape = PosterShape.POSTER,
            background = null, logo = null, description = null, releaseInfo = null, imdbRating = null,
            genres = emptyList(), released = released, runtime = runtime
        )

    private fun row(addon: String, vararg items: MetaPreview) = CatalogRow(
        addonId = addon, addonName = addon, addonBaseUrl = "", catalogId = "top", catalogName = "Top",
        type = ContentType.MOVIE, items = items.toList()
    )

    @Test
    fun `reads addon runtimes`() {
        assertEquals(109, runtimeMinutes("109 min"))
        assertEquals(109, runtimeMinutes("1h 49m"))
        assertEquals(120, runtimeMinutes("2h"))
        assertNull(runtimeMinutes("N/A"))
        assertNull(runtimeMinutes(null))
    }

    @Test
    fun `new this week keeps the last seven days, newest first, each title once, unwatched`() {
        val today = LocalDate.parse("2026-12-09")
        val rows = listOf(
            row("a", item("tt1", "2026-12-08T00:00:00.000Z"), item("tt2", "2026-11-20T00:00:00.000Z"), item("tt3", "2026-12-12")),
            row("b", item("tt1", "2026-12-08"), item("tt4", "2026-12-02"), item("tt5", "2026-12-09"), item("tt6", "2026-12-07"))
        )
        assertEquals(listOf("tt5", "tt1", "tt4"), newThisWeek(rows, today, watchedIds = setOf("tt6")).map { it.id })
    }

    @Test
    fun `short tonight is unwatched films under 100 minutes in catalog order`() {
        val rows = listOf(
            row("a", item("tt1", runtime = "95 min"), item("tt2", runtime = "100 min"), item("tt3"), item("tt4", runtime = "1h 20m")),
            row("b", item("tt1", runtime = "95 min"), item("tt5", runtime = "45 min", type = ContentType.SERIES), item("tt6", runtime = "88 min"))
        )
        assertEquals(listOf("tt1", "tt4"), shortTonight(rows, watchedIds = setOf("tt6")).map { it.id })
    }
}
