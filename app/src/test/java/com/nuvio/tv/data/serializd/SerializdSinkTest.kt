package com.nuvio.tv.data.serializd

import com.nuvio.tv.core.tracking.sink.SinkJob
import com.nuvio.tv.core.tracking.sink.SinkMedia
import com.nuvio.tv.core.tracking.sink.SinkOperation
import com.nuvio.tv.core.tracking.sink.SinkResult
import com.nuvio.tv.core.tracking.sink.TmdbIdResolver
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.TimeUnit

class SerializdSinkTest {
    private class MemoryPersistence : SerializdAuthPersistence {
        val data = mutableMapOf<Int, String>()
        override fun read(profileId: Int) = data[profileId]
        override fun write(profileId: Int, value: String?) {
            if (value == null) data.remove(profileId) else data[profileId] = value
        }
        override fun clear() = data.clear()
    }

    private lateinit var server: MockWebServer
    private lateinit var auth: SerializdAuthStore
    private var tmdbShow: Long? = 1399
    private var tmdbError: IOException? = null

    private val resolver = TmdbIdResolver { media ->
        tmdbError?.let { throw it }
        media.tmdb ?: tmdbShow
    }

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        auth = SerializdAuthStore(MemoryPersistence()).also {
            it.selectProfile(1)
            it.save(SerializdSession("ammar", "old-token", "me@example.com", "pw"), profileId = 1)
        }
    }

    @After
    fun tearDown() = server.shutdown()

    private fun sink(): SerializdSink {
        val http = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
        val client = SerializdWebClient(http, server.url("/api").toString(), "Kineo-Test")
        return SerializdSink(client, auth, resolver)
    }

    private fun episode(season: Int? = 1, number: Int? = 2, tmdb: Long? = null) = SinkMedia(
        kind = "SHOW", title = "Game of Thrones", tmdb = tmdb, imdb = "tt0944947",
        season = season, episode = number, stableKey = "show:imdb:tt0944947"
    )

    private fun job(
        media: SinkMedia = episode(),
        operation: SinkOperation = SinkOperation.MARK_WATCHED,
        profileId: Int = 1
    ) = SinkJob(
        slot = "slot", profileId = profileId, operation = operation, media = media, enqueuedAtEpochMs = 0
    )

    private fun enqueueSeason(id: Long = 3624) =
        server.enqueue(MockResponse().setBody("""{"seasonId": $id, "seasonNumber": 1}"""))

    private fun ok() = server.enqueue(MockResponse().setBody("""{"message":"ok"}"""))

    @Test
    fun `marking an episode looks up the season, logs it, adds a dated diary entry, then marks the show currently watching`() = runTest {
        enqueueSeason()
        ok()
        ok()
        ok()
        ok()

        val result = sink().handle(job())

        assertEquals(SinkResult.Success, result)
        val lookup = server.takeRequest()
        assertEquals("/api/show/1399/season/1", lookup.path)
        assertNull(lookup.getHeader("Authorization"))
        assertEquals("serializd_vercel", lookup.getHeader("X-Requested-With"))
        assertEquals("Kineo-Test", lookup.getHeader("User-Agent"))
        val write = server.takeRequest()
        assertEquals("/api/episode_log/add", write.path)
        assertEquals("Bearer old-token", write.getHeader("Authorization"))
        val body = Json.parseToJsonElement(write.body.readUtf8()).jsonObject
        assertEquals("2", body["episode_numbers"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("3624", body["season_id"]!!.jsonPrimitive.content)
        assertEquals("1399", body["show_id"]!!.jsonPrimitive.content)
        val check = server.takeRequest()
        assertEquals("/mobile/page/show/1399/season/1/episode_part_2/2", check.path)
        assertEquals("Bearer old-token", check.getHeader("Authorization"))
        val diary = server.takeRequest()
        assertEquals("/api/show/reviews/add", diary.path)
        val entry = Json.parseToJsonElement(diary.body.readUtf8()).jsonObject
        assertEquals("true", entry["is_log"]!!.jsonPrimitive.content)
        assertEquals("2", entry["episode_number"]!!.jsonPrimitive.content)
        assertEquals("0", entry["rating"]!!.jsonPrimitive.content)
        assertEquals("1970-01-01T00:00:00Z", entry["backdate"]!!.jsonPrimitive.content)
        val status = server.takeRequest()
        assertEquals("/api/currently_watching", status.path)
        assertEquals("Bearer old-token", status.getHeader("Authorization"))
        assertEquals("1399", Json.parseToJsonElement(status.body.readUtf8()).jsonObject["show_id"]!!.jsonPrimitive.content)
    }

    @Test
    fun `a failed currently watching call does not fail the logged episode`() = runTest {
        enqueueSeason()
        repeat(3) { ok() }
        server.enqueue(MockResponse().setResponseCode(500).setBody("{}"))

        assertEquals(SinkResult.Success, sink().handle(job()))
        assertEquals("the diary entry is not sent again", 5, server.requestCount)
    }

    private fun diaryPage(vararg entries: String) = server.enqueue(
        MockResponse().setBody("""{"episodeReviewsForLoggedInUser":[${entries.joinToString(",")}]}""")
    )

    @Test
    fun `an episode already in that day's diary is not logged there again`() = runTest {
        enqueueSeason()
        ok()
        diaryPage("""{"isLog":true,"episodeNumber":2,"backdate":"1970-01-01T18:00:00Z"}""")
        ok()

        assertEquals(SinkResult.Success, sink().handle(job()))
        val paths = List(server.requestCount) { server.takeRequest().path }
        assertTrue("no second diary entry: $paths", "/api/show/reviews/add" !in paths)
        assertTrue("still marked currently watching: $paths", "/api/currently_watching" in paths)
    }

    @Test
    fun `ratings without a log and entries on other days do not count as logged`() = runTest {
        enqueueSeason()
        ok()
        diaryPage(
            """{"isLog":false,"episodeNumber":2,"dateAdded":"1970-01-01T09:00:00Z"}""",
            """{"isLog":true,"episodeNumber":2,"backdate":"1970-01-03T09:00:00Z"}"""
        )
        ok()
        ok()

        sink().handle(job())

        val paths = List(server.requestCount) { server.takeRequest().path }
        assertTrue(paths.toString(), "/api/show/reviews/add" in paths)
    }

    @Test
    fun `a rating held with the mark goes into the diary entry`() = runTest {
        enqueueSeason()
        repeat(4) { ok() }

        sink().handle(job().copy(rating = 4.0))

        server.takeRequest()
        server.takeRequest()
        server.takeRequest()
        val entry = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("8", entry["rating"]!!.jsonPrimitive.content)
    }

    @Test
    fun `rating an episode sends a rating-only review of that episode on a 0 to 10 scale`() = runTest {
        enqueueSeason()
        ok()

        val result = sink().handle(job(operation = SinkOperation.RATE).copy(rating = 4.5))

        assertEquals(SinkResult.Success, result)
        server.takeRequest()
        val write = server.takeRequest()
        assertEquals("/api/show/reviews/add", write.path)
        val body = Json.parseToJsonElement(write.body.readUtf8()).jsonObject
        assertEquals("9", body["rating"]!!.jsonPrimitive.content)
        assertEquals("3624", body["season_id"]!!.jsonPrimitive.content)
        assertEquals("2", body["episode_number"]!!.jsonPrimitive.content)
        assertEquals("false", body["is_log"]!!.jsonPrimitive.content)
        assertEquals("", body["review_text"]!!.jsonPrimitive.content)
    }

    @Test
    fun `rating a whole season leaves the episode out`() = runTest {
        enqueueSeason()
        ok()

        sink().handle(job(media = episode(number = 0), operation = SinkOperation.RATE).copy(rating = 3.0))

        server.takeRequest()
        val body = Json.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
        assertEquals("6", body["rating"]!!.jsonPrimitive.content)
        assertNull(body["episode_number"])
    }

    @Test
    fun `unmarking removes the episode log`() = runTest {
        enqueueSeason()
        ok()

        val result = sink().handle(job(operation = SinkOperation.UNMARK_WATCHED))

        assertEquals(SinkResult.Success, result)
        server.takeRequest()
        val write = server.takeRequest()
        assertEquals("/api/episode_log/remove", write.path)
        assertTrue("should_get_next_episode" !in write.body.readUtf8())
    }

    @Test
    fun `an explicit tmdb id wins over lookup`() = runTest {
        tmdbShow = 1
        enqueueSeason()
        repeat(4) { ok() }

        sink().handle(job(media = episode(tmdb = 1399)))

        assertEquals("/api/show/1399/season/1", server.takeRequest().path)
    }

    @Test
    fun `a rejected token is renewed once and the write is retried`() = runTest {
        enqueueSeason()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Invalid token"}"""))
        server.enqueue(MockResponse().setBody("""{"username":"ammar","token":"new-token"}"""))
        repeat(4) { ok() }

        val result = sink().handle(job())

        assertEquals(SinkResult.Success, result)
        assertEquals("new-token", auth.session(1)!!.token)
        server.takeRequest()
        server.takeRequest()
        val login = server.takeRequest()
        assertEquals("/api/login", login.path)
        val retried = server.takeRequest()
        assertEquals("Bearer new-token", retried.getHeader("Authorization"))
    }

    @Test
    fun `a rejected saved password asks the user to reconnect`() = runTest {
        enqueueSeason()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Invalid token"}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Incorrect password."}"""))

        val result = sink().handle(job())

        assertTrue(result is SinkResult.AuthRequired)
    }

    @Test
    fun `a server outage while renewing the login is retried not treated as bad credentials`() = runTest {
        enqueueSeason()
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Invalid token"}"""))
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"message":"busy"}"""))

        assertTrue(sink().handle(job()) is SinkResult.Retry)
    }

    @Test
    fun `server errors and rate limits are retried`() = runTest {
        enqueueSeason()
        server.enqueue(MockResponse().setResponseCode(502).setBody("<html>bad gateway</html>"))
        assertTrue(sink().handle(job()) is SinkResult.Retry)

        server.enqueue(MockResponse().setResponseCode(429).setBody("""{"message":"slow down"}"""))
        assertTrue(sink().handle(job(media = episode(season = 1, number = 3))) is SinkResult.Retry)
    }

    @Test
    fun `a dropped connection is retried`() = runTest {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        assertTrue(sink().handle(job()) is SinkResult.Retry)
    }

    @Test
    fun `a network failure while resolving tmdb is retried`() = runTest {
        tmdbError = IOException("offline")

        assertTrue(sink().handle(job()) is SinkResult.Retry)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `an unknown show is dropped`() = runTest {
        tmdbShow = null

        val result = sink().handle(job())

        assertTrue(result is SinkResult.Drop)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a season serializd does not have is dropped`() = runTest {
        server.enqueue(MockResponse().setBody("""{"seasonId": null}"""))

        assertTrue(sink().handle(job()) is SinkResult.Drop)
    }

    @Test
    fun `movies, specials and ratings are not sent`() = runTest {
        val movie = SinkMedia(kind = "MOVIE", title = "Inception", tmdb = 27205, stableKey = "movie:tmdb:27205")
        assertTrue(sink().handle(job(media = movie)) is SinkResult.Drop)
        assertTrue(sink().handle(job(media = episode(season = 0))) is SinkResult.Drop)
        assertTrue(sink().handle(job(media = episode(season = null))) is SinkResult.Drop)
        assertTrue(sink().handle(job(operation = SinkOperation.RATE)) is SinkResult.Drop)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a job for a disconnected profile asks to reconnect`() = runTest {
        val result = sink().handle(job(profileId = 2))

        assertTrue(result is SinkResult.AuthRequired)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `season ids are cached between writes`() = runTest {
        enqueueSeason()
        repeat(8) { ok() }
        val sink = sink()

        sink.handle(job(media = episode(number = 1)))
        sink.handle(job(media = episode(number = 2)))

        // One season lookup, then a log, a diary check, a diary entry and the show status per episode.
        assertEquals(9, server.requestCount)
        assertNotNull(auth.session(1))
    }
}
