package com.nuvio.app.features.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image
import platform.AVFoundation.AVAssetImageGenerator
import platform.AVFoundation.AVURLAsset
import platform.CoreGraphics.CGImageRelease
import platform.CoreGraphics.CGSizeMake
import platform.CoreMedia.CMTimeMakeWithSeconds
import platform.Foundation.NSURL
import platform.UIKit.UIImage
import platform.UIKit.UIImageJPEGRepresentation
import platform.posix.memcpy

@Composable
internal actual fun PlayerSeekThumbnail(
    url: String,
    headers: Map<String, String>,
    positionMs: Long?,
    durationMs: Long,
    playheadMs: Long,
    playbackSteady: Boolean,
    videoWidth: Int,
    modifier: Modifier,
    title: SeekPreviewTitle?,
) {
    val loader = remember(url, headers) { url.takeIf { it.isNotBlank() }?.let { IosSeekThumbnailLoader(it, headers.toMap()) } }
    DisposableEffect(loader) { onDispose { loader?.release() } }
    if (positionMs == null || loader == null) return
    val bucket = positionMs.coerceAtLeast(0L) / 10_000L * 10_000L
    var frame by remember(loader, bucket) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(loader, bucket) {
        frame = seekPreview({ loader.frameAt(bucket, cachedOnly = true) }, { loader.frameAt(bucket, cachedOnly = false) })
    }
    SeekThumbnailFrame(frame ?: return, positionMs, modifier)
}

/**
 * iOS twin of the Android loader: one frame per 10-second bucket from AVFoundation, one request at a time.
 * The player itself is mpv, so AVFoundation only reads what it supports (MP4/MOV, not MKV or torrents);
 * after two misses with no frame ever read the loader turns itself off and no picture is shown.
 *
 * shortcut: no frames for MKV sources; read them from mpv (a second instance or screenshot-raw) if users ask.
 */
@OptIn(ExperimentalForeignApi::class, ExperimentalCoroutinesApi::class)
private class IosSeekThumbnailLoader(private val url: String, private val headers: Map<String, String>) {
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    // Touched only on the single-thread dispatcher.
    private val cache = LinkedHashMap<Long, ImageBitmap>()
    private var generator: AVAssetImageGenerator? = null
    private var misses = 0
    private var readAny = false
    private var failed = false
    @Volatile private var released = false

    suspend fun frameAt(bucket: Long, cachedOnly: Boolean): ImageBitmap? = withContext(dispatcher) {
        if (released) return@withContext null
        cache[bucket]?.let { return@withContext it }
        if (cachedOnly || failed) return@withContext null
        val source = generator ?: open()?.also { generator = it } ?: return@withContext null
        val frame = read(source, bucket)
        if (released) return@withContext null
        if (frame == null) {
            if (!readAny && ++misses >= 2) failed = true
            return@withContext null
        }
        readAny = true
        if (cache.size >= 40) cache.remove(cache.keys.first())
        cache[bucket] = frame
        frame
    }

    fun release() {
        released = true
        CoroutineScope(dispatcher).launch {
            generator = null
            cache.clear()
        }
    }

    private fun open(): AVAssetImageGenerator? = runCatching {
        val nsUrl = if (url.startsWith("http", ignoreCase = true)) NSURL.URLWithString(url)
            else NSURL.fileURLWithPath(url.removePrefix("file://"))
        // The header option is the long-standing (undocumented) AVURLAsset key; ignored if unsupported.
        val options: Map<Any?, Any?>? = headers.takeIf { it.isNotEmpty() }?.let { mapOf("AVURLAssetHTTPHeaderFieldsKey" to it) }
        val asset = AVURLAsset.URLAssetWithURL(nsUrl ?: return@runCatching null, options)
        AVAssetImageGenerator.assetImageGeneratorWithAsset(asset).apply {
            appliesPreferredTrackTransform = true
            maximumSize = CGSizeMake(320.0, 180.0)
        }
    }.getOrNull().also { if (it == null) failed = true }

    @Suppress("DEPRECATION") // copyCGImageAtTime is synchronous, which is what this one-thread loader wants.
    private fun read(source: AVAssetImageGenerator, bucket: Long): ImageBitmap? = runCatching {
        val cg = source.copyCGImageAtTime(CMTimeMakeWithSeconds(bucket / 1000.0, 600), null, null) ?: return@runCatching null
        val jpeg = try {
            UIImageJPEGRepresentation(UIImage.imageWithCGImage(cg), 0.8)
        } finally {
            CGImageRelease(cg)
        }?.takeIf { it.length > 0u } ?: return@runCatching null
        val bytes = ByteArray(jpeg.length.toInt())
        bytes.usePinned { memcpy(it.addressOf(0), jpeg.bytes, jpeg.length) }
        Image.makeFromEncoded(bytes).toComposeImageBitmap()
    }.getOrNull()
}
