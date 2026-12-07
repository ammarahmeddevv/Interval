package com.nuvio.tv.data.letterboxd

import com.nuvio.tv.core.tracking.sink.SinkJob
import com.nuvio.tv.core.tracking.sink.SinkOperation
import com.nuvio.tv.core.tracking.sink.SinkResult
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

/** Turns one queued write into Letterboxd requests and classifies how it went. Films only. */
class LetterboxdSink(
    private val client: LetterboxdWebClient,
    private val auth: LetterboxdAuthStore,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() }
) {
    private val films = ConcurrentHashMap<String, LetterboxdFilm>()

    suspend fun handle(job: SinkJob): SinkResult {
        val media = job.media
        if (!media.isMovie) return SinkResult.Drop("Letterboxd only tracks films")
        if (job.operation == SinkOperation.RATE && job.rating == null) return SinkResult.Drop("No rating to send")
        // Letterboxd's web API cannot delete diary entries, so Nuvio leaves the diary alone when a film is un-marked.
        if (job.operation == SinkOperation.UNMARK_WATCHED) return SinkResult.Success
        val session = auth.session(job.profileId) ?: return SinkResult.AuthRequired("Letterboxd is not connected")

        return try {
            val film = findFilm(media.tmdb, media.imdb, media.stableKey)
                ?: return SinkResult.Drop("No Letterboxd match for ${media.title.orEmpty()}")

            withSession(job.profileId, session) { current ->
                when (job.operation) {
                    SinkOperation.MARK_WATCHED -> log(current, film, job)
                    SinkOperation.RATE -> current.copy(cookies = client.rate(current.cookies, film, job.rating))
                    SinkOperation.UNMARK_WATCHED -> current // unreachable, handled above
                }
            }
            SinkResult.Success
        } catch (error: LetterboxdHttpException) {
            classify(error)
        } catch (error: IOException) {
            SinkResult.Retry(error.message ?: "Network error")
        }
    }

    private suspend fun log(current: LetterboxdSession, film: LetterboxdFilm, job: SinkJob): LetterboxdSession {
        val date = Instant.ofEpochMilli(job.watchedAtEpochMs ?: job.enqueuedAtEpochMs)
            .atZone(zone()).toLocalDate().toString()
        // Logged before from this app: this one is a rewatch.
        val result = client.saveDiaryEntry(current.cookies, film, date, rating = job.rating, rewatch = film.lid in current.logEntries)
        val entries = result.entryId?.let { current.logEntries + (film.lid to it) } ?: current.logEntries
        return current.copy(cookies = result.cookies, logEntries = entries)
    }

    private suspend fun findFilm(tmdb: Long?, imdb: String?, key: String): LetterboxdFilm? {
        films[key]?.let { return it }
        val film = client.resolveFilm(tmdb, imdb) ?: return null
        films[key] = film
        return film
    }

    /** Runs [block] on the stored session and saves the result; renews the sign-in once if Letterboxd rejects it. */
    private suspend fun withSession(
        profileId: Int,
        session: LetterboxdSession,
        block: suspend (LetterboxdSession) -> LetterboxdSession
    ) {
        val updated = try {
            block(session)
        } catch (error: LetterboxdHttpException) {
            if (error.code != 401) throw error
            // A rejected login is code 401 (reconnect needed); an outage keeps its own code and is retried.
            val login = client.login(session.identifier, session.password)
            try {
                block(session.copy(username = login.username, cookies = login.cookies))
            } catch (again: LetterboxdHttpException) {
                // Signed in fine but still refused: the route rejects us, which is not a reason to ask for a reconnect.
                if (again.code != 401) throw again
                throw LetterboxdHttpException(403, "Letterboxd refused the request even after signing in again.")
            }
        }
        auth.save(updated, profileId)
    }

    private fun classify(error: LetterboxdHttpException): SinkResult = when (error.code) {
        401 -> SinkResult.AuthRequired(error.message.orEmpty())
        408, 425, 429 -> SinkResult.Retry(error.message.orEmpty())
        in 500..599 -> SinkResult.Retry(error.message.orEmpty())
        else -> SinkResult.Drop(error.message.orEmpty())
    }
}
