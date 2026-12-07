package com.nuvio.tv.ui.screens.home

import androidx.lifecycle.viewModelScope
import com.nuvio.tv.R
import com.nuvio.tv.data.local.LocalRating
import com.nuvio.tv.domain.model.CatalogRow
import com.nuvio.tv.domain.model.ContentType
import com.nuvio.tv.domain.model.LibraryEntry
import com.nuvio.tv.domain.model.MetaPreview
import com.nuvio.tv.domain.model.isSeriesLikeType
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Spec 4.3's editorial rows, built from the profile's library and journal rather than an addon. */
internal const val EDITORIAL_ADDON_ID = "interval.editorial"

/** 15+ items, or hasMore, shows "See all", which an editorial row has nowhere to send. */
internal const val EDITORIAL_MAX_ITEMS = 14

/** Library titles the profile has not watched yet, newest saved first. */
internal fun watchlistPicks(library: List<LibraryEntry>, watchedIds: Set<String>): List<MetaPreview> =
    library.filter { it.id !in watchedIds }
        .sortedByDescending { it.listedAt }
        .take(EDITORIAL_MAX_ITEMS)
        .map {
            MetaPreview(
                id = it.id,
                type = ContentType.fromString(it.type),
                rawType = it.type,
                name = it.name,
                poster = it.poster,
                posterShape = it.posterShape,
                background = it.background,
                logo = it.logo,
                description = it.description,
                releaseInfo = it.releaseInfo,
                imdbRating = it.imdbRating,
                genres = it.genres,
                imdbId = it.imdbId
            )
        }

/** The latest film or show rated 4★ or more, which the "Because you gave" row follows. */
internal fun ratingToFollow(ratings: Collection<LocalRating>): LocalRating? =
    ratings.filter { it.season == null && it.episode == null && it.contentId != null && !it.title.isNullOrBlank() && it.value >= 8 }
        .maxByOrNull { it.ratedAt }

/** Half-stars as the journal shows them: 9 -> "4.5", 8 -> "4". */
internal fun starsText(value: Int): String = if (value % 2 == 0) "${value / 2}" else "${value / 2}.5"

private fun editorialRow(id: String, title: String, items: List<MetaPreview>) = CatalogRow(
    addonId = EDITORIAL_ADDON_ID,
    addonName = "Interval",
    addonBaseUrl = "",
    catalogId = id,
    catalogName = title,
    type = ContentType.UNKNOWN,
    rawType = "mixed", // a blank type falls back to "movie" and would add the "movies" title suffix
    items = items,
    hasMore = false
)

internal fun HomeViewModel.observeEditorialRowsPipeline() {
    viewModelScope.launch {
        combine(
            libraryRepository.libraryItems,
            watchProgressRepository.watchedItems,
            localRatingsStore.ratings
        ) { library, watched, ratings ->
            val watchedIds = watched.mapTo(HashSet()) { it.contentId }
            Triple(watchlistPicks(library, watchedIds), ratingToFollow(ratings.values), watchedIds)
        }.distinctUntilChanged().collectLatest { (watchlist, rating, watchedIds) ->
            val rows = buildList {
                if (watchlist.isNotEmpty()) {
                    add(editorialRow("watchlist", appContext.getString(R.string.interval_home_from_watchlist), watchlist))
                }
                rating?.let { becauseYouGave(it, watchedIds) }?.let(::add)
            }
            if (rows != editorialRows.value) {
                editorialRows.value = rows
                scheduleUpdateCatalogRows()
            }
        }
    }
}

private suspend fun HomeViewModel.becauseYouGave(rating: LocalRating, watchedIds: Set<String>): CatalogRow? {
    val contentId = rating.contentId ?: return null
    val type = if (rating.kind == "show" || isSeriesLikeType(rating.contentType ?: rating.kind)) ContentType.SERIES else ContentType.MOVIE
    val items = runCatching {
        val tmdbId = tmdbService.ensureTmdbId(contentId, type.toApiString()) ?: return null
        val language = tmdbSettingsDataStore.settings.first().language
        tmdbMetadataService.fetchMoreLikeThis(tmdbId, type, language, EDITORIAL_MAX_ITEMS)
    }.getOrNull().orEmpty().filter { it.id !in watchedIds && it.imdbId !in watchedIds }
    if (items.isEmpty()) return null
    val title = appContext.getString(R.string.interval_home_because_you_gave, rating.title, starsText(rating.value))
    return editorialRow("because:$contentId", title, items)
}
