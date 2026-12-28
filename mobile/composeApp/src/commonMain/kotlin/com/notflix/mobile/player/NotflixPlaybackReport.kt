package com.notflix.mobile.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.notflix.mobile.settings.NotflixBugReport
import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.addons.RawHttpResponse
import com.nuvio.app.features.addons.httpRequestRaw
import com.nuvio.app.features.player.PlayerMediaInfo
import com.nuvio.app.features.player.PlayerScreenRuntime
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.streams.StreamsRepository
import com.nuvio.app.features.streams.epochMs
import com.nuvio.app.features.streams.hasLikelyExpiringPlaybackCredentials
import com.nuvio.app.isIos
import kotlin.time.TimeSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_close
import nuvio.composeapp.generated.resources.notflix_report_none
import nuvio.composeapp.generated.resources.notflix_report_send
import nuvio.composeapp.generated.resources.notflix_report_send_help
import nuvio.composeapp.generated.resources.notflix_report_title
import org.jetbrains.compose.resources.stringResource

/** What the player engine said while the current title was open, newest last. In memory only. */
internal object NotflixPlaybackLog {
    private const val MAX_LINES = 150
    private val entries = MutableStateFlow<List<String>>(emptyList())
    private var start = TimeSource.Monotonic.markNow()

    val lines: List<String> get() = entries.value

    fun clear() {
        start = TimeSource.Monotonic.markNow()
        entries.value = emptyList()
    }

    /** From any thread. */
    fun add(line: String) {
        val stamped = "+${start.elapsedNow().inWholeMilliseconds} $line"
        entries.update { (it + stamped).takeLast(MAX_LINES) }
    }
}

/** How the link that is about to play was chosen and how old it may be. */
internal fun PlayerScreenRuntime.logOpenedLink() {
    val origin = when (activeSourceUrl) {
        linkCacheSourceUrl -> "saved"
        autoSelectedSourceUrl -> "auto"
        else -> "picked"
    }
    val age = StreamsRepository.listLoadedAtMs.takeIf { origin != "saved" }?.let { "${(epochMs() - it) / 1000}s ago" } ?: "unknown"
    NotflixPlaybackLog.add(
        "opened link=$origin sourcesLoaded=$age expires=${activeSourceUrl.hasLikelyExpiringPlaybackCredentials()} " +
            "ownHeaders=${activeSourceHeaders.size}",
    )
}

/** Asks for the start of [url] again and logs what kind of answer it is, for a link that brought no video. */
internal suspend fun logServerAnswer(url: String, headers: Map<String, String>) {
    val userAgent = if (headers.keys.any { it.equals("User-Agent", ignoreCase = true) }) emptyMap() else mapOf("User-Agent" to "Mozilla/5.0")
    val answer = try {
        withTimeoutOrNull(5_000) {
            httpRequestRaw(
                // The iPhone client keeps the whole body in memory, so there only the headers are asked for.
                method = if (isIos) "HEAD" else "GET",
                url = url,
                headers = headers + userAgent + ("Range" to "bytes=0-15"),
                body = "",
                maxResponseBodyBytes = 16,
            )
        }?.let(::describeServerAnswer) ?: "none in 5 s"
    } catch (error: CancellationException) {
        throw error
    } catch (error: Exception) {
        "failed ${error::class.simpleName}"
    }
    NotflixPlaybackLog.add("server answer: $answer")
}

/** Status, type, whole size and first bytes: enough to tell a video from a web page, never its text. */
internal fun describeServerAnswer(response: RawHttpResponse): String {
    val size = response.headers["content-range"]?.substringAfterLast('/') ?: response.headers["content-length"]
    val start = response.bodyBytes.take(4).joinToString("") { (it.toInt() and 0xFF).toString(16).padStart(2, '0') }
    return "HTTP ${response.status} type=${response.headers["content-type"]?.substringBefore(';') ?: "-"} " +
        "bytes=${size ?: "-"} start=${start.ifEmpty { "-" }}"
}

/** The Reddit message box takes 10,000 characters. */
internal const val PLAYBACK_REPORT_MAX_CHARS = 9_000

