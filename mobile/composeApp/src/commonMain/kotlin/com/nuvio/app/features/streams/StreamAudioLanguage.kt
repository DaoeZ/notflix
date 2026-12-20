package com.nuvio.app.features.streams

// F2: ported from NotflixTV (data/local/AudioLanguages.kt, core/player/StreamAudioLabels.kt and the
// audio part of StreamAutoPlaySelector) so both apps read a source's audio language the same way.
// Keep the two copies in step when the table changes.


/**
 * M59: one row of the audio-language table. The same entry feeds the settings list (names) and the
 * selector (codes, dub marks and flags). Short codes are matched separately in audio labels
 * and release names, so ordinary words such as "It" and "de" do not count as languages.
 *
 * [dubMarks] only matter when the source also shows an [originalVersionMarkers] marker (VOSTFR...):
 * a subtitle-only language label must not pass as audio, while an explicit dub code still does.
 */
internal data class AudioLanguageEntry(
    val code: String,
    val englishName: String,
    val nativeName: String,
    val codes: List<String>,
    val names: List<String> = emptyList(),
    val flags: List<String> = emptyList(),
    val dubMarks: List<String> = emptyList(),
    val originalVersionMarkers: List<String> = emptyList()
) {
    private val markPattern = tokenPattern(codes + englishName + nativeName + names)
    private val dubPattern = tokenPattern(dubMarks)
    private val originalPattern = tokenPattern(originalVersionMarkers)
    private val explicitDubPattern = explicitDubPattern(codes + englishName + nativeName + names)

    fun matches(text: String, raw: String, hasShortCode: Boolean = false): Boolean {
        // A separately named dub remains audio even on a line that also lists subtitles.
        if (explicitDubPattern?.containsMatchIn(raw) == true) return true
        if (originalPattern?.containsMatchIn(raw) == true) {
            return dubPattern?.containsMatchIn(text) == true
        }
        if (hasShortCode || markPattern?.containsMatchIn(text) == true) return true
        return flags.any { text.contains(it) }
    }
}

internal fun audioLanguagesFor(codes: Set<String>): List<AudioLanguageEntry> =
    AUDIO_LANGUAGES.filter { it.code in codes }

/** Android's historical Hebrew locale alias is not the ISO 639-1 code stored by this feature. */
internal fun normalizeAudioLanguageCodes(codes: Set<String>): Set<String> =
    codes.map { if (it == "iw") "he" else it }.toSet()

private fun explicitDubPattern(tokens: List<String>): Regex? {
    val languages = tokens.filter { it.isNotBlank() }.distinct().joinToString("|") { Regex.escape(it) }
    if (languages.isEmpty()) return null
    val dub = "(?:dub(?:bed)?|dublad[oa]|doubl[eé]|audio)"
    val separator = "\\s*[:=.-]?\\s*"
    return Regex("(?iu)(?<!\\p{L})(?:$dub$separator(?:$languages)|(?:$languages)$separator$dub)(?!\\p{L})")
}

private fun tokenPattern(tokens: List<String>): Regex? {
    val cleaned = tokens.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    if (cleaned.isEmpty()) return null
    val alternatives = cleaned.joinToString("|") { Regex.escape(it) }
    return Regex("(?iu)(?<!\\p{L})(?:$alternatives)(?!\\p{L})")
}

/**
 * One entry per app language: `values-*` merges Portuguese (BR/PT), Chinese (CN/TW) and Spanish
 * (ES/419). Order is by English name; the settings list shows [AudioLanguageEntry.nativeName].
 */
