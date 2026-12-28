package com.nuvio.app.features.player.seekpreview

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Process
import android.util.Log
import android.util.LruCache
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.HttpDataSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentSkipListMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.math.abs

/** A preview picture; not [exact] when it is only the closest one ready. */
internal class SeekPicture(val bitmap: Bitmap, val exact: Boolean)

/**
 * Seek previews of one stream (promoter 22-12: rebuilt without a second player). Keyframes are downloaded a
 * few at a time (promoter 25-12: nearly instant); the rest happens on one background thread of its own:
 * decode it, keep it as a small JPEG in memory and on disk. The disk copy is filed under the file's size and length, so another link to the same file finds it.
 *
 * Nothing here may reach the player: any failure means no picture, and after a few in a row, or as soon as
 * the server asks to slow down, the loader stops for this stream.
 */
@OptIn(UnstableApi::class)
internal class SeekThumbnailLoader(
    private val context: Context,
    url: String,
    headers: Map<String, String>,
    dataSourceFactory: DataSource.Factory,
) {
    private val uri = Uri.parse(url)
    private val executor = Executors.newSingleThreadScheduledExecutor { work ->
        Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
            work.run()
        }, "SeekThumbnails")
    }
    private val dispatcher = executor.asCoroutineDispatcher()
    private val reader = SeekKeyframeReader(
        uri = uri,
        dataSourceFactory = dataSourceFactory,
        pinRedirects = headers.keys.none { it.equals("Authorization", true) || it.equals("Cookie", true) },
    )
    private val decoder = SeekKeyframeDecoder()

    /** JPEGs by the time of their keyframe, in ms. A whole film takes 2-3 MB. */
    private val pictures = ConcurrentSkipListMap<Long, ByteArray>()
    private val decoded = LruCache<Long, Bitmap>(12)

    // Only on the loader's thread.
    private var opened = false
    private var folder: File? = null
    private var misses = 0
    private var idle: ScheduledFuture<*>? = null

    @Volatile private var stopped = false

    /** False once released or once this stream turned out to give no pictures. */
    val usable: Boolean get() = !stopped

    /** A torrent or local proxy: reading all over the file would take pieces from what is playing. */
    val readsAhead: Boolean = uri.host.orEmpty().lowercase() !in setOf("127.0.0.1", "localhost", "::1", "[::1]")

    /** Pictures the viewer waits for never queue behind those read ahead. */
    private val wanted = Semaphore(if (readsAhead) 2 else 1)

    fun covers(positionMs: Long): Boolean = nearestKey(positionMs)?.let { abs(it - positionMs) <= COVERED_MS } == true

    /** The closest picture ready, if it is close enough to help. */
    suspend fun nearest(positionMs: Long): SeekPicture? = withContext(Dispatchers.Default) {
        val key = nearestKey(positionMs)?.takeIf { abs(it - positionMs) <= NEAREST_WINDOW_MS } ?: return@withContext null
        val bitmap = decoded.get(key) ?: pictures[key]?.let { jpeg ->
            runCatching { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) }.getOrNull()
        }?.also { decoded.put(key, it) }
        bitmap?.let { SeekPicture(it, exact = abs(key - positionMs) <= EXACT_MS) }
    }

    /** Opens the file's index and brings the pictures kept from another day. */
    suspend fun prepare() = withContext(dispatcher) { guarded { ready() } }

    /** Reads the picture of the keyframe nearest to [positionMs]; [ahead] when nobody is waiting for it. */
    suspend fun load(positionMs: Long, ahead: Boolean = false) {
        var keyframeUs: Long? = null
        withContext(dispatcher) {
            guarded {
                if (ready()) keyframeUs = reader.keyframeTimeUs(positionMs * 1_000L)?.takeIf { !pictures.containsKey(it / 1_000L) }
            }
        }
        val timeUs = keyframeUs ?: return
        if (ahead) fetchAndKeep(timeUs, ahead = true) else wanted.withPermit { fetchAndKeep(timeUs, ahead = false) }
    }

    /** Once started it ends, even if the finger has moved on: its picture serves the way back. */
    private suspend fun fetchAndKeep(keyframeUs: Long, ahead: Boolean) = withContext(NonCancellable) {
        val key = keyframeUs / 1_000L
        val fetched = withContext(Dispatchers.IO) { runCatching { reader.fetch(keyframeUs) } }
        withContext(dispatcher) {
            guarded {
                keep(key, fetched.getOrThrow()?.let(reader::read)?.let(decoder::decode)?.toJpeg())
                closeDecoderSoon(if (ahead && decoder.usesHardware) AHEAD_IDLE_MS else IDLE_MS)
            }
        }
    }

    private fun keep(key: Long, jpeg: ByteArray?) {
        if (jpeg == null) {
            miss("no picture")
        } else {
            misses = 0
            pictures[key] = jpeg
            folder?.let { runCatching { File(it, "$key.jpg").writeBytes(jpeg) } }
        }
    }

    /** The video chip is given back between the groups read ahead, and shortly after the last scrub. */
    private fun closeDecoderSoon(idleMs: Long) {
        idle?.cancel(false)
        idle = executor.schedule({ decoder.close() }, idleMs, TimeUnit.MILLISECONDS)
    }

    fun release() {
        stopped = true
        reader.close()
        executor.execute {
            decoder.close()
            pictures.clear()
            decoded.evictAll()
        }
        executor.shutdown()
        idle?.cancel(false)
    }

    private fun nearestKey(positionMs: Long): Long? =
        listOfNotNull(pictures.floorKey(positionMs), pictures.ceilingKey(positionMs)).minByOrNull { abs(it - positionMs) }

    /** The one place failures end: none may leave this thread, not even running out of memory. */
    private fun guarded(work: () -> Unit) {
        if (stopped) return
        try {
            work()
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            // 429, 503, 509…: the server refuses more reads, and playback needs its goodwill.
            stop("HTTP ${e.responseCode}")
        } catch (e: Exception) {
            miss(e.javaClass.simpleName)
        } catch (e: Throwable) {
            stop(e.javaClass.simpleName)
        }
    }

    private fun ready(): Boolean {
        if (opened) return true
        if (!reader.open()) {
            stop("no index")
            return false
        }
        opened = true
        folder = runCatching { keptFolder() }.getOrNull()
        folder?.listFiles()?.forEach { file ->
            file.name.removeSuffix(".jpg").toLongOrNull()?.let { key -> runCatching { pictures[key] = file.readBytes() } }
        }
        return true
    }

    private fun keptFolder(): File {
        val root = File(context.cacheDir, "seek_previews")
        val own = File(root, "${reader.length}-${reader.durationUs}")
        own.mkdirs()
        own.setLastModified(System.currentTimeMillis())
        root.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEPT_TITLES)?.forEach { it.deleteRecursively() }
        return own
    }

    private fun miss(why: String) {
        decoder.close()
        if (++misses >= (if (opened) MAX_MISSES else MAX_OPEN_TRIES)) stop(why)
    }

    private fun stop(why: String) {
        if (!stopped) Log.i(TAG, "off for this stream: $why")
        stopped = true
        decoder.close()
    }

    /** Null for an all-black picture: a fade, or a decoder that drew nothing. */
    private fun Bitmap.toJpeg(): ByteArray? {
        val dark = (0 until 64).all { i ->
            val colour = getPixel((width - 1) * (i % 8) / 7, (height - 1) * (i / 8) / 7)
            maxOf(colour shr 16 and 0xFF, colour shr 8 and 0xFF, colour and 0xFF) <= 16
        }
        if (dark) return null
        return ByteArrayOutputStream(16 * 1024).also { compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()
    }

    companion object {
        private const val TAG = "SeekThumbnails"
        private const val BUCKET_MS = 10_000L
        private const val COVERED_MS = 5_000L
        private const val EXACT_MS = 10_000L
        private const val NEAREST_WINDOW_MS = 150_000L
        // Several are read at once, so a short network cut costs a few in a moment.
        private const val MAX_MISSES = 12
        private const val MAX_OPEN_TRIES = 2
        private const val IDLE_MS = 3_000L
        private const val AHEAD_IDLE_MS = 250L
        private const val KEPT_TITLES = 20

        fun bucketOf(positionMs: Long): Long = positionMs.coerceAtLeast(0L) / BUCKET_MS * BUCKET_MS
    }
}

