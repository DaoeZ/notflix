package com.nuvio.tv.core.util

private val HOURS = Regex("(\\d+)\\s*h")
private val MINUTES = Regex("(\\d+)\\s*m(?:in)?")

fun parseRuntimeMinutes(runtime: String?): Int? {
    val normalized = runtime?.trim()?.lowercase()?.takeIf { it.isNotBlank() } ?: return null
    val hours = HOURS.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()
    val minutes = MINUTES.find(normalized)?.groupValues?.getOrNull(1)?.toIntOrNull()
    if (hours != null || minutes != null) return (hours ?: 0) * 60 + (minutes ?: 0)
    return normalized.filter(Char::isDigit).toIntOrNull()
}
