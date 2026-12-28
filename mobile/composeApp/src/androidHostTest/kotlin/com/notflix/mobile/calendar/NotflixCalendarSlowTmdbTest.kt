package com.notflix.mobile.calendar

import android.app.Application
import com.nuvio.app.features.addons.AddonHttpClientProvider
import com.nuvio.app.features.addons.AddonManifest
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.AddonResource
import com.nuvio.app.features.addons.AddonsUiState
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.details.MetaDetailsRepository
import com.nuvio.app.features.tmdb.TmdbSettingsRepository
import com.nuvio.app.features.watchprogress.ContinueWatchingItem
import java.net.ServerSocket
import java.net.Socket
import java.time.LocalDate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Without Trakt and with a TMDB that accepts the connection and never answers. Everything stays on this computer. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class NotflixCalendarSlowTmdbTest {
    private val today = LocalDate.now()
    private val addon = MockWebServer()
    private val tmdb = ServerSocket(0)
    private val tmdbCalls = CopyOnWriteArrayList<Socket>()
    private val http = AddonHttpClientProvider.javaClass.getDeclaredField("client").apply { isAccessible = true }
    private val initialized = AddonRepository.javaClass.getDeclaredField("initialized").apply { isAccessible = true }

    @Suppress("UNCHECKED_CAST")
    private val addons = AddonRepository.javaClass.getDeclaredField("_uiState").apply { isAccessible = true }
        .get(AddonRepository) as MutableStateFlow<AddonsUiState>
    private val oldHttp = http.get(AddonHttpClientProvider)
    private val oldInitialized = initialized.getBoolean(AddonRepository)
    private val oldAddons = addons.value
    private val oldTmdb = TmdbSettingsRepository.snapshot().enabled

    @BeforeTest fun start() {
        addon.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val id = request.path.orEmpty().substringAfterLast('/').substringBefore(".json")
                return MockResponse().setBody(
                    """{"meta":{"id":"$id","type":"series","name":"Show $id","videos":[
                    {"id":"$id:1:1","title":"Seen","season":1,"episode":1,"released":"${today.minusDays(4)}"},
                    {"id":"$id:1:2","title":"Next","season":1,"episode":2,"released":"${today.plusDays(3)}"}]}}""",
                )
            }
        }
        addon.start()
        thread(isDaemon = true) { runCatching { while (true) tmdbCalls += tmdb.accept() } }
        val silent = "http://127.0.0.1:${tmdb.localPort}/"
        http.set(
            AddonHttpClientProvider,
            OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).addInterceptor { chain ->
                val request = chain.request()
                val local = request.url.port == addon.port
                chain.proceed(if (local) request else request.newBuilder().url(silent).build())
            }.build(),
        )
        MetaDetailsRepository.clear()
        TmdbSettingsRepository.setEnabled(true)
        initialized.setBoolean(AddonRepository, true)
        val manifest = AddonManifest(
            id = "review", name = "Review", description = "", version = "1",
            resources = listOf(AddonResource("meta", listOf("series"))), types = listOf("series"),
            transportUrl = addon.url("/manifest.json").toString(),
        )
        addons.value = AddonsUiState(listOf(ManagedAddon(manifest.transportUrl, manifest)))
    }

    @AfterTest fun stop() {
        tmdb.close()
        tmdbCalls.forEach { it.close() }
        addon.shutdown()
        http.set(AddonHttpClientProvider, oldHttp)
        initialized.setBoolean(AddonRepository, oldInitialized)
        addons.value = oldAddons
        TmdbSettingsRepository.setEnabled(oldTmdb)
        MetaDetailsRepository.clear()
    }

    private fun following(id: String) = ContinueWatchingItem(
        parentMetaId = id, parentMetaType = "series", videoId = id, title = "Show $id", subtitle = "", imageUrl = null,
        seasonNumber = 1, episodeNumber = 1, isNextUp = false, resumePositionMs = 0, durationMs = 0, progressFraction = 0f,
    )

    @Test fun a_silent_tmdb_neither_empties_the_calendar_nor_holds_it_for_a_minute() {
        val started = System.nanoTime()
        val result = runBlocking { NotflixCalendar.upcoming(listOf(following("tt9000001")), today.toString()).last() }
        val seconds = TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started)
        println("CALENDAR silent-tmdb seconds=$seconds entries=${result.entries.size} tmdbCalls=${tmdbCalls.size}")
        assertTrue(tmdbCalls.isNotEmpty(), "TMDB was never asked")
        assertEquals(listOf("tt9000001" to 2), result.entries.map { it.contentId to it.episode })
        assertTrue(seconds < 25, "took $seconds s")
    }

    @Test fun a_show_that_is_up_to_date_gives_the_same_releases_with_unaired_next_up_on_or_off() {
        TmdbSettingsRepository.setEnabled(false)
        val nextUp = following("tt9000002").copy(isNextUp = true, episodeNumber = 2, released = today.plusDays(3).toString())
        fun releases(upcoming: List<ContinueWatchingItem>) = runBlocking {
            NotflixCalendar.upcoming(upcoming, today.toString(), watched = listOf("series" to "tt9000002")).last()
        }.entries.map { Triple(it.contentId, it.season, it.episode) }

        assertEquals(listOf(Triple("tt9000002", 1, 2)), releases(emptyList()))
        assertEquals(releases(emptyList()), releases(listOf(nextUp)))
    }
}
