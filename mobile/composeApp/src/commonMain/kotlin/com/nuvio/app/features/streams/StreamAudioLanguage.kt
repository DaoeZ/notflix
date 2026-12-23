package com.nuvio.app.features.streams

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import com.notflix.mobile.streams.NotflixStreamPriority
import com.notflix.mobile.streams.audioLanguagesFor
import com.notflix.mobile.streams.normalizeAudioLanguageCodes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/** F2: a list's groups with the sources in a preferred audio language first, and those sources. */
internal data class AudioFirstStreams(
    val groups: List<AddonStreamGroup>,
    val preferred: Set<StreamItem> = emptySet(),
)

private class LastAudioFirst(val groups: List<AddonStreamGroup>, val codes: Set<String>, val result: AudioFirstStreams)

// Main thread only. Coming back from the player shows the ordered list from the first frame.
private var lastAudioFirst: LastAudioFirst? = null

/**
 * Reads the sources in the background and keeps the previous list until the new one is ready: a film
 * can bring hundreds of sources, and reading them while drawing froze the iPhone.
 */
@Composable
internal fun rememberAudioFirstStreams(groups: List<AddonStreamGroup>, codes: Set<String>): AudioFirstStreams {
    if (codes.isEmpty()) return AudioFirstStreams(groups)
    val latest by rememberUpdatedState(groups)
    val ordered by produceState(
        initialValue = lastAudioFirst?.takeIf { it.codes == codes && it.groups == groups }?.result
            ?: AudioFirstStreams(groups),
        codes,
    ) {
        val known = HashMap<StreamItem, Boolean>()
        snapshotFlow { latest }.collectLatest { current ->
            val result = withContext(Dispatchers.Default) { audioFirstStreams(current, codes, known) }
            lastAudioFirst = LastAudioFirst(current, codes, result)
            value = result
        }
    }
    return ordered
}

/** The audio languages of each source, read in the background; a source not read yet is missing. */
@Composable
internal fun rememberSourceAudio(
    streams: List<StreamItem>,
): Map<StreamItem, NotflixStreamPriority.PriorityAudioClassification> {
    val audio by produceState(
        emptyMap<StreamItem, NotflixStreamPriority.PriorityAudioClassification>(), streams,
    ) {
        value = withContext(Dispatchers.Default) {
            streams.associateWith { stream ->
                ensureActive()
                NotflixStreamPriority.classifyPriorityAudio(stream)
            }
        }
    }
    return audio
}

/** Stable reorder; the add-on order is kept inside each half. [known] keeps what was already read. */
internal suspend fun audioFirstStreams(
    groups: List<AddonStreamGroup>,
    codes: Set<String>,
    known: MutableMap<StreamItem, Boolean> = HashMap(),
): AudioFirstStreams {
    val wanted = audioLanguagesFor(normalizeAudioLanguageCodes(codes))
    val preferred = HashSet<StreamItem>()
    val ordered = groups.map { group ->
        val (first, rest) = group.streams.partition { stream ->
            coroutineContext.ensureActive()
            known.getOrPut(stream) {
                NotflixStreamPriority.classifyPriorityAudio(stream, among = wanted).languages.isNotEmpty()
            }
        }
        preferred += first
        if (first.isEmpty() || rest.isEmpty()) group else group.copy(streams = first + rest)
    }
    return AudioFirstStreams(ordered, preferred)
}