/**
 * Pictures along the whole title are made while it plays, so a scrub finds one: first one every few minutes
 * from end to end, then the gaps, always the nearest to the playhead next. Not on metered networks. It waits
 * while the viewer scrubs and until the video has played for a while without loading.
 */
internal suspend fun SeekThumbnailLoader.readAhead(
    context: Context,
    durationMs: Long,
    playheadMs: () -> Long,
    scrubbing: () -> Boolean,
    playbackSteady: () -> Boolean,
    videoWidth: () -> Int,
) {
    if (durationMs <= 0L || !readsAhead || isMetered(context)) return
    // The index first, so that a scrub in the first seconds finds it read.
    awaitSteady(playbackSteady, SECONDS_BEFORE_INDEX)
    prepare()
    awaitSteady(playbackSteady)
    if (!seekReadAheadAllowed(totalRamBytes(context), videoWidth())) return
    val stepMs = if (durationMs > 3 * 3_600_000L) 90_000L else 60_000L
    val pending = (0L until durationMs step stepMs).toMutableSet()
    while (pending.isNotEmpty() && usable) {
        if (scrubbing()) {
            delay(300)
            continue
        }
        if (!playbackSteady()) {
            awaitSteady(playbackSteady)
            continue
        }
        val group = ArrayList<Long>(READ_AHEAD_TOGETHER)
        while (group.size < READ_AHEAD_TOGETHER && pending.isNotEmpty()) {
            val next = seekReadAheadNext(pending, stepMs, playheadMs())
            pending -= next
            if (!covers(next)) group += next
        }
        if (group.isEmpty()) continue
        coroutineScope { group.forEach { launch { load(it, ahead = true) } } }
        delay(if (videoWidth() in 1 until 3_000) 400L else 1_200L)
    }
}

