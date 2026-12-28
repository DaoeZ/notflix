package com.nuvio.tv.data.repository

import com.nuvio.tv.core.network.NetworkResult
import com.nuvio.tv.core.tmdb.TmdbService
import com.nuvio.tv.core.util.parseEpisodeReleaseLocalDate
import com.nuvio.tv.core.util.parseEpisodeReleaseInstant
import com.nuvio.tv.data.local.TraktSettingsDataStore
import com.nuvio.tv.data.remote.api.TraktApi
import com.nuvio.tv.data.remote.dto.trakt.TraktCalendarShowDto
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import javax.inject.Singleton
import com.nuvio.tv.domain.repository.LibraryRepository
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.domain.repository.WatchProgressRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withTimeoutOrNull

private const val MAX_FOLLOWED_SERIES = 60
private val SERIES_TYPES = setOf("series", "tv", "anime")

/** Ventana del calendario: hoy incluido, hoy + 30 excluido (igual que la fila «En emisión»). */
const val CALENDAR_WINDOW_DAYS = 30

enum class CalendarSource { TRAKT, NUVIO, BOTH }

/**
 * Un estreno del calendario, ya normalizado desde Trakt o desde las series de Nuvio.
 * [contentId] es el id con el que se abre la ficha (IMDb si existe; si no, TMDB o el id de Nuvio).
 */
data class CalendarEntry(
    val contentId: String,
    val seriesName: String,
    val poster: String?,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?,
    val airInstant: Instant,
    val hasTime: Boolean,
    val contentType: String = "series",
    val tmdbId: Int? = null,
    val ageRating: String? = null,
    val imdbId: String? = null
)

/** Un día local con al menos un estreno, ordenado por hora. */
data class CalendarDay(
    val date: LocalDate,
    val entries: List<CalendarEntry>
)

data class CalendarResult(
    val source: CalendarSource,
    val entries: List<CalendarEntry>,
    /** Trakt estaba conectado pero falló; solo salen las series de Notflix. */
    val traktFailed: Boolean = false
)

/**
 * Una serie de «Continuar viendo», proyectada sin red. Con fecha es un episodio aún no emitido; sin ella
 * solo dice que se sigue la serie, y sus estrenos salen de los metadatos.
 */
data class CalendarNuvioShow(
    val contentId: String,
    val seriesName: String,
    val poster: String?,
    val season: Int?,
    val episode: Int?,
    val episodeTitle: String?,
    val released: String?,
    val releaseTimestamp: Long?,
    val contentType: String = "series",
    val ageRating: String? = null
)

/**
 * Junta los estrenos de la cuenta de Trakt con los de las series que se siguen en Notflix (encargo
 * 28-12: una cuenta de Trakt vacía dejaba el calendario vacío). Sin token no se llama a Trakt.
 */
