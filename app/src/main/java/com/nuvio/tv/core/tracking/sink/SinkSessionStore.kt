package com.nuvio.tv.core.tracking.sink

import com.nuvio.tv.core.profile.ProfileScopedCredentialStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json

interface SinkSessionPersistence {
    fun read(profileId: Int): String?
    fun write(profileId: Int, value: String?)
    fun clear()
}

data class SinkSessionState(
    val profileId: Int = 0,
    val isAuthenticated: Boolean = false,
    val username: String? = null
)

/** Per-profile, encrypted-at-rest login session for a tracking site, observable for the active profile. */
open class SinkSessionStore<T : Any>(
    private val persistence: SinkSessionPersistence,
    private val serializer: KSerializer<T>,
    private val usernameOf: (T) -> String
) : ProfileScopedCredentialStore {
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()
    private var activeProfile = 0
    private val _state = MutableStateFlow(SinkSessionState())
    val state: StateFlow<SinkSessionState> = _state

    val activeProfileId: Int get() = synchronized(lock) { activeProfile }

    fun selectProfile(profileId: Int) = synchronized(lock) {
        activeProfile = profileId
        publish()
    }

    /** The stored session of [profileId] (default: the active profile), or null. */
    fun session(profileId: Int = activeProfileId): T? = synchronized(lock) {
        val raw = runCatching { persistence.read(profileId) }.getOrNull() ?: return@synchronized null
        runCatching { json.decodeFromString(serializer, raw) }.getOrNull()
    }

    fun save(session: T, profileId: Int = activeProfileId) = synchronized(lock) {
        persistence.write(profileId, json.encodeToString(serializer, session))
        publish()
    }

    fun clear(profileId: Int = activeProfileId) = synchronized(lock) {
        persistence.write(profileId, null)
        publish()
    }

    override fun removeProfile(profileId: Int) = clear(profileId)

    override fun clearAllProfiles() = synchronized(lock) {
        persistence.clear()
        publish()
    }

    private fun publish() {
        val current = session(activeProfile)
        _state.value = SinkSessionState(
            profileId = activeProfile,
            isAuthenticated = current != null,
            username = current?.let(usernameOf)
        )
    }
}
