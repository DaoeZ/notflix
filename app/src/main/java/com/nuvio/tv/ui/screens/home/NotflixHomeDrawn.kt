package com.nuvio.tv.ui.screens.home

// Report the visible Home, including a resolved empty state. Never change the splash or focus.
internal fun notflixHomeDrawn(
    preferencesReady: Boolean,
    configured: Boolean,
    content: Boolean,
    pending: Boolean,
    error: Boolean
): Boolean = preferencesReady && (content || (!pending && (configured || error)))
