package com.nuvio.tv.ui.screens.player

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.core.player.SeekThumbnailLoader
import kotlinx.coroutines.delay
import kotlin.math.abs

/** Seek thumbnails (W1): the loader of the current stream, and whether the user is scrubbing right now. */
internal class SeekThumbnailSource(val loader: SeekThumbnailLoader?, val previewing: Boolean)

internal val LocalSeekThumbnailSource = compositionLocalOf { SeekThumbnailSource(null, false) }

private val THUMB_WIDTH = 192.dp
private val THUMB_HEIGHT = 108.dp

/**
 * Takes no height: placed right above the progress bar, the picture rises over it and follows the
 * scrub position. Shows nothing until a frame exists, so sources without frames look as before.
 */
@Composable
internal fun SeekThumbnailSlot(positionMs: Long, durationMs: Long) {
    val source = LocalSeekThumbnailSource.current
    val loader = source.loader
    if (!source.previewing || loader == null || durationMs <= 0L) return
    val bucket = SeekThumbnailLoader.bucketOf(positionMs)
    // xpoiled7 20-12, «no seek preview»: each D-pad step asked for a new frame and dropped the one still
    // loading, so a scrub showed nothing. The nearest frame already read shows at once; the exact one
    // replaces it when it arrives.
    var frame by remember(loader, bucket) { mutableStateOf(loader.cached(positionMs) ?: loader.nearest(positionMs)) }
    LaunchedEffect(loader, bucket) {
        if (loader.cached(positionMs) != null) return@LaunchedEffect
        delay(120)
        loader.frameAt(positionMs)?.let { frame = it }
    }
    val bitmap = frame ?: return
    BoxWithConstraints(Modifier.fillMaxWidth().height(0.dp)) {
        val fraction = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
        val x = (maxWidth - THUMB_WIDTH) * fraction
        Box(
            Modifier
                .wrapContentSize(Alignment.BottomStart, unbounded = true)
                .offset(x = x, y = (-12).dp)
                .size(THUMB_WIDTH, THUMB_HEIGHT)
                .clip(RoundedCornerShape(6.dp))
                .border(2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(6.dp))
                .background(Color.Black)
        ) {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.matchParentSize()
            )
            Text(
                text = formatSeekThumbnailTime(positionMs),
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            )
        }
    }
}

/**
 * Frames along the whole title are read ahead while it plays, nearest to the playhead first, so a scrub
 * finds one ready (the phone's rule). Not on metered networks; it waits while the viewer scrubs.
 */
@Composable
internal fun SeekThumbnailPrefetch(loader: SeekThumbnailLoader?, durationMs: Long, playheadMs: Long, scrubbing: Boolean) {
    val context = LocalContext.current
    val currentPlayhead by rememberUpdatedState(playheadMs)
    val currentScrubbing by rememberUpdatedState(scrubbing)
    LaunchedEffect(loader, durationMs > 0L) {
        if (loader == null || durationMs <= 0L || isMetered(context)) return@LaunchedEffect
        delay(8_000)
        val step = if (durationMs > 3 * 3_600_000L) 90_000L else 60_000L
        val grid = (0L..durationMs step step).map(SeekThumbnailLoader::bucketOf).distinct().toMutableList()
        var misses = 0
        while (grid.isNotEmpty() && loader.usable && misses < 5) {
            if (currentScrubbing) {
                delay(300)
                continue
            }
            val next = grid.minBy { abs(it - currentPlayhead) }
            grid.remove(next)
            if (loader.cached(next) != null) continue
            misses = if (loader.frameAt(next) == null) misses + 1 else 0
            delay(400)
        }
    }
}

private fun isMetered(context: Context): Boolean =
    runCatching { (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered }
        .getOrDefault(true)

private fun formatSeekThumbnailTime(ms: Long): String {
    val total = ms.coerceAtLeast(0L) / 1000
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