private val URL = Regex("""\b[a-z][a-z0-9+.-]*://\S+""", RegexOption.IGNORE_CASE)
private val FILE = Regex("""\S+\.(mkv|mp4|m4v|avi|ts|m2ts|m3u8|mpd|webm|mov|iso|srt|ass|ssa|vtt)\b""", RegexOption.IGNORE_CASE)
private val HOST = Regex("""\b(hostname|host|connect to)[\s=]+"?[^\s":,]+"?""", RegexOption.IGNORE_CASE)
/** A server name on its own. Decoder names (c2., OMX.), codecs and MIME types also have dots and must stay. */
private val DOMAIN = Regex(
    """(?<![\w./-])(?!(?:c2|omx)\.)(?:[a-z0-9_-]+\.)+(?:[a-z]{2}|com|net|org|app|info|dev|xyz|cloud|link|site|online|club|live|stream|fun|top|pro|space|store|tech|website|example)(?![\w.-])""",
    RegexOption.IGNORE_CASE
)
private val IP = Regex("""\b\d{1,3}(\.\d{1,3}){3}\b""")
private val SECRET_FIELD = Regex("""\b(authorization|cookie|set-cookie|bearer|token|api_?key)\b\s*[:=]?\s*\S+""", RegexOption.IGNORE_CASE)
private val LONG_KEY = Regex("""\b(?=[A-Za-z_-]*\d)[A-Za-z0-9_-]{24,}\b""")

/** [text] without links, files, hosts, addresses, keys or any of the [known] private names. Same rules as the TV. */
internal fun cleanReportText(text: String, known: List<String>): String {
    var clean = text.replace(Regex("\\s+"), " ").trim()
    known.map { it.trim() }.filter { it.length >= 4 }.sortedByDescending { it.length }
        .forEach { clean = clean.replace(it, "[hidden]", ignoreCase = true) }
    return clean.replace(URL, "[link]").replace(FILE, "[file]")
        .replace(SECRET_FIELD) { "${it.groupValues[1]} [hidden]" }
        .replace(HOST) { "${it.groupValues[1]} [hidden]" }
        .replace(DOMAIN, "[hidden]").replace(IP, "[ip]").replace(LONG_KEY, "[hidden]").take(400)
}

/** [head] and as many of the newest [events] as fit in one Reddit message. */
internal fun composeReport(head: List<String>, events: List<String>): String = buildString {
    append(head.joinToString("\n").take(PLAYBACK_REPORT_MAX_CHARS))
    var left = PLAYBACK_REPORT_MAX_CHARS - length - 12
    val kept = events.takeLastWhile { left -= it.length + 1; left >= 0 }
    if (kept.isNotEmpty()) append("\n\nEvents:\n").append(kept.joinToString("\n"))
}

/**
 * The playback report the viewer sends to the team: only device and playback data, never the title, links,
 * keys or the account. English on purpose: the team reads it. Kept on this device until the viewer sends it.
 */
internal object NotflixPlaybackReport {
    private const val KEY = "notflix_playback_report"
    const val REDDIT_URL = "https://www.reddit.com/message/compose/?to=/r/NotflixTV&subject=Playback%20report"

    fun last(): String? = NotflixProfileStorage.load(ProfileRepository.activeProfileId, KEY)?.takeIf { it.isNotBlank() }

    fun save(runtime: PlayerScreenRuntime) {
        if (runtime.activeSourceUrl.isBlank() && NotflixPlaybackLog.lines.isEmpty()) return
        runCatching { NotflixProfileStorage.save(ProfileRepository.activeProfileId, KEY, build(runtime)) }
    }

