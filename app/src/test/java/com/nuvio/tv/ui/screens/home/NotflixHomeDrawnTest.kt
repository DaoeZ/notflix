package com.nuvio.tv.ui.screens.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotflixHomeDrawnTest {
    @Test fun visibleContentDoesNotWaitForBackgroundRows() {
        assertTrue(notflixHomeDrawn(true, true, true, true, false))
        assertFalse(notflixHomeDrawn(false, true, true, false, false))
    }

    @Test fun placeholdersAreNotFinishedContent() {
        assertFalse(notflixHomeDrawn(true, false, false, false, false))
        assertFalse(notflixHomeDrawn(true, true, false, true, false))
    }

    @Test fun resolvedEmptyAndErrorScreensCompleteStartup() {
        assertTrue(notflixHomeDrawn(true, true, false, false, false))
        assertTrue(notflixHomeDrawn(true, false, false, false, true))
    }
}
