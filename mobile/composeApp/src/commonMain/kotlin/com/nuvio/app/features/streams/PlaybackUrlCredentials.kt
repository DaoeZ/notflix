package com.nuvio.app.features.streams

private val credentialQueryKeys = setOf(
    "accesskey",
    "accesssignature",
    "accesssig",
    "access_token",
    "accesstoken",
    "auth",
    "authkey",
    "authsig",
    "authsignature",
    "auth_token",
    "authtoken",
    "e",
    "exp",
    "expiration",
    "expire",
    "expires",
    "expiresat",
    "expiresin",
    "expires_in",
    "expiry",
    "hmac",
    "jwt",
    "keypairid",
    "policy",
    "sig",
    "signature",
    "signed",
    "st",
    "t",
    "token",
)

private val credentialKeyFragments = listOf(
    "token",
    "signature",
    "expires",
    "expiry",
)

internal fun String.hasLikelyExpiringPlaybackCredentials(): Boolean {
    val query = substringAfter('?', missingDelimiterValue = "")
        .substringBefore('#')
        .takeIf { it.isNotBlank() }
        ?: return false

    return query
        .split('&', ';')
        .any { rawParameter ->
            val rawKey = rawParameter
                .substringBefore('=', missingDelimiterValue = "")
                .trim()
                .lowercase()
            if (rawKey.isBlank()) return@any false

            val compactKey = rawKey
                .replace("-", "")
                .replace("_", "")
                .replace(".", "")

            rawKey in credentialQueryKeys ||
                compactKey in credentialQueryKeys ||
                credentialKeyFragments.any { fragment ->
                    rawKey.contains(fragment) || compactKey.contains(fragment)
                }
        }
}

private val rejectedLinkRegex = Regex("\\bHTTP (?:error )?(?:401|403|404|410)\\b", RegexOption.IGNORE_CASE)

/** True when a playback error says the server refused the link itself, which may only be old. */
internal fun String.reportsRejectedLink(): Boolean = rejectedLinkRegex.containsMatchIn(this)

/** True when the server answered with something that is not video, such as an expired link's error page. */
internal fun String.reportsUnplayableContent(): Boolean =
    contains("ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED") || contains("unrecognized file format", ignoreCase = true)

internal fun String.redactedForLogs(): String = substringBefore('?').substringBefore('#')
