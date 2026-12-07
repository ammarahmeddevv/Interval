package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamLinkTest {
    private val base = Stream(
        name = "4K", title = null, description = null, url = null, ytId = null, infoHash = null,
        fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "Test", addonLogo = null
    )

    @Test
    fun `url first, then external url, then a magnet, else nothing`() {
        assertEquals("http://a", streamLink(base.copy(url = "http://a", infoHash = "abc")))
        assertEquals("http://b", streamLink(base.copy(url = " ", externalUrl = "http://b")))
        assertEquals("magnet:?xt=urn:btih:abc", streamLink(base.copy(infoHash = "abc")))
        assertNull(streamLink(base.copy(ytId = "yt")))
    }
}
