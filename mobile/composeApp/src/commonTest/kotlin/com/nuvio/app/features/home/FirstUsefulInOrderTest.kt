package com.nuvio.app.features.home

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalCoroutinesApi::class)
class FirstUsefulInOrderTest {
    @Test fun publishesFirstVisibleRowWhileOtherCatalogsLoad() = runTest {
        val requests = listOf(120L, 30L, 900L, 1500L).mapIndexed { index, wait ->
            async { delay(wait); index }
        }
        assertEquals(0, firstUsefulInOrder(requests) { true })
        assertEquals(120L, currentTime)
        assertEquals(listOf(0, 1, 2, 3), requests.awaitAll())
        assertEquals(1500L, currentTime)
    }

    @Test fun skipsUnavailableResultsAndHandlesEmptyLists() = runTest {
        val requests = listOf("", "valid").map { async { it } }
        assertEquals("valid", firstUsefulInOrder(requests) { it.isNotBlank() })
        assertNull(firstUsefulInOrder(requests) { false })
        assertNull(firstUsefulInOrder<String>(emptyList()) { true })
    }
}
