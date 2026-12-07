package com.nuvio.tv.core.tracking.sink

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Durable, serial outbox for one write-only tracking site.
 *
 * - Jobs are persisted, so they survive process death and offline periods.
 * - A slot (item + kind of write) holds at most one pending job; the latest write wins.
 * - Transient failures back off exponentially; permanent ones go to "needs attention".
 * - Repeated auth failures pause the queue (circuit breaker) until [resume].
 *
 * [drain] is deterministic and clock-injected so it can be tested without real delays.
 */
class SinkWriteQueue(
    private val storage: SinkJobStorage,
    private val clock: () -> Long,
    private val maxAuthFailures: Int = DEFAULT_MAX_AUTH_FAILURES,
    private val log: (String) -> Unit = {},
    private val handler: suspend (SinkJob) -> SinkResult
) {
    private val lock = Mutex()
    private var loaded = false
    private var snapshot = SinkQueueSnapshot()
    private val _state = MutableStateFlow(SinkQueueState())
    val state: StateFlow<SinkQueueState> = _state

    /** Returns false when the write is a same-day duplicate of an already confirmed mark. */
    suspend fun enqueue(
        operation: SinkOperation,
        media: SinkMedia,
        watchedAtEpochMs: Long? = null,
        rating: Double? = null,
        profileId: Int = 0,
        /** Keeps the job back for this long, so a rating given meanwhile can be sent with it. */
        holdMs: Long = 0
    ): Boolean = lock.withLock {
        ensureLoaded()
        val now = clock()
        val slot = slotFor(operation, media, profileId)
        val existing = snapshot.jobs.firstOrNull { it.slot == slot }

        if (operation == SinkOperation.MARK_WATCHED &&
            snapshot.completedMarks[slot] == epochDay(now) &&
            existing?.operation != SinkOperation.UNMARK_WATCHED
        ) {
            return@withLock false
        }

        var completed = snapshot.completedMarks
        if (operation == SinkOperation.UNMARK_WATCHED) completed = completed - slot

        val withoutExisting = snapshot.jobs.filterNot { it.slot == slot }
        val cancelsUntouchedMark = operation == SinkOperation.UNMARK_WATCHED &&
            existing?.operation == SinkOperation.MARK_WATCHED && existing.attempts == 0
        val jobs = if (cancelsUntouchedMark) {
            withoutExisting
        } else {
            withoutExisting + SinkJob(
                slot = slot,
                profileId = profileId,
                operation = operation,
                media = media,
                watchedAtEpochMs = watchedAtEpochMs,
                rating = rating,
                enqueuedAtEpochMs = now,
                nextAttemptAtEpochMs = if (holdMs > 0) now + holdMs else 0
            )
        }
        commit(snapshot.copy(jobs = jobs, completedMarks = completed))
        log("queued ${operation.name} ${media.stableKey} s${media.season ?: 0}e${media.episode ?: 0} (pending ${jobs.size})")
        true
    }

    /**
     * Runs every job that is due, one at a time.
     * @return when the next attempt is due, or null if nothing is waiting (or the queue is paused).
     */
    suspend fun drain(): Long? {
        val due = lock.withLock {
            ensureLoaded()
            if (snapshot.paused) return null
            val now = clock()
            snapshot.jobs.filter { it.nextAttemptAtEpochMs <= now }
        }
        for (job in due) {
            // The network call runs outside the lock so playback can keep enqueueing.
            // An unexpected exception must not escape: it would end the runner and strand every pending write.
            val result = try {
                handler(job)
            } catch (error: kotlinx.coroutines.CancellationException) {
                throw error
            } catch (error: Throwable) {
                SinkResult.Retry("Unexpected ${error::class.java.simpleName}: ${error.message.orEmpty()}")
            }
            val stop = lock.withLock { apply(job, result) }
            if (stop) return null
        }
        return lock.withLock { snapshot.jobs.minOfOrNull { it.nextAttemptAtEpochMs } }
    }

    /** Applies a handler result. Returns true when the queue just paused. */
    private suspend fun apply(job: SinkJob, result: SinkResult): Boolean {
        val now = clock()
        // A newer write may have replaced this job while it was in flight; leave that one alone.
        val replaced = snapshot.jobs.none { it === job }
        val line = "${job.operation.name} ${job.media.title ?: job.media.stableKey} s${job.media.season ?: 0}e${job.media.episode ?: 0} -> ${result.summary()}"
        log(line)
        snapshot = snapshot.copy(lastResult = line)
        when (result) {
            SinkResult.Success -> {
                val completed = when {
                    replaced -> snapshot.completedMarks
                    job.operation == SinkOperation.MARK_WATCHED -> snapshot.completedMarks + (job.slot to epochDay(now))
                    job.operation == SinkOperation.UNMARK_WATCHED -> snapshot.completedMarks - job.slot
                    else -> snapshot.completedMarks
                }
                commit(
                    snapshot.copy(
                        jobs = snapshot.jobs.filterNot { it === job },
                        completedMarks = completed.pruned(epochDay(now)),
                        authFailures = 0,
                        lastSuccessAtEpochMs = now
                    )
                )
            }

            is SinkResult.Drop -> if (!replaced) commit(drop(job, result.reason))

            is SinkResult.Retry -> if (!replaced) {
                val attempts = job.attempts + 1
                if (attempts >= MAX_ATTEMPTS) {
                    commit(drop(job, "Gave up after $attempts attempts: ${result.reason}"))
                } else {
                    val retry = job.copy(attempts = attempts, nextAttemptAtEpochMs = now + backoffMs(attempts))
                    commit(snapshot.copy(jobs = snapshot.jobs.map { if (it === job) retry else it }))
                }
            }

            is SinkResult.AuthRequired -> {
                val failures = snapshot.authFailures + 1
                commit(snapshot.copy(authFailures = failures, paused = failures >= maxAuthFailures))
                return snapshot.paused
            }
        }
        return false
    }

    /**
     * Puts [rating] on the not-yet-sent mark for [media], so the site logs the film and its stars as one
     * diary entry. Returns false when there is no such pending mark (the caller then sends a plain rating).
     */
    suspend fun attachRating(media: SinkMedia, profileId: Int, rating: Double): Boolean = lock.withLock {
        ensureLoaded()
        val slot = slotFor(SinkOperation.MARK_WATCHED, media, profileId)
        val job = snapshot.jobs.firstOrNull { it.slot == slot && it.operation == SinkOperation.MARK_WATCHED && it.attempts == 0 }
            ?: return@withLock false
        val updated = job.copy(rating = rating, nextAttemptAtEpochMs = 0)
        commit(snapshot.copy(jobs = snapshot.jobs.map { if (it === job) updated else it }))
        true
    }

    /** Makes a held mark due now (the viewer skipped the rating). */
    suspend fun release(media: SinkMedia, profileId: Int) = lock.withLock {
        ensureLoaded()
        val slot = slotFor(SinkOperation.MARK_WATCHED, media, profileId)
        val job = snapshot.jobs.firstOrNull { it.slot == slot && it.operation == SinkOperation.MARK_WATCHED && it.nextAttemptAtEpochMs > 0 }
            ?: return@withLock
        commit(snapshot.copy(jobs = snapshot.jobs.map { if (it === job) job.copy(nextAttemptAtEpochMs = 0) else it }))
    }

    /** Call after the user reconnects: clears the breaker and makes every job due again. */
    suspend fun resume() = lock.withLock {
        ensureLoaded()
        commit(
            snapshot.copy(
                paused = false,
                authFailures = 0,
                jobs = snapshot.jobs.map { it.copy(nextAttemptAtEpochMs = 0) }
            )
        )
    }

    suspend fun clearAttention() = lock.withLock {
        ensureLoaded()
        commit(snapshot.copy(attentionCount = 0, attentionMessages = emptyList()))
    }

    /** Forgets one profile's pending writes, e.g. when that profile disconnects. */
    suspend fun clearProfile(profileId: Int) = lock.withLock {
        ensureLoaded()
        commit(
            snapshot.copy(
                jobs = snapshot.jobs.filterNot { it.profileId == profileId },
                completedMarks = snapshot.completedMarks.filterKeys { !it.contains(":p$profileId:") }
            )
        )
    }

    /** Forgets everything. */
    suspend fun clear() = lock.withLock {
        loaded = true
        commit(SinkQueueSnapshot())
    }

    private fun drop(job: SinkJob, reason: String): SinkQueueSnapshot = snapshot.copy(
        jobs = snapshot.jobs.filterNot { it === job },
        attentionCount = snapshot.attentionCount + 1,
        attentionMessages = (snapshot.attentionMessages + reason).takeLast(MAX_ATTENTION_MESSAGES)
    )

    private suspend fun ensureLoaded() {
        if (loaded) return
        // A queue paused by the circuit breaker gets one fresh chance after a restart (half-open).
        snapshot = storage.load().let { if (it.paused) it.copy(paused = false, authFailures = 0) else it }
        loaded = true
        publish()
    }

    private suspend fun commit(next: SinkQueueSnapshot) {
        snapshot = next
        storage.save(next)
        publish()
    }

    private fun publish() {
        _state.value = SinkQueueState(
            pending = snapshot.jobs.size,
            paused = snapshot.paused,
            lastSuccessAtEpochMs = snapshot.lastSuccessAtEpochMs,
            attentionCount = snapshot.attentionCount,
            attentionMessages = snapshot.attentionMessages,
            lastResult = snapshot.lastResult
        )
    }

    private fun SinkResult.summary(): String = when (this) {
        SinkResult.Success -> "ok"
        is SinkResult.Retry -> "retry: $reason"
        is SinkResult.Drop -> "dropped: $reason"
        is SinkResult.AuthRequired -> "auth required: $reason"
    }

    private fun Map<String, Long>.pruned(today: Long) = filterValues { it >= today - 1 }

    companion object {
        const val MAX_ATTEMPTS = 8
        const val MAX_BACKOFF_MS = 30 * 60_000L
        const val DEFAULT_MAX_AUTH_FAILURES = 2
        private const val BASE_BACKOFF_MS = 30_000L
        private const val MAX_ATTENTION_MESSAGES = 5
        private const val DAY_MS = 86_400_000L

        internal fun backoffMs(attempts: Int): Long {
            val factor = 1L shl (attempts - 1).coerceIn(0, 20)
            return (BASE_BACKOFF_MS * factor).coerceAtMost(MAX_BACKOFF_MS)
        }

        internal fun epochDay(epochMs: Long) = epochMs / DAY_MS

        internal fun slotFor(operation: SinkOperation, media: SinkMedia, profileId: Int): String {
            val group = if (operation == SinkOperation.RATE) "rate" else "watch"
            return "$group:p$profileId:${media.stableKey}:s${media.season ?: 0}e${media.episode ?: 0}"
        }
    }
}
