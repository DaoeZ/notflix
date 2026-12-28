package com.nuvio.tv.core.debrid

import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.data.remote.api.RealDebridApi
import com.nuvio.tv.data.remote.dto.RealDebridAddTorrentDto
import com.nuvio.tv.data.remote.dto.RealDebridDeviceCodeDto
import com.nuvio.tv.data.remote.dto.RealDebridDeviceCredentialsDto
import com.nuvio.tv.data.remote.dto.RealDebridTokenDto
import com.nuvio.tv.data.remote.dto.RealDebridTorrentFileDto
import com.nuvio.tv.data.remote.dto.RealDebridTorrentInfoDto
import com.nuvio.tv.data.remote.dto.RealDebridUnrestrictLinkDto
import com.nuvio.tv.domain.model.DebridSettings
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamClientResolve
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class RealDebridDirectDebridResolverTest {
    @Test
    fun `resolve adds magnet selects file and unrestricts generated link`() = runTest {
        val api = FakeRealDebridApi(
            addResponse = Response.success(201, RealDebridAddTorrentDto(id = "rd_torrent")),
            infoResponses = mutableListOf(
                Response.success(
                    RealDebridTorrentInfoDto(
                        id = "rd_torrent",
                        status = "waiting_files_selection",
                        files = listOf(
                            RealDebridTorrentFileDto(id = 1, path = "/wrong.mkv", bytes = 10),
                            RealDebridTorrentFileDto(id = 7, path = "/right.mkv", bytes = 20)
                        )
                    )
                ),
                Response.success(
                    RealDebridTorrentInfoDto(
                        id = "rd_torrent",
                        status = "downloaded",
                        files = listOf(RealDebridTorrentFileDto(id = 7, path = "/right.mkv", bytes = 20, selected = 1)),
                        links = listOf("https://real-debrid.example/link")
                    )
                )
            ),
            unrestrictResponse = Response.success(
                RealDebridUnrestrictLinkDto(
                    filename = "right.mkv",
                    filesize = 20,
                    download = "https://cdn.example/right.mkv"
                )
            )
        )
        val resolver = resolver(api)

        val result = resolver.resolve(stream(fileIdx = 7), season = null, episode = null)

        assertTrue(result is DirectDebridResolveResult.Success)
        result as DirectDebridResolveResult.Success
        assertEquals("https://cdn.example/right.mkv", result.url)
        assertEquals("right.mkv", result.filename)
        assertEquals(20L, result.videoSize)
        assertEquals(1, api.addCalls)
        assertEquals(2, api.infoCalls)
        assertEquals(1, api.selectCalls)
        assertEquals("7", api.lastSelectedFiles)
        assertEquals(1, api.unrestrictCalls)
        assertEquals(0, api.deleteCalls)
    }

    @Test
    fun `resolve deletes transient torrent when cached listing is stale`() = runTest {
        val api = FakeRealDebridApi(
            addResponse = Response.success(201, RealDebridAddTorrentDto(id = "rd_torrent")),
            infoResponses = mutableListOf(
                Response.success(
                    RealDebridTorrentInfoDto(
                        id = "rd_torrent",
                        status = "waiting_files_selection",
                        files = listOf(RealDebridTorrentFileDto(id = 7, path = "/right.mkv", bytes = 20))
                    )
                ),
                Response.success(
                    RealDebridTorrentInfoDto(
                        id = "rd_torrent",
                        status = "downloading",
                        files = listOf(RealDebridTorrentFileDto(id = 7, path = "/right.mkv", bytes = 20, selected = 1)),
                        links = emptyList()
                    )
                )
            )
        )
        val resolver = resolver(api)

        val result = resolver.resolve(stream(fileIdx = 7), season = null, episode = null)

        assertTrue(result is DirectDebridResolveResult.NotCached)
        assertEquals(1, api.deleteCalls)
        assertEquals(0, api.unrestrictCalls)
    }

    @Test
    fun `a torrent that was already in the account is never removed from it`() = runTest {
        val api = FakeRealDebridApi(
            addResponse = Response.success(201, RealDebridAddTorrentDto(id = "rd_torrent")),
            infoResponses = mutableListOf(
                Response.success(
                    RealDebridTorrentInfoDto(
                        id = "rd_torrent",
                        status = "downloading",
                        files = listOf(RealDebridTorrentFileDto(id = 7, path = "/right.mkv", bytes = 20, selected = 1))
                    )
                )
            )
        )

        val result = resolver(api).resolve(stream(fileIdx = 7), season = null, episode = null)

        assertTrue(result is DirectDebridResolveResult.NotCached)
        assertEquals(0, api.selectCalls)
        assertEquals(0, api.deleteCalls)
    }

    @Test
    fun `an expired access is renewed and the request repeated`() = runTest {
        val api = FakeRealDebridApi(
            addResponse = Response.success(201, RealDebridAddTorrentDto(id = "rd_torrent")),
            tokenResponse = Response.success(RealDebridTokenDto(accessToken = "new", refreshToken = "R", expiresIn = 3600)),
            refusedAuthorizations = mutableSetOf("Bearer new")
        )
        val dataStore = dataStoreWith("oauth:ID:secret:R")
        val access = RealDebridAccess(dataStore, api)

        // Refused once with the first access, accepted with the renewed one.
        api.onToken = { if (api.tokenCalls == 2) api.refusedAuthorizations.clear() }
        val response = access.withToken("oauth:ID:secret:R") { api.addMagnet(it, "magnet:") }

        assertTrue(response.isSuccessful)
        assertEquals(2, api.tokenCalls)
        assertEquals(2, api.addCalls)
        access.withToken("oauth:ID:secret:R") { api.addMagnet(it, "magnet:") }
        assertEquals(2, api.tokenCalls)
        coVerify(exactly = 0) { dataStore.setRealDebridApiKey(any()) }
    }

    @Test
    fun `a revoked connection is cleared and asks to connect again`() = runTest {
        val api = FakeRealDebridApi(tokenResponse = tokenError(403, 8))
        val dataStore = dataStoreWith("oauth:ID:secret:R")

        val result = resolver(api, dataStore).resolve(stream(fileIdx = 7), season = null, episode = null)

        assertTrue(result is DirectDebridResolveResult.MissingApiKey)
        coVerify(exactly = 1) { dataStore.setRealDebridApiKey("") }
    }

    @Test
    fun `a busy service does not disconnect the account`() = runTest {
        val api = FakeRealDebridApi(tokenResponse = tokenError(429, 34))
        val dataStore = dataStoreWith("oauth:ID:secret:R")

        val result = resolver(api, dataStore).resolve(stream(fileIdx = 7), season = null, episode = null)

        assertTrue(result is DirectDebridResolveResult.Error)
        coVerify(exactly = 0) { dataStore.setRealDebridApiKey(any()) }
    }

    private fun tokenError(code: Int, errorCode: Int): Response<RealDebridTokenDto> =
        Response.error(code, """{"error":"refused","error_code":$errorCode}""".toResponseBody())

    private fun dataStoreWith(credential: String): DebridSettingsDataStore {
        val dataStore = mockk<DebridSettingsDataStore>()
        every { dataStore.settings } returns flowOf(DebridSettings(enabled = true, realDebridApiKey = credential))
        coEvery { dataStore.setRealDebridApiKey(any()) } just Runs
        return dataStore
    }

    private fun resolver(
        api: RealDebridApi,
        dataStore: DebridSettingsDataStore = dataStoreWith("rd_token")
    ): RealDebridDirectDebridResolver {
        return RealDebridDirectDebridResolver(
            dataStore = dataStore,
            api = api,
            access = RealDebridAccess(dataStore, api),
            fileSelector = RealDebridFileSelector()
        )
    }

    private fun stream(fileIdx: Int?): Stream = Stream(
        name = "Direct Debrid",
        title = "Title",
        description = "Description",
        url = null,
        ytId = null,
        infoHash = null,
        fileIdx = null,
        externalUrl = null,
        behaviorHints = null,
        addonName = DebridProviders.instantName(DebridProviders.REAL_DEBRID_ID),
        addonLogo = null,
        clientResolve = StreamClientResolve(
            type = "debrid",
            infoHash = "abcdef",
            fileIdx = fileIdx,
            magnetUri = "magnet:?xt=urn:btih:abcdef",
            sources = null,
            torrentName = "Torrent",
            filename = "right.mkv",
            mediaType = "movie",
            mediaId = "tt1",
            mediaOnlyId = "tt1",
            title = "Title",
            season = null,
            episode = null,
            service = "realdebrid",
            serviceIndex = 0,
            serviceExtension = null,
            isCached = true
        )
    )

    private class FakeRealDebridApi(
        private val addResponse: Response<RealDebridAddTorrentDto> = Response.success(RealDebridAddTorrentDto()),
        private val infoResponses: MutableList<Response<RealDebridTorrentInfoDto>> = mutableListOf(),
        private val unrestrictResponse: Response<RealDebridUnrestrictLinkDto> = Response.success(
            RealDebridUnrestrictLinkDto(download = "")
        ),
        private val tokenResponse: Response<RealDebridTokenDto> = Response.success(RealDebridTokenDto()),
        val refusedAuthorizations: MutableSet<String> = mutableSetOf()
    ) : RealDebridApi {
        var tokenCalls = 0
        var onToken: () -> Unit = {}
        var addCalls = 0
        var infoCalls = 0
        var selectCalls = 0
        var unrestrictCalls = 0
        var deleteCalls = 0
        var lastSelectedFiles: String? = null

        override suspend fun startDeviceAuthorization(
            clientId: String,
            newCredentials: String
        ): Response<RealDebridDeviceCodeDto> = Response.success(RealDebridDeviceCodeDto())

        override suspend fun getDeviceCredentials(
            clientId: String,
            deviceCode: String
        ): Response<RealDebridDeviceCredentialsDto> = Response.success(RealDebridDeviceCredentialsDto())

        override suspend fun getToken(
            clientId: String,
            clientSecret: String,
            code: String,
            grantType: String
        ): Response<RealDebridTokenDto> {
            tokenCalls++
            onToken()
            return tokenResponse
        }

        override suspend fun getUser(authorization: String): Response<ResponseBody> {
            return Response.success("{}".toResponseBody())
        }

        override suspend fun addMagnet(
            authorization: String,
            magnet: String
        ): Response<RealDebridAddTorrentDto> {
            addCalls++
            if (authorization in refusedAuthorizations) return Response.error(401, "{}".toResponseBody())
            return addResponse
        }

        override suspend fun getTorrentInfo(
            authorization: String,
            id: String
        ): Response<RealDebridTorrentInfoDto> {
            infoCalls++
            return infoResponses.let { if (it.size > 1) it.removeAt(0) else it.first() }
        }

        override suspend fun selectFiles(
            authorization: String,
            id: String,
            files: String
        ): Response<ResponseBody> {
            selectCalls++
            lastSelectedFiles = files
            return Response.success("".toResponseBody())
        }

        override suspend fun unrestrictLink(
            authorization: String,
            link: String
        ): Response<RealDebridUnrestrictLinkDto> {
            unrestrictCalls++
            return unrestrictResponse
        }

        override suspend fun deleteTorrent(
            authorization: String,
            id: String
        ): Response<ResponseBody> {
            deleteCalls++
            return Response.success("".toResponseBody())
        }
    }
}
