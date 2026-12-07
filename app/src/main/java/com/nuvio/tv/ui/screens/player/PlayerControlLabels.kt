package com.nuvio.tv.ui.screens.player

import com.nuvio.tv.core.streams.ReleaseNameValues
import com.nuvio.tv.ui.util.languageCodeToName

/** Words for the player's control pills (wireframe Player): "English", "English 5.1", "4K DV". */
internal object PlayerControlLabels {
    fun subtitle(state: PlayerUiState): String? =
        state.selectedAddonSubtitle?.let { it.label?.takeIf(String::isNotBlank) ?: it.getDisplayLanguage() }
            ?: state.subtitleTracks.selected(state.selectedSubtitleTrackIndex)?.let(::trackName)

    fun audio(state: PlayerUiState): String? {
        val track = state.audioTracks.selected(state.selectedAudioTrackIndex) ?: return null
        val channels = when (track.channelCount) { 6 -> "5.1"; 8 -> "7.1"; else -> null }
        return listOfNotNull(trackName(track), channels).joinToString(" ").takeIf { it.isNotBlank() }
    }

    /** Resolution and picture from what the addon called the stream, e.g. "4K DV"; null when it said neither. */
    fun source(streamName: String?, description: String?): String? {
        val text = listOfNotNull(streamName, description).joinToString(" ").takeIf { it.isNotBlank() } ?: return null
        val values = ReleaseNameValues.of(text, { it })
        val resolution = (values["stream.resolution"] as? String)?.let { if (it == "2160p") "4K" else it }
        val picture = (values["stream.visualTags"] as? List<*>).orEmpty().filterIsInstance<String>()
            .filter { it in TELLING_PICTURE }.take(1)
        return (listOfNotNull(resolution) + picture).joinToString(" ").takeIf { it.isNotBlank() }
    }

    /** "1×", "1.25×", "0.5×": the speed with no trailing zeros. */
    fun speed(speed: Float): String =
        java.math.BigDecimal(speed.toString()).stripTrailingZeros().toPlainString() + "×"

    private val TELLING_PICTURE = setOf("DV", "HDR10+", "HDR10", "HDR", "HLG")

    private fun List<TrackInfo>.selected(index: Int): TrackInfo? =
        if (index < 0) null else firstOrNull { it.index == index } ?: getOrNull(index)

    private fun trackName(track: TrackInfo): String? =
        track.language?.takeIf { it.isNotBlank() && it != "und" }?.let { languageCodeToName(it) }
            ?: track.name.takeIf { it.isNotBlank() }
}