internal val AUDIO_LANGUAGES: List<AudioLanguageEntry> = listOf(
    AudioLanguageEntry(
        code = "ar", englishName = "Arabic", nativeName = "العربية",
        codes = listOf("ara"), flags = listOf("🇸🇦")
    ),
    AudioLanguageEntry(
        code = "bn", englishName = "Bengali", nativeName = "বাংলা",
        codes = listOf("ben")
    ),
    AudioLanguageEntry(
        code = "bs", englishName = "Bosnian", nativeName = "Bosanski",
        codes = listOf("bos"), flags = listOf("🇧🇦")
    ),
    AudioLanguageEntry(
        code = "bg", englishName = "Bulgarian", nativeName = "Български",
        codes = listOf("bul"), flags = listOf("🇧🇬")
    ),
    AudioLanguageEntry(
        code = "zh", englishName = "Chinese", nativeName = "中文",
        codes = listOf("zho", "chi"), names = listOf("普通话", "國語"),
        flags = listOf("🇨🇳", "🇹🇼")
    ),
    AudioLanguageEntry(
        code = "hr", englishName = "Croatian", nativeName = "Hrvatski",
        codes = listOf("hrv"), flags = listOf("🇭🇷")
    ),
    AudioLanguageEntry(
        code = "cs", englishName = "Czech", nativeName = "Čeština",
        codes = listOf("cze", "ces"), flags = listOf("🇨🇿")
    ),
    AudioLanguageEntry(
        code = "da", englishName = "Danish", nativeName = "Dansk",
        codes = listOf("dan"), flags = listOf("🇩🇰")
    ),
    AudioLanguageEntry(
        code = "nl", englishName = "Dutch", nativeName = "Nederlands",
        codes = listOf("dut", "nld"), flags = listOf("🇳🇱")
    ),
    AudioLanguageEntry(
        code = "en", englishName = "English", nativeName = "English",
        codes = listOf("eng"), flags = listOf("🇬🇧", "🇺🇸")
    ),
    AudioLanguageEntry(
        code = "fr", englishName = "French", nativeName = "Français",
        codes = listOf("fre", "fra"),
        names = listOf("vf", "vff", "vfq", "truefrench"),
        flags = listOf("🇫🇷"),
        dubMarks = listOf("vf", "vff", "vfq", "truefrench"),
        originalVersionMarkers = listOf("vostfr", "vostf", "vo stfr")
    ),
    AudioLanguageEntry(
        code = "de", englishName = "German", nativeName = "Deutsch",
        codes = listOf("ger", "deu"), flags = listOf("🇩🇪")
    ),
    AudioLanguageEntry(
        code = "el", englishName = "Greek", nativeName = "Ελληνικά",
        codes = listOf("ell", "gre"), flags = listOf("🇬🇷")
    ),
    AudioLanguageEntry(
        code = "he", englishName = "Hebrew", nativeName = "עברית",
        codes = listOf("heb"), flags = listOf("🇮🇱")
    ),
    AudioLanguageEntry(
        code = "hi", englishName = "Hindi", nativeName = "हिन्दी",
        codes = listOf("hin")
    ),
    AudioLanguageEntry(
        code = "hu", englishName = "Hungarian", nativeName = "Magyar",
        codes = listOf("hun"), flags = listOf("🇭🇺")
    ),
    AudioLanguageEntry(
        code = "id", englishName = "Indonesian", nativeName = "Bahasa Indonesia",
        codes = listOf("ind"), flags = listOf("🇮🇩")
    ),
    AudioLanguageEntry(
        code = "it", englishName = "Italian", nativeName = "Italiano",
        codes = listOf("ita"), flags = listOf("🇮🇹")
    ),
    AudioLanguageEntry(
        code = "ja", englishName = "Japanese", nativeName = "日本語",
        codes = listOf("jpn"), flags = listOf("🇯🇵")
    ),
    AudioLanguageEntry(
        code = "lt", englishName = "Lithuanian", nativeName = "Lietuvių",
        codes = listOf("lit"), flags = listOf("🇱🇹")
    ),
    AudioLanguageEntry(
        code = "no", englishName = "Norwegian", nativeName = "Norsk",
        codes = listOf("nor"), flags = listOf("🇳🇴")
    ),
    AudioLanguageEntry(
        code = "pl", englishName = "Polish", nativeName = "Polski",
        codes = listOf("pol"), flags = listOf("🇵🇱")
    ),
    AudioLanguageEntry(
        code = "pt", englishName = "Portuguese", nativeName = "Português",
        codes = listOf("por"),
        names = listOf("dublado", "dublada", "pt-br", "pt-pt"),
        flags = listOf("🇧🇷", "🇵🇹")
    ),
    AudioLanguageEntry(
        code = "ro", englishName = "Romanian", nativeName = "Română",
        codes = listOf("ron", "rum"), flags = listOf("🇷🇴")
    ),
    AudioLanguageEntry(
        code = "ru", englishName = "Russian", nativeName = "Русский",
        codes = listOf("rus"), flags = listOf("🇷🇺")
    ),
    AudioLanguageEntry(
        code = "sr", englishName = "Serbian", nativeName = "Srpski",
        codes = listOf("srp"), flags = listOf("🇷🇸")
    ),
    AudioLanguageEntry(
        code = "sk", englishName = "Slovak", nativeName = "Slovenčina",
        codes = listOf("slo", "slk"), flags = listOf("🇸🇰")
    ),
    AudioLanguageEntry(
        code = "sl", englishName = "Slovenian", nativeName = "Slovenščina",
        codes = listOf("slv"), flags = listOf("🇸🇮")
    ),
    AudioLanguageEntry(
        code = "es", englishName = "Spanish", nativeName = "Español",
        codes = listOf("spa", "esp"),
        names = listOf("castellano", "latino", "lat", "spanish"),
        flags = listOf("🇪🇸", "🇲🇽", "🇦🇷", "🇨🇱", "🇨🇴", "🇵🇪", "🇻🇪", "🇺🇾"),
        dubMarks = listOf("castellano", "español", "latino", "spanish"),
        originalVersionMarkers = listOf("vose", "v.o.s.e.")
    ),
    AudioLanguageEntry(
        code = "sq", englishName = "Albanian", nativeName = "Shqip",
        codes = listOf("alb", "sqi"), flags = listOf("🇦🇱")
    ),
    AudioLanguageEntry(
        code = "sv", englishName = "Swedish", nativeName = "Svenska",
        codes = listOf("swe"), flags = listOf("🇸🇪")
    ),
    AudioLanguageEntry(
        code = "ta", englishName = "Tamil", nativeName = "தமிழ்",
        codes = listOf("tam")
    ),
    AudioLanguageEntry(
        code = "tr", englishName = "Turkish", nativeName = "Türkçe",
        codes = listOf("tur"), flags = listOf("🇹🇷")
    ),
    AudioLanguageEntry(
        code = "uk", englishName = "Ukrainian", nativeName = "Українська",
        codes = listOf("ukr"), flags = listOf("🇺🇦")
    ),
    AudioLanguageEntry(
        code = "vi", englishName = "Vietnamese", nativeName = "Tiếng Việt",
        codes = listOf("vie"), flags = listOf("🇻🇳")
    )
)



