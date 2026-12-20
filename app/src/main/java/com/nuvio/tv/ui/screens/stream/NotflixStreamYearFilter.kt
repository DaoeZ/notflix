package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.AddonStreams
import com.nuvio.tv.domain.model.Stream

/**
 * GitHub #8 (same rule as the phone): add-ons that search by name return another title with the same
 * name ("Dune" 1984 for Dune 2021). A source whose text names only years far from this title's is
 * dropped; one that names no year, or this one (±1, TMDB and IMDb years can differ), is kept.
 */
internal object NotflixStreamYearFilter {
    // A year standing alone: not part of "2000kbps", "x2019" or a longer number.
    private val yearRegex = Regex("""(?<![0-9A-Za-z])(19[0-9]{2}|20[0-9]{2})(?![0-9A-Za-z])""")

    private fun yearsIn(text: String): Set<Int> = yearRegex.findAll(text).map { it.value.toInt() }.toSet()

    /** The movie's year from its release line ("2021"); null when it has none. */
    fun yearRange(releaseInfo: String?): IntRange? =
        releaseInfo?.let { yearRegex.find(it)?.value?.toInt() }?.let { (it - 1)..(it + 1) }

    fun keep(stream: Stream, range: IntRange, title: String): Boolean {
        val text = listOfNotNull(stream.name, stream.title, stream.description, stream.behaviorHints?.filename)
            .joinToString(" ")
        // Years in the title itself ("1917", "Blade Runner 2049") say nothing about the release.
        val years = yearsIn(text) - yearsIn(title)
        return years.isEmpty() || years.any { it in range }
    }

    fun filter(groups: List<AddonStreams>, range: IntRange?, title: String?): List<AddonStreams> =
        if (range == null || title.isNullOrBlank()) groups
        else groups.map { group -> group.copy(streams = group.streams.filter { keep(it, range, title) }) }
}
