package com.nuvio.tv.data.local

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight profile-scoped store for Calendar "Avísame" release reminders on TV.
 * Uses SharedPreferences so reads are cached in memory with zero DataStore startup cost.
 */
@Singleton
class NotflixCalendarReminderStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val prefs by lazy {
        context.getSharedPreferences("notflix_calendar_reminders", Context.MODE_PRIVATE)
    }

    private val _remindedKeys = MutableStateFlow<Set<String>>(emptySet())
    val remindedKeys: StateFlow<Set<String>> = _remindedKeys.asStateFlow()

    @Volatile
    private var activeProfileId: Int = -1

    fun loadForProfile(profileId: Int): Set<String> {
        if (activeProfileId == profileId && _remindedKeys.value.isNotEmpty()) {
            return _remindedKeys.value
        }
        activeProfileId = profileId
        val loaded = prefs.getStringSet(prefKey(profileId), emptySet())?.toSet().orEmpty()
        _remindedKeys.value = loaded
        return loaded
    }

    /** Keeps what the notice needs. Reminders set before 1.1 get theirs when the calendar lists the episode. */
    fun remember(profileId: Int, releases: Map<String, Release>) {
        val known = storedReleases(profileId)
        val updated = known + releases.filterKeys { it in loadForProfile(profileId) }
        if (updated != known) saveReleases(profileId, updated)
    }

    /** Up to [max] reminders whose episode is out, oldest first. They are removed: each notice shows once. */
    fun takeDue(profileId: Int, nowMs: Long, max: Int = 3): List<Release> {
        val reminded = loadForProfile(profileId)
        val releases = storedReleases(profileId).filterKeys { it in reminded }
        val due = releases.entries.filter { it.value.atMs <= nowMs }.sortedBy { it.value.atMs }.take(max)
        if (due.isEmpty()) return emptyList()
        val keys = due.map { it.key }.toSet()
        _remindedKeys.value = reminded - keys
        prefs.edit().putStringSet(prefKey(profileId), reminded - keys).apply()
        saveReleases(profileId, releases - keys)
        return due.map { it.value }
    }

    private fun storedReleases(profileId: Int): Map<String, Release> = runCatching {
        val json = JSONObject(prefs.getString(releasesKey(profileId), null) ?: return emptyMap())
        json.keys().asSequence().associateWith { key ->
            json.getJSONObject(key).let {
                Release(it.getString("series"), it.optInt("season"), it.optInt("episode"), it.getLong("at"))
            }
        }
    }.getOrDefault(emptyMap())

    private fun saveReleases(profileId: Int, releases: Map<String, Release>) {
        val json = JSONObject()
        releases.forEach { (key, release) ->
            json.put(key, JSONObject().put("series", release.series).put("season", release.season)
                .put("episode", release.episode).put("at", release.atMs))
        }
        prefs.edit().putString(releasesKey(profileId), json.toString()).apply()
    }

    fun toggle(profileId: Int, key: String): Boolean {
        if (activeProfileId != profileId) loadForProfile(profileId)
        val current = _remindedKeys.value
        val added = key !in current
        val updated = if (added) current + key else current - key
        _remindedKeys.value = updated
        prefs.edit().putStringSet(prefKey(profileId), updated).apply()
        return added
    }

    fun clearProfile(profileId: Int) {
        prefs.edit().remove(prefKey(profileId)).remove(releasesKey(profileId)).apply()
        if (activeProfileId == profileId) _remindedKeys.value = emptySet()
    }

    private fun prefKey(profileId: Int): String = "reminders_p$profileId"

    private fun releasesKey(profileId: Int): String = "releases_p$profileId"

    /** What airs at [atMs]; [episode] is 0 when the source did not say which one. */
    data class Release(val series: String, val season: Int, val episode: Int, val atMs: Long)

    companion object {
        fun keyOf(contentId: String, season: Int?, episode: Int?): String =
            "${contentId.trim().lowercase()}:S${season ?: 0}E${episode ?: 0}"
    }
}
