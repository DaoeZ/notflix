package com.nuvio.app

import kotlin.time.TimeSource

/** Debug only. Gate composition and profile confirmation are separate time origins. */
internal class GateTimings(
    private val source: TimeSource = TimeSource.Monotonic,
    private val log: (String) -> Unit = { println(it) },
) {
    private val started = source.markNow()
    private var selected: kotlin.time.TimeMark? = null
    private var selectorReported = false
    private var finished = false

    fun selectorReady() {
        if (finished || selectorReported || selected != null) return
        selectorReported = true
        log("NotflixStartup gateToSelectorMs=${started.elapsedNow().inWholeMilliseconds}")
    }

    fun enterMain() {
        if (!finished && selected == null) selected = source.markNow()
    }

    fun mainReady() {
        val origin = selected ?: return
        if (finished) return
        finished = true
        log("NotflixStartup selectionToRootMs=${origin.elapsedNow().inWholeMilliseconds}")
    }
}
