package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StreamEmptyReasonTest {
    private val done = StreamScreenUiState(isLoading = false)
    private val stream = Stream(
        name = "4K", title = null, description = null, url = "http://x", ytId = null, infoHash = null,
        fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "Test", addonLogo = null
    )

    @Test
    fun `says why the list is empty`() {
        assertEquals(StreamEmptyReason.NO_SOURCES, done.copy(noSourcesConfigured = true).emptyReason)
        assertEquals(StreamEmptyReason.NOTHING_FOUND, done.emptyReason)
        assertEquals(StreamEmptyReason.FILTERED_OUT, done.copy(allStreams = listOf(stream)).emptyReason)
    }

    @Test
    fun `no reason while loading, on error or with sources shown`() {
        assertNull(StreamScreenUiState(isLoading = true).emptyReason)
        assertNull(done.copy(error = "boom").emptyReason)
        assertNull(done.copy(allStreams = listOf(stream), filteredStreams = listOf(stream)).emptyReason)
    }
}
