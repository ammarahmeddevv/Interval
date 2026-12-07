package com.nuvio.tv.data.letterboxd

import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.Assert.fail
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class LetterboxdWebClientTest {
    private lateinit var server: MockWebServer
    private lateinit var client: LetterboxdWebClient
    private val requests = mutableListOf<RecordedRequest>()
    private var routes: (RecordedRequest) -> MockResponse = { MockResponse().setResponseCode(404) }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests += request
                return routes(request)
            }
        }
        server.start()
        client = LetterboxdWebClient(OkHttpClient(), server.url("/").toString(), "Kineo-Test")
    }

    @After
    fun tearDown() = server.shutdown()

    private fun filmPage(id: Long = 34722) =
        """<html><body data-tmdb-id="27205"><div data-production-uid="film:$id"></div></body></html>"""

    private fun seedCsrf(token: String = "csrf1") = MockResponse()
        .setBody(filmPage())
        .addHeader("Set-Cookie", "com.xk72.webparts.csrf=$token; Path=/; HttpOnly")

    private fun body(request: RecordedRequest) = request.body.readUtf8()

    private fun form(request: RecordedRequest): Map<String, String> = body(request).split("&").filter { it.isNotEmpty() }
        .associate { pair ->
            val (k, v) = pair.split("=", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
            java.net.URLDecoder.decode(k, "UTF-8") to java.net.URLDecoder.decode(v, "UTF-8")
        }

    @Test
    fun `a film is resolved from its tmdb id through the redirect`() = runTest {
        routes = { r ->
            when (r.path) {
                "/tmdb/27205/" -> MockResponse().setResponseCode(302).addHeader("Location", "/film/inception/")
                "/film/inception/" -> MockResponse().setBody(filmPage())
                else -> MockResponse().setResponseCode(404)
            }
        }

        val film = client.resolveFilm(tmdb = 27205, imdb = null)

        assertEquals(LetterboxdFilm("inception", 34722), film)
    }

    @Test
    fun `an id letterboxd does not know resolves to null`() = runTest {
        routes = { MockResponse().setBody("<html>Film not found</html>") }

        assertNull(client.resolveFilm(tmdb = 99999999, imdb = null))
    }

    @Test
    fun `imdb is tried when tmdb finds nothing`() = runTest {
        routes = { r ->
            when (r.path) {
                "/tmdb/1/" -> MockResponse().setBody("<html>nothing</html>")
                "/imdb/tt1375666/" -> MockResponse().setResponseCode(302).addHeader("Location", "/film/inception/")
                "/film/inception/" -> MockResponse().setBody(filmPage())
                else -> MockResponse().setResponseCode(404)
            }
        }

        assertEquals("inception", client.resolveFilm(tmdb = 1, imdb = "tt1375666")?.slug)
    }

    @Test
    fun `a non-imdb id is never looked up`() = runTest {
        assertNull(client.resolveFilm(tmdb = null, imdb = "kitsu:1"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a page that is not a film is not a match`() = runTest {
        routes = { r ->
            when (r.path) {
                "/imdb/tt0944947/" -> MockResponse().setResponseCode(302).addHeader("Location", "/some/other/")
                else -> MockResponse().setBody("""<div data-production-uid="film:5"></div>""")
            }
        }

        assertNull(client.resolveFilm(tmdb = null, imdb = "tt0944947"))
    }

    @Test
    fun `login echoes the csrf cookie and returns the session cookies`() = runTest {
        routes = { r ->
            when (r.path) {
                "/film/inception/" -> seedCsrf("csrf1")
                "/user/login.do" -> MockResponse()
                    .setBody("""{"result":"success","csrf":"csrf2"}""")
                    .addHeader("Set-Cookie", "letterboxd.signed.in.as=ammar; Path=/")
                    .addHeader("Set-Cookie", "com.xk72.webparts.csrf=csrf2; Path=/; HttpOnly")
                else -> MockResponse().setResponseCode(404)
            }
        }

        val login = client.login("me@example.com", "pw")

        assertEquals("ammar", login.username)
        assertEquals("csrf2", login.cookies["com.xk72.webparts.csrf"])
        val post = requests.single { it.path == "/user/login.do" }
        assertTrue(post.getHeader("Cookie")!!.contains("com.xk72.webparts.csrf=csrf1"))
        val fields = form(post)
        assertEquals("csrf1", fields["__csrf"])
        assertEquals("me@example.com", fields["username"])
        assertEquals("pw", fields["password"])
        assertEquals("XMLHttpRequest", post.getHeader("X-Requested-With"))
        assertEquals("Kineo-Test", post.getHeader("User-Agent"))
    }

    @Test
    fun `wrong credentials are a 401`() = runTest {
        routes = { r ->
            if (r.path == "/film/inception/") seedCsrf()
            else MockResponse().setBody("""{"result":"error","messages":["Your credentials don't match."]}""")
        }

        try {
            client.login("me", "bad")
            fail("expected exception")
        } catch (error: LetterboxdHttpException) {
            assertEquals(401, error.code)
        }
    }

    @Test
    fun `two factor accounts get a clear message`() = runTest {
        routes = { r ->
            if (r.path == "/film/inception/") seedCsrf()
            else MockResponse().setBody("""{"result":"error","messages":["Enter your authentication code."]}""")
        }

        try {
            client.login("me", "pw")
            fail("expected exception")
        } catch (error: LetterboxdHttpException) {
            assertTrue(error.message!!.contains("Two-factor"))
        }
    }

    @Test
    fun `a cloudflare challenge is reported as a bot check block`() = runTest {
        routes = { MockResponse().setResponseCode(403).addHeader("cf-mitigated", "challenge").setBody("Just a moment") }

        try {
            client.login("me", "pw")
            fail("expected exception")
        } catch (error: LetterboxdHttpException) {
            assertEquals(503, error.code)
            assertTrue(error.message!!.contains("bot check"))
        }
    }

    private fun json(request: RecordedRequest) =
        kotlinx.serialization.json.Json.parseToJsonElement(body(request)).jsonObject

    @Test
    fun `a diary entry posts the json api call the website makes`() = runTest {
        routes = { r ->
            if (r.path == "/api/v0/production-log-entries") {
                MockResponse().setBody("""{"logEntry":{"id":"abc"},"messages":[]}""")
                    .addHeader("Set-Cookie", "com.xk72.webparts.csrf=csrf9; Path=/; HttpOnly")
            } else MockResponse().setResponseCode(404)
        }

        val result = client.saveDiaryEntry(
            cookies = mapOf("com.xk72.webparts.csrf" to "csrf1", "letterboxd.signed.in.as" to "ammar"),
            film = LetterboxdFilm("inception", 34722),
            date = "2026-10-09",
            rating = 4.5
        )

        val request = requests.single()
        assertEquals("csrf1", request.getHeader("X-CSRF-TOKEN"))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/json"))
        assertTrue(request.getHeader("Cookie")!!.contains("letterboxd.signed.in.as=ammar"))
        val payload = json(request)
        assertEquals("1skk", payload["productionId"]!!.jsonPrimitive.content)
        assertEquals("2026-10-09", payload["diaryDetails"]!!.jsonObject["diaryDate"]!!.jsonPrimitive.content)
        assertEquals("false", payload["diaryDetails"]!!.jsonObject["rewatch"]!!.jsonPrimitive.content)
        assertEquals("4.5", payload["rating"]!!.jsonPrimitive.content)
        assertEquals("csrf9", result.cookies["com.xk72.webparts.csrf"])
        assertEquals("ammar", result.cookies["letterboxd.signed.in.as"])
        assertEquals("abc", result.entryId)
    }

    @Test
    fun `a film lid is base 62 of the numeric id times ten`() {
        assertEquals("1skk", LetterboxdFilm("inception", 34722).lid)
        assertEquals("a", LetterboxdFilm("x", 1).lid)
        assertEquals("0", LetterboxdFilm("x", 0).lid)
    }

    @Test
    fun `no rating is left out of the payload`() = runTest {
        routes = { MockResponse().setBody("""{"logEntry":{"id":"abc"},"messages":[]}""") }

        client.saveDiaryEntry(mapOf("com.xk72.webparts.csrf" to "c"), LetterboxdFilm("inception", 1), "2026-10-09")

        assertTrue("rating" !in json(requests.single()))
    }

    @Test
    fun `an api error message is surfaced as a rejected entry`() = runTest {
        routes = {
            MockResponse().setBody(
                """{"messages":[{"type":"Error","code":"X","title":"Nope","text":"That film cannot be logged."}]}"""
            )
        }

        try {
            client.saveDiaryEntry(mapOf("com.xk72.webparts.csrf" to "c"), LetterboxdFilm("inception", 1), "2026-10-09")
            fail("expected exception")
        } catch (error: LetterboxdHttpException) {
            assertEquals(422, error.code)
            assertEquals("That film cannot be logged.", error.message)
        }
    }

    @Test
    fun `a 400 with a message keeps the message`() = runTest {
        routes = {
            MockResponse().setResponseCode(400)
                .setBody("""{"messages":[{"type":"Error","title":"Bad date"}]}""")
        }

        try {
            client.saveDiaryEntry(mapOf("com.xk72.webparts.csrf" to "c"), LetterboxdFilm("inception", 1), "bad")
            fail("expected exception")
        } catch (error: LetterboxdHttpException) {
            assertEquals(400, error.code)
            assertEquals("Bad date", error.message)
        }
    }

    @Test
    fun `rating posts half-star units to the film rate route and rotates csrf`() = runTest {
        routes = { r ->
            if (r.path == "/s/film:34722/rate/") {
                MockResponse().setBody("""{"result":true,"csrf":"csrf7"}""")
                    .addHeader("Set-Cookie", "com.xk72.webparts.csrf=csrf7; Path=/; HttpOnly")
            } else MockResponse().setResponseCode(404)
        }

        val cookies = client.rate(mapOf("com.xk72.webparts.csrf" to "csrf1"), LetterboxdFilm("inception", 34722), 3.5)

        val fields = form(requests.single())
        assertEquals("7", fields["rating"])
        assertEquals("csrf1", fields["__csrf"])
        assertEquals("csrf7", cookies["com.xk72.webparts.csrf"])
    }

    @Test
    fun `a null rating clears it`() = runTest {
        routes = { MockResponse().setBody("""{"result":true}""") }

        client.rate(mapOf("com.xk72.webparts.csrf" to "c"), LetterboxdFilm("inception", 1), null)

        assertEquals("0", form(requests.single())["rating"])
    }

    @Test
    fun `rating while signed out is a 401`() = runTest {
        routes = { MockResponse().setBody("""{"result":false,"messages":["You must be signed in to perform this action."]}""") }

        try {
            client.rate(mapOf("com.xk72.webparts.csrf" to "c"), LetterboxdFilm("inception", 1), 4.0)
            fail("expected exception")
        } catch (error: LetterboxdHttpException) {
            assertEquals(401, error.code)
        }
    }

    @Test
    fun `a missing csrf cookie is fetched first`() = runTest {
        routes = { r ->
            when (r.path) {
                "/film/inception/" -> seedCsrf("fresh")
                "/api/v0/production-log-entries" -> MockResponse().setBody("""{"logEntry":{"id":"abc"}}""")
                else -> MockResponse().setResponseCode(404)
            }
        }

        client.saveDiaryEntry(emptyMap(), LetterboxdFilm("inception", 1), "2026-10-09")

        assertEquals("fresh", requests.last().getHeader("X-CSRF-TOKEN"))
    }

    @Test
    fun `an unauthorized api answer is a 401 and a server error keeps its code`() = runTest {
        routes = { MockResponse().setResponseCode(401).setBody("{}") }
        try {
            client.saveDiaryEntry(mapOf("com.xk72.webparts.csrf" to "c"), LetterboxdFilm("inception", 1), "2026-10-09")
            fail("expected exception")
        } catch (error: LetterboxdHttpException) {
            assertEquals(401, error.code)
        }

        routes = { MockResponse().setResponseCode(502).setBody("bad gateway") }
        try {
            client.saveDiaryEntry(mapOf("com.xk72.webparts.csrf" to "c"), LetterboxdFilm("inception", 1), "2026-10-09")
            fail("expected exception")
        } catch (error: LetterboxdHttpException) {
            assertEquals(502, error.code)
        }
    }

    @Test
    fun `a diary response without an entry id still succeeds`() = runTest {
        routes = { MockResponse().setBody("""{"messages":[]}""") }

        val result = client.saveDiaryEntry(mapOf("com.xk72.webparts.csrf" to "c"), LetterboxdFilm("inception", 1), "2026-10-09")

        assertEquals(null, result.entryId)
    }

    @Test
    fun `a rewatch is flagged in the payload`() = runTest {
        routes = { MockResponse().setBody("""{"logEntry":{"id":"abc"}}""") }

        client.saveDiaryEntry(mapOf("com.xk72.webparts.csrf" to "c"), LetterboxdFilm("inception", 1), "2026-10-09", rewatch = true)

        assertEquals(
            "true",
            json(requests.single())["diaryDetails"]!!.jsonObject["rewatch"]!!.jsonPrimitive.content
        )
    }
}
