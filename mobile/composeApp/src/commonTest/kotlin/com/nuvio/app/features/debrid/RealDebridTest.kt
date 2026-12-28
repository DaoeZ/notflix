package com.nuvio.app.features.debrid

import com.nuvio.app.features.streams.StreamAutoPlayMode
import com.nuvio.app.features.streams.StreamAutoPlaySelector
import com.nuvio.app.features.streams.StreamAutoPlaySource
import com.nuvio.app.features.streams.StreamDebridCacheState
import com.nuvio.app.features.streams.StreamDebridCacheStatus
import com.nuvio.app.features.streams.StreamItem
import com.notflix.mobile.streams.NotflixStreamPriority
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RealDebridTest {
    @Test
    fun `the saved connection is read back and a plain key is not mistaken for one`() {
        val credential = RealDebridCredential("ID", "secret", "REFRESH")

        assertEquals(credential, RealDebridCredential.parse(credential.stored()))
        assertNull(RealDebridCredential.parse("PLAINKEY"))
        assertNull(RealDebridCredential.parse("oauth:ID::REFRESH"))
    }

    @Test
    fun `only a refusal of the connection itself disconnects`() {
        assertTrue(answer(403, """{"error":"bad_token","error_code":8}""").isDefinitiveRefusal())
        assertFalse(answer(403, """{"error":"ip_not_allowed","error_code":22}""").isDefinitiveRefusal())
        assertFalse(answer(403, "<html>blocked</html>").isDefinitiveRefusal())
        assertFalse(answer(503, """{"error":"service_unavailable","error_code":25}""").isDefinitiveRefusal())

        assertTrue(answer(401, "").refusesToken())
        assertTrue(answer(403, """{"error":"bad_token","error_code":8}""").refusesToken())
        assertFalse(answer(403, """{"error":"permission_denied","error_code":9}""").refusesToken())
    }

    @Test
    fun `the link of the wanted episode is taken from a pack`() {
        val pack = RealDebridTorrentInfoDto(
            status = "downloaded",
            files = listOf(file(1, 1), file(2, 0), file(3, 1)),
            links = listOf("https://link/e1", "https://link/e3"),
        )

        assertEquals("https://link/e3", pack.linkForFile(3))
        assertNull(pack.linkForFile(2))
        assertEquals("https://link/one", pack.copy(files = listOf(file(3, 1)), links = listOf("https://link/one")).linkForFile(3))
        // One packed link for several files: there is no way to know which episode it is.
        assertNull(pack.copy(links = listOf("https://link/rar")).linkForFile(3))
    }

    @Test
    fun `the code stops being valid by the clock`() {
        val session = realDebridDeviceAuthorizationFromResponse(
            DebridApiResponse(
                status = 200,
                body = RealDebridDeviceCodeDto("device", "ABCD", "https://real-debrid.com/device", 5, 1_800),
                rawBody = "",
            ),
            nowMs = 1_000L,
        )!!

        assertFalse(session.hasExpired(nowMs = 1_800_000L))
        assertTrue(session.hasExpired(nowMs = 1_801_000L))
        assertFalse(session.copy(expiresAt = "600s").hasExpired(nowMs = Long.MAX_VALUE))
        assertFalse(session.copy(expiresAt = null).hasExpired(nowMs = Long.MAX_VALUE))
    }

    @Test
    fun `torrents that are checked on playing are not left out of cached only`() {
        assertTrue(NotflixStreamPriority.isCachedForPriority(torrent(1)))
        assertFalse(NotflixStreamPriority.isCachedForPriority(torrent(1, name = "Movie [RD download]")))
        assertFalse(NotflixStreamPriority.isCachedForPriority(torrent(1, providerId = DebridProviders.TORBOX_ID)))
    }

    @Test
    fun `auto play tries a limited number of different torrents and keeps the rest of sources`() {
        val direct = StreamItem(name = "Direct", url = "https://example.com/a.mp4", addonName = "Addon", addonId = "addon:Addon")
        val torrents = (1..15).map { torrent(it) }

        val ready = StreamAutoPlaySelector.evaluateAutoPlayStream(
            streams = listOf(torrents.first(), torrents.first().copy(name = "Same torrent")) + torrents.drop(1) + direct,
            mode = StreamAutoPlayMode.FIRST_STREAM,
            regexPattern = "",
            source = StreamAutoPlaySource.ALL_SOURCES,
            installedAddonNames = setOf("Addon"),
            selectedAddons = emptySet(),
            selectedPlugins = emptySet(),
            debridEnabled = true,
            activeResolverProviderId = DebridProviders.REAL_DEBRID_ID,
        ).readyStreams

        assertEquals(torrents.take(MAX_CHECKED_ON_PLAY_ATTEMPTS) + direct, ready)
    }

    private fun answer(status: Int, body: String) = DebridApiResponse<Unit>(status, null, body)

    private fun file(id: Int, selected: Int) = RealDebridTorrentFileDto(id = id, path = "/e$id.mkv", selected = selected)

    private fun torrent(index: Int, name: String = "Movie", providerId: String = DebridProviders.REAL_DEBRID_ID) = StreamItem(
        name = name,
        infoHash = index.toString().padStart(40, '0'),
        addonName = "Addon",
        addonId = "addon:Addon",
        debridCacheStatus = StreamDebridCacheStatus(providerId, "Service", StreamDebridCacheState.UNKNOWN),
    )
}
