package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.core.streams.ReleaseNameValues
import com.nuvio.tv.domain.model.DebridStreamQuality
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamDebridCacheState

/**
 * Interval's source row in words a viewer reads at a glance (spec 2a, after Infuse):
 * "4K, Dolby Vision, Atmos, 5.1, 18.2 GB" and "Torrentio, cached on Real-Debrid".
 * Read from what the addon sent with the existing release-name parser; nothing is guessed.
 */
internal object FileInPlainWords {
    /** The picture and sound, then [sizeText]; null when the addon said nothing we can read. */
    fun format(stream: Stream, sizeText: String?): String? {
        val text = listOfNotNull(stream.name, stream.title, stream.description, stream.behaviorHints?.filename)
            .joinToString(" ")
        val values = ReleaseNameValues.of(text, { it })
        val resolution = (values["stream.resolution"] as? String)?.let { if (it == "2160p") "4K" else it }
        val quality = TELLING_QUALITIES[values["stream.quality"]]
        val picture = (values["stream.visualTags"] as? List<*>).orEmpty().mapNotNull { PICTURE[it] ?: (it as? String)?.takeIf { tag -> tag !in DROPPED } }
        val sound = (values["stream.audioTags"] as? List<*>).orEmpty().mapNotNull { (SOUND[it] ?: it) as? String }
        val channels = (values["stream.audioChannels"] as? List<*>).orEmpty().firstOrNull() as? String
        return (listOfNotNull(resolution, quality) + picture + sound + listOfNotNull(channels, sizeText))
            .distinct().joinToString(", ").takeIf { it.isNotBlank() }
    }

    /** "Torrentio, cached on Real-Debrid", or the addon alone. */
    fun origin(stream: Stream, cachedOn: (String) -> String): String {
        val service = stream.debridCacheStatus?.takeIf { it.state == StreamDebridCacheState.CACHED }?.providerName
            ?: stream.name?.let { CACHED_TAG.find(it) }?.groupValues?.get(1)?.let { SERVICES[it.uppercase()] }
        return listOfNotNull(stream.addonName.takeIf { it.isNotBlank() }, service?.let(cachedOn)).joinToString(", ")
    }

    /** Cached on a debrid service, by the addon's own check or a "[RD+]" tag. */
    fun isCached(stream: Stream): Boolean =
        stream.debridCacheStatus?.state == StreamDebridCacheState.CACHED || stream.name?.let { CACHED_TAG.containsMatchIn(it) } == true

    // A release's source matters to the viewer only when it is unusually good or bad.
    private val TELLING_QUALITIES = mapOf(DebridStreamQuality.BLURAY_REMUX.label to "Remux", DebridStreamQuality.CAM.label to "Cam recording")
    private val PICTURE = mapOf("DV" to "Dolby Vision")
    private val DROPPED = setOf("10bit", "SDR")
    private val SOUND = mapOf("DD+" to "Dolby Digital Plus", "DD" to "Dolby Digital")

    /** Torrentio and its kind mark a cached result "[RD+]" in the stream name. */
    private val CACHED_TAG = Regex("\\[([A-Za-z]{2,3})\\+\\]")
    private val SERVICES = mapOf(
        "RD" to "Real-Debrid", "AD" to "AllDebrid", "PM" to "Premiumize", "DL" to "Debrid-Link",
        "TB" to "TorBox", "ED" to "EasyDebrid", "OC" to "Offcloud"
    )
}
