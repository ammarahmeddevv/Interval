package com.nuvio.tv.data.letterboxd

import com.nuvio.tv.core.tracking.sink.SinkJob
import com.nuvio.tv.core.tracking.sink.SinkMedia
import com.nuvio.tv.core.tracking.sink.SinkOperation
import com.nuvio.tv.core.tracking.sink.SinkResult
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.ZoneId

class LetterboxdSinkTest {
    private class MemoryPersistence : LetterboxdAuthPersistence {
        val data = mutableMapOf<Int, String>()
        override fun read(profileId: Int) = data[profileId]
        override fun write(profileId: Int, value: String?) {
            if (value == null) data.remove(profileId) else data[profileId] = value
        }
        override fun clear() = data.clear()
    }

    private lateinit var server: MockWebServer
    private lateinit var auth: LetterboxdAuthStore
    private val requests = mutableListOf<RecordedRequest>()
    private var saveResponses = ArrayDeque<MockResponse>()
    private var loginResponse: MockResponse = loginOk()
    private var knownFilm = true
    /** Film ids already in the diary on 2025-10-09, as the day page lists them. */
    private var diaryThatDay = emptyList<Long>()
    private var patchResponse: MockResponse = MockResponse().setBody("""{"messages":[]}""")

    private fun loginOk() = MockResponse()
        .setBody("""{"result":"success"}""")
        .addHeader("Set-Cookie", "letterboxd.signed.in.as=ammar; Path=/")
        .addHeader("Set-Cookie", "com.xk72.webparts.csrf=fresh; Path=/; HttpOnly")

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return when {
                    request.path!!.startsWith("/imdb/") || request.path!!.startsWith("/tmdb/") ->
                        if (knownFilm) MockResponse().setResponseCode(302).addHeader("Location", "/film/inception/")
                        else MockResponse().setBody("<html>not found</html>")
                    request.path == "/film/inception/" -> MockResponse()
                        .setBody("""<div data-production-uid="film:34722"></div>""")
                        .addHeader("Set-Cookie", "com.xk72.webparts.csrf=seed; Path=/; HttpOnly")
                    request.path == "/user/login.do" -> loginResponse
                    request.path == "/ammar/diary/films/for/2025/10/09/" -> MockResponse().setBody(
                        diaryThatDay.joinToString("") { """<tr class="diary-entry-row viewing-poster-container" data-production-uid="film:$it" data-viewing-id="9"></tr>""" } +
                            """<div data-production-uid="film:777"></div>""" // a sidebar poster, not a diary row
                    )
                    request.path == "/api/v0/production-log-entry/abc" -> patchResponse
                    request.path == "/s/film:34722/rate/" -> MockResponse().setBody("""{"result":true}""")
                    request.path == "/api/v0/production-log-entries" ->
                        saveResponses.removeFirstOrNull() ?: MockResponse().setBody("""{"logEntry":{"id":"abc"},"messages":[]}""")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        auth = LetterboxdAuthStore(MemoryPersistence()).also {
            it.selectProfile(1)
            it.save(
                LetterboxdSession("ammar", "me@example.com", "pw", mapOf("com.xk72.webparts.csrf" to "old")),
                profileId = 1
            )
        }
    }

    @After
    fun tearDown() = server.shutdown()

    private fun sink(): LetterboxdSink {
        val client = LetterboxdWebClient(OkHttpClient(), server.url("/").toString(), "Kineo-Test")
        return LetterboxdSink(client, auth) { ZoneId.of("UTC") }
    }

    private fun movie(imdb: String? = "tt1375666", tmdb: Long? = null) = SinkMedia(
        kind = "MOVIE", title = "Inception", year = 2010, imdb = imdb, tmdb = tmdb, stableKey = "movie:imdb:$imdb"
    )

    private fun job(
        media: SinkMedia = movie(),
        operation: SinkOperation = SinkOperation.MARK_WATCHED,
        profileId: Int = 1,
        watchedAt: Long? = 1_760_000_000_000 // 2025-10-09T08:53:20Z
    ) = SinkJob(
        slot = "slot", profileId = profileId, operation = operation, media = media,
        watchedAtEpochMs = watchedAt, enqueuedAtEpochMs = 1_000
    )

