package com.nuvio.app.features.home

import kotlinx.coroutines.Deferred

// All requests have already started. Do not let a faster lower row jump above the first one.
internal suspend fun <T> firstUsefulInOrder(
    requests: List<Deferred<T>>,
    usable: (T) -> Boolean,
): T? {
    for (request in requests) {
        val result = request.await()
        if (usable(result)) return result
    }
    return null
}
