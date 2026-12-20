package com.nuvio.tv.core.tmdb

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.time.TestTimeSource
import kotlin.time.Duration.Companion.hours
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull

class RankingCacheTest {
    @Test fun coalescesReadersAndSeparatesKids() = runTest {
        val cache = RankingCache<Int>()
        var calls = 0
        val readers = List(12) { async { cache.load("movie:ES:es:false") { calls++; delay(30); listOf(1) } } }
        assertEquals(listOf(2), cache.load("movie:ES:es:true") { listOf(2) })
        readers.forEach { assertEquals(listOf(1), it.await()) }
        assertEquals(1, calls)
    }

    @Test fun evictsOnlyLeastRecentlyUsedAndExpires() = runTest {
        val clock = TestTimeSource()
        val cache = RankingCache<Int>(clock)
        repeat(24) { cache.load("$it") { listOf(it) } }
        assertEquals(listOf(0), cache["0"])
        cache.load("24") { listOf(24) }
        assertNull(cache["1"])
        assertEquals(24, (0..24).count { cache["$it"] != null })
        clock += 1.hours
        assertNull(cache["0"])
    }

    @Test fun cancellationHandsOffAndDoesNotCacheEmptyResponses() = runTest {
        val cache = RankingCache<Int>()
        val first = async { cache.load("k") { awaitCancellation() } }
        val next = async { cache.load("k") { emptyList() } }
        delay(1)
        first.cancelAndJoin()
        assertEquals(emptyList<Int>(), next.await())
        assertNull(cache["k"])
        assertEquals(listOf(3), cache.load("k") { listOf(3) })
    }

    @Test fun clearFencesLateResponse() = runTest {
        val cache = RankingCache<Int>()
        val old = async { cache.load("k") { delay(10); listOf(1) } }
        delay(1)
        cache.clear()
        cache.load("k") { listOf(2) }
        old.await()
        assertEquals(listOf(2), cache["k"])
    }
}
