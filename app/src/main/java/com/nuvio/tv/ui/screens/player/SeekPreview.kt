package com.nuvio.tv.ui.screens.player

import kotlinx.coroutines.delay

internal suspend fun <T : Any> seekPreview(
    cached: suspend () -> T?,
    extract: suspend () -> T?,
): T? {
    cached()?.let { return it }
    delay(250)
    return extract()
}
