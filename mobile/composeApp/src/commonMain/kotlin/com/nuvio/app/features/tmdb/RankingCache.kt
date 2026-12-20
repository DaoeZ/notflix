package com.nuvio.app.features.tmdb

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.time.Duration.Companion.hours
import kotlin.time.TimeMark
import kotlin.time.TimeSource

/** One owner per normalized ranking. A cancelled owner hands off to a remaining reader. */
internal class RankingCache<T>(private val clock: TimeSource = TimeSource.Monotonic) {
    private class Entry<T>(val items: List<T>, val at: TimeMark)
    private val lock = SynchronizedObject()
    private val entries = linkedMapOf<String, Entry<T>>()
    private val pending = mutableMapOf<String, CompletableDeferred<List<T>?>>()

    private fun readLocked(key: String): List<T>? {
        val entry = entries.remove(key) ?: return null
        if (entry.at.elapsedNow() >= 1.hours) return null
        entries[key] = entry
        return entry.items
    }

    operator fun get(key: String): List<T>? = synchronized(lock) { readLocked(key) }

    fun clear() = synchronized(lock) {
        entries.clear()
        pending.clear()
    }

    suspend fun load(key: String, request: suspend () -> List<T>): List<T> {
        while (true) {
            currentCoroutineContext().ensureActive()
            var owner = false
            val flight = synchronized(lock) {
                readLocked(key)?.let { return it }
                pending.getOrPut(key) {
                    owner = true
                    CompletableDeferred()
                }
            }
            if (!owner) return flight.await() ?: continue
            try {
                val items = request()
                currentCoroutineContext().ensureActive()
                synchronized(lock) {
                    if (pending[key] === flight && items.isNotEmpty()) {
                        entries[key] = Entry(items, clock.markNow())
                        if (entries.size > 24) entries.remove(entries.keys.first())
                    }
                }
                flight.complete(items)
                return items
            } catch (error: Throwable) {
                // Detach before waking unconfined waiters to avoid retrying a completed flight.
                synchronized(lock) { if (pending[key] === flight) pending.remove(key) }
                if (error is CancellationException) flight.complete(null)
                else flight.completeExceptionally(error)
                throw error
            } finally {
                synchronized(lock) { if (pending[key] === flight) pending.remove(key) }
            }
        }
    }
}
