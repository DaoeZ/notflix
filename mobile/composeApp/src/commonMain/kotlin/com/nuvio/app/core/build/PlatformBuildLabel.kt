package com.nuvio.app.core.build

/** U5: the build shown in About. iOS uses its own CFBundleVersion (the CI build number). */
expect fun platformBuildLabel(): String