@Singleton
class CalendarRepository @Inject constructor(
    private val traktApi: TraktApi,
    private val traktAuthService: TraktAuthService,
    private val tmdbService: TmdbService,
    private val libraryRepository: LibraryRepository,
    private val metaRepository: MetaRepository,
    private val watchProgressRepository: WatchProgressRepository,
    private val traktSettingsDataStore: TraktSettingsDataStore
) {
    /** Lo que se sabe hasta el momento, otra vez cada vez que contesta Trakt o una serie más; acaba con la última. */
    fun upcoming(
        days: Int = CALENDAR_WINDOW_DAYS,
        nuvioUpcoming: List<CalendarNuvioShow> = emptyList(),
        now: Instant = Instant.now(),
        zone: ZoneId = ZoneId.systemDefault()
    ): Flow<CalendarResult> {
        val next = nuvioUpcoming.mapNotNull { it.toCalendarEntry(zone) }
        return combine(
            flow<TraktOutcome> {
                emit(TraktOutcome.Unavailable)
                emit(loadTrakt(days = days, now = now, zone = zone, nuvioUpcoming = nuvioUpcoming))
            },
            followedEpisodes(days, nuvioUpcoming, now, zone)
        ) { trakt, followed ->
            calendarResult(
                trakt = (trakt as? TraktOutcome.Loaded)?.entries.orEmpty(),
                own = mergeEntries(next, followed),
                traktFailed = trakt == TraktOutcome.Failed
            )
        }.flowOn(Dispatchers.Default).conflate()
    }

    /** Póster de Trakt por su id de TMDB; Nuvio ya trae el suyo. */
    suspend fun posterFor(entry: CalendarEntry): String? {
        entry.poster?.takeIf { it.isNotBlank() }?.let { return it }
        val tmdbId = entry.tmdbId ?: return null
        return tmdbService.tvPosterUrl(tmdbId)
    }

    private suspend fun loadTrakt(
        days: Int,
        now: Instant,
        zone: ZoneId,
        nuvioUpcoming: List<CalendarNuvioShow>
    ): TraktOutcome {
        if (!traktAuthService.hasRequiredCredentials()) return TraktOutcome.Unavailable
        val authenticated = runCatching { traktAuthService.getCurrentAuthState().isAuthenticated }
            .getOrDefault(false)
        if (!authenticated) return TraktOutcome.Unavailable

        val startDate = now.atZone(zone).toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE)
        return try {
            val response = traktAuthService.executeAuthorizedRequest { authorization ->
                traktApi.getMyShowsCalendar(
                    authorization = authorization,
                    startDate = startDate,
                    days = days.coerceAtLeast(1)
                )
            }
            if (response == null || !response.isSuccessful) return TraktOutcome.Failed
            val body = response.body() ?: return TraktOutcome.Failed
            val nuvioById = nuvioUpcoming.associateBy { it.contentId }
            TraktOutcome.Loaded(body.mapNotNull { it.toCalendarEntry(nuvioById) })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            TraktOutcome.Failed
        }
    }

    /**
     * Tester 20-12, «calendar still not working»: cada serie seguida (biblioteca, «Continuar viendo» y las
     * ya vistas) aporta sus episodios de la ventana desde los metadatos de su complemento.
     *
     * shortcut: como mucho [MAX_FOLLOWED_SERIES] series vistas y otras tantas de la biblioteca, con una
     * lectura de metadatos por serie (con la caché del repositorio); pasar a un índice en segundo plano si
     * bibliotecas enormes van lentas.
     */
    private fun followedEpisodes(
        days: Int,
        nuvioUpcoming: List<CalendarNuvioShow>,
        now: Instant,
        zone: ZoneId
    ): Flow<List<CalendarEntry>> = channelFlow {
        // La lista guardada en Trakt u otro servicio empieza vacía y llega después que la pantalla.
        val libraryItems = async {
            withTimeoutOrNull(5_000L) {
                libraryRepository.libraryItems.catch { }.firstOrNull { it.isNotEmpty() }
            }.orEmpty()
        }
        val watched = watchedSeries(now)
        val library = libraryItems.await()
        // Las que tienen fecha faltan con «Mostrar episodios siguientes sin transmitir» apagado: van al final para que el
        // tope deje las mismas series en los dos casos.
        val (upcoming, current) = nuvioUpcoming.partition { it.released != null || it.releaseTimestamp != null }
        val watching = current.map { it.contentType.ifBlank { "series" } to it.contentId } + watched +
            upcoming.map { it.contentType.ifBlank { "series" } to it.contentId }
        val shows = (watching.followedSeries() + library.map { it.type to it.id }.followedSeries())
            .distinctBy { it.second }
        val semaphore = Semaphore(4)
        shows.forEach { (type, id) ->
            launch { semaphore.withPermit { send(episodesOf(type, id, days, now, zone)) } }
        }
    }.runningFold(emptyList<CalendarEntry>()) { all, episodes -> all + episodes }

    private fun List<Pair<String, String>>.followedSeries() =
        filter { (type, id) -> id.isNotBlank() && type.lowercase() in SERIES_TYPES }
            .distinctBy { it.second }
            .take(MAX_FOLLOWED_SERIES)

    /**
     * Las series con algún episodio visto, la más reciente primero, sin las quitadas de «Continuar viendo».
     * No depende de «Mostrar episodios siguientes sin transmitir», que esconde de esa fila las que están al día.
     */
    private suspend fun watchedSeries(now: Instant): List<Pair<String, String>> {
        val seen = withTimeoutOrNull(5_000L) {
            combine(
                watchProgressRepository.observeNextUpSeeds(),
                watchProgressRepository.observeRemoteProgressLoaded()
            ) { seeds, loaded -> seeds.takeIf { it.isNotEmpty() || loaded } }
                .catch { }
                .firstOrNull { it != null }
        }.orEmpty()
        if (seen.isEmpty()) return emptyList()
        val removed = traktSettingsDataStore.dismissedNextUpKeys.first()
        val cutoff = watchProgressRepository.activeProviderContinueWatchingCutoffEpochMs(
            daysCap = traktSettingsDataStore.continueWatchingDaysCap.first(),
            nowEpochMs = now.toEpochMilli()
        )
        return seen
            .filter { cutoff == null || it.lastWatched >= cutoff }
            .filterNot { it.contentId.trim() in removed || watchProgressRepository.isDroppedShow(it.contentId) }
            .sortedByDescending { it.lastWatched }
            .map { it.contentType to it.contentId }
    }

    private suspend fun episodesOf(type: String, id: String, days: Int, now: Instant, zone: ZoneId): List<CalendarEntry> {
        val today = now.atZone(zone).toLocalDate()
        val endExclusive = today.plusDays(days.toLong())
        // Las demás series ya se ven mientras tanto, así que una lenta puede tardar.
        val meta = withTimeoutOrNull(30_000L) {
            runCatching {
                (metaRepository.getMetaFromAllAddons(type, id)
                    .first { it !is NetworkResult.Loading } as? NetworkResult.Success)?.data
            }.getOrNull()
        } ?: return emptyList()
        return meta.videos.mapNotNull { video ->
            if (video.season == null && video.episode == null) return@mapNotNull null
            if (video.season == 0) return@mapNotNull null
            val date = parseEpisodeReleaseLocalDate(video.released, zone) ?: return@mapNotNull null
            if (date.isBefore(today) || !date.isBefore(endExclusive)) return@mapNotNull null
            CalendarEntry(
                contentId = id,
                seriesName = meta.name.ifBlank { id },
                poster = meta.poster,
                season = video.season,
                episode = video.episode,
                episodeTitle = video.title.trim().takeIf { it.isNotEmpty() },
                airInstant = date.atStartOfDay(zone).toInstant(),
                hasTime = false,
                contentType = type,
                ageRating = meta.ageRating,
                imdbId = meta.imdbId
            )
        }
    }

    private sealed interface TraktOutcome {
        data object Unavailable : TraktOutcome
        data object Failed : TraktOutcome
        data class Loaded(val entries: List<CalendarEntry>) : TraktOutcome
    }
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
 * Trakt y Notflix pueden dar el mismo episodio con identificadores distintos (IMDb, TMDB…): sale una vez.
 * La segunda lista pone el título como lo tiene guardado el usuario; la primera, la hora de estreno.
 */
