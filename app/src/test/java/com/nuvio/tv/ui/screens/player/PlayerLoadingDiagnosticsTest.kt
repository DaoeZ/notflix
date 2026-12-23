package com.nuvio.tv.ui.screens.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerLoadingDiagnosticsTest {

    @Test
    fun `an automatic restart without a picture keeps the same wait`() {
        assertTrue(continuesLoadingWait("https://a/film.mkv", "https://a/film.mkv", hasRenderedFirstFrame = false))
    }

    @Test
    fun `a new stream, a first start or a film that already played starts a new wait`() {
        assertFalse(continuesLoadingWait("https://a/film.mkv", "https://a/other.mkv", hasRenderedFirstFrame = false))
        assertFalse(continuesLoadingWait(null, "https://a/film.mkv", hasRenderedFirstFrame = false))
        assertFalse(continuesLoadingWait("", "", hasRenderedFirstFrame = false))
        assertFalse(continuesLoadingWait("https://a/film.mkv", "https://a/film.mkv", hasRenderedFirstFrame = true))
    }

    @Test
    fun `the report button counts from the first start`() {
        assertEquals(LOADING_ISSUE_REPORT_DELAY_MS, loadingReportDelayMs(startedAtMs = 1_000L, nowMs = 1_000L))
        assertEquals(3_000L, loadingReportDelayMs(startedAtMs = 1_000L, nowMs = 1_000L + LOADING_ISSUE_REPORT_DELAY_MS - 3_000L))
        assertEquals(0L, loadingReportDelayMs(startedAtMs = 1_000L, nowMs = 90_000L))
    }
}