private val SUPPORTED_AUDIO_CODES = AUDIO_LANGUAGES.map { it.code }.toSet()
private const val SMALL_CAPS = "ᴀʙᴄᴅᴇꜰɢʜɪᴊᴋʟᴍɴᴏᴘǫʀꜱᴛᴜᴠᴡxʏᴢ"
private const val ASCII_CAPS = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"

private const val SUBTITLE_LABEL =
    """(?:subs?|subtitles?|[sꜱ][uᴜ][bʙ]s?|subt[ií]tulos?|subtitulad[oa]s?|sous[ -]titres?|untertitel|ondertitels|napisy|napisami|legend(?:as?|ad[oa]s?)|vost(?:fr|f)?)"""
private const val AUDIO_MARK = """(?:(?<!\p{L})(?:audio|ᴀᴜᴅɪᴏ|dub(?:bing|bed)?)\s*[:=]|🔊|🎧|🗣️?)"""
private const val SUBTITLE_MARK = """(?:(?<!\p{L})(?:multi[\s.-]?)?$SUBTITLE_LABEL(?!\p{L})|💬|📜|🔤)"""
private val SUBTITLE_SEGMENT =
    Regex("""(?iu)$SUBTITLE_MARK[^\n|\]\[]*?(?=$|[\n|\]\[]|$AUDIO_MARK)""")
