package com.nuvio.tv.core.tracking

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The title that just finished playing, waiting to be offered a rating once the player closes.
 * Process-wide like the player itself; the latest finish wins, so a binge asks once, for the last episode.
 */
object RatingPromptRequests {
    private val mutablePending = MutableStateFlow<TrackingMediaReference?>(null)
    val pending: StateFlow<TrackingMediaReference?> = mutablePending.asStateFlow()

    fun offer(media: TrackingMediaReference) {
        mutablePending.value = media
    }

    fun drop() {
        mutablePending.value = null
    }
}