    private fun saves() = requests.filter { it.path == "/api/v0/production-log-entries" }

    @Test
    fun `marking a film resolves it then saves a diary entry dated by its watch time`() = runTest {
        val result = sink().handle(job())

        assertEquals(SinkResult.Success, result)
        val body = saves().single().body.readUtf8()
        assertTrue(body.contains("\"productionId\":\"1skk\""))
        assertTrue(body.contains("\"diaryDate\":\"2025-10-09\""))
        assertEquals("/imdb/tt1375666/", requests.first().path)
    }

    @Test
    fun `an explicit tmdb id is looked up first`() = runTest {
        sink().handle(job(media = movie(tmdb = 27205)))

        assertEquals("/tmdb/27205/", requests.first().path)
    }

    @Test
    fun `the watch date uses the device time zone`() = runTest {
        val client = LetterboxdWebClient(OkHttpClient(), server.url("/").toString(), "Kineo-Test")
        val lateUtc = 1_760_040_000_000 // 2025-10-09T19:20:00Z, already 2025-10-10 in Tokyo
        LetterboxdSink(client, auth) { ZoneId.of("Asia/Tokyo") }.handle(job(watchedAt = lateUtc))

        assertTrue(saves().single().body.readUtf8().contains("\"diaryDate\":\"2025-10-10\""))
    }

    @Test
    fun `the resolved film is cached between writes`() = runTest {
        val sink = sink()

        sink.handle(job())
        sink.handle(job())

        assertEquals(1, requests.count { it.path!!.startsWith("/imdb/") })
        assertEquals(2, saves().size)
    }

    @Test
    fun `the refreshed csrf cookie is stored after a write`() = runTest {
        saveResponses += MockResponse().setBody("""{"logEntry":{"id":"abc"},"messages":[]}""")
            .addHeader("Set-Cookie", "com.xk72.webparts.csrf=rotated; Path=/; HttpOnly")

        sink().handle(job())

        assertEquals("rotated", auth.session(1)!!.cookies["com.xk72.webparts.csrf"])
    }

    @Test
    fun `an expired session is renewed once and the write retried`() = runTest {
        saveResponses += MockResponse().setResponseCode(403).setBody("{}")

        val result = sink().handle(job())

        assertEquals(SinkResult.Success, result)
        assertEquals(2, saves().size)
        assertEquals(1, requests.count { it.path == "/user/login.do" })
        assertEquals("fresh", auth.session(1)!!.cookies["com.xk72.webparts.csrf"])
    }

    @Test
    fun `a rejected saved password asks the user to reconnect`() = runTest {
        saveResponses += MockResponse().setResponseCode(403).setBody("{}")
        loginResponse = MockResponse().setBody("""{"result":"error","messages":["Your credentials don't match."]}""")

        assertTrue(sink().handle(job()) is SinkResult.AuthRequired)
    }

    @Test
    fun `an outage while renewing the login is retried`() = runTest {
        saveResponses += MockResponse().setResponseCode(403).setBody("{}")
        loginResponse = MockResponse().setResponseCode(503)

        assertTrue(sink().handle(job()) is SinkResult.Retry)
    }

    @Test
    fun `server errors are retried`() = runTest {
        saveResponses += MockResponse().setResponseCode(502).setBody("bad gateway")

        assertTrue(sink().handle(job()) is SinkResult.Retry)
    }

    @Test
    fun `a bot check block is retried`() = runTest {
        saveResponses += MockResponse().setResponseCode(403).addHeader("cf-mitigated", "challenge")

        assertTrue(sink().handle(job()) is SinkResult.Retry)
    }

    @Test
    fun `an unknown film is dropped`() = runTest {
        knownFilm = false

        assertTrue(sink().handle(job()) is SinkResult.Drop)
        assertEquals(0, saves().size)
    }

    @Test
    fun `shows and rating-less rate jobs are not sent`() = runTest {
        val show = SinkMedia(kind = "SHOW", title = "Show", tmdb = 1, season = 1, episode = 1, stableKey = "show:1")
        assertTrue(sink().handle(job(media = show)) is SinkResult.Drop)
        assertTrue(sink().handle(job(operation = SinkOperation.RATE)) is SinkResult.Drop)
        assertEquals("nothing is written to Letterboxd", 0, requests.count { it.method != "GET" })
    }

