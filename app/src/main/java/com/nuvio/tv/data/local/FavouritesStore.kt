package com.nuvio.tv.data.local

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.nuvio.tv.core.profile.ProfileManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

data class Favourite(
    val contentId: String,
    val contentType: String,
    val title: String,
    val poster: String? = null,
    val year: String? = null,
    val isShow: Boolean = false
)

enum class FavouriteToggle { ADDED, REMOVED, FULL }

/** Spec 4.10's favourites: up to [FAVOURITES_PER_KIND] films and as many shows, per profile. */
@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class FavouritesStore @Inject constructor(
    private val factory: ProfileDataStoreFactory,
    private val profileManager: ProfileManager
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val gson = Gson()
    private val key = stringPreferencesKey("favourites")
    private val listType = object : TypeToken<List<Favourite>>() {}.type

    val favourites: StateFlow<List<Favourite>> = profileManager.activeProfileId.flatMapLatest { profileId ->
        factory.get(profileId, FEATURE).data.map { prefs -> decode(prefs[key]) }
    }.stateIn(scope, SharingStarted.Eagerly, emptyList())

    suspend fun toggle(favourite: Favourite): FavouriteToggle {
        var result = FavouriteToggle.FULL
        factory.get(profileManager.activeProfileId.value, FEATURE).edit { prefs ->
            val (updated, outcome) = toggleFavourite(decode(prefs[key]), favourite)
            result = outcome
            prefs[key] = gson.toJson(updated)
        }
        return result
    }

    private fun decode(json: String?): List<Favourite> =
        json?.let { runCatching { gson.fromJson<List<Favourite>>(it, listType) }.getOrNull() }.orEmpty()

    private companion object {
        const val FEATURE = "journal_favourites"
    }
}

const val FAVOURITES_PER_KIND = 4

/** Removes [favourite] if present, else adds it unless its kind already has [FAVOURITES_PER_KIND]. */
internal fun toggleFavourite(current: List<Favourite>, favourite: Favourite): Pair<List<Favourite>, FavouriteToggle> = when {
    current.any { it.contentId == favourite.contentId } ->
        current.filterNot { it.contentId == favourite.contentId } to FavouriteToggle.REMOVED
    current.count { it.isShow == favourite.isShow } >= FAVOURITES_PER_KIND -> current to FavouriteToggle.FULL
    else -> current + favourite to FavouriteToggle.ADDED
}
