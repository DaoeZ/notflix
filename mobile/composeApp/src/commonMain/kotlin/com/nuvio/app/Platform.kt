package com.nuvio.app

interface Platform {
    val name: String
    /** Maker and model, for bug reports (iOS only gives the family, e.g. "iPhone"). */
    val deviceModel: String
}

expect fun getPlatform(): Platform

internal expect val isIos: Boolean

internal expect val supportsPosterNavigationMotion: Boolean
