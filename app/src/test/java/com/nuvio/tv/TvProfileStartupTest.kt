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
}
