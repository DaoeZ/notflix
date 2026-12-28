package com.notflix.mobile.calendar

import com.notflix.mobile.home.notflixLocalEpochDay
import com.notflix.mobile.streams.NotflixProfileContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import com.nuvio.app.features.addons.httpGetTextWithHeaders
import com.nuvio.app.features.trakt.TraktAuthRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import com.nuvio.app.features.watchprogress.parseReleaseDateToEpochMs
import com.nuvio.app.core.time.parseEpisodeReleaseLocalDate
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.notifications.isSeriesLibraryType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The TV's calendar window: today included, today + 30 left out. */
const val CALENDAR_WINDOW_DAYS = 30

enum class CalendarSource { TRAKT, NUVIO, BOTH }

/** One release, already normalised from Trakt or from Nuvio's upcoming episodes (the TV's `CalendarEntry`). */
data class CalendarEntry(
    val contentId: String,
    val seriesName: String,
    val poster: String?,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?,
    /** Local day (days since 1970-01-01). */
    val epochDay: Long,
    /** The instant, only when the release has a time. */
    val airEpochMs: Long?,
    val contentType: String = "series",
    val tmdbId: Int? = null,
    val imdbId: String? = null,
)

data class CalendarDay(val epochDay: Long, val entries: List<CalendarEntry>)

data class CalendarResult(val source: CalendarSource, val entries: List<CalendarEntry>, val traktFailed: Boolean = false)

/** Nuvio's upcoming episodes, given by the Home (the same data as «Airing this week», as on the TV). */
internal object NotflixCalendarState {
    var owner by mutableStateOf<NotflixProfileContext?>(null)
    val upcoming = MutableStateFlow<List<ContinueWatchingItem>>(emptyList())
    /** Type and id of the series with a watched episode, the latest first. */
    val watched = MutableStateFlow<List<Pair<String, String>>>(emptyList())

    fun clear() {
        owner = null
        upcoming.value = emptyList()
        watched.value = emptyList()
    }
}

/**
 * The TV's `CalendarRepository`: the releases of the connected Trakt account together with those of the
 * shows followed in Notflix. Without a token Trakt is not called.
 */
object NotflixCalendar {
    private val json = Json { ignoreUnknownKeys = true }

    /** What is known so far, again each time Trakt or one more series answers; it ends with the last one. */
    fun upcoming(
        nuvioUpcoming: List<ContinueWatchingItem>,
        todayIsoDate: String,
        watched: List<Pair<String, String>> = emptyList(),
        localDay: (Long) -> Long = ::notflixLocalEpochDay,
    ): Flow<CalendarResult> {
        val next = nuvioUpcoming.mapNotNull { it.toCalendarEntry(localDay) }
        return combine(
            flow { emit(TraktReleases()); emit(traktReleases(nuvioUpcoming, todayIsoDate, localDay)) },
            followedEpisodes(nuvioUpcoming, watched, todayIsoDate),
        ) { trakt, followed -> calendarResult(trakt.entries, mergeEntries(next, followed), trakt.failed) }
            .flowOn(Dispatchers.Default)
            .conflate()
    }

    private class TraktReleases(val entries: List<CalendarEntry> = emptyList(), val failed: Boolean = false)

    private suspend fun traktReleases(
        nuvioUpcoming: List<ContinueWatchingItem>,
        todayIsoDate: String,
        localDay: (Long) -> Long,
    ): TraktReleases {
        if (!TraktAuthRepository.isAuthenticated.value) return TraktReleases()
        return try {
            val headers = TraktAuthRepository.authorizedHeaders() ?: return TraktReleases(failed = true)
            val body = httpGetTextWithHeaders(
                "https://api.trakt.tv/calendars/my/shows/$todayIsoDate/$CALENDAR_WINDOW_DAYS?extended=full",
                headers,
            )
            val byId = nuvioUpcoming.associateBy { it.parentMetaId }
            TraktReleases(json.decodeFromString<List<TraktCalendarShow>>(body).mapNotNull { it.toCalendarEntry(byId, localDay) })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            TraktReleases(failed = true)
        }
    }

