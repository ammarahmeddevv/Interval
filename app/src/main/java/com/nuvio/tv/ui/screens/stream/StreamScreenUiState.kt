package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.components.SourceChipItem
import com.nuvio.tv.ui.components.SourceChipStatus

data class StreamScreenUiState(
    val isLoading: Boolean = true,
    /** This title's last-played link, so its release can be put first and labelled. */
    val lastUsedLink: com.nuvio.tv.data.local.CachedStreamLink? = null,
    val isDirectAutoPlayFlow: Boolean = false,
    val showDirectAutoPlayOverlay: Boolean = false,
    val autoPlayDecided: Boolean = false,
    val externalPlayerOverlayVisible: Boolean = false,
    val directAutoPlayMessage: String? = null,
    val directAutoPlayProgress: Float? = null,
    val videoId: String = "",
    val contentType: String = "",
    val title: String = "",
    val poster: String? = null,
    val backdrop: String? = null,
    val logo: String? = null,
    // Episode-specific fields
    val season: Int? = null,
    val episode: Int? = null,
    val episodeName: String? = null,
    val runtime: Int? = null,
    // Movie-specific fields
    val genres: String? = null,
    val year: String? = null,
    val addonStreams: List<AddonStreams> = emptyList(),
    val allStreams: List<Stream> = emptyList(),
    val selectedAddonFilter: String? = null, // null means "All"
    val qualityFilters: Set<StreamQualityFilter> = emptySet(),
    val filteredStreams: List<Stream> = emptyList(),
    val availableAddons: List<String> = emptyList(),
    val sourceChips: List<SourceChipItem> = emptyList(),
    val autoPlayStream: Stream? = null,
    val autoPlayPlaybackInfo: StreamPlaybackInfo? = null,
    val error: String? = null,
    val playbackErrorMessage: String? = null,
    /** No addon, server or plugin offers sources for this type. */
    val noSourcesConfigured: Boolean = false
) {
    val isEpisode: Boolean get() = season != null && episode != null

    /** Why the finished list is empty, so the screen can say so and offer the fix. */
    val emptyReason: StreamEmptyReason? get() = when {
        isLoading || error != null || filteredStreams.isNotEmpty() -> null
        allStreams.isNotEmpty() -> StreamEmptyReason.FILTERED_OUT
        noSourcesConfigured -> StreamEmptyReason.NO_SOURCES
        else -> StreamEmptyReason.NOTHING_FOUND
    }
}

enum class StreamEmptyReason { NO_SOURCES, FILTERED_OUT, NOTHING_FOUND }

sealed class StreamScreenEvent {
    data class OnAddonFilterSelected(val addonName: String?) : StreamScreenEvent()
    data class OnQualityFilterToggled(val filter: StreamQualityFilter) : StreamScreenEvent()
    data object OnClearFilters : StreamScreenEvent()
    data class OnStreamSelected(val stream: Stream) : StreamScreenEvent()
    data object OnAutoPlayConsumed : StreamScreenEvent()
    data object OnRefresh : StreamScreenEvent()
    data object OnRetry : StreamScreenEvent()
    data object OnBackPress : StreamScreenEvent()
    data object OnResume : StreamScreenEvent()
}

data class SharedStream(
    val hostName: String,
    val stream: Stream
)