    @Test
    fun `a rating job posts to the film rate route`() = runTest {
        val result = sink().handle(job(operation = SinkOperation.RATE).copy(rating = 4.5))

        assertEquals(SinkResult.Success, result)
        val rate = requests.single { it.path == "/s/film:34722/rate/" }
        assertTrue(rate.body.readUtf8().contains("rating=9"))
        assertEquals(0, saves().size)
    }

    @Test
    fun `a job for a disconnected profile asks to reconnect`() = runTest {
        assertTrue(sink().handle(job(profileId = 2)) is SinkResult.AuthRequired)
        assertEquals(0, requests.size)
    }

    @Test
    fun `a logged entry id is remembered per film`() = runTest {
        sink().handle(job())

        assertEquals("abc", auth.session(1)!!.logEntries["1skk"])
    }

    @Test
    fun `logging the same film again is flagged as a rewatch`() = runTest {
        val sink = sink()
        sink.handle(job())
        sink.handle(job())

        val second = saves()[1].body.readUtf8()
        assertTrue(second.contains("\"rewatch\":true"))
        assertTrue(saves()[0].body.readUtf8().contains("\"rewatch\":false"))
    }

    @Test
    fun `un-marking leaves the diary alone and succeeds`() = runTest {
        val sink = sink()
        sink.handle(job())

        val result = sink.handle(job(operation = SinkOperation.UNMARK_WATCHED))

        assertEquals(SinkResult.Success, result)
        assertEquals(0, requests.count { it.method == "DELETE" })
        assertEquals("abc", auth.session(1)!!.logEntries["1skk"])
    }

    @Test
    fun `a refusal after a successful re-login is not a reconnect request`() = runTest {
        saveResponses += MockResponse().setResponseCode(403).setBody("{}")
        saveResponses += MockResponse().setResponseCode(403).setBody("{}")

        val result = sink().handle(job())

        assertTrue("expected Drop but was $result", result is SinkResult.Drop)
        assertEquals(1, requests.count { it.path == "/user/login.do" })
    }

    @Test
    fun `a film already in that day's diary is not logged again`() = runTest {
        diaryThatDay = listOf(34722)

        val result = sink().handle(job())

        assertEquals(SinkResult.Success, result)
        assertEquals(0, saves().size)
        assertEquals(0, requests.count { it.path == "/s/film:34722/rate/" })
    }

    @Test
    fun `a rating sent with an already logged film still rates it`() = runTest {
        diaryThatDay = listOf(34722)

        sink().handle(job().copy(rating = 4.0))

        assertEquals(0, saves().size)
        assertTrue(requests.single { it.path == "/s/film:34722/rate/" }.body.readUtf8().contains("rating=8"))
    }

    @Test
    fun `other films that day and sidebar posters do not count as logged`() = runTest {
        diaryThatDay = listOf(51621)

        sink().handle(job())

        assertEquals(1, saves().size)
    }

    @Test
    fun `a later rating goes on the diary entry this app made, and on the film`() = runTest {
        val sink = sink()
        sink.handle(job())

        val result = sink.handle(job(operation = SinkOperation.RATE).copy(rating = 3.5))

        assertEquals(SinkResult.Success, result)
        val patch = requests.single { it.path == "/api/v0/production-log-entry/abc" }
        assertEquals("PATCH", patch.method)
        assertEquals("""{"rating":3.5}""", patch.body.readUtf8())
        assertTrue(requests.single { it.path == "/s/film:34722/rate/" }.body.readUtf8().contains("rating=7"))
    }

    @Test
    fun `a diary entry deleted on the site still lets the film rating through`() = runTest {
        val sink = sink()
        sink.handle(job())
        patchResponse = MockResponse().setResponseCode(404).setBody("{}")

        val result = sink.handle(job(operation = SinkOperation.RATE).copy(rating = 3.0))

        assertEquals(SinkResult.Success, result)
        assertEquals(1, requests.count { it.path == "/s/film:34722/rate/" })
    }
}
