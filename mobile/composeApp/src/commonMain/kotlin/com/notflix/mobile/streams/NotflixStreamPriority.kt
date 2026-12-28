package com.notflix.mobile.streams

import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.addons.ManagedAddon
import com.nuvio.app.features.addons.enabledAddons
import com.nuvio.app.features.debrid.isCheckedOnPlay
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.streams.StreamDebridCacheState
import com.nuvio.app.features.streams.StreamItem

/**
 * Priority list of the direct Play (M36/M65 on Notflix TV). Same rules as `StreamAutoPlaySelector` of
 * the TV app: the user's list is walked in order and the first stream that satisfies a rule wins.
 * Playability is decided by Nuvio's selector afterwards, in the same order, so the first playable
 * stream of the first matching rule is what plays.
 */
object NotflixStreamPriority {
    /** Streams that satisfy at least one rule, in rule order (a stream appears once, at its first rule). */
    fun orderByRules(streams: List<StreamItem>, rules: List<StreamAutoPlayPriorityRule>): List<StreamItem> {
        if (streams.isEmpty() || rules.isEmpty()) return emptyList()
        val needCached = rules.any { it.cachedOnly }
        val needAudio = rules.any { it.audioLanguage != null }
        val needSize = rules.any { it.maxSizeGb != null }
        // Each stream is classified once; the rules only read the result.
        val prepared = streams.map { stream ->
            Prepared(
                stream = stream,
                quality = streamPriorityQuality(stream),
                cached = needCached && isCachedForPriority(stream),
                sizeBytes = if (needSize) streamSizeForPriority(stream) else null,
                audio = if (needAudio) classifyPriorityAudio(stream)
                else PriorityAudioClassification(emptySet(), englishFallback = false),
            )
        }
        return rules.flatMap { rule ->
            val addon = rule.addonName?.trim().orEmpty()
            prepared.filter { candidate ->
                (addon.isEmpty() || candidate.stream.addonName == addon) &&
                    candidate.quality == rule.quality &&
                    (!rule.cachedOnly || candidate.cached) &&
                    fitsPriorityMaxSize(candidate.sizeBytes, rule.maxSizeGb) &&
                    candidate.audio.matches(rule.audioLanguage)
            }.map { it.stream }
        }.distinct()
    }

    private data class Prepared(
        val stream: StreamItem,
        val quality: StreamAutoPlayQuality,
        val cached: Boolean,
        val sizeBytes: Long?,
        val audio: PriorityAudioClassification,
    )

    /** True when [stream] respects the size limit of the list, or its size is unknown. */
    internal fun fitsMaxSize(stream: StreamItem, rules: List<StreamAutoPlayPriorityRule>): Boolean {
        val maxSizeGb = rules.firstNotNullOfOrNull { it.maxSizeGb } ?: return true
        return fitsPriorityMaxSize(streamSizeForPriority(stream), maxSizeGb)
    }

    /** Same order as the TV's StreamTextSizeParser: structured fields, then the size written in the texts. */
    internal fun streamSizeForPriority(stream: StreamItem): Long? =
        stream.clientResolve?.stream?.raw?.size
            ?: stream.behaviorHints.videoSize
            ?: stream.debridCacheStatus?.cachedSize
            ?: listOfNotNull(stream.description, stream.title, stream.name).firstNotNullOfOrNull(::sizeBytesFromText)

    internal fun sizeBytesFromText(text: String): Long? {
        val match = SIZE_TEXT.find(text) ?: return null
        val value = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: return null
        val multiplier = when (match.groupValues[2].uppercase()) {
            "TB" -> 1024.0 * 1024 * 1024 * 1024
            "GB" -> 1024.0 * 1024 * 1024
            "MB" -> 1024.0 * 1024
            "KB" -> 1024.0
            else -> return null
        }
        return (value * multiplier).toLong().takeIf { it > 0L }
    }

    private val SIZE_TEXT = Regex("""(\d+(?:[.,]\d+)?)\s*(TB|GB|MB|KB)\b""", RegexOption.IGNORE_CASE)

