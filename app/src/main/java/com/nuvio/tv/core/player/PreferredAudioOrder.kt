package com.nuvio.tv.core.player

import com.nuvio.tv.core.player.StreamAutoPlaySelector.priorityFilename
import com.nuvio.tv.domain.model.Stream
import java.util.concurrent.ConcurrentHashMap

/**
 * F2: sources that name a preferred audio language go first; the add-on order is kept inside each
 * group. The list is sorted again on every add-on answer and badge batch, so each source's text is
 * read only once.
 */
internal class PreferredAudioOrder(private val codes: Set<String> = emptySet()) {
    private val known = ConcurrentHashMap<List<String?>, Boolean>()

    /** Reads the sources ahead, off the main thread, so that [order] only has to look them up. */
    fun read(streams: List<Stream>) {
        if (codes.isNotEmpty()) streams.forEach { isPreferred(it) }
    }

    fun order(streams: List<Stream>): List<Stream> {
        if (codes.isEmpty() || streams.size < 2) return streams
        val (preferred, rest) = streams.partition(::isPreferred)
        return if (preferred.isEmpty() || rest.isEmpty()) streams else preferred + rest
    }

    private fun isPreferred(stream: Stream): Boolean =
        known.getOrPut(listOf(stream.name, stream.title, stream.description, stream.priorityFilename())) {
            StreamAutoPlaySelector.matchesAudioLanguages(stream, codes)
        }
}
