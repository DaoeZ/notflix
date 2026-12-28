package com.nuvio.tv.data.repository

import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.data.local.TraktAuthState
import com.nuvio.tv.data.remote.api.TraktApi
import com.nuvio.tv.data.remote.dto.trakt.TraktCalendarShowDto
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class CalendarRepositoryTest {

    private val traktApi = mockk<TraktApi>()
    private val authService = mockk<TraktAuthService>()
    private val tmdbService = mockk<TmdbService>(relaxed = true)

    private val moshi = Moshi.Builder().add(KotlinJsonAdapterFactory()).build()

    private fun repository(
        library: List<com.nuvio.tv.domain.model.LibraryEntry> = emptyList(),
        metaRepository: com.nuvio.tv.domain.repository.MetaRepository = mockk(relaxed = true),
        watched: List<com.nuvio.tv.domain.model.WatchProgress> = emptyList(),
        removed: Set<String> = emptySet()
    ) = CalendarRepository(
        traktApi = traktApi,
        traktAuthService = authService,
        tmdbService = tmdbService,
        libraryRepository = mockk<com.nuvio.tv.domain.repository.LibraryRepository> {
            every { libraryItems } returns kotlinx.coroutines.flow.flowOf(emptyList(), library)
        },
        metaRepository = metaRepository,
        watchProgressRepository = mockk {
            every { observeNextUpSeeds() } returns kotlinx.coroutines.flow.flowOf(watched)
            every { observeRemoteProgressLoaded() } returns kotlinx.coroutines.flow.flowOf(true)
            every { activeProviderContinueWatchingCutoffEpochMs(any(), any()) } returns null
            every { isDroppedShow(any()) } returns false
        },
        traktSettingsDataStore = mockk {
            every { dismissedNextUpKeys } returns kotlinx.coroutines.flow.flowOf(removed)
            every { continueWatchingDaysCap } returns kotlinx.coroutines.flow.flowOf(60)
        }
    )

    @Test
    fun `trakt connected and successful uses TRAKT and maps the dto`() = runTest {
        stubAuthorizedTrakt(Response.success(parseCalendar(SAMPLE_JSON)))

        val result = repository().upcoming(
            nuvioUpcoming = listOf(
                nuvioShow(contentId = "tt1234567", seriesName = "Sample Show", poster = "https://nuvio/p.jpg")
            ),
            now = Instant.parse("2026-11-14T10:00:00Z"),
            zone = ZoneId.of("Europe/Madrid")
        ).last()

        assertEquals(CalendarSource.TRAKT, result.source)
        assertFalse(result.traktFailed)
        assertEquals(2, result.entries.size)

        val entry = result.entries.first { it.contentId == "tt1234567" }
        assertEquals("Sample Show", entry.seriesName)
        assertEquals("https://nuvio/p.jpg", entry.poster)
        assertEquals(2, entry.season)
        assertEquals(5, entry.episode)
        assertEquals("The Test", entry.episodeTitle)
        assertTrue(entry.hasTime)
        assertEquals(Instant.parse("2026-11-15T21:00:00Z"), entry.airInstant)

        val tmdbOnly = result.entries.first { it.contentId == "777" }
        assertEquals(777, tmdbOnly.tmdbId)
        assertEquals(null, tmdbOnly.poster)

        coVerify(exactly = 1) {
            traktApi.getMyShowsCalendar("Bearer test", "2026-11-14", 30, "full")
        }
    }

    @Test
    fun `an empty trakt account keeps the release of a series saved in the list`() = runTest {
        stubAuthorizedTrakt(Response.success(emptyList()))
        val saved = mockk<com.nuvio.tv.domain.model.LibraryEntry> {
            every { id } returns "tt55"
            every { type } returns "series"
        }
        val video = mockk<com.nuvio.tv.domain.model.Video>(relaxed = true) {
            every { season } returns 1
            every { episode } returns 4
            every { released } returns "2026-11-18"
            every { title } returns "Four"
        }
        val meta = mockk<com.nuvio.tv.domain.model.Meta>(relaxed = true) {
            every { name } returns "Saved"
            every { imdbId } returns null
            every { videos } returns listOf(video)
        }
        val metaRepository = mockk<com.nuvio.tv.domain.repository.MetaRepository> {
            every { getMetaFromAllAddons(any(), any(), any()) } returns
                kotlinx.coroutines.flow.flowOf(com.nuvio.tv.core.network.NetworkResult.Success(meta))
        }

        val result = repository(listOf(saved), metaRepository).upcoming(
            now = Instant.parse("2026-11-14T10:00:00Z"),
            zone = ZoneId.of("Europe/Madrid")
        ).last()

        assertEquals(listOf("tt55"), result.entries.map { it.contentId })
        assertEquals(CalendarSource.NUVIO, result.source)
    }

    @Test
    fun `a series that is up to date gives the same releases with unaired next up on or off`() = runTest {
        every { authService.hasRequiredCredentials() } returns false
        fun seen(id: String) = mockk<com.nuvio.tv.domain.model.WatchProgress> {
            every { contentId } returns id
            every { contentType } returns "series"
            every { lastWatched } returns 5L
        }
        val video = mockk<com.nuvio.tv.domain.model.Video>(relaxed = true) {
            every { season } returns 1
            every { episode } returns 4
            every { released } returns "2026-11-18"
            every { title } returns "Four"
        }
        val meta = mockk<com.nuvio.tv.domain.model.Meta>(relaxed = true) {
            every { name } returns "Up to date"
            every { imdbId } returns null
            every { videos } returns listOf(video)
        }
        val metaRepository = mockk<com.nuvio.tv.domain.repository.MetaRepository> {
            every { getMetaFromAllAddons(any(), any(), any()) } returns
                kotlinx.coroutines.flow.flowOf(com.nuvio.tv.core.network.NetworkResult.Success(meta))
        }
        suspend fun releases(upcoming: List<CalendarNuvioShow>) =
            repository(emptyList(), metaRepository, listOf(seen("tt7"), seen("tt8")), removed = setOf("tt8"))
                .upcoming(nuvioUpcoming = upcoming, now = Instant.parse("2026-11-14T10:00:00Z"), zone = ZoneId.of("Europe/Madrid"))
                .last().entries.map { Triple(it.contentId, it.season, it.episode) }

        val off = releases(emptyList())
        val on = releases(listOf(nuvioShow("tt7", released = "2026-11-18").copy(episode = 4)))

        assertEquals(listOf(Triple("tt7", 1, 4)), off)
        assertEquals(off, on)
    }

    @Test
    fun `the same episode from trakt and from the saved series appears once`() {
        fun entry(id: String, name: String, tmdb: Int? = null, hasTime: Boolean = false) = CalendarEntry(
            contentId = id, seriesName = name, poster = null, season = 1, episode = 2, episodeTitle = null,
            airInstant = Instant.parse("2026-11-15T21:00:00Z"), hasTime = hasTime, tmdbId = tmdb
        )
        val result = calendarResult(
            trakt = listOf(entry("tt1", "House", tmdb = 9, hasTime = true), entry("tt2", "Other")),
            own = listOf(entry("tmdb:9", "La casa"), entry("tt3", "other")),
            traktFailed = false
        )
        assertEquals(listOf("tmdb:9", "tt2", "tt3"), result.entries.map { it.contentId })
        assertTrue(result.entries.first().hasTime)
        assertEquals(CalendarSource.BOTH, result.source)
    }

    @Test
    fun `trakt error falls back to NUVIO and marks the failure`() = runTest {
        stubAuthorizedTrakt(
            Response.error(500, "boom".toResponseBody("application/json".toMediaType()))
        )

        val result = repository().upcoming(
            nuvioUpcoming = listOf(
                nuvioShow(
                    contentId = "tt1234567",
                    seriesName = "Sample Show",
                    released = "2026-11-20"
                )
            ),
            now = Instant.parse("2026-11-14T10:00:00Z"),
            zone = ZoneId.of("Europe/Madrid")
        ).last()

        assertEquals(CalendarSource.NUVIO, result.source)
        assertTrue(result.traktFailed)
        assertEquals(listOf("tt1234567"), result.entries.map { it.contentId })
    }

    @Test
    fun `without account it uses NUVIO and never calls Trakt`() = runTest {
        every { authService.hasRequiredCredentials() } returns false
        coEvery { authService.getCurrentAuthState() } returns TraktAuthState()

        val result = repository().upcoming(
            nuvioUpcoming = listOf(nuvioShow(contentId = "tt1234567", seriesName = "Sample Show")),
            now = Instant.parse("2026-11-14T10:00:00Z"),
            zone = ZoneId.of("Europe/Madrid")
        ).last()

        assertEquals(CalendarSource.NUVIO, result.source)
        assertFalse(result.traktFailed)
        coVerify(exactly = 0) {
            authService.executeAuthorizedRequest<List<TraktCalendarShowDto>>(any())
        }
        coVerify(exactly = 0) {
            traktApi.getMyShowsCalendar(any(), any(), any(), any())
        }
    }

    @Test
    fun `configured but without a valid token also stays on NUVIO`() = runTest {
        every { authService.hasRequiredCredentials() } returns true
        coEvery { authService.getCurrentAuthState() } returns TraktAuthState(accessToken = "access")

        val result = repository().upcoming(
            nuvioUpcoming = listOf(nuvioShow(contentId = "tt1234567")),
            now = Instant.parse("2026-11-14T10:00:00Z"),
            zone = ZoneId.of("Europe/Madrid")
        ).last()

        assertEquals(CalendarSource.NUVIO, result.source)
        assertFalse(result.traktFailed)
        coVerify(exactly = 0) {
            traktApi.getMyShowsCalendar(any(), any(), any(), any())
        }
    }

    @Test
    fun `nuvio entries without a date are excluded and dates respect the local zone`() = runTest {
        every { authService.hasRequiredCredentials() } returns false
        coEvery { authService.getCurrentAuthState() } returns TraktAuthState()
        val zone = ZoneId.of("America/New_York")

        val result = repository().upcoming(
            nuvioUpcoming = listOf(
                nuvioShow(contentId = "tt1", released = null, releaseTimestamp = null),
                nuvioShow(contentId = "tt2", released = "2026-11-20", releaseTimestamp = null),
                nuvioShow(
                    contentId = "tt3",
                    released = null,
                    releaseTimestamp = Instant.parse("2026-11-21T02:00:00Z").toEpochMilli()
                )
            ),
            now = Instant.parse("2026-11-14T10:00:00Z"),
            zone = zone
        ).last()

        assertEquals(setOf("tt2", "tt3"), result.entries.map { it.contentId }.toSet())

        val dated = result.entries.first { it.contentId == "tt2" }
        assertFalse(dated.hasTime)
        assertEquals(LocalDate.of(2026, 11, 20), dated.airInstant.atZone(zone).toLocalDate())

        val instant = result.entries.first { it.contentId == "tt3" }
        assertTrue(instant.hasTime)
        assertEquals(LocalDate.of(2026, 11, 20), instant.airInstant.atZone(zone).toLocalDate())
    }

    @Test
    fun `a date-only release with a midnight timestamp keeps its local day`() = runTest {
        every { authService.hasRequiredCredentials() } returns false
        coEvery { authService.getCurrentAuthState() } returns TraktAuthState()
        val zone = ZoneId.of("America/New_York")

        // Caso real del pipeline: HomeViewModel rellena releaseTimestamp con
        // parseEpisodeReleaseInstant, que convierte la fecha sin hora en medianoche UTC.
        val result = repository().upcoming(
            nuvioUpcoming = listOf(
                nuvioShow(
                    contentId = "tt2",
                    released = "2026-11-20",
                    releaseTimestamp = Instant.parse("2026-11-20T00:00:00Z").toEpochMilli()
                )
            ),
            now = Instant.parse("2026-11-14T10:00:00Z"),
            zone = zone
        ).last()

        val dated = result.entries.single { it.contentId == "tt2" }
        assertFalse(dated.hasTime)
        assertEquals(LocalDate.of(2026, 11, 20), dated.airInstant.atZone(zone).toLocalDate())
    }

    private fun stubAuthorizedTrakt(response: Response<List<TraktCalendarShowDto>>) {
        every { authService.hasRequiredCredentials() } returns true
        coEvery { authService.getCurrentAuthState() } returns TraktAuthState(
            accessToken = "access",
            refreshToken = "refresh",
            createdAt = 1L,
            expiresIn = 3600
        )
        coEvery { authService.executeAuthorizedRequest<List<TraktCalendarShowDto>>(any()) } coAnswers {
            val call = firstArg<suspend (String) -> Response<List<TraktCalendarShowDto>>>()
            call("Bearer test")
        }
        coEvery { traktApi.getMyShowsCalendar(any(), any(), any(), any()) } returns response
    }

    private fun parseCalendar(json: String): List<TraktCalendarShowDto> {
        val type = Types.newParameterizedType(List::class.java, TraktCalendarShowDto::class.java)
        return checkNotNull(moshi.adapter<List<TraktCalendarShowDto>>(type).fromJson(json))
    }

    private fun nuvioShow(
        contentId: String,
        seriesName: String = "Nuvio Show",
        poster: String? = null,
        released: String? = null,
        releaseTimestamp: Long? = null
    ) = CalendarNuvioShow(
        contentId = contentId,
        seriesName = seriesName,
        poster = poster,
        season = 1,
        episode = 1,
        episodeTitle = "Nuvio episode",
        released = released,
        releaseTimestamp = releaseTimestamp
    )

    private companion object {
        val SAMPLE_JSON = """
            [
              {
                "first_aired": "2026-11-15T21:00:00.000Z",
                "episode": {
                  "season": 2,
                  "number": 5,
                  "title": "The Test",
                  "ids": { "trakt": 42, "tvdb": 7, "imdb": "tt999", "tmdb": 99 }
                },
                "show": {
                  "title": "Sample Show",
                  "year": 2025,
                  "ids": { "trakt": 1, "slug": "sample-show", "tvdb": 2, "imdb": "tt1234567", "tmdb": 555 }
                }
              },
              {
                "first_aired": "2026-11-16T03:00:00.000Z",
                "episode": { "season": 1, "number": 1, "title": "Pilot" },
                "show": {
                  "title": "TMDB Only",
                  "year": 2024,
                  "ids": { "trakt": 9, "slug": "tmdb-only", "tvdb": null, "imdb": null, "tmdb": 777 }
                }
              }
            ]
        """.trimIndent()
    }
}
