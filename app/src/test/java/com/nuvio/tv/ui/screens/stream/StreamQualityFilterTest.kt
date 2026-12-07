package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.ui.screens.stream.StreamQualityFilter.CACHED
import com.nuvio.tv.ui.screens.stream.StreamQualityFilter.FHD
import com.nuvio.tv.ui.screens.stream.StreamQualityFilter.HDR
import com.nuvio.tv.ui.screens.stream.StreamQualityFilter.UHD
import org.junit.Assert.assertEquals
import org.junit.Test

class StreamQualityFilterTest {
    private fun stream(name: String, title: String) = Stream(
        name = name, title = title, description = null, url = "http://x/$title", ytId = null, infoHash = null,
        fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "Test", addonLogo = null
    )

    private val dv = stream("[RD+] Test\n4k DV | HDR", "Sample.Title.2024.2160p.UHD.BluRay.REMUX.DV.HDR10.TrueHD.Atmos.7.1-GRP")
    private val hd = stream("Test\n1080p", "Sample.Title.2024.1080p.BluRay.DTS-HD.MA.5.1.x264-GRP")

    @Test
    fun `reads resolution, picture and cache from the release words`() {
        assertEquals(setOf(UHD, HDR, CACHED), StreamQualityFilter.of(dv))
        assertEquals(setOf(FHD), StreamQualityFilter.of(hd))
    }

    @Test
    fun `chosen filters all have to match`() {
        assertEquals(listOf(dv), StreamQualityFilter.apply(listOf(dv, hd), setOf(UHD, CACHED)))
        assertEquals(listOf(dv, hd), StreamQualityFilter.apply(listOf(dv, hd), emptySet()))
    }

    @Test
    fun `4K and 1080p replace each other`() {
        assertEquals(setOf(FHD, HDR), StreamQualityFilter.toggle(setOf(UHD, HDR), FHD))
        assertEquals(setOf(HDR), StreamQualityFilter.toggle(setOf(UHD, HDR), UHD))
    }
}
