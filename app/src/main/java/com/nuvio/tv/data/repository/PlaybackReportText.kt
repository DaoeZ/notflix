package com.nuvio.tv.data.repository

/** What the report says about the device; read once by [PlaybackIssueReportRepository]. */
internal data class PlaybackReportDevice(val app: String, val device: String, val memoryMb: Long)

/** The Reddit message box takes 10,000 characters. */
internal const val PLAYBACK_REPORT_MAX_CHARS = 9_000

internal val QUIET_EVENTS = setOf(
    "load_started", "load_completed", "load_canceled", "bandwidth_estimate", "is_loading",
    "video_frame_processing_offset", "playback_parameters"
)
private val PRIVATE_DETAILS = setOf("host", "id", "label", "method")

private val SERVICES = listOf(
    "torbox" to "TorBox", "real-debrid" to "Real-Debrid", "premiumize" to "Premiumize",
    "alldebrid" to "AllDebrid", "debrid.it" to "AllDebrid", "debrid-link" to "Debrid-Link", "offcloud" to "Offcloud",
    "easydebrid" to "EasyDebrid", "put.io" to "put.io", "easynews" to "Easynews"
)

private val URL = Regex("""\b[a-z][a-z0-9+.-]*://\S+""", RegexOption.IGNORE_CASE)
private val FILE = Regex("""\S+\.(mkv|mp4|m4v|avi|ts|m2ts|m3u8|mpd|webm|mov|iso|srt|ass|ssa|vtt)\b""", RegexOption.IGNORE_CASE)
private val HOST = Regex("""\b(hostname|host|connect to)\s+"?[^\s":]+"?""", RegexOption.IGNORE_CASE)
/** A server name on its own. Decoder names (c2., OMX.), codecs and MIME types also have dots and must stay. */
private val DOMAIN = Regex(
    """(?<![\w./-])(?!(?:c2|omx)\.)(?:[a-z0-9_-]+\.)+(?:[a-z]{2}|com|net|org|app|info|dev|xyz|cloud|link|site|online|club|live|stream|fun|top|pro|space|store|tech|website|example)(?![\w.-])""",
    RegexOption.IGNORE_CASE
)
private val IP = Regex("""\b\d{1,3}(\.\d{1,3}){3}\b""")
private val SECRET_FIELD = Regex(
    """\b(authorization|cookie|set-cookie|bearer|\w*token|api_?key|password|userCode|deviceCode)\b\s*[:=]?\s*(?:bearer\s+)?\S+""",
    RegexOption.IGNORE_CASE
)
private val EMAIL = Regex("""[\w.+-]+@[\w-]+\.[\w.-]+""")
/** Catalogue ids say what someone watches as clearly as the title. */
private val CONTENT_ID = Regex("""\b(?:tt\d{5,}|(?:tmdb|tvdb|kitsu|mal|anilist|trakt|simkl)[:=]\d+)""", RegexOption.IGNORE_CASE)
private val LONG_KEY = Regex("""\b(?=[A-Za-z_-]*\d)[A-Za-z0-9_-]{24,}\b""")

/** Leaves out links, file names, servers, keys, e-mail addresses and what is being watched. */
internal fun String.withoutPrivateData(): String =
    replace(URL, "[link]").replace(FILE, "[file]").replace(SECRET_FIELD, "$1 [hidden]").replace(EMAIL, "[hidden]")
        .replace(CONTENT_ID, "[id]").replace(HOST, "$1 [hidden]").replace(DOMAIN, "[hidden]").replace(IP, "[ip]")
        .replace(LONG_KEY, "[hidden]")

/**
 * The report as the user reads it before sending it. Only what helps to find a playback fault goes in: never the
 * title, the file name, links, hosts, add-on names, keys or the account. English on purpose: the team reads it.
 */
