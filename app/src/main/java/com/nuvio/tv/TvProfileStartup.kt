package com.nuvio.tv

internal fun canRememberTvProfile(
    enabled: Boolean,
    previouslySelected: Boolean,
    stillExists: Boolean,
    locksResolved: Boolean,
    locked: Boolean
): Boolean = enabled && previouslySelected && stillExists && locksResolved && !locked
