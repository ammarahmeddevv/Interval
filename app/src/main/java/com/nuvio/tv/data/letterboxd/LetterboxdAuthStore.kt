package com.nuvio.tv.data.letterboxd

import android.content.Context
import com.nuvio.tv.core.profile.ProtectedProfilePreferences
import com.nuvio.tv.core.tracking.sink.SinkSessionPersistence
import com.nuvio.tv.core.tracking.sink.SinkSessionStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A Letterboxd web session: the cookies, plus the sign-in kept (Keystore-encrypted, per profile)
 * so an expired session can be renewed silently instead of silently stopping the sync.
 */
@Serializable
data class LetterboxdSession(
    val username: String,
    val identifier: String,
    val password: String,
    val cookies: Map<String, String> = emptyMap(),
    /** film LID -> id of the latest diary entry this app created, so it can be removed and re-logs are flagged as rewatches. */
    val logEntries: Map<String, String> = emptyMap()
)

interface LetterboxdAuthPersistence : SinkSessionPersistence

@Singleton
class AndroidLetterboxdAuthPersistence @Inject constructor(
    @ApplicationContext context: Context
) : LetterboxdAuthPersistence {
    private val preferences = ProtectedProfilePreferences(context, "letterboxd_auth", "com.nuvio.tv.letterboxd.credentials.v1")

    override fun read(profileId: Int): String? = preferences.read(profileId)
    override fun write(profileId: Int, value: String?) = preferences.write(profileId, value)
    override fun clear() = preferences.clear()
}

class LetterboxdAuthStore(persistence: LetterboxdAuthPersistence) :
    SinkSessionStore<LetterboxdSession>(persistence, LetterboxdSession.serializer(), LetterboxdSession::username)
