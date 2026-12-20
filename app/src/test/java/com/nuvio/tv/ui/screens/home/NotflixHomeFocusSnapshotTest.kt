package com.nuvio.tv.ui.screens.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class NotflixHomeFocusSnapshotTest {
    private val saved = NotflixFocusRecord("r4", "t8", "c8", 8, 4)

    @Test fun reusesOneProjectionUntilContentChanges() {
        val source = List(20) { r ->
            NotflixDisplayRow("r$r", "s$r", "row", NotflixRowPhase.READY,
                List(40) { NotflixTile("t$it", "c$it", "title", null) })
        }
        val snapshot = NotflixFocusSnapshot(source)
        val first = snapshot.rows
        repeat(30) {
            assertSame(first, snapshot.rows)
            assertEquals(false, notflixFocusNeedsRepair(saved, snapshot.rows, true))
        }
        val changed = NotflixFocusSnapshot(source.reversed().map { it.copy(tiles = it.tiles.reversed()) })
        assertEquals(NotflixFocusResolution.Item(15, 31), resolveNotflixFocus(saved, changed.rows, true))
    }

    @Test fun lostRowSearchesForwardThenBackwardAndWaitsForPendingNeighbours() {
        val empty = NotflixFocusRow("empty", NotflixRowPhase.READY, emptyList())
        val left = empty.copy(key = "left", items = listOf(NotflixFocusItem("a", "a")))
        val right = left.copy(key = "right")
        val missing = saved.copy(rowIndex = 1)
        assertEquals(NotflixFocusResolution.Item(2, 0), resolveNotflixFocus(missing, listOf(left, empty, right), true))
        assertEquals(NotflixFocusResolution.Wait, resolveNotflixFocus(missing,
            listOf(left, empty.copy(phase = NotflixRowPhase.PENDING), right), true))
        assertEquals(NotflixFocusResolution.Item(0, 0), resolveNotflixFocus(saved, listOf(left, empty), true))
        assertEquals(NotflixFocusResolution.Top, resolveNotflixFocus(saved, emptyList(), true))
    }

    @Test fun loadWindowPreservesOrderAndClampsLookahead() {
        val keys = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("a", "b", "c"), notflixRowLoadWindow(keys, setOf("editorial")))
        assertEquals(listOf("b", "d", "e"), notflixRowLoadWindow(keys, setOf("d", "b"), Int.MAX_VALUE))
        assertEquals(listOf("b"), notflixRowLoadWindow(keys, setOf("b"), -1))
        assertEquals(emptyList<String>(), notflixRowLoadWindow(emptyList(), setOf("editorial")))
    }
}