private val BRACKETED_SUBTITLE_CODES =
    Regex("""(?iu)$SUBTITLE_MARK[ \t]*[:=]?(?:[ \t]*\[(?![ \t]*$AUDIO_MARK)[^\[\]\n]*])+""")
private val SUBTITLE_SUFFIX =
    Regex("""(?iu)(?<!\p{L})[\p{L}]{2,3}(?:[._-]$SUBTITLE_LABEL|subs?)(?!\p{L})""")
private val SUBTITLE_LANGUAGE_PREFIX = Regex(
    AUDIO_LANGUAGES.flatMap { listOf(it.englishName, it.nativeName) }
        .distinct().joinToString("|", prefix = """(?iu)(?<!\p{L})(?:pl|""", postfix = ")") { Regex.escape(it) } +
        """(?=[ ._-]+(?:subtitles?|napisy|untertitel|sous[ -]titres?|ondertitels|legendas?|subt[ií]tulos?)(?!\p{L}))"""
)
private val POLISH_SUBTITLE_MARK = Regex("""(?iu)(?<!\p{L})napisypl(?!\p{L})""")
private val SITE_LABEL = Regex("""(?i)(?:https?://|www\.)\S+|(?:🌐|»)[^\n|]*""")
private val CODE_WORD = Regex("""(?<![\p{L}\p{N}])\p{L}{2}(?![\p{L}\p{N}])""")
private val CODE_LIST_SEPARATOR = Regex("""[\s,;/+·&-]+""")
private val BRACKETED_LABEL = Regex("""\[([^\[\]\n]+)]|\(([^()\n]+)\)""")
private val AUDIO_LABEL = Regex("""(?iu)$AUDIO_MARK[^\n|\[\]]*""")
private val MULTI_AUDIO_LABEL =
    Regex("""(?iu)(?<!\p{L})(?:multi|dual)(?!\p{L})(?:[ ._:-]+audio(?!\p{L}))?[ ._:-]+([^\n|\[\]]+)""")
private val TECHNICAL_TAG = Regex("""(?i)(?<!\d)(?:2160[pᴘ]|1080[pᴘ]|720[pᴘ]|576[pᴘ]|480[pᴘ]|4k)(?![\p{L}\p{N}])""")

internal fun withoutStreamSites(text: String): String = SITE_LABEL.replace(text, " ")

internal fun withoutSubtitleLabels(text: String): String {
    val withoutSuffix = SUBTITLE_SUFFIX.replace(text, " ")
    val withoutPrefix = SUBTITLE_LANGUAGE_PREFIX.replace(withoutSuffix, " ")
    val withoutBracketedLabels = BRACKETED_SUBTITLE_CODES.replace(withoutPrefix, " ")
    return SUBTITLE_SEGMENT.replace(POLISH_SUBTITLE_MARK.replace(withoutBracketedLabels, " "), " ")
}

