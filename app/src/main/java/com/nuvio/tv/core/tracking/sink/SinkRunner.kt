package com.nuvio.tv.core.tracking.sink

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps a [SinkWriteQueue] flowing: drains it, then sleeps until the next retry is due or
 * until [kick] reports new work. One long-lived coroutine, started lazily.
 */
class SinkRunner(
    private val queue: SinkWriteQueue,
    private val scope: CoroutineScope,
    private val clock: () -> Long
) {
    private val wake = Channel<Unit>(Channel.CONFLATED)
    private var started = false

    /** Begins draining, including jobs persisted by a previous run. Safe to call repeatedly. */
    fun start() {
        synchronized(this) {
            if (started) return
            started = true
        }
        scope.launch { loop() }
    }

    /** Signals that something changed (new job, reconnect). Never blocks. */
    fun kick() {
        start()
        wake.trySend(Unit)
    }

    private suspend fun loop() {
        while (true) {
            val next = try {
                queue.drain()
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                // Storage or bookkeeping failed; keep the loop alive and look again shortly.
                android.util.Log.w("TrackingSink", "drain failed: ${error.message}", error)
                clock() + 60_000L
            }
            if (next == null) {
                wake.receive()
            } else {
                val wait = next - clock()
                if (wait > 0) withTimeoutOrNull(wait) { wake.receive() }
            }
        }
    }
}
