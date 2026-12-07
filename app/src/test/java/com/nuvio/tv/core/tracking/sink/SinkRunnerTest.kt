package com.nuvio.tv.core.tracking.sink

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SinkRunnerTest {
    private class MemoryStorage : SinkJobStorage {
        var snapshot = SinkQueueSnapshot()
        override suspend fun load() = snapshot
        override suspend fun save(snapshot: SinkQueueSnapshot) {
            this.snapshot = snapshot
        }
    }

    private val media = SinkMedia(kind = "MOVIE", title = "Inception", tmdb = 27205, stableKey = "movie:tmdb:27205")

    @Test
    fun `kick processes new work without any delay`() = runTest {
        val handled = mutableListOf<SinkJob>()
        val queue = SinkWriteQueue(MemoryStorage(), { currentTime }) { handled += it; SinkResult.Success }
        val runner = SinkRunner(queue, backgroundScope) { currentTime }

        queue.enqueue(SinkOperation.MARK_WATCHED, media)
        runner.kick()
        runCurrent()

        assertEquals(1, handled.size)
        assertEquals(0, queue.state.value.pending)
    }

    @Test
    fun `a failed write is retried automatically once its backoff elapses`() = runTest {
        var attempt = 0
        val queue = SinkWriteQueue(MemoryStorage(), { currentTime }) {
            if (++attempt == 1) SinkResult.Retry("offline") else SinkResult.Success
        }
        val runner = SinkRunner(queue, backgroundScope) { currentTime }

        queue.enqueue(SinkOperation.MARK_WATCHED, media)
        runner.kick()
        runCurrent()
        assertEquals(1, attempt)

        advanceTimeBy(29_000)
        runCurrent()
        assertEquals(1, attempt)

        advanceTimeBy(2_000)
        runCurrent()
        assertEquals(2, attempt)
        assertEquals(0, queue.state.value.pending)
    }

    @Test
    fun `work enqueued while the runner sleeps is picked up on kick`() = runTest {
        val handled = mutableListOf<SinkJob>()
        val queue = SinkWriteQueue(MemoryStorage(), { currentTime }) { handled += it; SinkResult.Success }
        val runner = SinkRunner(queue, backgroundScope) { currentTime }
        runner.start()
        runCurrent()

        queue.enqueue(SinkOperation.MARK_WATCHED, media)
        runner.kick()
        runCurrent()

        assertEquals(1, handled.size)
    }

    @Test
    fun `jobs persisted by a previous run are processed on start`() = runTest {
        val storage = MemoryStorage()
        val first = SinkWriteQueue(storage, { currentTime }) { SinkResult.Retry("offline") }
        first.enqueue(SinkOperation.MARK_WATCHED, media)
        first.drain()

        val handled = mutableListOf<SinkJob>()
        val second = SinkWriteQueue(storage, { currentTime }) { handled += it; SinkResult.Success }
        SinkRunner(second, backgroundScope) { currentTime }.start()
        runCurrent()
        assertEquals(0, handled.size)

        advanceTimeBy(31_000)
        runCurrent()
        assertEquals(1, handled.size)
    }
}
