package com.nuvio.tv.ui.screens.search

import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.MetaPreview

/**
 * Spec 5.2 key: `imdb:tt…` when known, else `tmdb:{type}:{id}`, else `{type}:{addon id}`.
 * Never the title, so two different films with one name stay apart.
 */
internal fun canonicalKey(item: MetaPreview): String {
    val imdb = (item.imdbId ?: item.id).substringBefore(':').takeIf { it.matches(Regex("tt\\d+")) }
    if (imdb != null) return "imdb:$imdb"
    val tmdb = item.id.removePrefix("tmdb:").takeIf { item.id.startsWith("tmdb:") }
    if (tmdb != null) return "tmdb:${item.apiType}:$tmdb"
    return "${item.apiType}:${item.id}"
}

private fun MetaPreview.richness(): Int = listOf(
    !poster.isNullOrBlank(), !background.isNullOrBlank(), !logo.isNullOrBlank(),
    !description.isNullOrBlank(), !releaseInfo.isNullOrBlank(), imdbRating != null, genres.isNotEmpty()
).count { it }

private fun MetaPreview.filledFrom(rich: MetaPreview): MetaPreview = if (rich === this) this else copy(
    poster = poster ?: rich.poster,
    background = background ?: rich.background,
    logo = logo ?: rich.logo,
    description = description ?: rich.description,
    releaseInfo = releaseInfo ?: rich.releaseInfo,
    imdbRating = imdbRating ?: rich.imdbRating,
    genres = genres.ifEmpty { rich.genres },
    imdbId = imdbId ?: rich.imdbId
)

/**
 * Spec 4.5/5.2: a title found by several addons is shown once, where it first appears. That copy
 * keeps its own id (its row's addon must be able to open it) and fills missing art and text from the
 * copy with the most details. Rows left empty are dropped; [keepAsIs] rows (placeholders) are untouched.
 */
internal fun dedupeAcrossRows(rows: List<CatalogRow>, keepAsIs: (CatalogRow) -> Boolean = { false }): List<CatalogRow> {
    val richest = HashMap<String, MetaPreview>()
    rows.filterNot(keepAsIs).flatMap { it.items }.forEach { item ->
        val key = canonicalKey(item)
        val best = richest[key]
        if (best == null || item.richness() > best.richness()) richest[key] = item
    }
    val placed = HashSet<String>()
    return rows.mapNotNull { row ->
        if (keepAsIs(row)) return@mapNotNull row
        val items = row.items.mapNotNull { item ->
            val key = canonicalKey(item)
            if (placed.add(key)) item.filledFrom(richest.getValue(key)) else null
        }
        when {
            items.isEmpty() && row.items.isNotEmpty() -> null
            items.size == row.items.size && items.zip(row.items).all { (a, b) -> a === b } -> row
            else -> row.copy(items = items)
        }
    }
}
