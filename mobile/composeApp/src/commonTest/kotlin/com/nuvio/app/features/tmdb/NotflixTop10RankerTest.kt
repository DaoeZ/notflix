package com.nuvio.app.features.tmdb

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NotflixTop10RankerTest {
    @Test
    fun aShortRankingIsCompletedWithoutRepeatingTitlesOrSagas() {
        fun title(id: Int, name: String) = com.nuvio.app.features.home.MetaPreview("tmdb:$id", "movie", name)
        val ranked = listOf(title(1, "Dune: Part One"), title(2, "Alpha"))
        val popular = listOf(title(2, "Alpha"), title(3, "Dune: Part Two")) + (4..40).map { title(it, "Movie$it") }
        val result = TmdbMetadataService.completeTop10(ranked, popular)
        assertEquals(listOf("tmdb:1", "tmdb:2", "tmdb:4", "tmdb:5"), result.take(4).map { it.id })
        assertEquals(20, result.size)
    }

    @Test
    fun anEmptyAnswerIsTriedAgainAndThenGivesUp() = kotlinx.coroutines.test.runTest {
        var calls = 0
        assertEquals(listOf(1), com.notflix.mobile.home.retryWhileEmpty { if (++calls < 3) error("offline") else listOf(1) })
        calls = 0
        assertEquals(emptyList(), com.notflix.mobile.home.retryWhileEmpty<Int> { calls++; emptyList() })
        assertEquals(4, calls)
    }

    @Test
    fun enforcesOnePerSagaAndCapsExclusivePlatformDominance() {
        val candidates = listOf(
            MobileTop10Candidate(1, "Dune: Part One", listOf("Netflix"), 1.9),
            MobileTop10Candidate(2, "Dune: Part Two", listOf("Netflix"), 1.8),
            MobileTop10Candidate(3, "Show A", listOf("Netflix"), 1.7),
            MobileTop10Candidate(4, "Show B", listOf("Netflix"), 1.6),
            MobileTop10Candidate(5, "Show C", listOf("Netflix"), 1.5),
            MobileTop10Candidate(6, "Show D", listOf("Netflix"), 1.4),
            MobileTop10Candidate(7, "Show E", listOf("Netflix"), 1.3),
            MobileTop10Candidate(8, "Prime Hit 1", listOf("Prime Video"), 1.2),
            MobileTop10Candidate(9, "Disney Hit 1", listOf("Disney+"), 1.1),
            MobileTop10Candidate(10, "HBO Hit 1", listOf("HBO Max"), 1.0),
            MobileTop10Candidate(11, "Apple Hit 1", listOf("Apple TV+"), 0.9),
            MobileTop10Candidate(12, "Sky Hit 1", listOf("SkyShowtime"), 0.8),
            MobileTop10Candidate(13, "Multi Hit 1", listOf("Netflix", "Prime Video"), 0.7),
        )
        val result = NotflixTop10Ranker.selectBalancedTop10(candidates, limit = 10, maxExclusivePerPlatform = 4)
        assertEquals(10, result.size)
        assertEquals(1, result.count { it.title.startsWith("Dune") })
        val netflixExclusive = result.count { it.platforms == listOf("Netflix") }
        assertTrue(netflixExclusive <= 4, "Expected <= 4 Netflix-exclusive titles, got $netflixExclusive")
        assertTrue(result.any { it.tmdbId == 13 })
    }

    @Test
    fun parsesLatestWeekMoviesAndSeriesFromNetflixTudumHtml() {
        val sample = """
            "PulseTop10ItemEntity:top10-old":{"__typename":"PulseTop10ItemEntity","weekEndDate":"2026-11-08","category":"MOVIES","weeklyRank":1,"top10":{"title":"Old Movie"}},
            "PulseTop10ItemEntity:top10-m1":{"__typename":"PulseTop10ItemEntity","weekEndDate":"2026-11-15","category":"MOVIES","weeklyRank":2,"top10":{"title":"The Good Lawyer"}},
            "PulseTop10ItemEntity:top10-m2":{"__typename":"PulseTop10ItemEntity","weekEndDate":"2026-11-15","category":"MOVIES","weeklyRank":1,"top10":{"title":"Collision Course"}},
            "PulseTop10ItemEntity:top10-s1":{"__typename":"PulseTop10ItemEntity","weekEndDate":"2026-11-15","category":"SERIES","weeklyRank":1,"top10":{"title":"Black Doves: Season 2"}},
            "PulseTop10ItemEntity:top10-s2":{"__typename":"PulseTop10ItemEntity","weekEndDate":"2026-11-15","category":"SERIES","weeklyRank":2,"top10":{"title":"Black Doves: Season 1"}},
            "PulseTop10ItemEntity:top10-s3":{"__typename":"PulseTop10ItemEntity","weekEndDate":"2026-11-15","category":"SERIES","weeklyRank":3,"top10":{"title":"Lupin: Part 4"}}
        """.trimIndent()
        val parsed = NotflixTop10Ranker.parseNetflixTudumHtml(sample)
        assertEquals(listOf("Collision Course", "The Good Lawyer"), parsed.movies)
        assertEquals(listOf("Black Doves", "Lupin"), parsed.series)
    }

    /** The real page carries its data inside a script, with every quote escaped. */
    @Test
    fun readsTheTudumPageWithEscapedQuotesAndLongEntries() {
        fun entry(id: String, rank: Int, title: String, filler: Int) =
            """"PulseTop10ItemEntity:top10-$id":{"__typename":"PulseTop10ItemEntity","weekEndDate":"2026-11-15","category":"MOVIES","weeklyRank":$rank,"filler":"${"\"".repeat(filler)}","top10":{"title":"$title"}},"""
        val page = "x".repeat(20_000) + entry("a", 2, "Second", 2_000) + "é".repeat(9_000) + entry("b", 1, "First", 0) + entry("c", 3, "Too far", 7_000)
        val expected = listOf("First", "Second")
        assertEquals(expected, NotflixTop10Ranker.parseNetflixTudumHtml(page).movies)
        assertEquals(expected, NotflixTop10Ranker.parseNetflixTudumHtml(page.replace("\"", "\\\"")).movies)
    }

    @Test
    fun penalizesOldCatalogMoviesComparedToRecentReleases() {
        val recent = NotflixTop10Ranker.recencyMultiplier(2026, isTv = false, currentYear = 2026)
        val old2012 = NotflixTop10Ranker.recencyMultiplier(2012, isTv = false, currentYear = 2026)
        val old2006 = NotflixTop10Ranker.recencyMultiplier(2006, isTv = false, currentYear = 2026)
        assertTrue(recent > 1.0 && old2012 < 0.3 && old2006 < 0.3)
        // A 2026 movie ranked lower on JustWatch still beats a 2012 catalog spike
        assertTrue(0.5 * recent > 1.0 * old2012)
    }
}