    /**
     * Tester 20-12, «calendar still not working»: each followed series (My List, Continue Watching and the
     * ones already watched) gives its episodes of the window from its add-on metadata, as the release
     * notifications read them.
     *
     * shortcut: at most [MAX_FOLLOWED_SERIES] watched series and as many of My List, one metadata read each
     * (cached by the details repository); move to a background index if libraries of hundreds of series are slow.
     */
    private fun followedEpisodes(
        nuvioUpcoming: List<ContinueWatchingItem>,
        watched: List<Pair<String, String>>,
        todayIsoDate: String,
    ): Flow<List<CalendarEntry>> = channelFlow {
        val today = epochDayOf(todayIsoDate) ?: return@channelFlow
        LibraryRepository.ensureLoaded()
        // A list kept in Trakt or another service arrives later than the screen.
        withTimeoutOrNull(5_000L) {
            LibraryRepository.uiState.first { it.items.isNotEmpty() || (it.isLoaded && !it.isLoading) }
        }
        val fromLibrary = LibraryRepository.uiState.value.items
            .map { it.type to it.id }
        // Next-up items change with «Show unaired next up»: they go last, so the limit keeps the same series either way.
        val (nextUp, started) = nuvioUpcoming.partition { it.isNextUp }
        val fromWatching = started.map { it.parentMetaType.ifBlank { "series" } to it.parentMetaId } + watched +
            nextUp.map { it.parentMetaType.ifBlank { "series" } to it.parentMetaId }
        val shows = (fromWatching.followedSeries() + fromLibrary.followedSeries()).distinctBy { it.second }
        if (shows.isEmpty()) return@channelFlow
        AddonRepository.initialize()
        withTimeoutOrNull(10_000L) { AddonRepository.awaitManifestsLoaded() }
        val semaphore = Semaphore(4)
        shows.forEach { (type, id) ->
            launch { semaphore.withPermit { send(episodesOf(type, id, today)) } }
        }
    }.runningFold(emptyList<CalendarEntry>()) { all, episodes -> all + episodes }

    private fun List<Pair<String, String>>.followedSeries() =
        filter { (type, id) -> id.isNotBlank() && isSeriesLibraryType(type) }
            .distinctBy { it.second }.take(MAX_FOLLOWED_SERIES)

    private suspend fun episodesOf(type: String, id: String, today: Long): List<CalendarEntry> {
        // The other series are already on screen, so a slow add-on gets more time here than on Home.
        val meta = runCatching { MetaDetailsRepository.fetch(type = type, id = id, addonTimeoutMs = 10_000L) }
            .getOrNull() ?: return emptyList()
        return meta.videos.mapNotNull { video ->
            if (video.season == null && video.episode == null) return@mapNotNull null
            if (video.season == 0) return@mapNotNull null
            val day = parseEpisodeReleaseLocalDate(video.released)?.let(::epochDayOf) ?: return@mapNotNull null
            if (day < today || day >= today + CALENDAR_WINDOW_DAYS) return@mapNotNull null
            CalendarEntry(
                contentId = id,
                seriesName = meta.name.ifBlank { id },
                poster = meta.poster,
                season = video.season,
                episode = video.episode,
                episodeTitle = video.title.trim().takeIf { it.isNotEmpty() },
                epochDay = day,
                airEpochMs = null,
                contentType = type,
                imdbId = meta.imdbId,
            )
        }
    }

    private const val MAX_FOLLOWED_SERIES = 60
}

internal fun calendarResult(trakt: List<CalendarEntry>, own: List<CalendarEntry>, traktFailed: Boolean) = CalendarResult(
    source = when {
        trakt.isEmpty() -> CalendarSource.NUVIO
        own.isEmpty() -> CalendarSource.TRAKT
        else -> CalendarSource.BOTH
    },
    entries = mergeEntries(trakt, own),
    traktFailed = traktFailed,
)

/**
 * Trakt and Notflix can name the same episode with different ids (IMDb, TMDB…): it stays once. The second
 * list gives the title as the user has it saved, the first one its release time.
 */
internal fun mergeEntries(first: List<CalendarEntry>, second: List<CalendarEntry>): List<CalendarEntry> {
    val merged = ArrayList<CalendarEntry>()
    val byId = HashMap<String, Int>()
    val byName = HashMap<String, Int>()
    (first + second).forEach { entry ->
        val episode = "|${entry.season ?: 0}|${entry.episode ?: 0}"
        val ids = listOfNotNull(entry.contentId, entry.imdb(), entry.tmdbId?.let { "tmdb:$it" }).map { it + episode }
        val name = entry.seriesName.trim().lowercase() + episode
        // Same name with the same kind of id but another value: two different shows.
        val known = ids.firstNotNullOfOrNull { byId[it] }
            ?: byName[name]?.takeIf {
                idKind(merged[it].contentId) != idKind(entry.contentId) && (merged[it].imdb() == null || entry.imdb() == null)
            }
        val index = known ?: merged.size
        if (known == null) merged += entry else merged[known] = merged[known].joinedWith(entry)
        ids.forEach { byId.getOrPut(it) { index } }
        byName.getOrPut(name) { index }
    }
    return merged
}

private fun idKind(contentId: String) = contentId.takeWhile { it.isLetter() }

private fun CalendarEntry.imdb() = imdbId ?: contentId.takeIf { it.startsWith("tt") }

private fun CalendarEntry.joinedWith(other: CalendarEntry) = other.copy(
    poster = other.poster?.takeIf { it.isNotBlank() } ?: poster,
    episodeTitle = other.episodeTitle ?: episodeTitle,
    epochDay = if (airEpochMs != null) epochDay else other.epochDay,
    airEpochMs = airEpochMs ?: other.airEpochMs,
    tmdbId = other.tmdbId ?: tmdbId,
    imdbId = other.imdb() ?: imdb(),
)

