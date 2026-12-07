package com.nuvio.tv.data.serializd

import android.content.Context
import com.nuvio.tv.core.profile.ProtectedProfilePreferences
import com.nuvio.tv.core.tracking.sink.SinkSessionPersistence
import com.nuvio.tv.core.tracking.sink.SinkSessionState
import com.nuvio.tv.core.tracking.sink.SinkSessionStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Serializd has no OAuth, so the account email and password are kept (Keystore-encrypted, per
 * profile) only so a rejected token can be renewed silently instead of silently stopping the sync.
 */
@Serializable
data class SerializdSession(
    val username: String,
    val token: String,
    val email: String,
    val password: String
)

typealias SerializdAuthState = SinkSessionState

interface SerializdAuthPersistence : SinkSessionPersistence

@Singleton
class AndroidSerializdAuthPersistence @Inject constructor(
    @ApplicationContext context: Context
) : SerializdAuthPersistence {
    private val preferences = ProtectedProfilePreferences(context, "serializd_auth", "com.nuvio.tv.serializd.credentials.v1")

    override fun read(profileId: Int): String? = preferences.read(profileId)
    override fun write(profileId: Int, value: String?) = preferences.write(profileId, value)
    override fun clear() = preferences.clear()
}

class SerializdAuthStore(persistence: SerializdAuthPersistence) :
    SinkSessionStore<SerializdSession>(persistence, SerializdSession.serializer(), SerializdSession::username)
