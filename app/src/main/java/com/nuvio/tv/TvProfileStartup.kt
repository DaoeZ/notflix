package com.nuvio.tv

internal fun canRememberTvProfile(
    enabled: Boolean,
    previouslySelected: Boolean,
    stillExists: Boolean,
    locksResolved: Boolean,
    locked: Boolean
): Boolean = enabled && previouslySelected && stillExists && locksResolved && !locked

/** True while a remembered profile may still open by itself, so the profile picker must not flash. */
internal fun isRememberedProfilePending(
    remembered: Boolean,
    autoSelecting: Boolean,
    locksChecked: Boolean,
    timedOut: Boolean
): Boolean = autoSelecting || (remembered && !locksChecked && !timedOut)
