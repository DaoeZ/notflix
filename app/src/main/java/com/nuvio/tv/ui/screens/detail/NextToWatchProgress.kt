package com.nuvio.tv.ui.screens.detail

import com.nuvio.tv.domain.model.WatchProgress
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** A film may be saved under "tmdb:…" and opened as "tt…", or the other way round: the newest entry wins. */
internal fun newestMovieProgress(
    ids: List<String>,
    progressFor: (String) -> Flow<WatchProgress?>
): Flow<WatchProgress?> =
    combine(ids.map(progressFor)) { entries -> entries.filterNotNull().maxByOrNull { it.lastWatched } }

internal fun resolveNextToWatchLatestProgress(
    latestProgress: WatchProgress?,
    progressEntries: Collection<WatchProgress>,
    isResumable: (WatchProgress) -> Boolean
): WatchProgress? {
    val resumeOverride = progressEntries
        .filter(isResumable)
        .maxWithOrNull(
            compareByDescending<WatchProgress> { it.lastWatched }
                .thenByDescending { it.season ?: 0 }
                .thenByDescending { it.episode ?: 0 }
        )
    return when {
        resumeOverride != null && (
            latestProgress == null ||
                !isResumable(latestProgress) ||
                resumeOverride.lastWatched >= latestProgress.lastWatched
            ) -> resumeOverride
        else -> latestProgress
    }
}
