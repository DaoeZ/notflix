package com.notflix.mobile.appearance

import android.content.Context
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.notflix.mobile.shell.NotflixShareContext

internal actual object NotflixIntroStorage {
    private fun prefs() = NotflixShareContext.context?.getSharedPreferences("notflix_intro", Context.MODE_PRIVATE)
    actual fun load(key: String, default: Boolean): Boolean = prefs()?.getBoolean(key, default) ?: default
    actual fun save(key: String, value: Boolean) { prefs()?.edit()?.putBoolean(key, value)?.apply() }
}

// The resource URI is file:///android_asset/…, which ExoPlayer's default data source reads directly.
internal actual fun notflixIntroPlaySound(uri: String): NotflixIntroSound? {
    val context = NotflixShareContext.context ?: return null
    val player = ExoPlayer.Builder(context).build()
    // Media usage without focus: the intro never pauses music the user is already playing.
    player.setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), false)
    player.addListener(object : Player.Listener {
        override fun onPlaybackStateChanged(state: Int) { if (state == Player.STATE_ENDED) player.release() }
    })
    player.setMediaItem(MediaItem.fromUri(uri))
    player.prepare()
    player.playWhenReady = true
    return NotflixIntroSound { runCatching { player.release() } }
}
