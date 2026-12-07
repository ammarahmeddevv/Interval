package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tracking.TrackingMediaReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/** One rating kept on this TV for a profile: [value] is 1..10, i.e. half-stars. */
data class LocalRating(
    val value: Int,
    val ratedAt: Long,
    val title: String? = null,
    val kind: String? = null,
    val posterUrl: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val contentId: String? = null,
    val contentType: String? = null
)

/**
 * Spec 4.10's ratings, kept per profile on the TV. Used when no tracking service is chosen as the
 * rating source, so rating a title never needs an account.
 */
@Singleton
class LocalRatingsStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()
    private val ratingsKey = stringPreferencesKey("ratings")
    private val mapType = object : TypeToken<Map<String, LocalRating>>() {}.type

    val ratings: StateFlow<Map<String, LocalRating>> = profileManager.activeProfileId.flatMapLatest { profileId ->
        factory.get(profileId, FEATURE).data.map { prefs -> decode(prefs[ratingsKey]) }
    }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

    fun rating(media: TrackingMediaReference): Int? = ratings.value[localRatingKey(media)]?.value

    /** Saves [value] (1..10) for [media], or removes its rating when [value] is null. */
    suspend fun rate(media: TrackingMediaReference, value: Int?, now: Long = System.currentTimeMillis()) {
        require(value == null || value in 1..10)
        val key = localRatingKey(media)
        factory.get(profileManager.activeProfileId.value, FEATURE).edit { prefs ->
            val current = decode(prefs[ratingsKey])
            val updated = if (value == null) current - key else current + (key to LocalRating(
                value = value,
                ratedAt = now,
                title = media.title,
                kind = media.kind.name.lowercase(),
                posterUrl = media.posterUrl,
                season = media.episode?.season,
                episode = media.episode?.number,
                contentId = media.catalog?.contentId,
                contentType = media.catalog?.contentType
            ))
            if (updated.isEmpty()) prefs.remove(ratingsKey) else prefs[ratingsKey] = gson.toJson(updated)
        }
    }

    private fun decode(json: String?): Map<String, LocalRating> =
        json?.let { runCatching { gson.fromJson<Map<String, LocalRating>>(it, mapType) }.getOrNull() }.orEmpty()

    private companion object {
        const val FEATURE = "journal_ratings"
    }
}

/** A title's key, plus season and episode for an episode, so a show and its episodes rate apart. */
internal fun localRatingKey(media: TrackingMediaReference): String = buildString {
    append(media.stableKey)
    media.episode?.let {
        append(':')
        append(it.season ?: -1)
        append(':')
        append(it.number)
    }
}