    /**
     * Ready without a download: the debrid service already has it, or it is a direct link.
     * Torrents that would have to be downloaded to the service are not cached.
     */
    internal fun isCachedForPriority(stream: StreamItem): Boolean {
        when (stream.debridCacheStatus?.state) {
            StreamDebridCacheState.CACHED -> return true
            StreamDebridCacheState.NOT_CACHED,
            StreamDebridCacheState.CHECKING -> return false
            StreamDebridCacheState.UNKNOWN -> if (!stream.isCheckedOnPlay) return false
            null -> Unit
        }
        // Debrid add-ons return http links for downloads too ([RD download], ⬇, ⏳); trust their own
        // label before the "direct link means ready" rule.
        val label = listOfNotNull(stream.name, stream.title, stream.description).joinToString(" ")
        if (POSITIVE_CACHED_LABEL.containsMatchIn(label)) return true
        if (NOT_CACHED_LABEL.containsMatchIn(label)) return false
        return stream.isCheckedOnPlay || stream.isDirectDebridStream || (!stream.isTorrentStream && stream.playableDirectUrl != null)
    }

    private val POSITIVE_CACHED_LABEL = Regex("""(?i)(\[(?:RD|AD|TB|PM|ED|DL|OC|TR|PK)\+\]|⚡)""")
    private val NOT_CACHED_LABEL = Regex("""(?i)(\bdownload\b|\bdescargar\b|\buncached\b|\bnot\s*cached\b|⬇|⏳|📥)""")

    /**
     * Heuristic: the add-on labels the audio in its display fields or filename. Empty
     * [codes] accepts any stream. If English is selected, a stream with no audio-language mark at all
     * counts as English, except when it says MULTI/Dual without naming a language.
     */
    internal fun matchesAudioLanguages(stream: StreamItem, codes: Set<String>): Boolean {
        if (codes.isEmpty()) return true
        val classification = classifyPriorityAudio(stream)
        return normalizeAudioLanguageCodes(codes).any { classification.matches(it) }
    }

    internal data class PriorityAudioClassification(
        val languages: Set<String>,
        val englishFallback: Boolean,
    ) {
        fun matches(code: String?): Boolean {
            if (code == null) return true
            val normalized = if (code == "iw") "he" else code
            return normalized in languages || (normalized == "en" && englishFallback)
        }
    }

    /** [among] limits the languages looked for; `englishFallback` only means something with all of them. */
    internal fun classifyPriorityAudio(
        stream: StreamItem,
        among: List<AudioLanguageEntry> = AUDIO_LANGUAGES,
    ): PriorityAudioClassification {
        val raw = withoutStreamSites(
            listOfNotNull(stream.name, stream.title, stream.description, stream.priorityFilename()).joinToString("\n")
        )
        val text = withoutSubtitleLabels(raw)
        val shortCodes = shortStreamAudioCodes(
            text, withoutSubtitleLabels(withoutStreamSites(stream.description.orEmpty()))
        )
        val explicit = among.asSequence()
            .filter { language ->
                when (language.code) {
                    "es" -> if (VOSE_PATTERN.containsMatchIn(raw)) SPANISH_DUB_PATTERN.containsMatchIn(text)
                        else language.matches(text, raw, language.code in shortCodes)
                    "pl" -> {
                        val polishAudio = LEKTOR_AS_FILM_TITLE.replace(text, " ")
                        language.code in shortCodes || language.matches(polishAudio, polishAudio) ||
                            POLISH_AUDIO_MARK.containsMatchIn(polishAudio)
                    }
                    else -> language.matches(text, raw, language.code in shortCodes)
                }
            }
            .map { it.code }
            .toSet()
        return PriorityAudioClassification(
            languages = explicit,
            englishFallback = explicit.isEmpty() && !MULTI_DUAL_PATTERN.containsMatchIn(text),
        )
    }

