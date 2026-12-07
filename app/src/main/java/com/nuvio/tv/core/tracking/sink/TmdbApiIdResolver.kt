package com.nuvio.tv.core.tracking.sink

import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.remote.api.TmdbApi
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * IMDb -> TMDB lookup that, unlike [TmdbService.imdbToTmdb], tells "no such title" (null) apart from
 * "could not ask" (IOException), so a flaky network retries a write instead of silently dropping it.
 */
@Singleton
class TmdbApiIdResolver @Inject constructor(
    private val api: TmdbApi,
    private val tmdb: TmdbService
) : TmdbIdResolver {
    override suspend fun resolve(media: SinkMedia): Long? {
        media.tmdb?.let { return it }
        val imdb = media.imdb?.takeIf { it.startsWith("tt") } ?: return null
        val type = if (media.isMovie) "movie" else "tv"

        tmdb.cachedTmdbId(imdb)?.let { return it.toLong() }

        val response = api.findByExternalId(externalId = imdb, apiKey = tmdb.apiKey())
        if (response.code() == 404) return null
        if (!response.isSuccessful) throw IOException("TMDB lookup failed with HTTP ${response.code()}")
        val body = response.body() ?: throw IOException("TMDB lookup returned no data")

        val results = if (media.isMovie) body.movieResults else body.tvResults
        val id = results?.firstOrNull()?.id ?: return null
        tmdb.preCacheMapping(imdb, id, type)
        return id.toLong()
    }
}
