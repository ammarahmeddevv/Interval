package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.core.streams.StreamRankingFacts
import com.nuvio.tv.domain.model.Stream

/** Spec 4.7's filter chips over the source list: 4K · 1080p · HDR · Cached. */
enum class StreamQualityFilter { UHD, FHD, HDR, CACHED;

    companion object {
        /** What a source offers, read from the words the addon sent with it. */
        fun of(stream: Stream): Set<StreamQualityFilter> {
            val text = listOfNotNull(stream.name, stream.title, stream.description, stream.behaviorHints?.filename)
                .joinToString(" ")
            val picture = synchronized(pictureCache) {
                pictureCache.getOrPut(text) {
                    val facts = StreamRankingFacts.parse(text)
                    buildSet {
                        if (facts.resolution >= 2160) add(UHD)
                        if (facts.resolution == 1080) add(FHD)
                        if ("DV" in facts.visual || "HDR" in facts.visual) add(HDR)
                    }
                }
            }
            return if (FileInPlainWords.isCached(stream)) picture + CACHED else picture
        }

        /** The sources with every chosen filter; 4K and 1080p are never chosen together. */
        fun apply(streams: List<Stream>, chosen: Set<StreamQualityFilter>): List<Stream> =
            if (chosen.isEmpty()) streams else streams.filter { of(it).containsAll(chosen) }

        /** Choosing 4K drops 1080p and the other way round; choosing again clears it. */
        fun toggle(chosen: Set<StreamQualityFilter>, filter: StreamQualityFilter): Set<StreamQualityFilter> = when {
            filter in chosen -> chosen - filter
            filter == UHD -> chosen - FHD + UHD
            filter == FHD -> chosen - UHD + FHD
            else -> chosen + filter
        }

        // A source list is re-filtered as addons answer; the same release names come back each time.
        private val pictureCache = object : LinkedHashMap<String, Set<StreamQualityFilter>>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Set<StreamQualityFilter>>?) = size > 1000
        }
    }
}