    private fun StreamItem.priorityFilename(): String? =
        behaviorHints.filename?.takeIf { it.isNotBlank() }
            ?: clientResolve?.filename?.takeIf { it.isNotBlank() }
            ?: clientResolve?.stream?.raw?.filename

    private val MULTI_DUAL_PATTERN =
        Regex("""(?<!\p{L})(multi|dual|ᴍᴜʟᴛɪ|ᴅᴜᴀʟ)(?!\p{L})""", RegexOption.IGNORE_CASE)

    private val LEKTOR_AS_FILM_TITLE = Regex(
        """^\s*lektor(?=[ ._(-]+(?:19|20)[0-9]{2}\b)""",
        setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
    )
    private val POLISH_AUDIO_MARK = Regex(
        """(?<![\p{L}\p{N}])(?:pl|pldub(?:bing)?|lektor(?:ski|pl)?|dubb(?:ing)?pl)(?![\p{L}\p{N}])""",
        RegexOption.IGNORE_CASE,
    )

    internal fun isSpanishForPriority(stream: StreamItem): Boolean =
        "es" in classifyPriorityAudio(stream).languages

    private val VOSE_PATTERN = Regex("""(?<!\p{L})(vose|v\.o\.s\.e\.?)(?!\p{L})""", RegexOption.IGNORE_CASE)
    private val SPANISH_DUB_PATTERN = Regex("""(?<!\p{L})(castellano|espa[nñ]ol|latino|spanish)(?!\p{L})""", RegexOption.IGNORE_CASE)

    /** 2160p/4K/UHD, then 1080p/FHD/Full HD; anything else (or unstated) is OTHER. */
    internal fun streamPriorityQuality(stream: StreamItem): StreamAutoPlayQuality {
        fun quality(text: String): StreamAutoPlayQuality? = when {
            UHD_QUALITY_PATTERN.containsMatchIn(text) -> StreamAutoPlayQuality.UHD_2160
            FHD_QUALITY_PATTERN.containsMatchIn(text) -> StreamAutoPlayQuality.FHD_1080
            else -> null
        }
        return quality("${stream.name.orEmpty()} ${stream.title.orEmpty()}")
            ?: quality(listOfNotNull(
                stream.clientResolve?.stream?.raw?.parsed?.resolution,
                stream.priorityFilename(), stream.description,
            ).joinToString(" "))
            ?: StreamAutoPlayQuality.OTHER
    }

