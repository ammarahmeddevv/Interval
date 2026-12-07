package com.nuvio.tv.ui.screens.journal

import java.time.Instant
import java.time.ZoneId

/**
 * Spec 6: the profile's films in Letterboxd's import format (letterboxd.com/about/importing-data),
 * which the user uploads at letterboxd.com/import. Films only: Letterboxd has no TV.
 * shortcut: one file, no 1 MB split; Letterboxd rejects bigger files, so split if a profile ever gets near ~15k films.
 */
fun letterboxdCsv(journal: Journal, zone: ZoneId = ZoneId.systemDefault()): String {
    val rows = mutableListOf(listOf("imdbID", "tmdbID", "Title", "WatchedDate", "Rating10"))
    val watchedIds = mutableSetOf<String>()
    journal.diary.filter { it.episode == null && !it.contentType.isSeries() }.forEach { entry ->
        watchedIds += entry.contentId
        rows += row(entry.contentId, entry.title, Instant.ofEpochMilli(entry.watchedAt).atZone(zone).toLocalDate().toString(), entry.rating)
    }
    // Rated but not in the watch history: a rating with no diary date.
    journal.ratings
        .filter { it.episode == null && it.contentId != null && it.contentId !in watchedIds && (it.kind == "movie" || it.contentType == "movie") }
        .forEach { rows += row(it.contentId!!, it.title.orEmpty(), "", it.value) }
    return rows.joinToString("\n", postfix = "\n") { cells -> cells.joinToString(",") { it.csv() } }
}

private fun row(contentId: String, title: String, date: String, rating: Int?) = listOf(
    contentId.takeIf { it.startsWith("tt") }.orEmpty(),
    contentId.takeIf { it.startsWith("tmdb:") }?.removePrefix("tmdb:").orEmpty(),
    title,
    date,
    rating?.toString().orEmpty()
)

private fun String.isSeries() = equals("series", ignoreCase = true) || equals("tv", ignoreCase = true)

// Letterboxd's own rule: quote anything with a comma or quote, and escape quotes with a backslash.
private fun String.csv() =
    if (any { it == ',' || it == '"' || it == '\n' }) "\"" + replace("\"", "\\\"").replace('\n', ' ') + "\"" else this
