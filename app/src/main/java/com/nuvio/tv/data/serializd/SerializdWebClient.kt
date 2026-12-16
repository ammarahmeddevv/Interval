package com.nuvio.tv.data.serializd

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.ConcurrentHashMap

/** A non-2xx answer from Serializd. [code] drives retry vs. drop vs. re-login decisions. */
class SerializdHttpException(val code: Int, message: String) : IOException(message)

data class SerializdLogin(val username: String, val token: String)

/**
 * The only class that knows Serializd's unofficial JSON API (the same one its website uses).
 * Endpoint shapes come from the community client `serializd-py` and were verified against the
 * live service; if Serializd changes them, fix it here and update the contract tests.
 */
class SerializdWebClient(
    private val http: OkHttpClient,
    private val baseUrl: String = DEFAULT_BASE_URL,
    private val userAgent: String
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val seasonIds = ConcurrentHashMap<Pair<Long, Int>, Long>()

    suspend fun login(email: String, password: String): SerializdLogin {
        val body = buildJsonObject {
            put("email", email)
            put("password", password)
        }
        val response = post("login", body, token = null)
        val token = response.string("token") ?: throw SerializdHttpException(502, "Login response had no token")
        return SerializdLogin(username = response.string("username").orEmpty(), token = token)
    }

    suspend fun isTokenValid(token: String): Boolean {
        val body = buildJsonObject { put("token", token) }
        return post("validateauthtoken", body, token = null).boolean("isValid") == true
    }

    /** Serializd's id for a TMDB season, or null when it has no such season. */
    suspend fun seasonId(showId: Long, season: Int): Long? {
        seasonIds[showId to season]?.let { return it }
        val id = get("show/$showId/season/$season").long("seasonId") ?: return null
        seasonIds[showId to season] = id
        return id
    }

    suspend fun logEpisode(token: String, showId: Long, seasonId: Long, episode: Int) {
        post("episode_log/add", episodeBody(showId, seasonId, episode, includeNextFlag = true), token)
    }

    /** Puts the show under "Currently watching", as the site's own button does (`POST currently_watching {show_id}`). */
    suspend fun markCurrentlyWatching(token: String, showId: Long) {
        post("currently_watching", buildJsonObject { put("show_id", showId) }, token)
    }

    /**
     * Days (UTC) the signed-in user already has a diary entry for this episode, from the mobile page the
     * apps use: `mobile/page/show/{show}/season/{n}/episode_part_2/{ep}` -> `episodeReviewsForLoggedInUser`.
     */
    suspend fun diaryDaysFor(token: String, showId: Long, season: Int, episode: Int): Set<LocalDate> {
        val page = execute(
            request("show/$showId/season/$season/episode_part_2/$episode", token, mobileRoot).get().build()
        )
        val entries = page["episodeReviewsForLoggedInUser"] as? JsonArray ?: return emptySet()
        return entries.mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            if (entry.boolean("isLog") != true || entry.long("episodeNumber") != episode.toLong()) return@mapNotNull null
            (entry.string("backdate") ?: entry.string("dateAdded"))
                ?.let { runCatching { Instant.parse(it).atZone(ZoneOffset.UTC).toLocalDate() }.getOrNull() }
        }.toSet()
    }

    suspend fun unlogEpisode(token: String, showId: Long, seasonId: Long, episode: Int) {
        post("episode_log/remove", episodeBody(showId, seasonId, episode, includeNextFlag = false), token)
    }

    /**
     * Adds a review of a season, or of one [episode] in it. Serializd keeps ratings on 0..10 (the site
     * shows half-stars), so [stars] (0.5..5.0) maps to `stars * 2`, and 0 means unrated. With [isLog] it is
     * a dated diary entry ([backdate], ISO-8601); without, it only sets the rating.
     * Body shape matches serializd.com's own calls, as used by the shinobu and startrack clients.
     */
    suspend fun review(
        token: String,
        showId: Long,
        seasonId: Long,
        episode: Int?,
        stars: Double?,
        isLog: Boolean,
        backdate: String? = null
    ) {
        val body = buildJsonObject {
            put("show_id", showId)
            put("season_id", seasonId)
            if (episode != null) put("episode_number", episode)
            put("review_text", "")
            // Required even when unrated: Serializd answers 500 without it.
            put("rating", stars?.let { Math.round(it * 2).toInt().coerceIn(0, 10) } ?: 0)
            put("contains_spoiler", false)
            put("is_log", isLog)
            if (backdate != null) put("backdate", backdate)
            put("is_rewatch", false)
            put("allows_comments", true)
            put("like", false)
            putJsonArray("tags") { }
        }
        post("show/reviews/add", body, token)
    }

    private fun episodeBody(showId: Long, seasonId: Long, episode: Int, includeNextFlag: Boolean) = buildJsonObject {
        putJsonArray("episode_numbers") { add(JsonPrimitive(episode)) }
        put("season_id", seasonId)
        put("show_id", showId)
        if (includeNextFlag) put("should_get_next_episode", false)
    }

    private suspend fun get(path: String): JsonObject =
        execute(request(path).get().build())

    private suspend fun post(path: String, body: JsonObject, token: String?): JsonObject =
        execute(
            request(path, token)
                .post(body.toString().toRequestBody(JSON))
                .build()
        )

    /** The mobile page routes live beside `/api` on the same host. */
    private val mobileRoot = baseUrl.trimEnd('/').removeSuffix("/api") + "/mobile/page"

    private fun request(path: String, token: String? = null, root: String = baseUrl): Request.Builder = Request.Builder()
        .url(root.trimEnd('/') + "/" + path)
        .header("User-Agent", userAgent)
        .header("Origin", ORIGIN)
        .header("Referer", ORIGIN)
        .header("X-Requested-With", APP_ID)
        .apply { if (token != null) header("Authorization", "Bearer $token") }

    private suspend fun execute(request: Request): JsonObject = withContext(Dispatchers.IO) {
        http.newCall(request).execute().use { response ->
            val text = response.body?.string().orEmpty()
            val parsed = runCatching { json.parseToJsonElement(text).jsonObject }.getOrNull()
            if (!response.isSuccessful) {
                throw SerializdHttpException(
                    response.code,
                    parsed?.string("message") ?: "Serializd returned HTTP ${response.code}"
                )
            }
            parsed ?: JsonObject(emptyMap())
        }
    }

    private fun JsonObject.string(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.boolean(key: String): Boolean? = this[key]?.jsonPrimitive?.booleanOrNull
    private fun JsonObject.long(key: String): Long? = this[key]?.jsonPrimitive?.longOrNull

    companion object {
        /** The API host. The www.serializd.com website itself sits behind a bot challenge. */
        const val DEFAULT_BASE_URL = "https://serializd.onrender.com/api"
        private const val ORIGIN = "https://www.serializd.com"
        private const val APP_ID = "serializd_vercel"
        private val JSON = "application/json".toMediaType()
    }
}
