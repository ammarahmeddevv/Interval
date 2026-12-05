package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FileInPlainWordsTest {
    private fun stream(name: String?, title: String?, addon: String = "Torrentio") = Stream(
        name = name, title = title, description = null, url = null, ytId = null, infoHash = null,
        fileIdx = null, externalUrl = null, behaviorHints = null, addonName = addon, addonLogo = null
    )

    @Test
    fun `a torrentio row reads as plain words`() {
        val s = stream(
            "[RD+] Torrentio\n4k DV | HDR",
            "Dune.Part.Two.2024.2160p.UHD.BluRay.REMUX.DV.HDR10.TrueHD.Atmos.7.1-FGT\n👤 41 💾 61.2 GB"
        )
        assertEquals("4K, Remux, Dolby Vision, HDR10, TrueHD, Atmos, 7.1, 61.2 GB", FileInPlainWords.format(s, "61.2 GB"))
        assertEquals("Torrentio, cached on Real-Debrid", FileInPlainWords.origin(s) { "cached on $it" })
    }

    @Test
    fun `an uncached web release`() {
        val s = stream("Torrentio\n1080p", "The.Bear.S03E01.1080p.WEB.h264-ETHEL")
        assertEquals("1080p", FileInPlainWords.format(s, null))
        assertEquals("Torrentio", FileInPlainWords.origin(s) { "cached on $it" })
    }

    @Test
    fun `nothing readable gives nothing`() {
        assertNull(FileInPlainWords.format(stream("Direct link", null, "My addon"), null))
    }
}
