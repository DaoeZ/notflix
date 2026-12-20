package com.nuvio.app.features.player

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.ConnectivityManager
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

@Composable
internal actual fun PlayerSeekThumbnail(
    url: String,
    headers: Map<String, String>,
    positionMs: Long?,
    durationMs: Long,
    playheadMs: Long,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val loader = remember(url, headers) { url.takeIf { it.isNotBlank() }?.let { SeekThumbnailLoader(it, headers.toMap()) } }
    DisposableEffect(loader) { onDispose { loader?.release() } }
    val currentPlayhead by rememberUpdatedState(playheadMs)
    val scrubbing by rememberUpdatedState(positionMs != null)
    // Promoter 20-12, "instant, like YouTube": frames along the whole title are read ahead while it plays,
    // nearest to where the viewer is first, so a scrub finds one ready. Not on metered data (each frame is
    // a read of the stream), and it waits while the viewer is scrubbing so their frame goes first.
    LaunchedEffect(loader, durationMs > 0L) {
        if (loader == null || durationMs <= 0L || isMetered(context)) return@LaunchedEffect
        delay(PREFETCH_START_DELAY_MS)
        val step = if (durationMs > 3 * 3_600_000L) 90_000L else 60_000L
        val grid = (0L..durationMs step step).map(SeekThumbnailLoader::bucketOf).distinct().toMutableList()
        var misses = 0
        while (grid.isNotEmpty() && loader.usable && misses < 5) {
            if (scrubbing) {
                delay(300)
                continue
            }
            val next = grid.minBy { abs(it - currentPlayhead) }
            grid.remove(next)
            if (loader.cached(next) != null) continue
            misses = if (loader.frameAt(next) == null) misses + 1 else 0
            delay(PREFETCH_GAP_MS)
        }
    }
    if (positionMs == null || loader == null) return
    val bucket = SeekThumbnailLoader.bucketOf(positionMs)
    // The nearest frame already read shows at once; the exact one replaces it when it arrives.
    var frame by remember(loader, bucket) { mutableStateOf(loader.cached(positionMs) ?: loader.nearest(positionMs)) }
    LaunchedEffect(loader, bucket) {
        if (loader.cached(positionMs) != null) return@LaunchedEffect
        delay(120)
        loader.frameAt(positionMs)?.let { frame = it }
    }
    SeekThumbnailFrame((frame ?: return).asImageBitmap(), positionMs, modifier)
}

private const val PREFETCH_START_DELAY_MS = 8_000L
private const val PREFETCH_GAP_MS = 400L

private fun isMetered(context: Context): Boolean =
    runCatching { (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered }
        .getOrDefault(true)

/**
 * One frame per 10-second bucket, read from the stream with the platform MediaMetadataRetriever, one
 * request at a time. If the source cannot be opened (magnet, HLS the retriever does not read, server
 * refusal) the loader turns itself off and no picture is shown.
 *
 * shortcut: each frame is a separate network read on the stream's server; port a keyframe-index engine
 * (Nuvio Arc's) if weak phones stutter or debrid hosts limit connections.
 */
private class SeekThumbnailLoader(private val url: String, private val headers: Map<String, String>) {
    @OptIn(ExperimentalCoroutinesApi::class)
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    // Sized in KB: about 180 frames of 240x135, enough for the read-ahead grid of a long film plus scrubs.
    private val cache = object : LruCache<Long, Bitmap>(24 * 1024) {
        override fun sizeOf(key: Long, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }
    private val reader = PreviewResource(
        create = { MediaMetadataRetriever() },
        configure = { source ->
            if (url.startsWith("http", ignoreCase = true)) source.setDataSource(url, headers)
            else source.setDataSource(url.removePrefix("file://"))
        },
        dispose = { it.release() },
    )
    @Volatile private var released = false
    @Volatile private var failed = false

    /** False once released or once the source could not be opened. */
    val usable: Boolean get() = !released && !failed

    fun cached(positionMs: Long): Bitmap? = cache.get(bucketOf(positionMs))

    /** The closest frame already read, within [NEAREST_WINDOW_MS], to show while the exact one loads. */
    fun nearest(positionMs: Long): Bitmap? {
        val key = cache.snapshot().keys.minByOrNull { abs(it - positionMs) } ?: return null
        return if (abs(key - positionMs) <= NEAREST_WINDOW_MS) cache.get(key) else null
    }

    suspend fun frameAt(positionMs: Long): Bitmap? = withContext(dispatcher) {
        val bucket = bucketOf(positionMs)
        cache.get(bucket)?.let { return@withContext it }
        if (!usable) return@withContext null
        val source = reader.get()
        if (source == null) {
            failed = true
            return@withContext null
        }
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
            getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, FRAME_WIDTH, FRAME_HEIGHT)
        } else {
            getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { full ->
                val height = (FRAME_WIDTH * full.height / full.width.coerceAtLeast(1)).coerceAtLeast(1)
                Bitmap.createScaledBitmap(full, FRAME_WIDTH, height, true).also { if (it !== full) full.recycle() }
            }
        }

    companion object {
        private const val FRAME_WIDTH = 240
        private const val FRAME_HEIGHT = 135
        private const val NEAREST_WINDOW_MS = 90_000L

        fun bucketOf(positionMs: Long): Long = positionMs.coerceAtLeast(0L) / 10_000L * 10_000L
    }
}
