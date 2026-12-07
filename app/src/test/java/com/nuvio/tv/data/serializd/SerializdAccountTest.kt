package com.nuvio.tv.data.serializd

import com.nuvio.tv.core.tracking.sink.SinkJobStorage
import com.nuvio.tv.core.tracking.sink.SinkMedia
import com.nuvio.tv.core.tracking.sink.SinkOperation
import com.nuvio.tv.core.tracking.sink.SinkQueueSnapshot
import com.nuvio.tv.core.tracking.sink.SinkResult
import com.nuvio.tv.core.tracking.sink.SinkRunner
import com.nuvio.tv.core.tracking.sink.SinkWriteQueue
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SerializdAccountTest {
    private class MemoryPersistence : SerializdAuthPersistence {
        val data = mutableMapOf<Int, String>()
        override fun read(profileId: Int) = data[profileId]
        override fun write(profileId: Int, value: String?) {
            if (value == null) data.remove(profileId) else data[profileId] = value
        }
        override fun clear() = data.clear()
    }

    private class MemoryStorage : SinkJobStorage {
        var snapshot = SinkQueueSnapshot()
        override suspend fun load() = snapshot
        override suspend fun save(snapshot: SinkQueueSnapshot) { this.snapshot = snapshot }
    }

    private lateinit var server: MockWebServer
    private lateinit var auth: SerializdAuthStore
    private lateinit var queue: SinkWriteQueue
    private lateinit var account: SerializdAccount

    @Before
    fun setUp() {
        server = MockWebServer().also { it.start() }
        auth = SerializdAuthStore(MemoryPersistence()).also { it.selectProfile(1) }
        queue = SinkWriteQueue(MemoryStorage(), { 0L }) { SinkResult.Retry("offline") }
        val runner = SinkRunner(queue, kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined)) { 0L }
        val client = SerializdWebClient(OkHttpClient(), server.url("/api").toString(), "Kineo-Test")
        account = SerializdAccount(client, auth, SerializdSync(queue, runner))
    }

    @After
    fun tearDown() = server.shutdown()

    private val media = SinkMedia(kind = "SHOW", title = "Show", tmdb = 1, season = 1, episode = 1, stableKey = "show:1")

    @Test
    fun `connecting stores the session for the active profile`() = runTest {
        server.enqueue(MockResponse().setBody("""{"username":"ammar","token":"tok"}"""))

        val error = account.connect("me@example.com", "pw")

        assertNull(error)
        assertEquals("tok", auth.session(1)!!.token)
        assertTrue(auth.state.value.isAuthenticated)
        assertEquals("ammar", auth.state.value.username)
    }

    @Test
    fun `wrong credentials return a friendly message and store nothing`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"message":"Incorrect password."}"""))

        val error = account.connect("me@example.com", "bad")

        assertEquals("Incorrect email or password.", error)
        assertNull(auth.session(1))
        assertFalse(auth.state.value.isAuthenticated)
    }

    @Test
    fun `an outage returns an unavailable message`() = runTest {
        server.enqueue(MockResponse().setResponseCode(503).setBody("busy"))

        assertTrue(account.connect("me@example.com", "pw")!!.contains("unavailable"))
    }

    @Test
    fun `a network failure returns a reachability message`() = runTest {
        server.shutdown()

        assertTrue(account.connect("me@example.com", "pw")!!.contains("Could not reach"))
    }

    @Test
    fun `disconnecting clears the session and only that profile's queue`() = runTest {
        server.enqueue(MockResponse().setBody("""{"username":"ammar","token":"tok"}"""))
        account.connect("me@example.com", "pw")
        queue.enqueue(SinkOperation.MARK_WATCHED, media, profileId = 1)
        queue.enqueue(SinkOperation.MARK_WATCHED, media, profileId = 2)

        account.disconnect()

        assertNull(auth.session(1))
        assertFalse(auth.state.value.isAuthenticated)
        assertEquals(1, queue.state.value.pending)
    }

    @Test
    fun `sessions are kept per profile`() = runTest {
        server.enqueue(MockResponse().setBody("""{"username":"ammar","token":"tok"}"""))
        account.connect("me@example.com", "pw")

        auth.selectProfile(2)

        assertFalse(auth.state.value.isAuthenticated)
        assertNotNull(auth.session(1))
        assertNull(auth.session(2))
    }
}
