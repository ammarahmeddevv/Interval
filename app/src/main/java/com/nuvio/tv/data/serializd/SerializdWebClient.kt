package com.nuvio.tv.data.serializd

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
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

    suspend fun unlogEpisode(token: String, showId: Long, seasonId: Long, episode: Int) {
        post("episode_log/remove", episodeBody(showId, seasonId, episode, includeNextFlag = false), token)
    }

    /**
     * Rates a season. Serializd stores ratings as reviews on 0..10 (the site shows half-stars),
     * so [stars] (0.5..5.0) maps to `stars * 2`. A rating-only review has no text and is not a log.
     */
    suspend fun rateSeason(token: String, showId: Long, seasonId: Long, stars: Double) {
        val body = buildJsonObject {
            put("show_id", showId)
            put("season_id", seasonId)
            put("review_text", "")
            put("rating", Math.round(stars * 2).toInt().coerceIn(0, 10))
            put("contains_spoiler", false)
            put("is_log", false)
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

    private fun request(path: String, token: String? = null): Request.Builder = Request.Builder()
        .url(baseUrl.trimEnd('/') + "/" + path)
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
