package com.nuvio.tv.ui.screens.player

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
import com.nuvio.tv.core.player.seekpreview.SeekPicture
import com.nuvio.tv.core.player.seekpreview.SeekThumbnailLoader
import com.nuvio.tv.core.player.seekpreview.SeekPreviewTitle
import com.nuvio.tv.core.player.seekpreview.SeekrStoryboard
import com.nuvio.tv.core.player.seekpreview.readAhead
import kotlinx.coroutines.delay

/** Seek thumbnails (W1): the loader of the current stream, and whether the user is scrubbing right now. */
internal class SeekThumbnailSource(val loader: SeekThumbnailLoader?, val previewing: Boolean, val storyboard: SeekrStoryboard? = null)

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
    // The closest picture ready shows at once, dimmed when it is not of this very moment; the exact one
    // replaces it when it arrives. The last one stays on screen between steps, so nothing blinks.
    val storyboard = source.storyboard
    var picture by remember(loader, storyboard) { mutableStateOf<SeekPicture?>(null) }
    LaunchedEffect(loader, storyboard, bucket) {
        storyboard?.tile(bucket)?.let {
            picture = SeekPicture(it, exact = true)
            return@LaunchedEffect
        }
        picture = loader.nearest(bucket)
        if (!loader.usable || loader.covers(bucket)) return@LaunchedEffect
        // With nothing to show yet, a held arrow must not keep cancelling the first picture.
        if (picture != null) delay(150)
        loader.load(bucket)
        picture = loader.nearest(bucket)
    }
    val shown = picture ?: return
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
                bitmap = shown.bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alpha = if (shown.exact) 1f else 0.6f,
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

/** The ready-made pictures of [title], with the viewer's own Seekr key; null without a key or when Seekr has none. */
@Composable
internal fun rememberSeekrStoryboard(title: SeekPreviewTitle?, apiKey: String, durationMs: Long, playheadMs: Long): SeekrStoryboard? {
    var storyboard by remember(title, apiKey) { mutableStateOf<SeekrStoryboard?>(null) }
    val currentPlayhead by rememberUpdatedState(playheadMs)
    LaunchedEffect(title, apiKey, durationMs > 0L) {
        if (title == null || apiKey.isEmpty() || durationMs <= 0L) return@LaunchedEffect
        val found = SeekrStoryboard.load(title, durationMs, apiKey) ?: return@LaunchedEffect
        storyboard = found
        found.prefetch(currentPlayhead)
    }
    return storyboard
}

/** Pictures are made ahead while the title plays, so a scrub finds one ready (see [readAhead]). */
@Composable
internal fun SeekThumbnailPrefetch(
    loader: SeekThumbnailLoader?,
    durationMs: Long,
    playheadMs: Long,
    scrubbing: Boolean,
    playbackSteady: () -> Boolean,
    videoWidth: () -> Int?
) {
    val context = LocalContext.current
    val currentPlayhead by rememberUpdatedState(playheadMs)
    val currentScrubbing by rememberUpdatedState(scrubbing)
    LaunchedEffect(loader, durationMs > 0L) {
        loader?.readAhead(
            context = context,
            durationMs = durationMs,
            playheadMs = { currentPlayhead },
            scrubbing = { currentScrubbing },
            playbackSteady = playbackSteady,
            videoWidth = { videoWidth() ?: 0 }
        )
    }
}

private fun formatSeekThumbnailTime(ms: Long): String {
    val total = ms.coerceAtLeast(0L) / 1000
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}