internal fun mergeEntries(first: List<CalendarEntry>, second: List<CalendarEntry>): List<CalendarEntry> {
    val merged = ArrayList<CalendarEntry>()
    val byId = HashMap<String, Int>()
    val byName = HashMap<String, Int>()
    (first + second).forEach { entry ->
        val episode = "|${entry.season ?: 0}|${entry.episode ?: 0}"
        val ids = listOfNotNull(entry.contentId, entry.imdb(), entry.tmdbId?.let { "tmdb:$it" }).map { it + episode }
        val name = entry.seriesName.trim().lowercase() + episode
        // Mismo nombre y mismo tipo de id con otro valor: son dos series distintas.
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
    airInstant = if (hasTime) airInstant else other.airInstant,
    hasTime = hasTime || other.hasTime,
    tmdbId = other.tmdbId ?: tmdbId,
    ageRating = other.ageRating ?: ageRating,
    imdbId = other.imdb() ?: imdb()
)

/**
 * Agrupa por día en la zona del dispositivo. Sin fecha no hay entrada (se descarta antes de
 * llegar aquí); fuera de [today, today + [days]) tampoco. Orden por hora y, a igual hora, por serie.
 */
fun groupByLocalDay(
    entries: List<CalendarEntry>,
    zone: ZoneId,
    today: LocalDate,
    days: Int = CALENDAR_WINDOW_DAYS
): List<CalendarDay> {
    val endExclusive = today.plusDays(days.toLong())
    return entries
        .mapNotNull { entry ->
            val date = entry.airInstant.atZone(zone).toLocalDate()
            when {
                date.isBefore(today) -> null
                !date.isBefore(endExclusive) -> null
                else -> date to entry
            }
        }
        .groupBy({ it.first }, { it.second })
        .toSortedMap()
        .map { (date, dayEntries) ->
            CalendarDay(
                date = date,
                entries = dayEntries.sortedWith(
                    compareBy<CalendarEntry> { it.airInstant }.thenBy { it.seriesName.lowercase() }
                )
            )
        }
}

/**
 * Convierte un próximo episodio de Nuvio. Una fecha sin hora se conserva como fecha local (no se
 * desplaza al día anterior al oeste de UTC); un instante real se respeta tal cual.
 */
internal fun CalendarNuvioShow.toCalendarEntry(zone: ZoneId): CalendarEntry? {
    val id = contentId.trim().takeIf { it.isNotEmpty() } ?: return null
    val raw = released?.trim().orEmpty()
    // Una fecha sin hora manda sobre el timestamp: el pipeline la convierte en medianoche UTC y
    // priorizarla desplazaría el día al oeste de UTC.
    val dateOnly = raw.takeIf { it.isNotEmpty() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    val timestamp = releaseTimestamp?.takeIf { it > 0L }
    val instant = dateOnly?.atStartOfDay(zone)?.toInstant()
        ?: timestamp?.let(Instant::ofEpochMilli)
        ?: parseEpisodeReleaseInstant(raw, zone)
        ?: return null
    return CalendarEntry(
        contentId = id,
        seriesName = seriesName.trim().ifEmpty { id },
        poster = poster,
        season = season,
        episode = episode,
        episodeTitle = episodeTitle?.trim()?.takeIf { it.isNotEmpty() },
        airInstant = instant,
        hasTime = dateOnly == null && (timestamp != null || raw.contains('T')),
        contentType = contentType.ifBlank { "series" },
        ageRating = ageRating
    )
}

/**
 * Convierte un estreno de Trakt. El póster se toma de la serie de Nuvio si coincide el id; si no,
 * queda el id de TMDB para cargarlo de forma perezosa al pintar la fila.
 */
internal fun TraktCalendarShowDto.toCalendarEntry(
    nuvioById: Map<String, CalendarNuvioShow>
): CalendarEntry? {
    val aired = firstAired?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val instant = runCatching { Instant.parse(aired) }.getOrNull()
        ?: parseEpisodeReleaseInstant(aired, ZoneOffset.UTC)
        ?: return null
    val ids = show?.ids
    val imdb = ids?.imdb?.trim()?.takeIf { it.isNotEmpty() }
    val tmdb = ids?.tmdb
    val contentId = imdb ?: tmdb?.toString() ?: ids?.trakt?.toString() ?: return null
    val match = imdb?.let { nuvioById[it] } ?: nuvioById[contentId]
    val name = show?.title?.trim()?.takeIf { it.isNotEmpty() }
        ?: match?.seriesName
        ?: ids?.slug?.trim()?.takeIf { it.isNotEmpty() }
        ?: contentId
    return CalendarEntry(
        contentId = contentId,
        seriesName = name,
        poster = match?.poster,
        season = episode?.season,
        episode = episode?.number,
        episodeTitle = episode?.title?.trim()?.takeIf { it.isNotEmpty() },
        airInstant = instant,
        hasTime = aired.contains('T'),
        contentType = "series",
        tmdbId = tmdb,
        ageRating = match?.ageRating,
        imdbId = imdb
    )
}
