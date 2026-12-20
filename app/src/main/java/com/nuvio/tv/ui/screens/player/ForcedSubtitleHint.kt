package com.nuvio.tv.ui.screens.player

// Track titles and filenames often use underscores instead of spaces.
private val forcedLabel = Regex(
    """(?<![\p{L}\p{N}])(?:forced|forzad[oa]s?)(?![\p{L}\p{N}])""",
    RegexOption.IGNORE_CASE
)
private val negativeLabel = Regex(
    """(?:^|[^\p{L}\p{N}])(?:no|not|non|sin)[\s._-]+$""",
    RegexOption.IGNORE_CASE
)
private val disabledFlag = Regex("""^=(?:0|false|no|off)(?:[&#]|$)""", RegexOption.IGNORE_CASE)

internal fun hasForcedSubtitleHint(text: String): Boolean {
    val label = text.replace("%20", " ").replace('+', ' ')
    return forcedLabel.findAll(label).any { match ->
        !negativeLabel.containsMatchIn(label.substring(0, match.range.first)) &&
            !disabledFlag.containsMatchIn(label.substring(match.range.last + 1))
    }
}
