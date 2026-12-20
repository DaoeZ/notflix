package com.notflix.mobile.settings

import com.nuvio.app.core.build.AppVersionConfig
import com.nuvio.app.core.build.platformBuildLabel
import com.nuvio.app.getPlatform
import com.nuvio.app.isIos
import io.ktor.http.encodeURLParameter

/**
 * U4: «Informar de un fallo» opens a ready-to-send post in r/NotflixTV. Posts are public, so it
 * carries only the device, the system and the Notflix version: never add-on URLs (they often hold
 * debrid keys), account names or anything from Trakt.
 */
internal object NotflixBugReport {
    private const val SUBMIT_URL = "https://www.reddit.com/r/NotflixTV/submit"

    fun deviceLine(): String {
        val platform = getPlatform()
        return "${platform.deviceModel} · ${platform.name} · Notflix ${AppVersionConfig.VERSION_NAME} (${platformBuildLabel()})"
    }

    /** [body] is the localized post body, already formatted with [deviceLine]. */
    fun url(body: String): String {
        val title = if (isIos) "[iOS] " else "[Android] "
        return "$SUBMIT_URL?selftext=true&title=${title.encodeURLParameter()}&text=${body.encodeURLParameter()}"
    }
}
