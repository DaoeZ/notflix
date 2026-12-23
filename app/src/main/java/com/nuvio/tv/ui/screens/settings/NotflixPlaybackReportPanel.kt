package com.nuvio.tv.ui.screens.settings

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.match.NotflixMatchRoom
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.core.server.NotflixCompanionBus
import com.nuvio.tv.core.server.NotflixReportHttp
import com.nuvio.tv.core.server.ReportWebStrings
import com.nuvio.tv.data.repository.PlaybackIssueReportRepository
import com.nuvio.tv.ui.screens.profile.NotflixChoice
import com.nuvio.tv.ui.screens.profile.NotflixProfilePanel
import com.nuvio.tv.ui.appearance.NotflixVisualSpec as Spec
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

internal sealed interface PlaybackReportUi {
    data object Loading : PlaybackReportUi
    data object NoReport : PlaybackReportUi
    data object NoNetwork : PlaybackReportUi
    data class Ready(val link: String) : PlaybackReportUi
}

@HiltViewModel
internal class PlaybackReportViewModel @Inject constructor(
    private val reports: PlaybackIssueReportRepository,
    private val companionBus: NotflixCompanionBus,
) : ViewModel() {
    private val _ui = MutableStateFlow<PlaybackReportUi>(PlaybackReportUi.Loading)
    val ui = _ui.asStateFlow()

    fun open(strings: ReportWebStrings, wholeLog: Boolean) {
        _ui.value = PlaybackReportUi.Loading
        viewModelScope.launch {
            val log = if (wholeLog) runCatching { reports.exportAppLog() }.getOrNull() else null
            val text = if (log != null) "" else reports.lastReport().takeUnless { wholeLog } ?: run {
                _ui.value = PlaybackReportUi.NoReport
                return@launch
            }
            var base = companionBus.activeUrl
            var tries = 0
            while (base == null && tries++ < 10) {
                delay(300)
                base = companionBus.activeUrl
            }
            if (base == null) {
                _ui.value = PlaybackReportUi.NoNetwork
                return@launch
            }
            val token = NotflixMatchRoom.newId(12)
            NotflixReportHttp.page = NotflixReportHttp.Page(token, text, strings, log)
            _ui.value = PlaybackReportUi.Ready("$base/report?r=$token")
        }
    }
}

/** The report of the last playback, or the [wholeLog] of the app, as a QR code: the phone gets it from the TV and the user sends it. */
@Composable
internal fun NotflixPlaybackReportPanel(onDismiss: () -> Unit, wholeLog: Boolean = false) {
    val viewModel: PlaybackReportViewModel = hiltViewModel()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val strings = ReportWebStrings(
        langTag = LocalConfiguration.current.locales[0].toLanguageTag(),
        title = stringResource(if (wholeLog) R.string.notflix_log_title else R.string.notflix_report_title),
        help = stringResource(if (wholeLog) R.string.notflix_log_help else R.string.notflix_report_send_help),
        send = stringResource(if (wholeLog) R.string.notflix_log_download else R.string.notflix_report_send),
        gone = stringResource(R.string.notflix_report_gone),
    )
    val scanText = stringResource(if (wholeLog) R.string.notflix_log_scan else R.string.notflix_report_scan)
    val closeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        viewModel.open(strings, wholeLog)
        repeat(2) { withFrameNanos { } }
        runCatching { closeFocus.requestFocus() }
    }
    val link = (ui as? PlaybackReportUi.Ready)?.link
    val qr = remember(link) {
        link?.let { runCatching { QrCodeGenerator.generate(it, 512, margin = 1) }.getOrNull() }
    }
    NotflixProfilePanel(title = strings.title, onDismiss = onDismiss, width = 640.dp, suppressFirstSelectKeyUp = true) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (qr != null) {
                Image(
                    bitmap = qr.asImageBitmap(),
                    contentDescription = scanText,
                    modifier = Modifier.size(200.dp)
                )
            }
            Text(
                text = when (ui) {
                    PlaybackReportUi.Loading -> if (wholeLog) stringResource(R.string.notflix_log_preparing) else ""
                    PlaybackReportUi.NoReport -> stringResource(R.string.notflix_report_none)
                    PlaybackReportUi.NoNetwork -> stringResource(R.string.notflix_report_no_network)
                    is PlaybackReportUi.Ready -> scanText
                },
                color = Spec.Secondary,
                fontFamily = Spec.BodyFont,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                modifier = Modifier.weight(1f)
            )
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
