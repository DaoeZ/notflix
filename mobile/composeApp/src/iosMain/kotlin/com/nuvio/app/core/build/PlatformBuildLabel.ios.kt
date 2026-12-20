package com.nuvio.app.core.build

import platform.Foundation.NSBundle

actual fun platformBuildLabel(): String =
    (NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String)
        ?.takeIf { it.isNotBlank() }
        ?: AppVersionConfig.VERSION_CODE.toString()
