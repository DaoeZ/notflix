package com.nuvio.tv.ui.screens.stream

import com.nuvio.tv.domain.model.Stream
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotflixStreamYearFilterTest {
    private fun stream(text: String) = Stream(
        name = "Addon 1080p", title = null, description = text, url = null, ytId = null, infoHash = null,
        fileIdx = null, externalUrl = null, behaviorHints = null, addonName = "A", addonLogo = null
    )

    @Test
    fun sameNameFromAnotherYearIsDropped() {
        val range = NotflixStreamYearFilter.yearRange("2021")!!
        assertTrue(NotflixStreamYearFilter.keep(stream("Dune.2021.2160p.WEB-DL"), range, "Dune"))
        assertTrue(NotflixStreamYearFilter.keep(stream("Dune (2022) 1080p"), range, "Dune"))
        assertFalse(NotflixStreamYearFilter.keep(stream("Dune.1984.1080p.BluRay"), range, "Dune"))
    }

    @Test
    fun noYearAndTitleYearsAreKept() {
        assertTrue(NotflixStreamYearFilter.keep(stream("Dune 1080p 2000kbps"), NotflixStreamYearFilter.yearRange("2021")!!, "Dune"))
        assertTrue(NotflixStreamYearFilter.keep(stream("1917.1080p"), NotflixStreamYearFilter.yearRange("2019")!!, "1917"))
        assertNull(NotflixStreamYearFilter.yearRange(null))
    }
}
