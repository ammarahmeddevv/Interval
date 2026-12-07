package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.data.local.CachedStreamLink
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamBehaviorHints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LastUsedSourceTest {
    private fun stream(name: String, url: String? = null, hash: String? = null, file: String? = null, description: String? = null) = Stream(
        name = name, title = null, description = description, url = url, ytId = null, infoHash = hash,
        fileIdx = null, externalUrl = null, addonName = "Addon", addonLogo = null,
        behaviorHints = file?.let { StreamBehaviorHints(notWebReady = null, bingeGroup = null, countryWhitelist = null, proxyHeaders = null, filename = it) }
    )
    private fun last(url: String = "https://debrid/new", hash: String? = null, file: String? = null, name: String = "x", description: String? = null) =
        CachedStreamLink(url = url, streamName = name, headers = emptyMap(), cachedAtMs = 1, filename = file, infoHash = hash,
            addonName = "Addon", streamDescription = description)

    @Test
    fun `the release played last moves to the front, the rest keep their order`() {
        val list = listOf(stream("a", hash = "AAA"), stream("b", hash = "bbb"), stream("c", hash = "ccc"))
        assertEquals(listOf("b", "a", "c"), lastUsedFirst(list, last(hash = "BBB")).map { it.name })
        assertEquals(listOf("b", "a", "c"), lastUsedFirst(list.shuffledTo(1, 0, 2), last(hash = "zzz")).map { it.name })
    }

    @Test
    fun `matches by file name, then by url, then by name and description`() {
        val list = listOf(stream("a", url = "u1"), stream("b", file = "Film.2160p.mkv"), stream("c", url = "u3", description = "Film 4K"))
        assertEquals("b", lastUsedFirst(list, last(file = "Film.2160p.mkv")).first().name)
        assertEquals("c", lastUsedFirst(list, last(url = "u3")).first().name)
        assertEquals("c", lastUsedFirst(list, last(name = "c", description = "Film 4K")).first().name)
        assertSame(list, lastUsedFirst(list, null))
    }

    private fun <T> List<T>.shuffledTo(vararg order: Int) = order.map { this[it] }
}
