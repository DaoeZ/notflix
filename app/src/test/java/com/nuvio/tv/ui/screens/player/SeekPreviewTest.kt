package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class SeekPreviewTest {
    @Test fun cachedFrameIsImmediate() = runTest {
        val frame = seekPreview({ "hit" }, { error("unexpected extraction") })
        assertEquals("hit", frame)
        assertEquals(0L, testScheduler.currentTime)
    }

    @Test fun rapidScrubReadsOnlyLastFrame() = runTest {
        val reads = mutableListOf<Int>()
        val first = launch { seekPreview({ null }, { reads.add(1) }) }
        delay(249)
        first.cancel()
        seekPreview({ null }, { reads.add(2) })
        assertEquals(listOf(2), reads)
        assertEquals(499L, testScheduler.currentTime)
    }

    @Test fun unavailableFrameStaysEmpty() = runTest {
        assertNull(seekPreview<String>({ null }, { null }))
    }
}
