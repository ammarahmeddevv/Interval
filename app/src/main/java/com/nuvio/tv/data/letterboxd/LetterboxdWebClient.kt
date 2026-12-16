package com.nuvio.tv.data.letterboxd

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException

/** A non-success answer from Letterboxd. [code] 401 means "not signed in"; 503 includes bot-check blocks. */
class LetterboxdHttpException(val code: Int, message: String) : IOException(message)

data class LetterboxdFilm(val slug: String, val filmId: Long) {
    /** The short id the site's API uses for a film: base-62 of the numeric id times ten (34722 -> "1skk"). */
    val lid: String get() = toBase62(filmId * 10)

    private fun toBase62(value: Long): String {
        if (value == 0L) return "0"
        var rest = value
        val out = StringBuilder()
        while (rest > 0) {
            out.append(BASE62[(rest % 62).toInt()])
            rest /= 62
        }
        return out.reverse().toString()
    }

    private companion object {
        const val BASE62 = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
    }
}

data class LetterboxdLogin(val username: String, val cookies: Map<String, String>)

/** Result of creating a diary entry: the refreshed cookies and the new log entry's id, if the site sent one. */
data class LetterboxdDiaryResult(val cookies: Map<String, String>, val entryId: String?)

/**
 * The only class that knows Letterboxd's website endpoints (it has no public API).
 * Sessions are plain cookie maps passed in and returned, so the client holds no per-user state.
 *
 * Verified against the live site: film lookup via /tmdb/{id}/ and /imdb/{id}/, the CSRF cookie,
 * POST /user/login.do and the field names of POST /s/save-diary-entry. If Letterboxd changes
 * any of it, fix it here and update the contract tests.
 */
