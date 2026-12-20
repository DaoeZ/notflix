package com.notflix.mobile.appearance

import kotlinx.cinterop.ExperimentalForeignApi
import platform.AVFAudio.AVAudioPlayer
import platform.Foundation.NSURL
import platform.Foundation.NSUserDefaults

internal actual object NotflixIntroStorage {
    actual fun load(key: String, default: Boolean): Boolean {
        val defaults = NSUserDefaults.standardUserDefaults
        return if (defaults.objectForKey(key) == null) default else defaults.boolForKey(key)
    }
    actual fun save(key: String, value: Boolean) { NSUserDefaults.standardUserDefaults.setBool(value, forKey = key) }
}

// Plays on whatever audio session the app has set up; released by the overlay when it closes.
@OptIn(ExperimentalForeignApi::class)
internal actual fun notflixIntroPlaySound(uri: String): NotflixIntroSound? {
    val url = NSURL.URLWithString(uri) ?: return null
    val player = AVAudioPlayer(contentsOfURL = url, error = null)
    if (!player.play()) return null
    return NotflixIntroSound { player.stop() }
}
