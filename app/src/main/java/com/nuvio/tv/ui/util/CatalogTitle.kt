package com.nuvio.tv.ui.util

private val TYPE_WORD = Regex("\\b(movies?|films?|series|shows?|tv)\\b", RegexOption.IGNORE_CASE)

/**
 * Interval row names read as plain English: "Popular" + movie -> "Popular movies", instead of
 * Nuvio's "Popular - Movie". A name that already says what it holds is left alone.
 * [moviesPattern] and [showsPattern] are R.string.interval_row_movies / interval_row_shows.
 */
fun typedCatalogTitle(name: String, apiType: String?, moviesPattern: String, showsPattern: String): String {
    if (name.isBlank() || TYPE_WORD.containsMatchIn(name)) return name
    return when (apiType?.lowercase()) {
        "movie" -> moviesPattern.format(name)
        "series", "tv" -> showsPattern.format(name)
        else -> name
    }
}