internal fun PlaybackIssueReportInput.toReadableReport(id: String, date: String, on: PlaybackReportDevice): String {
    val analytics = playbackAnalytics
    val settings = playbackSettings
    val known = listOfNotNull(
        title, contentName, episodeTitle, contentId, videoId, streamName, addonName, streamHost(streamUrl), diagnostics.host
    ).map { it.trim() }.filter { it.length >= 4 }.sortedByDescending { it.length }

    fun clean(value: String?): String? {
        var text = value?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
        known.forEach { text = text.replace(it, "[hidden]", ignoreCase = true) }
        return text.withoutPrivateData().take(300).takeIf { it.isNotBlank() }
    }

    val head = buildList {
        add("NOTFLIX REPORT $id · $date")
        add("App: ${on.app}")
        add("Device: ${on.device} · ${on.memoryMb} MB RAM")
        add("What: ${loading.reportReason} · result ${clean(diagnostics.result) ?: "-"}")
        error.takeIf { it.displayMessage != null || it.errorCodeName != null }?.let {
            add("Error: ${listOfNotNull(it.errorCodeName, it.errorCode?.toString(), it.httpStatus?.let { code -> "HTTP $code" }, clean(it.displayMessage)).joinToString(" · ")}")
            add("Cause: ${listOfNotNull(it.exceptionClass, it.causeClass, clean(it.causeMessage)).joinToString(" · ")}")
        }
        add(
            "Source: ${if (season != null) "episode" else contentType ?: "-"} · ${serviceName(streamUrl, isTorrentStream)} · " +
                "${streamMimeType ?: "-"} · ${videoSize?.let { "%.1f GB".format(java.util.Locale.US, it / 1e9) } ?: "size unknown"}"
        )
        add("Position: ${clock(positionMs)} of ${clock(durationMs)} · buffered to ${clock(bufferedPositionMs)}")
        add("Player: $playerEngine · first picture ${diagnostics.firstFrameMs} ms · picture shown ${loading.hasRenderedFirstFrame} · state ${loading.exoPlaybackStateName ?: "-"}")
        add("Video: ${listOfNotNull(diagnostics.videoResolution, diagnostics.videoCodec, diagnostics.videoHdrType).joinToString(" ").ifBlank { "-" }} · ${format(analytics?.videoFormat)} · decoder ${analytics?.videoDecoderName ?: "-"}")
        add("Audio: ${format(analytics?.audioFormat)} · decoder ${analytics?.audioDecoderName ?: "-"}")
        add("Screen: known ${diagnostics.hdrCapsKnown} · DV ${diagnostics.displayDv} · HDR10 ${diagnostics.displayHdr10} · HDR10+ ${diagnostics.displayHdr10Plus}")
        add(
            "Dolby Vision: source ${diagnostics.dvSourceProfile ?: "-"} · mode ${diagnostics.dv7ModeRequested}/${diagnostics.dv7ModeEffective} · " +
                "auto ${diagnostics.dv7AutoDecision ?: "-"} · DV7 decoder ${diagnostics.codecDv7Supported} · DV8 decoder ${diagnostics.dv81DecoderName ?: "-"} · " +
                "bridge ${diagnostics.bridgeReady} ${clean(diagnostics.bridgeReason).orEmpty()} · converted ${diagnostics.dv7DoviSuccess}/${diagnostics.dv7DoviCalls}"
        )
        analytics?.let {
            add(
                "Health: rebuffers ${it.rebufferCount} (${it.rebufferTotalMs} ms) · stalls ${it.positionStallCount} (longest ${it.longestPositionStallMs} ms) · " +
                    "dropped ${it.droppedFrames} · frames shown ${it.videoRenderedOutputBuffers ?: "-"} · audio underruns ${it.audioUnderrunCount} · " +
                    "load errors ${it.loadErrorCount} · speed ${it.bandwidthEstimateBps?.let { bps -> "${bps / 1_000_000} Mbps" } ?: "-"}"
            )
        }
        add("Retries: start ${loading.startupRetryCount} · error ${loading.errorRetryCount} · timeout ${loading.timeoutRecoveryAttempts}")
        settings?.let {
            add(
                "Settings: player ${it.playerPreference}/${it.internalPlayerEngine} · switch on error ${it.autoSwitchInternalPlayerOnError} · decoder ${it.effectiveDecoderPriorityName} · " +
                    "tunneling ${it.tunnelingEnabled} · optical ${it.forceOpticalPassthrough} · downmix ${it.downmixEnabled} · channels ${it.audioOutputChannels} · " +
                    "DV5 ${it.dv5ToDv81Enabled} · DV7 ${it.dv7HandlingMode} · no HDR10+ ${it.stripHdr10PlusSei} · mpv ${it.mpvHardwareDecodeMode} · " +
                    "frame rate ${it.frameRateMatchingMode} · resolution ${it.resolutionMatchingEnabled} · libass ${it.useLibass}"
            )
            add(
                "Buffer: custom ${it.bufferEngineEnabled} · ${it.minBufferMs}-${it.maxBufferMs} ms · target ${it.targetBufferSizeMb} MB · " +
                    "parallel ${it.parallelNetworkEnabled} x${it.parallelConnectionCount} · disk cache ${it.vodCacheEnabled} · HTTP/2 ${it.enableHttp2}"
            )
        }
    }
    val steps = loading.events.map { event ->
        "+${event.elapsedMs} ${event.phase}${clean(event.detail)?.let { " ($it)" }.orEmpty()}"
    }
    val events = analytics?.events.orEmpty().filterNot { it.name in QUIET_EVENTS }.map { event ->
        val details = event.details.filterKeys { it !in PRIVATE_DETAILS }
            .mapNotNull { (key, value) -> clean(value)?.let { "$key=$it" } }.joinToString(" ")
        "+${event.elapsedMs} ${event.name} $details".trim()
    }
    return buildString {
        append(head.joinToString("\n"))
        appendRecent("Steps", steps, 2_500)
        appendRecent("Events", events, PLAYBACK_REPORT_MAX_CHARS - length)
    }.take(PLAYBACK_REPORT_MAX_CHARS)
}

/** Adds the newest [lines] that fit in [room] characters, oldest first. */
private fun StringBuilder.appendRecent(name: String, lines: List<String>, room: Int) {
    var left = room - name.length - 4
    val kept = lines.takeLastWhile { line -> left -= line.length + 1; left >= 0 }
    if (kept.isNotEmpty()) append("\n\n").append(name).append(":\n").append(kept.joinToString("\n"))
}

private fun format(value: PlaybackIssuePlaybackFormatInput?): String = value?.run {
    listOfNotNull(
        sampleMimeType, codecs, language, frameRate?.let { "$it fps" }, bitrate?.let { "${it / 1000} kbps" },
        channelCount?.let { "$it ch" }, support
    ).joinToString(" ")
}?.ifBlank { null } ?: "-"

private fun clock(ms: Long?): String {
    val seconds = (ms ?: return "-") / 1000
    return "%d:%02d:%02d".format(java.util.Locale.US, seconds / 3600, seconds / 60 % 60, seconds % 60)
}

private fun streamHost(url: String): String? = runCatching { java.net.URI(url.substringBefore('?')).host }.getOrNull()

private fun serviceName(url: String, torrent: Boolean): String {
    if (torrent) return "torrent"
    val host = streamHost(url)?.lowercase() ?: return "unknown service"
    return SERVICES.firstOrNull { it.first in host }?.second ?: when {
        IP.matches(host) || host == "localhost" -> "local network"
        else -> "other service"
    }
}
