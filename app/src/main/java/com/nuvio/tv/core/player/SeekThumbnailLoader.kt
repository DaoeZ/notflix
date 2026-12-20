package com.nuvio.tv.core.player

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Seek thumbnails (W1): one frame per 10-second bucket, read from the stream itself with the platform
 * MediaMetadataRetriever, one request at a time. If the source cannot be opened (magnet, HLS the
 * retriever does not read, server refusal) the loader turns itself off and the bar shows no picture.
 *
 * shortcut: each frame is a separate network read on the playback connection's server; port a
 * keyframe-index engine (Nuvio Arc's) if weak boxes stutter or debrid hosts limit connections.
 */
class SeekThumbnailLoader(private val url: String, private val headers: Map<String, String>) {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    private val cache = LruCache<Long, Bitmap>(CACHE_SIZE)
    private val reader = PreviewResource(
        create = { MediaMetadataRetriever() },
        configure = { source ->
            if (url.startsWith("http", ignoreCase = true)) source.setDataSource(url, headers)
            else source.setDataSource(url.removePrefix("file://"))
        },
        dispose = { it.release() },
    )
    @Volatile private var released = false

    fun cached(positionMs: Long): Bitmap? = cache.get(bucketOf(positionMs))

    suspend fun frameAt(positionMs: Long): Bitmap? = withContext(dispatcher) {
        val bucket = bucketOf(positionMs)
        cache.get(bucket)?.let { return@withContext it }
        if (released) return@withContext null
        val source = reader.get() ?: return@withContext null
        if (released) return@withContext null
        val frame = runCatching { source.frame(bucket * 1_000L) }.getOrNull() ?: return@withContext null
        if (released) return@withContext null
        cache.put(bucket, frame)
        frame
    }

    fun release() {
        released = true
        CoroutineScope(dispatcher).launch {
            reader.close()
            cache.evictAll()
        }
    }

    private fun MediaMetadataRetriever.frame(timeUs: Long): Bitmap? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, WIDTH, HEIGHT)
        } else {
            getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { full ->
                val height = (WIDTH * full.height / full.width.coerceAtLeast(1)).coerceAtLeast(1)
                Bitmap.createScaledBitmap(full, WIDTH, height, true).also { if (it !== full) full.recycle() }
            }
        }

    companion object {
        private const val BUCKET_MS = 10_000L
        private const val CACHE_SIZE = 40
        private const val WIDTH = 320
        private const val HEIGHT = 180

        fun bucketOf(positionMs: Long): Long = positionMs.coerceAtLeast(0L) / BUCKET_MS * BUCKET_MS
    }
}
