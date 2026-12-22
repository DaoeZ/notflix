package com.nuvio.app.features.details.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.nuvio.app.features.player.LocalEmbeddedPlayer
import com.nuvio.app.features.player.PlatformPlayerSurface
import com.nuvio.app.features.player.PlayerEngineController
import com.nuvio.app.features.player.PlayerResizeMode

/** Same trailers as Android, on the app's mpv player inside the page. */
@Composable
actual fun HeroTrailerPlayerSurface(
    sourceUrl: String,
    sourceAudioUrl: String?,
    playWhenReady: Boolean,
    muted: Boolean,
    modifier: Modifier,
    onReady: () -> Unit,
    onEnded: () -> Unit,
    onError: () -> Unit,
) {
    key(sourceUrl, sourceAudioUrl) {
        // shortcut: the next trailer is not buffered ahead (a second mpv is heavy); do it if swiping feels slow.
        var started by remember { mutableStateOf(playWhenReady) }
        LaunchedEffect(playWhenReady) { if (playWhenReady) started = true }
        // On iPhone a page stays alive under the next screen and behind the other tabs: silent while not on screen.
        val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
        val onScreen = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
        if (started) {
            var controller by remember { mutableStateOf<PlayerEngineController?>(null) }
            var readyReported by remember { mutableStateOf(false) }
            var endedReported by remember { mutableStateOf(false) }
            LaunchedEffect(controller, muted) { controller?.setMuted(muted) }
            CompositionLocalProvider(LocalEmbeddedPlayer provides true) {
                PlatformPlayerSurface(
                    sourceUrl = sourceUrl,
                    sourceAudioUrl = sourceAudioUrl,
                    useYoutubeChunkedPlayback = true,
                    modifier = modifier,
                    playWhenReady = playWhenReady && onScreen,
                    resizeMode = PlayerResizeMode.Zoom,
                    onControllerReady = { controller = it },
                    onSnapshot = { snapshot ->
                        if (!readyReported && !snapshot.isLoading && snapshot.positionMs > 0L) {
                            readyReported = true
                            onReady()
                        }
                        if (readyReported && !endedReported && snapshot.isEnded) {
                            endedReported = true
                            onEnded()
                        }
                    },
                    onError = { message -> if (message != null) onError() },
                )
            }
        }
    }
}
