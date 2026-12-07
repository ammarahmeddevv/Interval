package com.nuvio.tv.core.network

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.IOException

class OfflineCatalogCacheTest {
    @get:Rule val tmp = TemporaryFolder()

    private fun client() = OkHttpClient.Builder()
        .cache(Cache(tmp.root, 1024 * 1024))
        .addInterceptor(OfflineCatalogCache.serveSavedWhenOffline)
        .build()

    private fun OkHttpClient.get(url: okhttp3.HttpUrl) = newCall(Request.Builder().url(url).build()).execute().use { it.body!!.string() }

    @Test
    fun `a saved catalog is served when the addon cannot be reached`() {
        val server = MockWebServer().apply { start() }
        server.enqueue(MockResponse().setBody("rows v1"))
        server.enqueue(MockResponse().setBody("rows v2"))
        server.enqueue(MockResponse().setBody("meta"))
        server.enqueue(MockResponse().setBody("streams"))
        val catalog = server.url("/catalog/movie/top.json")
        val meta = server.url("/meta/movie/tt1.json")
        val client = client()

        assertEquals("rows v1", client.get(catalog))
        // Online it is still fetched fresh every time.
        assertEquals("rows v2", client.get(catalog))
        assertEquals("meta", client.get(meta))
        val streams = server.url("/stream/movie/tt1.json")
        assertEquals("streams", client.get(streams))
        server.shutdown()

        assertEquals("rows v2", client.get(catalog))
        assertEquals("meta", client.get(meta))
        assertThrows(IOException::class.java) { client.get(streams) }
        // Nothing saved: the original failure comes through.
        assertThrows(IOException::class.java) { client.get(server.url("/catalog/series/top.json")) }
    }
}
