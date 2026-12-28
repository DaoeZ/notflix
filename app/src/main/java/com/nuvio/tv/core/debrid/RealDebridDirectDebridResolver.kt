package com.nuvio.tv.core.debrid

import com.nuvio.tv.data.local.DebridSettingsDataStore
import com.nuvio.tv.data.remote.api.RealDebridApi
import com.nuvio.tv.data.remote.dto.RealDebridTorrentInfoDto
import com.nuvio.tv.domain.model.Stream
import com.nuvio.tv.domain.model.StreamClientResolve
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Real-Debrid has no way to ask beforehand whether it has a torrent, so it is added, the file is chosen
 * and, if it is not ready at that moment, the torrent is removed from the account again.
 */
@Singleton
class RealDebridDirectDebridResolver @Inject constructor(
    private val dataStore: DebridSettingsDataStore,
    private val api: RealDebridApi,
    private val access: RealDebridAccess,
    private val fileSelector: RealDebridFileSelector
) {
    suspend fun resolve(
        stream: Stream,
        season: Int?,
        episode: Int?
    ): DirectDebridResolveResult {
        val resolve = stream.clientResolve ?: return DirectDebridResolveResult.Error
        val apiKey = dataStore.settings.first().realDebridApiKey.trim()
        if (apiKey.isBlank()) return DirectDebridResolveResult.MissingApiKey
        val magnet = resolve.magnetUri?.takeIf { it.isNotBlank() }
            ?: buildMagnetUri(resolve)
            ?: return DirectDebridResolveResult.Stale

        return try {
            val add = access.withToken(apiKey) { api.addMagnet(it, magnet) }
            val torrentId = add.body()?.id?.takeIf { add.isSuccessful && it.isNotBlank() }
                ?: return add.toFailureForAdd()
            // One that comes back already past the file choice was in the account before: it is not ours to remove.
            var keep = false
            try {
                var info = access.withToken(apiKey) { api.getTorrentInfo(it, torrentId) }
                if (info.isSuccessful && info.body()?.files.isNullOrEmpty()) {
                    delay(RECHECK_MS)
                    info = access.withToken(apiKey) { api.getTorrentInfo(it, torrentId) }
                }
                val torrent = info.body()?.takeIf { info.isSuccessful } ?: return DirectDebridResolveResult.Stale
                val needsFileChoice = torrent.status == null || torrent.status in NEW_TORRENT_STATUSES
                keep = !needsFileChoice
                val files = torrent.files.orEmpty()
                if (files.isEmpty()) return DirectDebridResolveResult.NotCached
                val file = fileSelector.selectFile(
                    files = files,
                    resolve = resolve,
                    season = season,
                    episode = episode
                ) ?: return DirectDebridResolveResult.Stale
                val fileId = file.id ?: return DirectDebridResolveResult.Stale

                if (needsFileChoice) {
                    val select = access.withToken(apiKey) { api.selectFiles(it, torrentId, fileId.toString()) }
                    if (!select.isSuccessful) return DirectDebridResolveResult.Stale
                    info = access.withToken(apiKey) { api.getTorrentInfo(it, torrentId) }
                    if (info.isSuccessful && info.body()?.isDownloaded == false) {
                        delay(RECHECK_MS)
                        info = access.withToken(apiKey) { api.getTorrentInfo(it, torrentId) }
                    }
                }
                val ready = info.body()?.takeIf { info.isSuccessful } ?: return DirectDebridResolveResult.Stale
                if (!ready.isDownloaded) return DirectDebridResolveResult.NotCached
                val link = ready.linkForFile(fileId) ?: return DirectDebridResolveResult.Stale
                val unrestrict = access.withToken(apiKey) { api.unrestrictLink(it, link) }
                val unrestricted = unrestrict.body()?.takeIf { unrestrict.isSuccessful }
                val url = unrestricted?.download?.takeIf { it.isNotBlank() }
                    ?: return DirectDebridResolveResult.Stale
                keep = true
                DirectDebridResolveResult.Success(
                    url = url,
                    filename = unrestricted.filename?.takeIf { it.isNotBlank() }
                        ?: file.displayName().takeIf { it.isNotBlank() },
                    videoSize = unrestricted.filesize ?: file.bytes
                )
            } finally {
                if (!keep) {
                    withContext(NonCancellable) {
                        runCatching { access.withToken(apiKey) { api.deleteTorrent(it, torrentId) } }
                    }
                }
            }
        } catch (error: Exception) {
            when (error) {
                is CancellationException -> throw error
                is RealDebridDisconnectedException -> DirectDebridResolveResult.MissingApiKey
                else -> DirectDebridResolveResult.Error
            }
        }
    }

    private fun retrofit2.Response<com.nuvio.tv.data.remote.dto.RealDebridAddTorrentDto>.toFailureForAdd(): DirectDebridResolveResult {
        return when (code()) {
            401, 403 -> DirectDebridResolveResult.Error
            else -> DirectDebridResolveResult.Stale
        }
    }

    private val RealDebridTorrentInfoDto.isDownloaded: Boolean
        get() = status.equals("downloaded", ignoreCase = true)

    /** Links come in the order of the chosen files, which matters in a pack with several episodes chosen. */
    private fun RealDebridTorrentInfoDto.linkForFile(fileId: Int): String? {
        val selected = files.orEmpty().filter { it.selected == 1 }
        val links = links.orEmpty()
        val link = if (links.size == selected.size) {
            links.getOrNull(selected.indexOfFirst { it.id == fileId })
        } else {
            links.firstOrNull().takeIf { selected.size <= 1 }
        }
        return link?.takeIf { it.isNotBlank() }
    }

    private fun buildMagnetUri(resolve: StreamClientResolve): String? {
        val hash = resolve.infoHash?.takeIf { it.isNotBlank() } ?: return null
        return buildString {
            append("magnet:?xt=urn:btih:")
            append(hash)
            resolve.sources
                ?.filter { it.isNotBlank() }
                ?.forEach { source ->
                    append("&tr=")
                    append(java.net.URLEncoder.encode(source, "UTF-8"))
                }
        }
    }

    private companion object {
        const val RECHECK_MS = 1_000L
        val NEW_TORRENT_STATUSES = setOf("magnet_conversion", "waiting_files_selection")
    }
}
