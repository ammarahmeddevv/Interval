package com.nuvio.tv.core.tracking.sink

import com.nuvio.tv.core.tracking.TrackingProviderId
import kotlinx.coroutines.flow.StateFlow

data class SinkAccountState(
    val isConnected: Boolean = false,
    val username: String? = null
)

/**
 * What the settings UI needs from a write-only tracking site (Letterboxd, Serializd): who is
 * connected, how the outbox is doing, and the connect / disconnect / retry actions.
 */
interface TrackingSinkAccount {
    val providerId: TrackingProviderId
    val displayName: String

    /** What the sign-in page should call the first field ("Email", "Username or email"). */
    val identifierLabel: String

    /** Short note shown when connecting, e.g. what is logged and what is stored. */
    val summary: String

    val account: StateFlow<SinkAccountState>
    val queue: StateFlow<SinkQueueState>

    /** Signs in and starts syncing. Returns null on success, otherwise a message for the user. */
    suspend fun connect(identifier: String, password: String): String?

    suspend fun disconnect()

    /** Retries everything waiting, e.g. after the user fixes their connection. */
    suspend fun retryNow()
}
