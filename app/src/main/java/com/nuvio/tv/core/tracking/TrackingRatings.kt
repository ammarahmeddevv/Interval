package com.nuvio.tv.core.tracking

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.core.tracking.sink.toSinkMedia
import com.nuvio.tv.data.local.LocalRatingsStore
import com.nuvio.tv.data.local.TraktSettingsDataStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

interface TrackingRatingProvider {
    val providerId: TrackingProviderId
    val changes: Flow<Any?>

    fun supports(media: TrackingMediaReference): Boolean

    fun rating(media: TrackingMediaReference): Double?

    suspend fun rate(profileId: Int, media: TrackingMediaReference, rating: Int?): TrackingMutationResult

    fun onEnabled() = Unit
}

data class TrackingRatingState(
    val provider: TrackingProviderId? = null,
    val rating: Double? = null,
    /** No tracking service rates this title, so the rating is kept for the profile on this TV. */
    val isLocal: Boolean = false
) {
    val isAvailable: Boolean
        get() = provider != null || isLocal
}

@Singleton
class TrackingRatings @Inject constructor(
    providers: Set<@JvmSuppressWildcards TrackingRatingProvider>,
    private val trackingProviders: TrackingProviderRegistry,
    private val settings: TraktSettingsDataStore,
    private val profiles: ProfileManager,
    private val local: LocalRatingsStore,
    // Lazy: the diary sync reaches the watch history, which reaches back into tracking.
    private val diary: dagger.Lazy<com.nuvio.tv.core.tracking.sink.DiaryService>
) {
    private val providersById = providers.associateBy(TrackingRatingProvider::providerId)
    private val recent = MutableStateFlow<Map<String, Double?>>(emptyMap())

    val source: StateFlow<TrackingProviderId?> = settings.ratingSource

    fun observe(media: TrackingMediaReference): Flow<TrackingRatingState> =
        combine(
            listOf(source, recent, local.ratings) +
                trackingProviders.providers().map(TrackingProvider::isAuthenticated) +
                providersById.values.map(TrackingRatingProvider::changes)
        ) { current(media) }.distinctUntilChanged()

    fun current(media: TrackingMediaReference): TrackingRatingState {
        val provider = provider(media)
            ?: return TrackingRatingState(rating = local.rating(media)?.toDouble(), isLocal = true)
        val key = media.ratingKey(provider.providerId)
        val stored = provider.rating(media)
        val overrides = recent.value
        val rating = if (key in overrides) {
            if (overrides[key] == stored) recent.update { it - key }
            overrides[key]
        } else {
            stored
        }
        return TrackingRatingState(provider.providerId, rating)
    }

    suspend fun rate(media: TrackingMediaReference, rating: Int?): Boolean = withContext(NonCancellable) {
        require(rating == null || rating in 1..MAX)
        val saved = saveRating(media, rating)
        // Also to Letterboxd (films) or Serializd (shows) when connected; they get stars out of five.
        if (saved && rating != null && !media.isWholeSeason) {
            runCatching { diary.get().rate(media.toSinkMedia(), rating / 2.0) }
        }
        saved
    }

    private suspend fun saveRating(media: TrackingMediaReference, rating: Int?): Boolean {
        val provider = provider(media) ?: return runCatching { local.rate(media, rating) }.isSuccess
        val saved = try {
            provider.rate(profiles.activeProfileId.value, media, rating).isComplete
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            false
        }
        if (saved) recent.update { it + (media.ratingKey(provider.providerId) to rating?.toDouble()) }
        return saved
    }

    suspend fun setSource(source: TrackingProviderId?) {
        settings.setRatingSource(source)
        withTimeoutOrNull(SOURCE_APPLY_TIMEOUT_MS) { this@TrackingRatings.source.first { it == source } }
        source?.let(providersById::get)?.onEnabled()
    }

    fun availableSources(connected: Set<TrackingProviderId>): List<TrackingProviderId> =
        providersById.keys.filter { it in connected }.sortedBy { it.ordinal }

    private fun provider(media: TrackingMediaReference): TrackingRatingProvider? {
        // No service takes a season's own rating, and a show-level call would overwrite the show's.
        if (media.isWholeSeason) return null
        val source = source.value ?: return null
        if (!trackingProviders.isAuthenticated(source)) return null
        return providersById[source]?.takeIf { it.supports(media) }
    }

    private fun TrackingMediaReference.ratingKey(provider: TrackingProviderId): String = buildString {
        append(profiles.activeProfileId.value)
        append(':')
        append(provider.storageId)
        append(':')
        append(stableKey)
        episode?.let {
            append(':')
            append(it.season ?: -1)
            append(':')
            append(it.number)
        }
    }

    companion object {
        const val MAX = 10
        private const val SOURCE_APPLY_TIMEOUT_MS = 2_000L
    }
}