    fun build(runtime: PlayerScreenRuntime): String = with(runtime) {
        val host = activeSourceUrl.substringAfter("://", "").substringBefore('/').substringAfterLast('@').substringBefore(':')
        val known = listOfNotNull(
            title, activeEpisodeTitle, activeStreamTitle, activeStreamSubtitle, activeStreamFilename, activeSourceFilename,
            activeProviderName, parentMetaId, activeVideoId, currentStreamInfoHash, host,
        )
        val settings = playerSettingsUiState
        val snapshot = playbackSnapshot
        val size = activeStream?.behaviorHints?.videoSize
        val head = listOfNotNull(
            "NOTFLIX REPORT",
            NotflixBugReport.deviceLine(),
            errorMessage?.let { "Error: ${cleanReportText(it, known)}" },
            "Source: ${contentType ?: parentMetaType} · ${serviceName(host, activeSourceUrl, activeTorrentInfoHash)} · " +
                "${size?.let { "${it / 100_000_000 / 10.0} GB" } ?: "size unknown"}",
            "Position: ${snapshot.positionMs / 1000}s of ${snapshot.durationMs / 1000}s · buffered to ${snapshot.bufferedPositionMs / 1000}s · " +
                "started $initialLoadCompleted · loading ${snapshot.isLoading} · picture ${snapshot.videoWidth}x${snapshot.videoHeight}",
            reportMediaInfo?.let(::mediaLine),
            if (isIos) "Settings: decoder ${settings.iosHardwareDecoderMode} · output ${settings.iosVideoOutputPreset} · " +
                "tone mapping ${settings.iosToneMappingMode} · EDR ${settings.iosExtendedDynamicRangeEnabled} · audio ${settings.iosAudioOutputMode}"
            else "Settings: engine ${settings.androidPlaybackEngine} (now ${playerController?.playbackEngine}) · switch on error ${settings.autoSwitchPlaybackEngineOnError} · " +
                "decoder ${settings.decoderPriority} · DV7 as HDR10 ${settings.mapDV7ToHevc} · tunneling ${settings.tunnelingEnabled} · " +
                "mpv ${settings.androidLibmpvVideoOutput} hw ${settings.androidLibmpvHardwareDecodingEnabled} yuv420p ${settings.androidLibmpvYuv420pEnabled} · " +
                "downmix ${settings.downmixEnabled} · libass ${settings.useLibass}",
            if (isIos) null else "Buffer: custom ${settings.bufferEngineEnabled} · ${settings.minBufferMs}-${settings.maxBufferMs} ms · " +
                "target ${settings.targetBufferSizeMb} MB · disk cache ${settings.vodCacheEnabled}",
        )
        composeReport(head, NotflixPlaybackLog.lines.map { cleanReportText(it, known) })
    }

    private fun mediaLine(info: PlayerMediaInfo): String = with(info) {
        "Video: ${videoCodec ?: "-"} ${videoWidth ?: "?"}x${videoHeight ?: "?"} ${videoFrameRate ?: "?"} fps " +
            "${videoBitrate?.let { "${it / 1000} kbps" }.orEmpty()} ${hdr.joinToString("/")} ${bitDepth?.let { "$it bit" }.orEmpty()} · " +
            "Audio: ${audioCodec ?: "-"} ${audioProfiles.joinToString("/")} ${audioChannels ?: "?"} ch"
    }

    private fun serviceName(host: String, url: String, infoHash: String?): String = when {
        !infoHash.isNullOrBlank() -> "torrent"
        !url.startsWith("http", ignoreCase = true) -> "file on the phone"
        else -> SERVICES.firstOrNull { it.first in host.lowercase() }?.second
            ?: if (IP.matches(host) || host == "localhost") "local network" else "other service"
    }

    private val SERVICES = listOf(
        "torbox" to "TorBox", "real-debrid" to "Real-Debrid", "premiumize" to "Premiumize",
        "alldebrid" to "AllDebrid", "debrid.it" to "AllDebrid", "debrid-link" to "Debrid-Link", "offcloud" to "Offcloud",
        "easydebrid" to "EasyDebrid", "put.io" to "put.io", "easynews" to "Easynews",
    )
}

/** Shows [report] whole before anything is sent; one button copies it and opens the message to the team. */
@Composable
internal fun NotflixPlaybackReportDialog(report: String?, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.notflix_report_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(if (report == null) Res.string.notflix_report_none else Res.string.notflix_report_send_help))
                if (report != null) {
                    SelectionContainer(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState())) {
                        Text(report, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            if (report != null) {
                TextButton(onClick = {
                    clipboard.setText(AnnotatedString(report))
                    runCatching { uriHandler.openUri(NotflixPlaybackReport.REDDIT_URL) }
                }) { Text(stringResource(Res.string.notflix_report_send)) }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(Res.string.action_close)) } },
    )
}
