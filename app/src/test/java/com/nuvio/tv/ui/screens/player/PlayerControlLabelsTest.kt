package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayerControlLabelsTest {
    @Test
    fun `source reads resolution and picture from the stream name`() {
        assertEquals("4K DV", PlayerControlLabels.source("Torrentio\n4k DV", "Movie.2024.2160p.DV.HDR.mkv"))
        assertEquals("1080p", PlayerControlLabels.source("Movie 1080p WEB-DL", null))
        assertNull(PlayerControlLabels.source("Some Addon", null))
        assertNull(PlayerControlLabels.source(null, null))
    }

    @Test
    fun `audio adds the channel layout and subtitles follow the selection`() {
        val state = PlayerUiState(
            audioTracks = listOf(TrackInfo(index = 0, name = "Track 1", language = "en", channelCount = 6)),
            selectedAudioTrackIndex = 0,
            subtitleTracks = listOf(TrackInfo(index = 3, name = "Forced", language = "fr")),
            selectedSubtitleTrackIndex = 3
        )
        assertEquals("English 5.1", PlayerControlLabels.audio(state))
        assertEquals("French", PlayerControlLabels.subtitle(state))
        assertNull(PlayerControlLabels.subtitle(state.copy(selectedSubtitleTrackIndex = -1)))
    }
}

class StopWatchingConfirmTest {
    @Test
    fun `asks only when more than five minutes are left on demand`() {
        org.junit.Assert.assertTrue(shouldConfirmStopWatching(false, 100 * 60_000L, 10 * 60_000L))
        org.junit.Assert.assertFalse(shouldConfirmStopWatching(false, 100 * 60_000L, 96 * 60_000L))
        org.junit.Assert.assertFalse(shouldConfirmStopWatching(true, 100 * 60_000L, 0L))
        org.junit.Assert.assertFalse(shouldConfirmStopWatching(false, 0L, 0L))
    }
}

class PlayerSpeedLabelTest {
    @Test
    fun `speed drops trailing zeros`() {
        assertEquals("1×", PlayerControlLabels.speed(1f))
        assertEquals("1.25×", PlayerControlLabels.speed(1.25f))
        assertEquals("0.5×", PlayerControlLabels.speed(0.5f))
        assertEquals("2×", PlayerControlLabels.speed(2.0f))
    }
}
