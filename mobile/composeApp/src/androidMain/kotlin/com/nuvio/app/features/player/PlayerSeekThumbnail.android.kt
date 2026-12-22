package com.nuvio.app.features.player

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
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import com.nuvio.app.features.player.seekpreview.SeekPicture
import com.nuvio.app.features.player.seekpreview.SeekThumbnailLoader
import com.nuvio.app.features.player.seekpreview.readAhead
import kotlinx.coroutines.delay

@androidx.annotation.OptIn(UnstableApi::class)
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
    val context = LocalContext.current.applicationContext
    val loader = remember(url, headers) {
        url.takeIf { it.isNotBlank() }?.let {
            SeekThumbnailLoader(
                context = context,
                url = it,
                headers = headers,
                dataSourceFactory = DefaultDataSource.Factory(context, PlayerPlaybackNetworking.createHttpDataSourceFactory(headers)),
            )
        }
    }
    DisposableEffect(loader) { onDispose { loader?.release() } }
    val currentPlayhead by rememberUpdatedState(playheadMs)
    val scrubbing by rememberUpdatedState(positionMs != null)
    val steady by rememberUpdatedState(playbackSteady)
    val currentVideoWidth by rememberUpdatedState(videoWidth)
    // Promoter 20-12: with the viewer's own Seekr key, ready-made previews (instant, like YouTube) come
    // first; a title Seekr does not have keeps the pictures read from the stream.
    val seekrKey = remember(title) { if (title == null) "" else com.notflix.mobile.settings.NotflixSeekr.apiKey() }
    var storyboard by remember(title, seekrKey) { mutableStateOf<SeekrStoryboard?>(null) }
    LaunchedEffect(title, seekrKey, durationMs > 0L) {
        if (title == null || seekrKey.isEmpty() || durationMs <= 0L) return@LaunchedEffect
        val board = SeekrStoryboard.load(title, durationMs, seekrKey) ?: return@LaunchedEffect
        storyboard = board
        board.prefetch(currentPlayhead)
    }
    val board = storyboard
    // Restarted without work to do when Seekr has the title.
    LaunchedEffect(loader, board, durationMs > 0L) {
        if (board != null) return@LaunchedEffect
        loader?.readAhead(
            context = context,
            durationMs = durationMs,
            playheadMs = { currentPlayhead },
            scrubbing = { scrubbing },
            playbackSteady = { steady },
            videoWidth = { currentVideoWidth },
        )
    }
    if (positionMs == null || (loader == null && board == null)) return
    val bucket = SeekThumbnailLoader.bucketOf(positionMs)
    // The closest picture ready shows at once, dimmed when it is not of this very moment; the exact one
    // replaces it when it arrives. The last one stays on screen between steps, so nothing blinks.
    var picture by remember(loader, board) { mutableStateOf<SeekPicture?>(null) }
    LaunchedEffect(loader, board, bucket) {
        board?.tile(bucket)?.let {
            picture = SeekPicture(it, exact = true)
            return@LaunchedEffect
        }
        if (loader == null) return@LaunchedEffect
        picture = loader.nearest(bucket)
        if (!loader.usable || loader.covers(bucket)) return@LaunchedEffect
        // With nothing to show yet, a finger that keeps moving must not keep cancelling the first picture.
        if (picture != null) delay(150)
        loader.load(bucket)
        picture = loader.nearest(bucket)
    }
    val shown = picture ?: return
    SeekThumbnailFrame(shown.bitmap.asImageBitmap(), positionMs, modifier, exact = shown.exact)
}
