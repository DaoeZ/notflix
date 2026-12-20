package com.nuvio.app.core.build

actual fun platformBuildLabel(): String = AppVersionConfig.VERSION_CODE.toString()
