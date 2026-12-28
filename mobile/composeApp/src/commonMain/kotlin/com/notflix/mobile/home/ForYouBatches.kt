package com.notflix.mobile.home

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive

/**
 * TMDB first: a secondary profile reloads its add-ons on entry (or has none with details), and a title
 * whose details did not arrive in time left «For you» empty until Home was opened again.
 */
internal suspend fun <T> forYouRelated(fromTmdb: suspend () -> List<T>, fromDetails: suspend () -> List<T>): List<T> =
    fromTmdb().ifEmpty { fromDetails() }

// Overlap feedback with the first pair only. Never publish unranked or cancelled results.
internal suspend fun <A, R, F> loadForYouBatches(
    anchors: List<A>,
    feedback: suspend () -> F,
    fetch: suspend (List<A>) -> List<R>,
    isCurrent: () -> Boolean = { true },
    publish: suspend (List<R>, F) -> Unit
) {
    if (anchors.isEmpty() || !isCurrent()) return
    coroutineScope {
        val penalties = async { feedback() }
        val loaded = mutableListOf<R>()
        for (batch in anchors.chunked(2)) {
            ensureActive()
            if (!isCurrent()) {
                penalties.cancel()
                break
            }
            loaded += fetch(batch)
            val weights = penalties.await()
            ensureActive()
            if (!isCurrent()) break
            publish(loaded.toList(), weights)
        }
    }
}