/** One in five steps first, over the whole title; then the rest. The nearest to the playhead of each. */
internal fun seekReadAheadNext(pending: Set<Long>, stepMs: Long, playheadMs: Long): Long =
    pending.filter { it % (5 * stepMs) == 0L }.ifEmpty { pending }.minBy { abs(it - playheadMs) }

/**
 * A 4K keyframe takes tens of MB to decode. A device with little memory only makes the one the viewer
 * scrubs to; an unknown size (0) counts as 4K there.
 */
internal fun seekReadAheadAllowed(totalRamBytes: Long, videoWidth: Int): Boolean =
    totalRamBytes >= MIN_RAM_FOR_4K_READ_AHEAD || videoWidth in 1 until 3_000

// Devices sold with 3 GB report a little less; the 2 GB ones stay under this.
private const val MIN_RAM_FOR_4K_READ_AHEAD = 2_500_000_000L
private const val STEADY_SECONDS_BEFORE_READ_AHEAD = 6
private const val SECONDS_BEFORE_INDEX = 2
private const val READ_AHEAD_TOGETHER = 3

private suspend fun awaitSteady(playbackSteady: () -> Boolean, wanted: Int = STEADY_SECONDS_BEFORE_READ_AHEAD) {
    var seconds = 0
    while (seconds < wanted) {
        delay(1_000)
        seconds = if (playbackSteady()) seconds + 1 else 0
    }
}

private fun totalRamBytes(context: Context): Long = runCatching {
    ActivityManager.MemoryInfo()
        .also { (context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(it) }
        .totalMem
}.getOrDefault(0L)

private fun isMetered(context: Context): Boolean =
    runCatching { (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered }
        .getOrDefault(true)
