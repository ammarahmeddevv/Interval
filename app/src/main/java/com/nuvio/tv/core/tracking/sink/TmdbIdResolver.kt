package com.nuvio.tv.core.tracking.sink

/**
 * Finds the TMDB id of a show or movie. Stremio-style ids are usually IMDb ids, so sites keyed on
 * TMDB (Serializd) need this. Returns null when no match exists; throws IOException on network trouble
 * so the caller can retry instead of giving up.
 */
fun interface TmdbIdResolver {
    suspend fun resolve(media: SinkMedia): Long?
}
