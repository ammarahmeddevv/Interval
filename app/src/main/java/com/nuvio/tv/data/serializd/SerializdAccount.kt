package com.nuvio.tv.data.serializd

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
class SerializdAccount @Inject constructor(
    private val client: SerializdWebClient,
    private val auth: SerializdAuthStore,
    private val sync: SerializdSync
) : TrackingSinkAccount {
    override val providerId = TrackingProviderId.SERIALIZD
    override val displayName = "Serializd"
    override val identifierLabel = "Email"
    override val summary = "Logs each episode you finish to your Serializd diary."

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
            SerializdSession(
                username = login.username.ifBlank { identifier },
                token = login.token,
                email = identifier,
                password = password
            )
        )
        sync.queue.resume()
        sync.runner.kick()
        null
    } catch (error: SerializdHttpException) {
        if (error.code in 400..403) "Incorrect email or password." else "Serializd is unavailable right now (HTTP ${error.code}). Try again soon."
    } catch (error: IOException) {
        "Could not reach Serializd. Check the TV's internet connection."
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