/** By local day, inside [today, today + days); by time and then by series. */
fun groupByLocalDay(entries: List<CalendarEntry>, today: Long, days: Int = CALENDAR_WINDOW_DAYS): List<CalendarDay> =
    entries.filter { it.epochDay >= today && it.epochDay < today + days }
        .groupBy { it.epochDay }
        .entries.sortedBy { it.key }
        .map { (day, list) ->
            CalendarDay(day, list.sortedWith(compareBy<CalendarEntry> { it.airEpochMs ?: (it.epochDay * 86_400_000L) }.thenBy { it.seriesName.lowercase() }))
        }

private val dateOnly = Regex("""\d{4}-\d{2}-\d{2}""")

/** Days since 1970-01-01 of an ISO date (Howard Hinnant's days-from-civil). */
internal fun epochDayOf(isoDate: String): Long? {
    if (!dateOnly.matches(isoDate)) return null
    var y = isoDate.substring(0, 4).toLong()
    val m = isoDate.substring(5, 7).toLong()
    val d = isoDate.substring(8, 10).toLong()
    if (m !in 1..12 || d !in 1..31) return null
    val leap = y % 4 == 0L && (y % 100 != 0L || y % 400 == 0L)
    val days = when (m) {
        2L -> if (leap) 29 else 28
        4L, 6L, 9L, 11L -> 30
        else -> 31
    }
    if (d > days) return null
    if (m <= 2) y -= 1
    val era = y.floorDiv(400)
    val yoe = y - era * 400
    val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    return era * 146_097 + doe - 719_468
}

/**
 * A Nuvio upcoming episode. A date without time stays that local day (not moved to the day before
 * west of UTC); a real instant is kept as it is (the TV's rule).
 */
internal fun ContinueWatchingItem.toCalendarEntry(localDay: (Long) -> Long): CalendarEntry? {
    if (!isNextUp) return null
    val id = parentMetaId.trim().takeIf { it.isNotEmpty() } ?: return null
    val raw = released?.trim().orEmpty()
    val day: Long
    val at: Long?
    val dateDay = epochDayOf(raw)
    if (dateDay != null) {
        day = dateDay
        at = null
    } else {
        val ms = parseReleaseDateToEpochMs(raw) ?: return null
        day = localDay(ms)
        at = ms.takeIf { raw.contains('T') }
    }
    return CalendarEntry(
        contentId = id,
        seriesName = title.trim().ifEmpty { id },
        poster = poster ?: imageUrl,
        season = seasonNumber,
        episode = episodeNumber,
        episodeTitle = episodeTitle?.trim()?.takeIf { it.isNotEmpty() },
        epochDay = day,
        airEpochMs = at,
        contentType = parentMetaType.ifBlank { "series" },
    )
}

/** A release of Trakt's «calendars/my/shows» (`first_aired` is an ISO instant in UTC). */
@Serializable
internal data class TraktCalendarShow(
    @SerialName("first_aired") val firstAired: String? = null,
    val episode: Episode? = null,
    val show: Show? = null,
) {
    @Serializable
    data class Episode(val season: Int? = null, val number: Int? = null, val title: String? = null)

    @Serializable
    data class Show(val title: String? = null, val ids: Ids? = null)

    @Serializable
    data class Ids(val trakt: Long? = null, val slug: String? = null, val imdb: String? = null, val tmdb: Int? = null)

    /** Poster from the matching Nuvio show; otherwise none (the TV then asks TMDB for it). */
    fun toCalendarEntry(nuvioById: Map<String, ContinueWatchingItem>, localDay: (Long) -> Long): CalendarEntry? {
        val aired = firstAired?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val ms = parseReleaseDateToEpochMs(aired) ?: return null
        val ids = show?.ids
        val imdb = ids?.imdb?.trim()?.takeIf { it.isNotEmpty() }
        val contentId = imdb
            ?: ids?.tmdb?.let { "tmdb:$it" }
            ?: ids?.trakt?.let { "trakt:$it" }
            ?: return null
        val match = imdb?.let { nuvioById[it] } ?: nuvioById[contentId]
        val name = show?.title?.trim()?.takeIf { it.isNotEmpty() } ?: match?.title ?: ids?.slug ?: contentId
        return CalendarEntry(
            contentId = contentId,
            seriesName = name,
            poster = match?.poster,
            season = episode?.season,
            episode = episode?.number,
            episodeTitle = episode?.title?.trim()?.takeIf { it.isNotEmpty() },
            epochDay = localDay(ms),
            airEpochMs = ms.takeIf { aired.contains('T') },
            tmdbId = ids?.tmdb,
            imdbId = imdb,
        )
    }
}
