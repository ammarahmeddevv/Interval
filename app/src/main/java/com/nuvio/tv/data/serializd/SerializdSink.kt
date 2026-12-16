package com.nuvio.tv.data.serializd

import com.nuvio.tv.core.tracking.WHOLE_SEASON_EPISODE
import com.nuvio.tv.core.tracking.sink.SinkJob
import com.nuvio.tv.core.tracking.sink.SinkOperation
import com.nuvio.tv.core.tracking.sink.SinkResult
import com.nuvio.tv.core.tracking.sink.TmdbIdResolver
import java.io.IOException
import java.time.Instant
import java.time.ZoneOffset

/** Turns one queued write into Serializd calls and classifies how it went. */
class SerializdSink(
    private val client: SerializdWebClient,
    private val auth: SerializdAuthStore,
    private val tmdb: TmdbIdResolver
) {
    suspend fun handle(job: SinkJob): SinkResult {
        val media = job.media
        val season = media.season
        val episode = media.episode
        if (media.isMovie || episode == null) return SinkResult.Drop("Serializd only tracks TV episodes")
        if (season == null || season <= 0) return SinkResult.Drop("Season $season of ${media.title.orEmpty()} is not tracked")
        if (job.operation == SinkOperation.RATE && job.rating == null) return SinkResult.Drop("No rating to send")

        val session = auth.session(job.profileId) ?: return SinkResult.AuthRequired("Serializd is not connected")

        return try {
            val showId = tmdb.resolve(media)
                ?: return SinkResult.Drop("No TMDB match for ${media.title.orEmpty()}")
            val seasonId = client.seasonId(showId, season)
                ?: return SinkResult.Drop("Serializd has no season $season for ${media.title.orEmpty()}")

            withSession(job.profileId, session) { token ->
                when (job.operation) {
                    SinkOperation.MARK_WATCHED -> {
                        // The log moves progress; the dated review is what shows in the Serializd diary.
                        client.logEpisode(token, showId, seasonId, episode)
                        val watchedAt = Instant.ofEpochMilli(job.watchedAtEpochMs ?: job.enqueuedAtEpochMs)
                        // Already in the diary that day (logged live, by hand, or by an earlier history send): don't add it twice.
                        val loggedDays = client.diaryDaysFor(token, showId, season, episode)
                        if (watchedAt.atZone(ZoneOffset.UTC).toLocalDate() !in loggedDays) {
                            client.review(token, showId, seasonId, episode, job.rating, isLog = true, backdate = watchedAt.toString())
                        }
                        // Logging an episode doesn't set the show's status. Best effort: a failure here must not
                        // fail the job, or its retry would add the diary entry above a second time.
                        try { client.markCurrentlyWatching(token, showId) } catch (_: IOException) { }
                    }
                    SinkOperation.UNMARK_WATCHED -> client.unlogEpisode(token, showId, seasonId, episode)
                    // Episode 0 is the whole season's own rating.
                    SinkOperation.RATE -> client.review(
                        token, showId, seasonId, episode.takeIf { it != WHOLE_SEASON_EPISODE }, job.rating, isLog = false
                    )
                }
            }
            SinkResult.Success
        } catch (error: SerializdHttpException) {
            classify(error)
        } catch (error: IOException) {
            SinkResult.Retry(error.message ?: "Network error")
        }
    }

    /** Runs [block] with the token; if Serializd rejects it, signs in again once and retries. */
    private suspend fun withSession(profileId: Int, session: SerializdSession, block: suspend (String) -> Unit) {
        try {
            block(session.token)
        } catch (error: SerializdHttpException) {
            if (error.code != 401 && error.code != 403) throw error
            val login = try {
                client.login(session.email, session.password)
            } catch (loginError: SerializdHttpException) {
                // Only a real credential rejection should trip the reconnect breaker; an outage should retry.
                if (loginError.code in CREDENTIAL_REJECTED) {
                    throw SerializdHttpException(401, "Serializd rejected the saved login: ${loginError.message}")
                }
                throw loginError
            }
            auth.save(session.copy(token = login.token, username = login.username.ifBlank { session.username }), profileId)
            block(login.token)
        }
    }

    private fun classify(error: SerializdHttpException): SinkResult = when (error.code) {
        401, 403 -> SinkResult.AuthRequired(error.message.orEmpty())
        408, 425, 429 -> SinkResult.Retry(error.message.orEmpty())
        in 500..599 -> SinkResult.Retry(error.message.orEmpty())
        else -> SinkResult.Drop(error.message.orEmpty())
    }

    private companion object {
        val CREDENTIAL_REJECTED = setOf(400, 401, 403)
    }
}