/** Bare two-letter words count only in a recognizable audio label or a video release name. */
internal fun shortStreamAudioCodes(audioText: String, description: String): Set<String> = buildSet {
    fun code(token: String): String? {
        if (token.length != 2) return null
        val normalized = token.lowercase().map { character ->
            when (character) {
                'ғ' -> 'f'
                'ѕ' -> 's'
                else -> SMALL_CAPS.indexOf(character).takeIf { it >= 0 }
                    ?.let { ASCII_CAPS[it].lowercaseChar() } ?: character
            }
        }.joinToString("").let {
            when (it) {
                "iw" -> "he"
                "in" -> "id"
                "nb", "nn" -> "no"
                else -> it
            }
        }
        return normalized.takeIf { it in SUPPORTED_AUDIO_CODES }
    }

    fun addCodeList(label: String, allowSingle: Boolean) {
        val tokens = label.trim().split(CODE_LIST_SEPARATOR)
        if (tokens.size < 2 && !allowSingle) return
        val codes = tokens.map(::code)
        if (codes.all { it != null }) addAll(codes.filterNotNull())
    }

    audioText.lineSequence().forEach { line ->
        val quality = TECHNICAL_TAG.find(line)
        CODE_WORD.findAll(line).forEach { match ->
            val token = match.value
            val styled = token.any { it !in 'a'..'z' && it !in 'A'..'Z' }
            val before = line.getOrNull(match.range.first - 1)
            val after = line.getOrNull(match.range.last + 1)
            val releaseTag = quality != null && (before == '.' || before == '_') &&
                (after == '.' || after == '_' || after == '-' || after == null)
            if (styled || releaseTag) code(token)?.let(::add)
        }
        BRACKETED_LABEL.findAll(line).forEach { match ->
            addCodeList(match.groupValues[1].ifEmpty { match.groupValues[2] }, allowSingle = true)
        }
        AUDIO_LABEL.findAll(line).forEach { match ->
            CODE_WORD.findAll(match.value).forEach { code(it.value)?.let(::add) }
        }
        MULTI_AUDIO_LABEL.findAll(line).forEach { addCodeList(it.groupValues[1], allowSingle = true) }
        if (line.all { !it.isLetter() || it.isUpperCase() }) addCodeList(line, allowSingle = false)
        quality?.let {
            val suffix = line.substring(it.range.last + 1).trim()
            if (suffix.all { !it.isLetter() || it.isUpperCase() }) addCodeList(suffix, allowSingle = true)
        }
    }
    description.lineSequence().filter { line -> line.all { !it.isLetter() || it.isUpperCase() } }
        .forEach { line -> addCodeList(line, allowSingle = true) }
}

private val LEKTOR_AS_FILM_TITLE = Regex("""(?im)^\s*lektor(?=[ ._(-]+(?:19|20)[0-9]{2}\b)""")
private val POLISH_AUDIO_MARK = Regex(
    """(?iu)(?<![\p{L}\p{N}])(?:pl|pldub(?:bing)?|lektor(?:ski|pl)?|dubb(?:ing)?pl)(?![\p{L}\p{N}])"""
)
private val VOSE_PATTERN = Regex("""(?i)(?<!\p{L})(vose|v\.o\.s\.e\.?)(?!\p{L})""")
private val SPANISH_DUB_PATTERN = Regex("""(?i)(?<!\p{L})(castellano|espa[nñ]ol|latino|spanish)(?!\p{L})""")

/** The audio languages a source names in its labels (subtitle-only mentions do not count). */
internal fun streamAudioLanguages(stream: StreamItem): Set<String> {
    val filename = stream.behaviorHints.filename?.takeIf { it.isNotBlank() }
        ?: stream.clientResolve?.filename?.takeIf { it.isNotBlank() }
        ?: stream.clientResolve?.stream?.raw?.filename
    val raw = withoutStreamSites(listOfNotNull(stream.name, stream.title, stream.description, filename).joinToString("\n"))
    val text = withoutSubtitleLabels(raw)
    val shortCodes = shortStreamAudioCodes(text, withoutSubtitleLabels(withoutStreamSites(stream.description.orEmpty())))
    return AUDIO_LANGUAGES.asSequence()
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
}

/** F2: stable reorder, sources in a preferred audio language first; add-on order kept inside each group. */
internal fun List<StreamItem>.preferAudioLanguages(codes: Set<String>): List<StreamItem> {
    if (codes.isEmpty() || size < 2) return this
    val wanted = normalizeAudioLanguageCodes(codes)
    val (preferred, rest) = partition { stream -> streamAudioLanguages(stream).any { it in wanted } }
    return if (preferred.isEmpty() || rest.isEmpty()) this else preferred + rest
}
