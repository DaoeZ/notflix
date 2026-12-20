package com.notflix.mobile.streams

import com.nuvio.app.features.streams.StreamItem

/**
 * GitHub #8: add-ons that search by name return another title with the same name ("Dune" 1984 for
 * Dune 2021). A source whose text names only years far from this title's is dropped; a source that
 * names no year, or this one (±1, TMDB and IMDb years can differ), is always kept.
 */
internal object NotflixStreamYearFilter {
    // A year standing alone: not part of "2000kbps", "x2019" or a longer number.
    private val yearRegex = Regex("""(?<![0-9A-Za-z])(19[0-9]{2}|20[0-9]{2})(?![0-9A-Za-z])""")

    private fun yearsIn(text: String): Set<Int> = yearRegex.findAll(text).map { it.value.toInt() }.toSet()

    /** The title's years from its release line ("2021", "2005–2013", "2024–"); null when it has none. */
    fun yearRange(releaseInfo: String?): IntRange? {
        val years = releaseInfo?.let { yearRegex.findAll(it).map { m -> m.value.toInt() }.toList() }.orEmpty()
        val start = years.firstOrNull() ?: return null
        val ongoing = years.size == 1 && releaseInfo.orEmpty().trimEnd().let { it.endsWith("-") || it.endsWith("–") }
        val end = when {
            years.size > 1 -> years.last()
            ongoing -> Int.MAX_VALUE - 1
            else -> start
        }
        return (start - 1)..(end + 1)
    }

    fun keep(stream: StreamItem, range: IntRange, title: String): Boolean {
        val text = listOfNotNull(stream.name, stream.title, stream.description, stream.behaviorHints.filename)
            .joinToString(" ")
        // Years in the title itself ("1917", "Blade Runner 2049") say nothing about the release.
        val years = yearsIn(text) - yearsIn(title)
        return years.isEmpty() || years.any { it in range }
    }

    fun filter(streams: List<StreamItem>, range: IntRange?, title: String?): List<StreamItem> =
        if (range == null || title == null) streams else streams.filter { keep(it, range, title) }
}
