package com.nuvio.tv.data.letterboxd

import com.nuvio.tv.core.tracking.TrackingProviderId
import com.nuvio.tv.core.tracking.sink.SinkAccountState
import com.nuvio.tv.core.tracking.sink.TrackingSinkAccount
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@Singleton
class LetterboxdAccount @Inject constructor(
    private val client: LetterboxdWebClient,
    private val auth: LetterboxdAuthStore,
    private val sync: LetterboxdSync
) : TrackingSinkAccount {
    override val providerId = TrackingProviderId.LETTERBOXD
    override val displayName = "Letterboxd"
    override val identifierLabel = "Username or email"
    override val summary = "Adds each film you finish to your Letterboxd diary."

    override val account: StateFlow<SinkAccountState> = auth.state
        .map { SinkAccountState(it.isAuthenticated, it.username) }
        .stateIn(
            CoroutineScope(SupervisorJob() + Dispatchers.IO),
            SharingStarted.Eagerly,
            auth.state.value.let { SinkAccountState(it.isAuthenticated, it.username) }
        )

    override val queue = sync.queue.state

    override suspend fun connect(identifier: String, password: String): String? = try {
        val login = client.login(identifier, password)
        auth.save(
            LetterboxdSession(
                username = login.username,
                identifier = identifier,
                password = password,
                cookies = login.cookies
            )
        )
        sync.queue.resume()
        sync.runner.kick()
        null
    } catch (error: LetterboxdHttpException) {
        when {
            error.code == 401 -> error.message?.takeIf { it.contains("Two-factor") } ?: "Incorrect username or password."
            error.code == 503 && error.message.orEmpty().contains("bot check") ->
                "Letterboxd blocked the sign-in with a bot check. Try again later."
            else -> "Letterboxd is unavailable right now (HTTP ${error.code}). Try again soon."
        }
    } catch (error: IOException) {
        "Could not reach Letterboxd. Check the TV's internet connection."
    }

    override suspend fun disconnect() {
        val profileId = auth.activeProfileId
        auth.clear(profileId)
        sync.queue.clearProfile(profileId)
    }

    override suspend fun retryNow() {
        sync.queue.resume()
        sync.runner.kick()
    }
}