    private val UHD_QUALITY_PATTERN = Regex("""(?<![\p{L}\p{N}])(2160[pᴘ]|4k|uhd|ultra\s*hd)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
    private val FHD_QUALITY_PATTERN = Regex("""(?<![\p{L}\p{N}])(1080[pᴘ]|fhd|fullhd|full\s*hd)(?![\p{L}\p{N}])""", RegexOption.IGNORE_CASE)
}

/**
 * Notflix's own settings, per profile, under the same keys **and value types** as Notflix TV
 * (text, yes/no, number, set of texts), so a later sync can copy them as they are.
 */
internal expect object NotflixProfileStorage {
    fun load(profileId: Int, key: String): String?
    fun save(profileId: Int, key: String, value: String)
    /** A quota reservation must reach disk before the request is sent; false when unavailable. */
    suspend fun saveDurably(profileId: Int, key: String, value: String): Boolean
    fun loadBoolean(profileId: Int, key: String): Boolean?
    fun saveBoolean(profileId: Int, key: String, value: Boolean)
    fun loadInt(profileId: Int, key: String): Int?
    fun saveInt(profileId: Int, key: String, value: Int)
    fun loadStringSet(profileId: Int, key: String): Set<String>?
    fun saveStringSet(profileId: Int, key: String, value: Set<String>)
    fun remove(profileId: Int, key: String)
}

/** Lists store manifest names for sync; results use the installed display names. */
internal fun List<StreamAutoPlayPriorityRule>.resolveAddonNames(
    addons: List<ManagedAddon>,
): List<StreamAutoPlayPriorityRule> {
    val displayNamesByManifest = addons.filter { it.manifest != null }.groupBy(
        keySelector = { it.manifest?.name?.trim() },
        valueTransform = { it.displayTitle },
    )
    return flatMap { rule ->
        val names = displayNamesByManifest[rule.addonName]
        if (names.isNullOrEmpty()) listOf(rule)
        else names.distinct().map { rule.copy(addonName = it) }
    }
}

object NotflixStreamPriorityRepository {
    private val _revision = kotlinx.coroutines.flow.MutableStateFlow(0)

    /** Bumps on every save so the settings row can redraw. */
    val revision: kotlinx.coroutines.flow.StateFlow<Int> = _revision

    const val CONFIG_KEY = "stream_auto_play_priority_config"
    const val LIST_KEY = "stream_auto_play_priority_list"

    private var cachedRaw: String? = null
    private var cachedProfile = -1
    private var cachedConfig = StreamAutoPlayPriorityConfig()

    /** The saved config wins; a list saved by older versions is read as pairs, like on the TV. */
    fun config(profileId: Int = ProfileRepository.activeProfileId): StreamAutoPlayPriorityConfig {
        val rawConfig = runCatching { NotflixProfileStorage.load(profileId, CONFIG_KEY) }.getOrNull()
        val rawList = runCatching { NotflixProfileStorage.load(profileId, LIST_KEY) }.getOrNull()
        val rawEpisodes = runCatching { NotflixProfileStorage.load(profileId, EPISODES_MAX_SIZE_KEY) }.getOrNull()
        val raw = "$rawConfig|$rawList|$rawEpisodes"
        if (cachedProfile != profileId || cachedRaw != raw) {
            cachedConfig = decodeStreamAutoPlayPriorityConfig(rawConfig)?.withEpisodesMaxSize(rawEpisodes)
                ?: StreamAutoPlayPriorityConfig.fromRules(decodeStreamAutoPlayPriorityList(rawList))
            cachedProfile = profileId
            cachedRaw = raw
        }
        return cachedConfig
    }

    fun rules(profileId: Int = ProfileRepository.activeProfileId): List<StreamAutoPlayPriorityRule> =
        config(profileId).toRules().resolveAddonNames(AddonRepository.uiState.value.addons.enabledAddons())

    /** The rules with the size limit of the title being searched: movies and episodes have their own. */
    fun rulesFor(type: String?, season: Int? = null): List<StreamAutoPlayPriorityRule> = rules().forContent(type, season)

    fun save(config: StreamAutoPlayPriorityConfig, profileId: Int = ProfileRepository.activeProfileId) {
        runCatching { NotflixProfileStorage.save(profileId, CONFIG_KEY, encodeStreamAutoPlayPriorityConfig(config)) }
        runCatching {
            val episodes = config.storedEpisodesMaxSize()
            if (episodes == null) NotflixProfileStorage.remove(profileId, EPISODES_MAX_SIZE_KEY)
            else NotflixProfileStorage.save(profileId, EPISODES_MAX_SIZE_KEY, episodes)
        }
        notifyChanged()
        com.notflix.mobile.sync.NotflixSettingsSync.localChanged(profileId)
    }

    internal fun notifyChanged() {
        _revision.value++
    }

    /** Reddit: device-only switch (never synced); off keeps this device's priority out of the TV-phone sync. */
    const val SYNC_KEY = "notflix_sync_stream_priority"

    fun syncEnabled(profileId: Int = ProfileRepository.activeProfileId): Boolean =
        runCatching { NotflixProfileStorage.loadBoolean(profileId, SYNC_KEY) }.getOrNull() ?: true

    fun setSyncEnabled(enabled: Boolean, profileId: Int = ProfileRepository.activeProfileId) {
        runCatching { NotflixProfileStorage.saveBoolean(profileId, SYNC_KEY, enabled) }
        notifyChanged()
        // Turning it back on adopts the shared priority on the next sync.
        if (enabled) com.notflix.mobile.sync.NotflixSettingsSync.localChanged(profileId)
    }
}
