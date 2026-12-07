package com.nuvio.tv.core.tracking.sink

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SinkWriteQueueTest {
    private class MemoryStorage(var snapshot: SinkQueueSnapshot = SinkQueueSnapshot()) : SinkJobStorage {
        override suspend fun load() = snapshot
        override suspend fun save(snapshot: SinkQueueSnapshot) {
            this.snapshot = snapshot
        }
    }

    private class Harness(
        val storage: MemoryStorage = MemoryStorage(),
        var now: Long = DAY_MS * 20_000,
        var results: (SinkJob) -> SinkResult = { SinkResult.Success }
    ) {
        val handled = mutableListOf<SinkJob>()
        val queue = build()

        fun build() = SinkWriteQueue(storage, { now }) { job ->
            handled += job
            results(job)
        }
    }

    private fun movie(id: Long = 27205) = SinkMedia(
        kind = "MOVIE", title = "Inception", year = 2010, tmdb = id, stableKey = "movie:tmdb:$id"
    )

    private fun episode(season: Int = 1, number: Int = 1) = SinkMedia(
        kind = "SHOW", title = "Show", tmdb = 1399, season = season, episode = number,
        stableKey = "show:tmdb:1399"
    )

    @Test
    fun `successful job is removed and recorded`() = runTest {
        val h = Harness()
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie())

        assertNull(h.queue.drain())

        assertEquals(1, h.handled.size)
        assertEquals(0, h.queue.state.value.pending)
        assertEquals(h.now, h.queue.state.value.lastSuccessAtEpochMs)
    }

    @Test
    fun `duplicate pending mark collapses into one write`() = runTest {
        val h = Harness()
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie())
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie())

        h.queue.drain()

        assertEquals(1, h.handled.size)
    }

    @Test
    fun `mark followed by unmark before any attempt cancels both`() = runTest {
        val h = Harness()
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie())
        h.queue.enqueue(SinkOperation.UNMARK_WATCHED, movie())

        h.queue.drain()

        assertTrue(h.handled.isEmpty())
        assertEquals(0, h.queue.state.value.pending)
    }

    @Test
    fun `unmark replaces a pending mark that already failed once`() = runTest {
        val h = Harness(results = { SinkResult.Retry("offline") })
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie())
        h.queue.drain()

        h.queue.enqueue(SinkOperation.UNMARK_WATCHED, movie())
        h.results = { SinkResult.Success }
        h.now += 10 * 60_000
        h.queue.drain()

        assertEquals(SinkOperation.UNMARK_WATCHED, h.handled.last().operation)
    }

    @Test
    fun `re-marking the same item on the same day is ignored but allowed next day`() = runTest {
        val h = Harness()
        assertTrue(h.queue.enqueue(SinkOperation.MARK_WATCHED, movie()))
        h.queue.drain()

        assertFalse(h.queue.enqueue(SinkOperation.MARK_WATCHED, movie()))

        h.now += DAY_MS
        assertTrue(h.queue.enqueue(SinkOperation.MARK_WATCHED, movie()))
    }

    @Test
    fun `mark after unmark on the same day is allowed`() = runTest {
        val h = Harness()
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie())
        h.queue.drain()
        h.queue.enqueue(SinkOperation.UNMARK_WATCHED, movie())
        h.queue.drain()

        assertTrue(h.queue.enqueue(SinkOperation.MARK_WATCHED, movie()))
    }

    @Test
    fun `distinct episodes of one show are separate jobs`() = runTest {
        val h = Harness()
        h.queue.enqueue(SinkOperation.MARK_WATCHED, episode(1, 1))
        h.queue.enqueue(SinkOperation.MARK_WATCHED, episode(1, 2))

        h.queue.drain()

        assertEquals(2, h.handled.size)
    }

    @Test
    fun `retry backs off exponentially and is not attempted early`() = runTest {
        val h = Harness(results = { SinkResult.Retry("offline") })
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie())

        val first = h.queue.drain()
        assertEquals(h.now + 30_000, first)

        assertEquals(first, h.queue.drain())
        assertEquals(1, h.handled.size)

        h.now = first!!
        val second = h.queue.drain()
        assertEquals(2, h.handled.size)
        assertEquals(h.now + 60_000, second)
    }

    @Test
    fun `backoff is capped`() = runTest {
        val h = Harness(results = { SinkResult.Retry("offline") })
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie())
        val delays = mutableListOf<Long>()
        repeat(SinkWriteQueue.MAX_ATTEMPTS - 1) {
            val due = h.queue.drain()!!
            delays += due - h.now
            h.now = due
        }

        assertEquals(30_000L, delays.first())
        assertTrue(delays.zipWithNext().all { (a, b) -> b >= a })
        assertEquals(SinkWriteQueue.MAX_BACKOFF_MS, delays.last())
    }

    @Test
    fun `job is dropped to attention after max attempts`() = runTest {
        val h = Harness(results = { SinkResult.Retry("offline") })
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie())

        repeat(SinkWriteQueue.MAX_ATTEMPTS) {
            val due = h.queue.drain()
            if (due != null) h.now = due
        }

        assertEquals(0, h.queue.state.value.pending)
        assertEquals(1, h.queue.state.value.attentionCount)
    }

    @Test
    fun `dropped job does not block later jobs`() = runTest {
        val h = Harness(results = { job ->
            if (job.media.tmdb == 1L) SinkResult.Drop("no match") else SinkResult.Success
        })
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(1))
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(2))

        h.queue.drain()

        assertEquals(2, h.handled.size)
        assertEquals(1, h.queue.state.value.attentionCount)
        assertEquals("no match", h.queue.state.value.attentionMessages.single())
    }

    @Test
    fun `failing job does not block other jobs`() = runTest {
        val h = Harness(results = { job ->
            if (job.media.tmdb == 1L) SinkResult.Retry("boom") else SinkResult.Success
        })
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(1))
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(2))

        h.queue.drain()

        assertEquals(1, h.queue.state.value.pending)
        assertEquals(2, h.handled.size)
    }

    @Test
    fun `repeated auth failures pause the queue until resumed`() = runTest {
        val h = Harness(results = { SinkResult.AuthRequired("expired") })
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(1))
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(2))

        assertNull(h.queue.drain())
        assertTrue(h.queue.state.value.paused)
        val calls = h.handled.size

        assertNull(h.queue.drain())
        assertEquals(calls, h.handled.size)
        assertEquals(2, h.queue.state.value.pending)

        h.results = { SinkResult.Success }
        h.queue.resume()
        h.queue.drain()

        assertFalse(h.queue.state.value.paused)
        assertEquals(0, h.queue.state.value.pending)
    }

    @Test
    fun `a paused queue gets a fresh chance after a restart`() = runTest {
        val h = Harness(results = { SinkResult.AuthRequired("expired") })
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(1))
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(2))
        h.queue.drain()
        assertTrue(h.queue.state.value.paused)

        h.results = { SinkResult.Success }
        val restarted = h.build()
        restarted.drain()

        assertFalse(restarted.state.value.paused)
        assertEquals(0, restarted.state.value.pending)
    }

    @Test
    fun `a success resets the auth failure streak`() = runTest {
        var fail = true
        val h = Harness(results = { if (fail) SinkResult.AuthRequired("expired") else SinkResult.Success })
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(1))
        h.queue.drain()
        assertFalse(h.queue.state.value.paused)

        fail = false
        h.queue.drain()
        fail = true
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(2))
        h.queue.drain()

        assertFalse(h.queue.state.value.paused)
    }

    @Test
    fun `pending jobs survive a restart`() = runTest {
        val h = Harness(results = { SinkResult.Retry("offline") })
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie())
        h.queue.drain()

        h.results = { SinkResult.Success }
        h.now += 60 * 60_000
        val restarted = h.build()
        restarted.drain()

        assertEquals(2, h.handled.size)
        assertEquals(0, restarted.state.value.pending)
    }

    @Test
    fun `rating is its own slot and keeps the latest value`() = runTest {
        val h = Harness()
        h.queue.enqueue(SinkOperation.RATE, movie(), rating = 3.0)
        h.queue.enqueue(SinkOperation.RATE, movie(), rating = 4.5)
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie())

        h.queue.drain()

        assertEquals(2, h.handled.size)
        assertEquals(4.5, h.handled.single { it.operation == SinkOperation.RATE }.rating!!, 0.0)
    }

    @Test
    fun `the same item for two profiles is two independent jobs`() = runTest {
        val h = Harness()
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(), profileId = 1)
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(), profileId = 2)

        h.queue.drain()

        assertEquals(listOf(1, 2), h.handled.map { it.profileId })
    }

    @Test
    fun `an unmark for one profile does not cancel another profile's mark`() = runTest {
        val h = Harness()
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(), profileId = 1)
        h.queue.enqueue(SinkOperation.UNMARK_WATCHED, movie(), profileId = 2)

        h.queue.drain()

        assertEquals(listOf(SinkOperation.MARK_WATCHED, SinkOperation.UNMARK_WATCHED), h.handled.map { it.operation })
    }

    @Test
    fun `clearing one profile keeps the other profile's pending writes`() = runTest {
        val h = Harness(results = { SinkResult.Retry("offline") })
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(), profileId = 1)
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(), profileId = 2)

        h.queue.clearProfile(1)

        assertEquals(1, h.queue.state.value.pending)
        h.results = { SinkResult.Success }
        h.queue.drain()
        assertEquals(listOf(2), h.handled.map { it.profileId })
    }

    @Test
    fun `clearing attention resets the counters`() = runTest {
        val h = Harness(results = { SinkResult.Drop("no match") })
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie())
        h.queue.drain()

        h.queue.clearAttention()

        assertEquals(0, h.queue.state.value.attentionCount)
        assertTrue(h.queue.state.value.attentionMessages.isEmpty())
    }

    private companion object {
        const val DAY_MS = 86_400_000L
    }

    @Test
    fun `an unexpected exception in the handler becomes a retry, not a dead queue`() = runTest {
        val h = Harness(results = { throw IllegalArgumentException("Element class JsonObject is not a JsonPrimitive") })
        h.queue.enqueue(SinkOperation.RATE, movie(), rating = 4.0)

        val next = h.queue.drain()

        assertEquals(1, h.queue.state.value.pending)
        assertTrue(next != null && next > h.now)
        assertTrue(h.queue.state.value.lastResult.orEmpty().contains("JsonPrimitive"))
    }

    @Test
    fun `a held mark waits, then a rating rides along and makes it due`() = runTest {
        val h = Harness()
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(), holdMs = 120_000)

        assertTrue(h.queue.drain()!! > h.now)
        assertEquals(0, h.handled.size)

        assertTrue(h.queue.attachRating(movie(), 0, 3.5))
        h.queue.drain()

        assertEquals(1, h.handled.size)
        assertEquals(SinkOperation.MARK_WATCHED, h.handled[0].operation)
        assertEquals(3.5, h.handled[0].rating!!, 0.0)
    }

    @Test
    fun `releasing a held mark sends it without a rating`() = runTest {
        val h = Harness()
        h.queue.enqueue(SinkOperation.MARK_WATCHED, movie(), holdMs = 120_000)

        h.queue.release(movie(), 0)
        h.queue.drain()

        assertEquals(1, h.handled.size)
        assertEquals(null, h.handled[0].rating)
    }

    @Test
    fun `a rating with no pending mark is not attached`() = runTest {
        val h = Harness()
        assertFalse(h.queue.attachRating(movie(), 0, 4.0))
    }
}
