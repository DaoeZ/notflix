package com.notflix.mobile.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.notflix.mobile.appearance.NotflixIntroPreference
import com.nuvio.app.features.settings.SettingsSwitchRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.notflix_intro_enabled
import nuvio.composeapp.generated.resources.notflix_intro_sound
import org.jetbrains.compose.resources.stringResource

/** Home → startup intro on/off and its sound (this device; applies at the next start). */
@Composable
internal fun NotflixIntroSettings() {
    var enabled by remember { mutableStateOf(NotflixIntroPreference.enabled) }
    var sound by remember { mutableStateOf(NotflixIntroPreference.sound) }
    Column {
        SettingsSwitchRow(
            title = stringResource(Res.string.notflix_intro_enabled),
            checked = enabled,
            isTablet = false,
            onCheckedChange = { enabled = it; NotflixIntroPreference.enabled = it },
        )
        SettingsSwitchRow(
            title = stringResource(Res.string.notflix_intro_sound),
            checked = sound,
            enabled = enabled,
            isTablet = false,
            onCheckedChange = { sound = it; NotflixIntroPreference.sound = it },
        )
    }
}
