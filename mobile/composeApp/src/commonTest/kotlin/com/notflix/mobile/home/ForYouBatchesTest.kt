package com.notflix.mobile.home

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalCoroutinesApi::class)
class ForYouBatchesTest {
    @Test fun overlapsWithoutExposingUnfilteredItems() = runTest {
        val times = mutableListOf<Long>()
        val rows = mutableListOf<List<Int>>()
        var calls = 0
        loadForYouBatches(
            anchors = listOf(1, 2, 3),
            feedback = { calls++; delay(800); setOf(2) },
            fetch = { delay(600); it }
        ) { items, excluded ->
            times.add(currentTime)
            rows.add(items.filterNot { it in excluded })
        }
        assertEquals(1, calls)
        assertEquals(listOf(800L, 1400L), times)
        assertEquals(listOf(listOf(1), listOf(1, 3)), rows)
    }

    @Test fun relatedTitlesDoNotWaitForTheAddons() = runTest {
        assertEquals(listOf(1), forYouRelated({ listOf(1) }, { awaitCancellation() }))
        assertEquals(listOf(2), forYouRelated({ emptyList() }, { listOf(2) }))
    }

    @Test fun noRequestsWithoutAnchorsOrAfterProfileSwitch() = runTest {
        var requests = 0
        for (ids in listOf(emptyList(), listOf(1, 2, 3))) {
            var active = true
            loadForYouBatches(ids, feedback = { requests++; Unit }, fetch = {
                requests++
                delay(1)
                active = false
                it
            }, isCurrent = { active }) { _, _ -> error("stale row") }
        }
        assertEquals(2, requests)
    }

    @Test fun cancellationStopsBothBranches() = runTest {
        var stopped = 0
        val job = launch {
            loadForYouBatches<Int, Int, Unit>(listOf(1),
                feedback = { try { awaitCancellation() } finally { stopped++ } },
                fetch = { try { awaitCancellation() } finally { stopped++ } }
            ) { _, _ -> error("cancelled row") }
        }
        runCurrent()
        job.cancelAndJoin()
        assertEquals(2, stopped)
    }
}
