package com.nuvio.tv.ui.screens.journal

import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.tracking.buildTrackingMediaReference
import com.nuvio.tv.core.tracking.sink.DiaryService
import com.nuvio.tv.data.local.LocalRatingsStore
import com.nuvio.tv.data.local.WatchedItemsPreferences
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.domain.model.WatchedItem
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.LocalDate
import java.time.ZoneId
import java.util.zip.ZipInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/** A film from a Letterboxd export: [stars] is 0.5..5.0 and [watched] the latest day it was logged. */
data class LetterboxdFilm(val name: String, val year: Int?, val watched: LocalDate?, val stars: Double?)

private val EXPORT_FILES = setOf("watched.csv", "diary.csv", "ratings.csv")

/** The films in Letterboxd's export ZIP (Settings › Data), or null when it holds none of its CSVs. */
fun parseLetterboxdExport(zip: ByteArray): List<LetterboxdFilm>? {
    val files = runCatching {
        buildMap {
            ZipInputStream(zip.inputStream()).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    // Top level only: likes/films.csv and deleted/ are not watches.
                    if (!entry.isDirectory && entry.name in EXPORT_FILES) put(entry.name, input.readBytes().toString(Charsets.UTF_8))
                }
            }
        }
    }.getOrNull()
    if (files.isNullOrEmpty()) return null

    val films = linkedMapOf<Pair<String, Int?>, LetterboxdFilm>()
    // [dateIfNew]: the date only stands in when the film has none yet (when it was logged or rated, not watched).
    fun merge(row: Map<String, String>, date: LocalDate?, stars: Double?, dateIfNew: Boolean = false) {
        val name = row["Name"]?.trim()?.takeIf { it.isNotEmpty() } ?: return
        val year = row["Year"]?.trim()?.toIntOrNull()
        val old = films[name to year]
        val watched = if (dateIfNew && old?.watched != null) old.watched else listOfNotNull(old?.watched, date).maxOrNull()
        films[name to year] = LetterboxdFilm(name, year, watched, stars ?: old?.stars)
    }
    fun date(value: String?) = value?.trim()?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    fun stars(value: String?) = value?.trim()?.toDoubleOrNull()?.takeIf { it in 0.5..5.0 }

    files["diary.csv"]?.let { parseCsv(it) }?.forEach { merge(it, date(it["Watched Date"]) ?: date(it["Date"]), stars(it["Rating"])) }
    files["watched.csv"]?.let { parseCsv(it) }?.forEach { merge(it, date(it["Date"]), null, dateIfNew = true) }
    // Last, so the current rating wins over older diary entries.
    files["ratings.csv"]?.let { parseCsv(it) }?.forEach { merge(it, date(it["Date"]), stars(it["Rating"]), dateIfNew = true) }
    return films.values.toList()
}

/** RFC 4180 rows keyed by the header row: quoted fields may hold commas, quotes and line breaks. */
internal fun parseCsv(text: String): List<Map<String, String>> {
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val field = StringBuilder()
    var quoted = false
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (quoted) {
            if (c != '"') field.append(c)
            else if (text.getOrNull(i + 1) == '"') { field.append('"'); i++ }
            else quoted = false
        } else when (c) {
            '"' -> quoted = true
            ',' -> { row += field.toString(); field.clear() }
            '\n' -> { row += field.toString(); field.clear(); rows += row; row = mutableListOf() }
            '\r' -> Unit
            else -> field.append(c)
        }
        i++
    }
    if (field.isNotEmpty() || row.isNotEmpty()) { row += field.toString(); rows += row }
    val header = rows.firstOrNull()?.map { it.trim().removePrefix("﻿") } ?: return emptyList()
    return rows.drop(1).filter { r -> r.any { it.isNotBlank() } }.map { header.zip(it).toMap() }
}

/**
 * Adds a Letterboxd export to the profile's watched films and ratings (spec 6). Titles are matched on
 * TMDB by name and year, since the export carries no ids. Nothing already watched or rated is changed.
 */
@Singleton
class LetterboxdImporter @Inject constructor(
    private val api: TmdbApi,
    private val tmdb: TmdbService,
    private val watchedItems: WatchedItemsPreferences,
    private val localRatings: LocalRatingsStore,
    private val diary: DiaryService
) {
    data class Result(val added: Int, val unmatched: Int)
    private data class Match(val contentId: String, val poster: String?)

    suspend fun import(
        films: List<LetterboxdFilm>,
        zone: ZoneId = ZoneId.systemDefault(),
        onProgress: (done: Int, total: Int) -> Unit
    ): Result = coroutineScope {
        val matched = mutableListOf<Pair<LetterboxdFilm, Match>>()
        var done = 0
        films.chunked(4).forEach { chunk ->
            chunk.map { film -> async { film to match(film) } }.awaitAll()
                .forEach { (film, match) -> if (match != null) matched += film to match }
            done += chunk.size
            onProgress(done, films.size)
        }

        val alreadyWatched = watchedItems.getAllItems().filter { it.season == null && it.episode == null }.map { it.contentId }.toSet()
        val now = System.currentTimeMillis()
        val added = matched.filter { (_, m) -> m.contentId !in alreadyWatched }.distinctBy { it.second.contentId }.map { (film, m) ->
            WatchedItem(
                contentId = m.contentId,
                contentType = "movie",
                title = film.name,
                watchedAt = film.watched?.atTime(12, 0)?.atZone(zone)?.toInstant()?.toEpochMilli() ?: now,
                poster = m.poster,
                releaseInfo = film.year?.toString()
            )
        }
        watchedItems.markAsWatchedBatch(added)
        // These came from Letterboxd, so "Send past watches" must not send them back as new diary entries.
        diary.markSent(added)

        for ((film, m) in matched) {
            val stars = film.stars ?: continue
            val media = buildTrackingMediaReference(contentType = "movie", parentMetaId = m.contentId, title = film.name, releaseInfo = film.year?.toString())
                .copy(posterUrl = m.poster)
            if (localRatings.rating(media) == null) localRatings.rate(media, (stars * 2).roundToInt().coerceIn(1, 10))
        }
        Result(added = added.size, unmatched = films.size - matched.size)
    }

    private suspend fun match(film: LetterboxdFilm): Match? = runCatching {
        val key = tmdb.apiKey()
        val hit = api.searchMovie(key, film.name, film.year).body()?.results?.firstOrNull() ?: return null
        val imdb = api.getMovieExternalIds(hit.id, key).body()?.imdbId?.takeIf { it.startsWith("tt") }
        Match(contentId = imdb ?: "tmdb:${hit.id}", poster = hit.posterPath?.let { "https://image.tmdb.org/t/p/w342$it" })
    }.getOrNull()
}
