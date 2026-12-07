package com.nuvio.tv.core.tracking.sink

import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.remote.api.TmdbApi
import com.nuvio.tv.data.remote.api.TmdbFindResponse
import com.nuvio.tv.data.remote.api.TmdbFindResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.Response
import java.io.IOException

class TmdbApiIdResolverTest {
    private val api = mockk<TmdbApi>()
    private val tmdb = mockk<TmdbService>(relaxed = true).also {
        every { it.apiKey() } returns "key"
        every { it.cachedTmdbId(any()) } returns null
    }
    private val resolver = TmdbApiIdResolver(api, tmdb)

    private fun show(imdb: String? = "tt0944947", tmdbId: Long? = null) = SinkMedia(
        kind = "SHOW", imdb = imdb, tmdb = tmdbId, season = 1, episode = 1, stableKey = "show:$imdb"
    )

    private fun movie(imdb: String = "tt1375666") = SinkMedia(kind = "MOVIE", imdb = imdb, stableKey = "movie:$imdb")

    @Test
    fun `an explicit tmdb id needs no lookup`() = runTest {
        assertEquals(1399L, resolver.resolve(show(tmdbId = 1399)))
        coVerify(exactly = 0) { api.findByExternalId(any(), any(), any()) }
    }

    @Test
    fun `a show is resolved from the tv results and cached`() = runTest {
        coEvery { api.findByExternalId("tt0944947", "key", any()) } returns Response.success(
            TmdbFindResponse(
                movieResults = listOf(TmdbFindResult(id = 7)),
                tvResults = listOf(TmdbFindResult(id = 1399))
            )
        )

        assertEquals(1399L, resolver.resolve(show()))
        verify { tmdb.preCacheMapping("tt0944947", 1399, "tv") }
    }

    @Test
    fun `a movie is resolved from the movie results`() = runTest {
        coEvery { api.findByExternalId("tt1375666", "key", any()) } returns Response.success(
            TmdbFindResponse(
                movieResults = listOf(TmdbFindResult(id = 27205)),
                tvResults = listOf(TmdbFindResult(id = 1))
            )
        )

        assertEquals(27205L, resolver.resolve(movie()))
    }

    @Test
    fun `a cached mapping avoids the network`() = runTest {
        every { tmdb.cachedTmdbId("tt0944947") } returns 1399

        assertEquals(1399L, resolver.resolve(show()))
        coVerify(exactly = 0) { api.findByExternalId(any(), any(), any()) }
    }

    @Test
    fun `no match is null`() = runTest {
        coEvery { api.findByExternalId(any(), any(), any()) } returns Response.success(TmdbFindResponse())

        assertNull(resolver.resolve(show()))
    }

    @Test
    fun `a missing or non-imdb id cannot be resolved`() = runTest {
        assertNull(resolver.resolve(show(imdb = null)))
        assertNull(resolver.resolve(show(imdb = "kitsu:1")))
        coVerify(exactly = 0) { api.findByExternalId(any(), any(), any()) }
    }

    @Test
    fun `a server error is an IOException so the write is retried`() = runTest {
        coEvery { api.findByExternalId(any(), any(), any()) } returns
            Response.error(503, "".toResponseBody())

        try {
            resolver.resolve(show())
            fail("expected IOException")
        } catch (expected: IOException) {
            // retried by the caller
        }
    }

    @Test
    fun `a network failure propagates as IOException`() = runTest {
        coEvery { api.findByExternalId(any(), any(), any()) } throws IOException("offline")

        try {
            resolver.resolve(show())
            fail("expected IOException")
        } catch (expected: IOException) {
            // retried by the caller
        }
    }
}
