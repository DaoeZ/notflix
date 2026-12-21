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
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.exoplayer.SeekParameters
import androidx.media3.transformer.ExperimentalFrameExtractor
import kotlin.math.abs

@Composable
internal actual fun PlayerSeekThumbnail(
    url: String,
    headers: Map<String, String>,
    positionMs: Long?,
    durationMs: Long,
    playheadMs: Long,
    modifier: Modifier,
    title: SeekPreviewTitle?,
) {
    val context = LocalContext.current
    val loader = remember(url, headers) { url.takeIf { it.isNotBlank() }?.let { SeekThumbnailLoader(context.applicationContext, it, headers.toMap()) } }
    DisposableEffect(loader) { onDispose { loader?.release() } }
    val currentPlayhead by rememberUpdatedState(playheadMs)
    val scrubbing by rememberUpdatedState(positionMs != null)
    // Promoter 20-12: with the viewer's own Seekr key, ready-made previews (instant, like YouTube) come
    // first; a title Seekr does not have keeps the frames read from the stream.
    val seekrKey = remember(title) { if (title == null) "" else com.notflix.mobile.settings.NotflixSeekr.apiKey() }
    var storyboard by remember(title, seekrKey) { mutableStateOf<SeekrStoryboard?>(null) }
    LaunchedEffect(title, seekrKey, durationMs > 0L) {
        if (title == null || seekrKey.isEmpty() || durationMs <= 0L) return@LaunchedEffect
        val board = SeekrStoryboard.load(title, durationMs, seekrKey) ?: return@LaunchedEffect
        storyboard = board
        board.prefetch(currentPlayhead)
    }
    // Promoter 20-12, "instant, like YouTube": frames along the whole title are read ahead while it plays,
    // nearest to where the viewer is first, so a scrub finds one ready. Not on metered data (each frame is
    // a read of the stream), and it waits while the viewer is scrubbing so their frame goes first.
    LaunchedEffect(loader, durationMs > 0L) {
        if (loader == null || durationMs <= 0L || isMetered(context)) return@LaunchedEffect
        delay(PREFETCH_START_DELAY_MS)
        val step = if (durationMs > 3 * 3_600_000L) 90_000L else 60_000L
        val grid = (0L..durationMs step step).map(SeekThumbnailLoader::bucketOf).distinct().toMutableList()
        var misses = 0
        while (grid.isNotEmpty() && loader.usable && misses < 5 && storyboard == null) {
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
    val board = storyboard
    if (positionMs == null || (loader == null && board == null)) return
    val bucket = SeekThumbnailLoader.bucketOf(positionMs)
    // The nearest frame already read shows at once; the exact one replaces it when it arrives.
    var frame by remember(loader, board, bucket) {
        mutableStateOf(board?.cachedTile(positionMs) ?: loader?.cached(positionMs) ?: loader?.nearest(positionMs))
    }
    LaunchedEffect(loader, board, bucket) {
        board?.tile(positionMs)?.let {
            frame = it
            return@LaunchedEffect
        }
        if (loader == null || loader.cached(positionMs) != null) return@LaunchedEffect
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
private class SeekThumbnailLoader(
    context: Context,
    private val url: String,
    private val headers: Map<String, String>,
) {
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

    // Promoter 20-12: 4K Real-Debrid series showed a black box. The platform retriever does not tone-map
    // HDR / 10-bit video; Media3's frame extractor does, so it reads first and the retriever is the
    // fallback. It cannot send request headers, so sources that need them keep the retriever.
    private val media3 = if (headers.isEmpty() && url.startsWith("http", ignoreCase = true)) Media3Frames(context, url) else null
    private var media3Misses = 0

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
        if (media3 != null && media3Misses < 3) {
            val picture = media3.frame(bucket)?.takeUnless { it.isBlank() }
            if (released) return@withContext null
            if (picture != null) {
                media3Misses = 0
                cache.put(bucket, picture)
                return@withContext picture
            }
            media3Misses++
        }
        val source = reader.get()
        if (source == null) {
            failed = true
            return@withContext null
        }
        if (released) return@withContext null
        val frame = runCatching { source.frame(bucket * 1_000L) }.getOrNull() ?: return@withContext null
        if (released) return@withContext null
        // Promoter 20-12, beta 2: the box showed all black. Some decoders hand back an empty picture (HDR /
        // 10-bit, a failed decode); a blank frame is dropped so the box shows a real one or nothing.
        if (frame.isBlank()) return@withContext null
        cache.put(bucket, frame)
        frame
    }

    fun release() {
        released = true
        media3?.release()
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

    /** True when an 8×8 sample of the picture is all near-black or transparent. */
    private fun Bitmap.isBlank(): Boolean = runCatching { blankSample() }.getOrDefault(false)

    private fun Bitmap.blankSample(): Boolean {
        if (width <= 0 || height <= 0) return true
        for (iy in 0 until 8) for (ix in 0 until 8) {
            val c = getPixel((width - 1) * ix / 7, (height - 1) * iy / 7)
            val alpha = c ushr 24
            val luma = (((c shr 16) and 0xFF) * 3 + ((c shr 8) and 0xFF) * 6 + (c and 0xFF)) / 10
            if (alpha > 16 && luma > 20) return false
        }
        return true
    }

    companion object {
        private const val FRAME_WIDTH = 240
        private const val FRAME_HEIGHT = 135
        private const val NEAREST_WINDOW_MS = 90_000L

        const val FRAME_HEIGHT_PX = FRAME_HEIGHT

        fun bucketOf(positionMs: Long): Long = positionMs.coerceAtLeast(0L) / 10_000L * 10_000L
    }
}

/**
 * Media3's frame extractor on the stream, scaled to the preview height on the GPU. It runs a small
 * player of its own (software decoder by default, so it does not take the hardware decoder playback
 * uses) and must be driven from one thread with a looper: the main thread here.
 */
@OptIn(UnstableApi::class)
private class Media3Frames(context: Context, url: String) {
    private val extractor: ExperimentalFrameExtractor? by lazy {
        runCatching {
            ExperimentalFrameExtractor(
                context,
                ExperimentalFrameExtractor.Configuration.Builder()
                    .setSeekParameters(SeekParameters.CLOSEST_SYNC)
                    .build(),
            ).also {
                it.setMediaItem(MediaItem.fromUri(url), listOf(Presentation.createForHeight(SeekThumbnailLoader.FRAME_HEIGHT_PX)))
            }
        }.getOrNull()
    }
    @Volatile private var released = false

    suspend fun frame(positionMs: Long): Bitmap? {
        if (released) return null
        val future = withContext(Dispatchers.Main) { if (released) null else extractor?.getFrame(positionMs) } ?: return null
        return withTimeoutOrNull(FRAME_TIMEOUT_MS) {
            suspendCancellableCoroutine<Bitmap?> { done ->
                future.addListener({ done.resume(runCatching { future.get().bitmap }.getOrNull()) }, Runnable::run)
                done.invokeOnCancellation { future.cancel(false) }
            }
        }
    }

    fun release() {
        released = true
        CoroutineScope(Dispatchers.Main).launch { runCatching { extractor?.release() } }
    }

    private companion object {
        const val FRAME_TIMEOUT_MS = 15_000L
    }
}
