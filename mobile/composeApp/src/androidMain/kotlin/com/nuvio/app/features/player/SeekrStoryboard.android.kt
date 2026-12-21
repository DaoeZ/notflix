package com.nuvio.app.features.player

import android.graphics.Bitmap
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Ready-made seek previews from Seekr (seekr.tv) with the viewer's own key, as the Apple TV fork does:
 * one lookup per title and file length gives a signed WebVTT whose cues point at tiles in JPEG sprite
 * sheets. The sheets are downloaded once (compressed) and each tile is cut out on demand, so a scrub is
 * instant. A title Seekr does not have returns null and the frames come from the stream as before.
 *
 * shortcut: the signed URLs are not looked up again when they expire; the sheets are fetched right after
 * the lookup, so only a sheet that failed then is lost. Add a refresh if long sessions miss tiles.
 */
internal class SeekrStoryboard private constructor(
    private val cues: List<Cue>,
    /** The played file's length over the sprites' source length. */
    private val scale: Double,
) {
    private data class Cue(val startMs: Long, val endMs: Long, val sheet: String, val rect: Rect)

    private val sheets = ConcurrentHashMap<String, BitmapRegionDecoder>()
    private val tiles = LruCache<Long, Bitmap>(240)

    /** Downloads every sprite sheet, nearest to [aroundMs] first. */
    suspend fun prefetch(aroundMs: Long) = withContext(Dispatchers.IO) {
        cues.sortedBy { kotlin.math.abs(it.startMs - sourceMs(aroundMs)) }
            .map { it.sheet }.distinct()
            .forEach { sheet(it) }
    }

    fun cachedTile(positionMs: Long): Bitmap? = tiles.get(SeekThumbnailBucket.of(positionMs))

    suspend fun tile(positionMs: Long): Bitmap? = withContext(Dispatchers.IO) {
        val bucket = SeekThumbnailBucket.of(positionMs)
        tiles.get(bucket)?.let { return@withContext it }
        val cue = cueAt(sourceMs(positionMs)) ?: return@withContext null
        val decoder = sheet(cue.sheet) ?: return@withContext null
        val tile = runCatching { synchronized(decoder) { decoder.decodeRegion(cue.rect, null) } }.getOrNull()
            ?: return@withContext null
        tiles.put(bucket, tile)
        tile
    }

    private fun sourceMs(positionMs: Long): Long = (positionMs / scale).toLong()

    private fun cueAt(ms: Long): Cue? {
        var low = 0
        var high = cues.lastIndex
        while (low <= high) {
            val mid = (low + high) ushr 1
            val cue = cues[mid]
            when {
                ms < cue.startMs -> high = mid - 1
                ms >= cue.endMs -> low = mid + 1
                else -> return cue
            }
        }
        return null
    }

    private fun sheet(url: String): BitmapRegionDecoder? {
        sheets[url]?.let { return it }
        val bytes = runCatching {
            client.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body?.bytes() else null }
        }.getOrNull() ?: return null
        val decoder = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) BitmapRegionDecoder.newInstance(bytes, 0, bytes.size)
            else @Suppress("DEPRECATION") BitmapRegionDecoder.newInstance(bytes, 0, bytes.size, false)
        }.getOrNull() ?: return null
        return sheets.putIfAbsent(url, decoder) ?: decoder
    }

    companion object {
        private const val API = "https://api.seekr.tv"
        private val client = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()

        /** The storyboard for this title and file length, or null without one (or without a key). */
        suspend fun load(title: SeekPreviewTitle, durationMs: Long, apiKey: String): SeekrStoryboard? =
            withContext(Dispatchers.IO) {
                if (apiKey.isBlank() || durationMs <= 0L) return@withContext null
                val lookup = lookupUrl(title, durationMs) ?: return@withContext null
                val body = runCatching {
                    client.newCall(Request.Builder().url(lookup).header("X-API-Key", apiKey).build()).execute()
                        .use { if (it.isSuccessful) it.body?.string() else null }
                }.getOrNull() ?: return@withContext null
                val json = runCatching { JSONObject(body) }.getOrNull() ?: return@withContext null
                val vttUrl = json.optString("vtt_url").takeIf { it.startsWith("http") } ?: return@withContext null
                val scale = json.optDouble("scale", 1.0).takeIf { it.isFinite() && it > 0 } ?: 1.0
                // The VTT and the tiles are signed: the key does not go there.
                val vtt = runCatching {
                    client.newCall(Request.Builder().url(vttUrl).build()).execute()
                        .use { if (it.isSuccessful) it.body?.string() else null }
                }.getOrNull() ?: return@withContext null
                parseVtt(vtt, vttUrl).takeIf { it.isNotEmpty() }?.let { SeekrStoryboard(it, scale) }
            }

        /** `/sprites` with one identifier (IMDb first) and the file's length, as Seekr expects. */
        private fun lookupUrl(title: SeekPreviewTitle, durationMs: Long): String? {
            val parts = title.contentId.trim().lowercase().split(':')
            val first = parts.firstOrNull() ?: return null
            val imdb = first.takeIf { it.length > 2 && it.startsWith("tt") && it.drop(2).all(Char::isDigit) }
            val tmdb = if (first == "tmdb") parts.getOrNull(1)?.toIntOrNull()?.takeIf { it > 0 } else null
            if (imdb == null && tmdb == null) return null
            val url = "$API/sprites".toHttpUrl().newBuilder().addQueryParameter("duration_ms", durationMs.toString())
            val season = title.season
            val episode = title.episode
            if (season != null && episode != null && season >= 0 && episode > 0) {
                if (imdb != null) url.addQueryParameter("show_imdb_id", imdb) else url.addQueryParameter("show_tmdb_id", tmdb.toString())
                url.addQueryParameter("season", season.toString()).addQueryParameter("episode", episode.toString())
            } else {
                if (imdb != null) url.addQueryParameter("imdb_id", imdb) else url.addQueryParameter("tmdb_id", tmdb.toString())
            }
            return url.build().toString()
        }

        private fun parseVtt(vtt: String, vttUrl: String): List<Cue> {
            val lines = vtt.lines()
            val base = runCatching { URI(vttUrl) }.getOrNull()
            val cues = ArrayList<Cue>()
            var i = 0
            while (i < lines.size) {
                val line = lines[i].trim()
                if ("-->" in line && i + 1 < lines.size) {
                    val (start, end) = line.split("-->").map { timestampMs(it.trim().substringBefore(' ')) }
                    val payload = lines[i + 1].trim()
                    val sheet = payload.substringBefore("#xywh=")
                    val xywh = payload.substringAfter("#xywh=", "").split(',').mapNotNull { it.trim().toDoubleOrNull()?.toInt() }
                    if (start != null && end != null && xywh.size == 4 && sheet.isNotBlank()) {
                        val absolute = if (sheet.startsWith("http")) sheet else base?.resolve(sheet)?.toString()
                        if (absolute != null) {
                            cues += Cue(start, end, absolute, Rect(xywh[0], xywh[1], xywh[0] + xywh[2], xywh[1] + xywh[3]))
                        }
                        i++
                    }
                }
                i++
            }
            return cues.sortedBy { it.startMs }
        }

        /** "HH:MM:SS.mmm" or "MM:SS.mmm" in milliseconds. */
        private fun timestampMs(raw: String): Long? {
            val parts = raw.split(':').map { it.toDoubleOrNull() ?: return null }
            val seconds = when (parts.size) {
                3 -> parts[0] * 3600 + parts[1] * 60 + parts[2]
                2 -> parts[0] * 60 + parts[1]
                1 -> parts[0]
                else -> return null
            }
            return (seconds * 1000).toLong()
        }
    }
}

/** The 10-second buckets the seek previews are cached by. */
internal object SeekThumbnailBucket {
    fun of(positionMs: Long): Long = positionMs.coerceAtLeast(0L) / 10_000L * 10_000L
}
