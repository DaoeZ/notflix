package com.notflix.mobile.downloads

import com.notflix.mobile.streams.StreamAutoPlayPriorityRule
import com.notflix.mobile.streams.StreamAutoPlayQuality
import com.nuvio.app.features.downloads.DownloadItem
import com.nuvio.app.features.downloads.DownloadStatus
import com.nuvio.app.features.downloads.smartDownloadsOverCap
import com.nuvio.app.features.streams.StreamBehaviorHints
import com.nuvio.app.features.streams.StreamItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class NotflixSmartDownloadsTest {
    private fun item(id: String, bytes: Long, updated: Long, automatic: Boolean) = DownloadItem(
        id = id,
        contentType = "series",
        parentMetaId = id,
        parentMetaType = "series",
        videoId = id,
        title = id,
        streamTitle = id,
        providerName = "Test",
        sourceUrl = "https://example.invalid/$id.mkv",
        fileName = "$id.mkv",
        status = DownloadStatus.Completed,
        downloadedBytes = bytes,
        totalBytes = bytes,
        createdAtEpochMs = updated,
        updatedAtEpochMs = updated,
        automatic = automatic,
    )

    @Test
    fun theLimitNeverDeletesWhatTheUserDownloaded() {
        val items = listOf(
            item("own-old", 40, 1, automatic = false),
            item("auto-old", 10, 2, automatic = true),
            item("auto-new", 10, 3, automatic = true),
        )
        assertEquals(emptyList(), smartDownloadsOverCap(items, cap = 20))
        assertEquals(listOf("auto-old"), smartDownloadsOverCap(items, cap = 15).map { it.id })
        assertEquals(listOf("auto-new"), smartDownloadsOverCap(items, cap = 15, setOf("auto-old|movie")).map { it.id })
    }

    private fun stream(addon: String, name: String, group: String? = null) = StreamItem(
        name = name,
        addonName = addon,
        addonId = addon,
        behaviorHints = StreamBehaviorHints(bingeGroup = group),
    )

    @Test
    fun theSourceTheUserPickedWinsOverThePriorityList() {
        val rules = listOf(StreamAutoPlayPriorityRule(quality = StreamAutoPlayQuality.FHD_1080))
        val listed = stream("Listed", "1080p", "other")
        val picked = stream("Picked", "2160p", "picked")
        val candidates = listOf(listed, picked)

        assertEquals(picked, NotflixAutoDownloadEngine.selectBestDownloadableStream(
            candidates, DownloadSourcePreference(bingeGroup = "picked", addonId = "Picked"), rules,
        ))
        // Gone: the list decides, and what it excludes is still not downloaded.
        val gone = DownloadSourcePreference(bingeGroup = "missing", addonId = "Missing")
        assertEquals(listed, NotflixAutoDownloadEngine.selectBestDownloadableStream(candidates, gone, rules))
        assertNull(NotflixAutoDownloadEngine.selectBestDownloadableStream(listOf(picked), gone, rules))
    }
}
