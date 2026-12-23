package com.nuvio.app.core.ui

import coil3.ImageLoader
import coil3.disk.DiskCache
import okio.Path.Companion.toPath
import platform.Foundation.NSCachesDirectory
import platform.Foundation.NSSearchPathForDirectoriesInDomains
import platform.Foundation.NSUserDomainMask

// Coil's default is the temporary folder, which iOS empties: the posters were downloaded again. Same size as Android.
private val imageDiskCache: DiskCache? by lazy {
    (NSSearchPathForDirectoriesInDomains(NSCachesDirectory, NSUserDomainMask, true).firstOrNull() as? String)?.let { caches ->
        DiskCache.Builder()
            .directory("$caches/image_cache".toPath())
            .maxSizeBytes(250L * 1024L * 1024L)
            .build()
    }
}

internal actual fun ImageLoader.Builder.configurePlatformImageLoader(): ImageLoader.Builder =
    diskCache { imageDiskCache }

internal actual val platformProvidesImageLoader: Boolean = false
