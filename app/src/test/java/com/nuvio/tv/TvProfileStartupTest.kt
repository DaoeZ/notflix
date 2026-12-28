package com.nuvio.tv

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TvProfileStartupTest {
    @Test fun onlyAnExplicitlyRememberedUnlockedProfileMaySkipSelection() {
        assertTrue(canRememberTvProfile(true, true, true, true, false))
        assertFalse(canRememberTvProfile(false, true, true, true, false))
        assertFalse(canRememberTvProfile(true, false, true, true, false))
        assertFalse(canRememberTvProfile(true, true, false, true, false))
        assertFalse(canRememberTvProfile(true, true, true, false, false))
        assertFalse(canRememberTvProfile(true, true, true, true, true))
    }

    @Test fun pickerWaitsOnlyWhileARememberedProfileMayStillOpen() {
        assertTrue(isRememberedProfilePending(true, false, false, false))
        assertTrue(isRememberedProfilePending(true, true, true, true))
        // Not remembered, locked or failed check, and slow network all show the picker.
        assertFalse(isRememberedProfilePending(false, false, false, false))
        assertFalse(isRememberedProfilePending(true, false, true, false))
        assertFalse(isRememberedProfilePending(true, false, false, true))
    }
}
