package com.nuvio.app

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TestTimeSource

class GateTimingsTest {
    @Test fun excludesHumanWaitAndIgnoresRepeatedCallbacks() {
        val clock = TestTimeSource()
        val logs = mutableListOf<String>()
        val timer = GateTimings(clock) { logs.add(it) }
        timer.mainReady()
        clock += 120.milliseconds
        timer.selectorReady()
        timer.selectorReady()
        clock += 30_000.milliseconds
        timer.enterMain()
        clock += 240.milliseconds
        timer.mainReady()
        timer.mainReady()
        assertEquals(listOf("NotflixStartup gateToSelectorMs=120", "NotflixStartup selectionToRootMs=240"), logs)
    }
}
