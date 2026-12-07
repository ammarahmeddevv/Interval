package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.data.local.CachedStreamLink
import com.nuvio.tv.domain.model.Stream

/** How long the picker still puts the last-played release first. */
internal const val LAST_USED_SOURCE_MAX_AGE_MS = 365L * 24 * 60 * 60 * 1000

/**
 * Whether [stream] is the release played last time for this title. Debrid links change between
 * sessions, so the torrent hash, NZB or file name decide first; the addon's own name and
 * description (as saved: name or addon, description) are the last resort.
 */
internal fun matchesLastUsed(stream: Stream, last: CachedStreamLink): Boolean {
    last.infoHash?.takeIf { it.isNotBlank() }?.let { hash ->
        return stream.infoHash.equals(hash, ignoreCase = true) &&
            (last.fileIdx == null || stream.fileIdx == null || last.fileIdx == stream.fileIdx)
    }
    last.nzbUrl?.takeIf { it.isNotBlank() }?.let { return stream.nzbUrl == it }
    last.filename?.takeIf { it.isNotBlank() }?.let { if (stream.behaviorHints?.filename == it) return true }
    if (stream.url == last.url) return true
    return last.addonName == stream.addonName &&
        last.streamName == (stream.name ?: stream.addonName) &&
        !last.streamDescription.isNullOrBlank() && last.streamDescription == stream.description
}

/** Spec 4.7: the release played last time for this title comes first. */
internal fun lastUsedFirst(streams: List<Stream>, last: CachedStreamLink?): List<Stream> {
    if (last == null) return streams
    val index = streams.indexOfFirst { matchesLastUsed(it, last) }
    if (index <= 0) return streams
    return listOf(streams[index]) + streams.subList(0, index) + streams.subList(index + 1, streams.size)
}
