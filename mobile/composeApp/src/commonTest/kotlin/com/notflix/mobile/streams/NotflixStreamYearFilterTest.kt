package com.notflix.mobile.streams

import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NotflixStreamYearFilterTest {
    private fun stream(text: String) = StreamItem(name = "Addon 1080p", description = text, addonName = "A", addonId = "a")

    @Test
    fun `a source of the same name from another year is dropped`() {
        val range = NotflixStreamYearFilter.yearRange("2021")!!
        assertTrue(NotflixStreamYearFilter.keep(stream("Dune.2021.2160p.WEB-DL"), range, "Dune"))
        assertTrue(NotflixStreamYearFilter.keep(stream("Dune (2022) 1080p"), range, "Dune"))
        assertFalse(NotflixStreamYearFilter.keep(stream("Dune.1984.1080p.BluRay"), range, "Dune"))
    }

    @Test
    fun `sources without a year and years inside the title are kept`() {
        assertTrue(NotflixStreamYearFilter.keep(stream("Dune 1080p 2000kbps x264"), NotflixStreamYearFilter.yearRange("2021")!!, "Dune"))
        assertTrue(NotflixStreamYearFilter.keep(stream("1917.1080p.BluRay"), NotflixStreamYearFilter.yearRange("2019")!!, "1917"))
        assertTrue(NotflixStreamYearFilter.keep(stream("Blade.Runner.2049.2017.2160p"), NotflixStreamYearFilter.yearRange("2017")!!, "Blade Runner 2049"))
    }

    @Test
    fun `release lines become year ranges`() {
        assertEquals(2004..2014, NotflixStreamYearFilter.yearRange("2005–2013"))
        assertEquals(2023, NotflixStreamYearFilter.yearRange("2024–")!!.first)
        assertNull(NotflixStreamYearFilter.yearRange(null))
        val all = listOf(stream("Dune.1984"))
        assertEquals(all, NotflixStreamYearFilter.filter(all, null, "Dune"))
    }
}
