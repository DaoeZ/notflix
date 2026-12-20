package com.nuvio.app.features.player

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal actual fun PlayerSeekThumbnail(
    url: String,
    headers: Map<String, String>,
    positionMs: Long?,
    modifier: Modifier,
) {
    val loader = remember(url, headers) { url.takeIf { it.isNotBlank() }?.let { SeekThumbnailLoader(it, headers.toMap()) } }
    DisposableEffect(loader) { onDispose { loader?.release() } }
    if (positionMs == null || loader == null) return
    val bucket = SeekThumbnailLoader.bucketOf(positionMs)
    var frame by remember(loader, bucket) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(loader, bucket) {
        frame = seekPreview({ loader.cached(positionMs) }, { loader.frameAt(positionMs) })
    }
    SeekThumbnailFrame((frame ?: return).asImageBitmap(), positionMs, modifier)
}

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
    private val cache = LruCache<Long, Bitmap>(40)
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
            getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 320, 180)
        } else {
            getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { full ->
                val height = (320 * full.height / full.width.coerceAtLeast(1)).coerceAtLeast(1)
                Bitmap.createScaledBitmap(full, 320, height, true).also { if (it !== full) full.recycle() }
            }
        }

    companion object {
        fun bucketOf(positionMs: Long): Long = positionMs.coerceAtLeast(0L) / 10_000L * 10_000L
    }
}
