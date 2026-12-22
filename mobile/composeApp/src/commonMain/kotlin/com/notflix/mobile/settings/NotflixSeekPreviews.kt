package com.notflix.mobile.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.SettingsSwitchRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_seek_previews
import nuvio.composeapp.generated.resources.notflix_seek_previews_sub
import nuvio.composeapp.generated.resources.notflix_settings_help_button
import nuvio.composeapp.generated.resources.notflix_settings_help_seek_previews
import org.jetbrains.compose.resources.stringResource

/** Pictures over the seek bar (promoter 22-12): off by default, per profile, under the TV's key. */
internal object NotflixSeekPreviews {
    private const val KEY = "notflix_seek_previews"

    fun enabled(profileId: Int = ProfileRepository.activeProfileId): Boolean =
        NotflixProfileStorage.loadBoolean(profileId, KEY) ?: false

    fun setEnabled(profileId: Int, enabled: Boolean) = NotflixProfileStorage.saveBoolean(profileId, KEY, enabled)
}

/** The switch with its explanation behind the info button; the Seekr key only matters while it is on. */
@Composable
internal fun NotflixSeekPreviewsRow() {
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val profileId = remember(profileState) { ProfileRepository.activeProfileId }
    var enabled by remember(profileId) { mutableStateOf(NotflixSeekPreviews.enabled(profileId)) }
    val frame = LocalNotflixSettingsFrame.current
    val title = stringResource(Res.string.notflix_seek_previews)
    val help = stringResource(Res.string.notflix_settings_help_seek_previews)
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                SettingsSwitchRow(
                    title = title,
                    description = stringResource(Res.string.notflix_seek_previews_sub),
                    checked = enabled,
                    isTablet = false,
                    onCheckedChange = {
                        NotflixSeekPreviews.setEnabled(profileId, it)
                        enabled = it
                    },
                )
            }
            if (frame != null) {
                IconButton(
                    onClick = { frame.helpSheet = NotflixSettingsHelpEntry("notflix_seek_previews", title, help) },
                    modifier = Modifier.padding(end = 8.dp).size(40.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = stringResource(Res.string.notflix_settings_help_button),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
        if (enabled) NotflixSeekrKeyRow()
    }
}