class LetterboxdWebClient(
    private val http: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val userAgent: String
) {
    private val json = Json { ignoreUnknownKeys = true }

    /** Finds a film by TMDB id, then IMDb id. Null when Letterboxd has no such film. */
    suspend fun resolveFilm(tmdb: Long?, imdb: String?): LetterboxdFilm? {
        if (tmdb != null) lookup("tmdb/$tmdb/")?.let { return it }
        if (imdb != null && imdb.startsWith("tt")) lookup("imdb/$imdb/")?.let { return it }
        return null
    }

    suspend fun login(identifier: String, password: String): LetterboxdLogin {
        val cookies = mutableMapOf<String, String>()
        seedCsrf(cookies)
        val form = FormBody.Builder()
            .add("__csrf", cookies[CSRF_COOKIE].orEmpty())
            .add("username", identifier)
            .add("password", password)
            .add("remember", "true")
            .add("authenticationCode", "")
            .build()
        val body = send(post("user/login.do", form, cookies), cookies)
        if (body.string("result") != "success") {
            val message = body["messages"]?.toString().orEmpty()
            val twoFactor = message.contains("authentication code", ignoreCase = true)
            throw LetterboxdHttpException(
                401,
                if (twoFactor) "Two-factor sign-in is not supported yet." else "Letterboxd rejected the sign-in."
            )
        }
        val username = cookies[SIGNED_IN_COOKIE]?.takeIf { it.isNotBlank() } ?: identifier
        return LetterboxdLogin(username, cookies.toMap())
    }

    /**
     * Logs [film] as watched on [date] (yyyy-MM-dd) with an optional [rating] in stars (0.5..5).
     * Uses the same-origin JSON API the website's own diary form calls
     * (`POST /api/v0/production-log-entries`, session cookie + `X-CSRF-TOKEN`).
     * Returns the cookies to store (the CSRF token rotates).
     */
    suspend fun saveDiaryEntry(
        cookies: Map<String, String>,
        film: LetterboxdFilm,
        date: String,
        rating: Double? = null,
        rewatch: Boolean = false
    ): LetterboxdDiaryResult {
        val jar = cookies.toMutableMap()
        if (jar[CSRF_COOKIE].isNullOrEmpty()) seedCsrf(jar)
        val payload = buildJsonObject {
            put("productionId", film.lid)
            putJsonObject("diaryDetails") {
                put("diaryDate", date)
                put("rewatch", rewatch)
            }
            if (rating != null) put("rating", rating)
        }
        val builder = request("api/v0/production-log-entries", "film/${film.slug}/")
            .header("Accept", "application/json")
            .header("Origin", baseUrl.trimEnd('/'))
            .header("X-CSRF-TOKEN", jar[CSRF_COOKIE].orEmpty())
            .post(payload.toString().toRequestBody(JSON_UTF8))
        cookieHeader(jar)?.let { builder.header("Cookie", it) }
        val body = send(builder.build(), jar)
        apiErrorMessage(body)?.let { throw LetterboxdHttpException(422, it) }
        val entryId = (body["logEntry"] as? JsonObject)?.get("id")?.jsonPrimitive?.content
        return LetterboxdDiaryResult(jar.toMap(), entryId)
    }

    /**
     * Sets the star rating of [film] (0.5..5, half-star steps); null or 0 clears it.
     * Verified live: `POST /s/film:{id}/rate/` with `rating` 0..10 answers `{"result": true}`.
     * Returns the cookies to store (the CSRF token rotates).
     */
    suspend fun rate(cookies: Map<String, String>, film: LetterboxdFilm, rating: Double?): Map<String, String> {
        val jar = cookies.toMutableMap()
        if (jar[CSRF_COOKIE].isNullOrEmpty()) seedCsrf(jar)
        val form = FormBody.Builder()
            .add("__csrf", jar[CSRF_COOKIE].orEmpty())
            .add("rating", rating?.let { (it * 2).toInt().coerceIn(0, 10).toString() } ?: "0")
            .build()
        val body = send(post("s/film:${film.filmId}/rate/", form, jar, referer = "film/${film.slug}/"), jar)
        val result = body["result"]?.jsonPrimitive?.content
        if (result != null && result != "true" && result != "success") {
            throw LetterboxdHttpException(
                if (looksSignedOut(body)) 401 else 422,
                body["messages"]?.toString() ?: "Letterboxd did not accept the rating."
            )
        }
        return jar.toMap()
    }

    /**
     * Ids of the films in [username]'s diary on [date] (yyyy-MM-dd), read from the public day page
     * `/{username}/diary/films/for/yyyy/MM/dd/`, whose rows carry `data-production-uid="film:{id}"`.
     */
    suspend fun diaryFilmIdsOn(cookies: Map<String, String>, username: String, date: String): Set<Long> =
        withContext(Dispatchers.IO) {
            val builder = request("$username/diary/films/for/${date.replace('-', '/')}/")
            cookieHeader(cookies)?.let { builder.header("Cookie", it) }
            http.newCall(builder.get().build()).execute().use { response ->
                failOnBlock(response)
                if (response.code == 404) return@use emptySet()
                if (!response.isSuccessful) throw LetterboxdHttpException(response.code, "Letterboxd returned HTTP ${response.code}")
                DIARY_ROW_FILM.findAll(response.body?.string().orEmpty()).mapNotNull { it.groupValues[1].toLongOrNull() }.toSet()
            }
        }

    /**
     * Sets the star rating (0.5..5) of a diary entry this app created, by its API id.
     * Same call as the website's own entry editor: `PATCH /api/v0/production-log-entry/{id}`.
     * Returns the cookies to store.
     */
    suspend fun rateDiaryEntry(cookies: Map<String, String>, entryId: String, rating: Double): Map<String, String> {
        val jar = cookies.toMutableMap()
        if (jar[CSRF_COOKIE].isNullOrEmpty()) seedCsrf(jar)
        val builder = request("api/v0/production-log-entry/$entryId")
            .header("Accept", "application/json")
            .header("Origin", baseUrl.trimEnd('/'))
            .header("X-CSRF-TOKEN", jar[CSRF_COOKIE].orEmpty())
            .patch(buildJsonObject { put("rating", rating) }.toString().toRequestBody(JSON_UTF8))
        cookieHeader(jar)?.let { builder.header("Cookie", it) }
        val body = send(builder.build(), jar)
        apiErrorMessage(body)?.let { throw LetterboxdHttpException(422, it) }
        return jar.toMap()
    }

    private suspend fun lookup(path: String): LetterboxdFilm? = withContext(Dispatchers.IO) {
        http.newCall(request(path).get().build()).execute().use { response ->
            failOnBlock(response)
            if (response.code == 404) return@use null
            if (!response.isSuccessful) throw LetterboxdHttpException(response.code, "Letterboxd returned HTTP ${response.code}")
            val html = response.body?.string().orEmpty()
            val segments = response.request.url.pathSegments
            val slug = if (segments.firstOrNull() == "film") segments.getOrNull(1) else null
            val id = FILM_UID.find(html)?.groupValues?.get(1)?.toLongOrNull()
            if (slug.isNullOrBlank() || id == null) null else LetterboxdFilm(slug, id)
        }
    }

    /** Any cheap film page sets the CSRF cookie that every form post must echo back. */
    private suspend fun seedCsrf(jar: MutableMap<String, String>) = withContext(Dispatchers.IO) {
        val builder = request(CSRF_SEED_PATH)
        cookieHeader(jar)?.let { builder.header("Cookie", it) }
        http.newCall(builder.get().build()).execute().use { response ->
            failOnBlock(response)
            merge(jar, response)
            if (!response.isSuccessful) throw LetterboxdHttpException(response.code, "Letterboxd returned HTTP ${response.code}")
        }
        if (jar[CSRF_COOKIE].isNullOrEmpty()) throw LetterboxdHttpException(503, "Letterboxd did not provide a security token.")
    }

    private fun request(path: String, referer: String? = null): Request.Builder = Request.Builder()
        .url(baseUrl.trimEnd('/') + "/" + path.trimStart('/'))
        .header("User-Agent", userAgent)
        .header("Accept-Language", "en")
        .apply { if (referer != null) header("Referer", baseUrl.trimEnd('/') + "/" + referer) }

    private fun post(path: String, form: FormBody, jar: Map<String, String>, referer: String? = null): Request {
        val builder = request(path, referer ?: "")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", baseUrl.trimEnd('/'))
            .post(form)
        cookieHeader(jar)?.let { builder.header("Cookie", it) }
        return builder.build()
    }

    private suspend fun send(request: Request, jar: MutableMap<String, String>): JsonObject = withContext(Dispatchers.IO) {
        http.newCall(request).execute().use { response ->
            failOnBlock(response)
            merge(jar, response)
            val text = response.body?.string().orEmpty()
            if (response.code == 401 || response.code == 403) {
                throw LetterboxdHttpException(401, "Letterboxd says you are signed out.")
            }
            val parsed = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            if (!response.isSuccessful) {
                throw LetterboxdHttpException(response.code, parsed?.let(::apiErrorMessage) ?: "Letterboxd returned HTTP ${response.code}")
            }
            parsed ?: JsonObject(emptyMap())
        }
    }

    /** Cloudflare's bot check answers with a challenge page instead of the real response. */
    private fun failOnBlock(response: Response) {
        if (response.header("cf-mitigated").equals("challenge", ignoreCase = true)) {
            throw LetterboxdHttpException(503, "Letterboxd blocked this request with a bot check.")
        }
    }

    private fun merge(jar: MutableMap<String, String>, response: Response) {
        val now = System.currentTimeMillis()
        Cookie.parseAll(response.request.url, response.headers).forEach { cookie ->
            if (cookie.value.isEmpty() || cookie.expiresAt < now) jar.remove(cookie.name) else jar[cookie.name] = cookie.value
        }
    }

    private fun cookieHeader(jar: Map<String, String>): String? =
        jar.takeIf { it.isNotEmpty() }?.entries?.joinToString("; ") { "${it.key}=${it.value}" }

    /** The first error in an API response's `messages` list, or null when there is none. */
    private fun apiErrorMessage(body: JsonObject): String? {
        val messages = body["messages"] as? JsonArray ?: return null
        return messages.firstNotNullOfOrNull { entry ->
            val item = runCatching { entry.jsonObject }.getOrNull() ?: return@firstNotNullOfOrNull null
            if (item["type"]?.jsonPrimitive?.content != "Error") null
            else item["text"]?.jsonPrimitive?.content ?: item["title"]?.jsonPrimitive?.content ?: "Letterboxd rejected the request."
        }
    }

    /** Live wording: "You must be signed in to perform this action." */
    private fun looksSignedOut(body: JsonObject): Boolean =
        SIGNED_OUT.containsMatchIn(body["messages"]?.toString().orEmpty())

    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.content

    companion object {
        const val DEFAULT_BASE_URL = "https://letterboxd.com"
        const val CSRF_COOKIE = "com.xk72.webparts.csrf"
        const val SIGNED_IN_COOKIE = "letterboxd.signed.in.as"
        private const val CSRF_SEED_PATH = "film/inception/"
        private val JSON_UTF8 = "application/json; charset=UTF-8".toMediaType()
        private val FILM_UID = Regex("""data-production-uid="film:(\d+)"""")
        private val DIARY_ROW_FILM = Regex("""<tr class="diary-entry-row[^>]*?data-production-uid="film:(\d+)"""")
        private val SIGNED_OUT = Regex("""(sign(ed)?[ -]?in|log(ged)?[ -]?in)""", RegexOption.IGNORE_CASE)
    }
}
