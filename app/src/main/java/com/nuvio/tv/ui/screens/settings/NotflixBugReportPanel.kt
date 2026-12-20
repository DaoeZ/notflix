package com.nuvio.tv.ui.screens.settings

import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import com.nuvio.tv.BuildConfig
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.ui.appearance.NotflixVisualSpec as Spec
import com.nuvio.tv.ui.screens.profile.NotflixChoice
import com.nuvio.tv.ui.screens.profile.NotflixProfilePanel

private const val BUG_REPORT_SUBMIT_URL = "https://www.reddit.com/r/NotflixTV/submit"

/**
 * U4: posts are public, so the report carries only the device, the system and the Notflix
 * version: never add-on URLs (they often hold debrid keys), account names or anything from Trakt.
 */
internal fun notflixBugReportDeviceLine(): String =
    "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · " +
        "Notflix ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · TV"

internal fun notflixBugReportUrl(body: String): String =
    "$BUG_REPORT_SUBMIT_URL?selftext=true&title=${Uri.encode("[TV] ")}&text=${Uri.encode(body)}"

/** U4: the TV has no browser, so the prefilled r/NotflixTV post is opened by scanning a QR code. */
@Composable
internal fun NotflixBugReportPanel(onDismiss: () -> Unit) {
    val closeFocus = remember { FocusRequester() }
    val body = stringResource(R.string.notflix_bug_report_post_body, notflixBugReportDeviceLine())
    val qr = remember(body) {
        runCatching { QrCodeGenerator.generate(notflixBugReportUrl(body), 512, margin = 1) }.getOrNull()
    }
    LaunchedEffect(Unit) {
        repeat(2) { withFrameNanos { } }
        runCatching { closeFocus.requestFocus() }
    }

    NotflixProfilePanel(
        title = stringResource(R.string.notflix_bug_report_title),
        onDismiss = onDismiss,
        width = 640.dp
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (qr != null) {
                Image(
                    bitmap = qr.asImageBitmap(),
                    contentDescription = stringResource(R.string.notflix_bug_report_scan),
                    modifier = Modifier.size(200.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.notflix_bug_report_scan),
                    color = Spec.Secondary,
                    fontFamily = Spec.BodyFont,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
                Text(
                    text = notflixBugReportDeviceLine(),
                    color = Spec.Secondary,
                    fontFamily = Spec.BodyFont,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }
        }
        Row(modifier = Modifier.padding(top = 18.dp)) {
            NotflixChoice(
                selected = false,
                onClick = onDismiss,
                modifier = Modifier.focusRequester(closeFocus)
            ) {
                Text(
                    text = stringResource(R.string.notflix_settings_privacy_close),
                    color = Spec.Text,
                    fontFamily = Spec.BodyFont,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}
