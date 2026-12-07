package com.nuvio.tv.core.tracking

import com.nuvio.tv.core.profile.ProfileManager
import com.nuvio.tv.data.local.LocalRatingsStore
import com.nuvio.tv.data.local.TraktSettingsDataStore
import com.nuvio.tv.data.local.localRatingKey
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingRatingsLocalFallbackTest {
    private val film = TrackingMediaReference(kind = TrackingMediaKind.MOVIE, title = "Past Lives", ids = TrackingExternalIds(imdb = "tt13238346"))

    private fun ratings(local: LocalRatingsStore) = TrackingRatings(
        providers = emptySet(),
        trackingProviders = TrackingProviderRegistry(emptyList()),
        settings = mockk<TraktSettingsDataStore> { every { ratingSource } returns MutableStateFlow(null) },
        profiles = mockk<ProfileManager> { every { activeProfileId } returns MutableStateFlow(1) },
        local = local,
        diary = { mockk(relaxed = true) }
    )

    @Test
    fun `with no rating source the rating is kept on the TV`() = runTest {
        val local = mockk<LocalRatingsStore>(relaxed = true) {
            every { rating(film) } returns 9
            every { ratings } returns MutableStateFlow(emptyMap())
        }
        coEvery { local.rate(any(), any(), any()) } returns Unit
        val subject = ratings(local)

        val state = subject.current(film)
        assertTrue(state.isAvailable && state.isLocal)
        assertEquals(9.0, state.rating!!, 0.0)

        assertTrue(subject.rate(film, 7))
        coVerify { local.rate(film, 7, any()) }
    }

    @Test
    fun `an episode rates apart from its show`() {
        val episode = film.copy(kind = TrackingMediaKind.SHOW, episode = TrackingEpisode(season = 2, number = 5))
        assertNotEquals(localRatingKey(film.copy(kind = TrackingMediaKind.SHOW)), localRatingKey(episode))
        assertTrue(localRatingKey(episode).endsWith(":2:5"))
    }
}
