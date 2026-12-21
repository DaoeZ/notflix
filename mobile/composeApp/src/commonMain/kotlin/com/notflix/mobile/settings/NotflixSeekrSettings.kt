package com.notflix.mobile.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.streams.NotflixProfileStorage
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.settings.SettingsSecretTextField
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_save
import nuvio.composeapp.generated.resources.notflix_seekr_key_desc
import nuvio.composeapp.generated.resources.notflix_seekr_key_title
import org.jetbrains.compose.resources.stringResource

/**
 * Promoter 20-12: the viewer's own Seekr key (seekr.tv), for ready-made seek previews. Per profile, kept
 * on this device; empty means off. The player reads it when a title starts.
 */
internal object NotflixSeekr {
    private const val KEY = "notflix_seekr_api_key"

    fun apiKey(profileId: Int = ProfileRepository.activeProfileId): String =
        NotflixProfileStorage.load(profileId, KEY)?.trim().orEmpty()

    fun setApiKey(profileId: Int, key: String) = NotflixProfileStorage.save(profileId, KEY, key.trim())
}

@Composable
internal fun NotflixSeekrKeyRow() {
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val profileId = remember(profileState) { ProfileRepository.activeProfileId }
    var saved by remember(profileId) { mutableStateOf(NotflixSeekr.apiKey(profileId)) }
    var draft by rememberSaveable(saved) { mutableStateOf(saved) }
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(stringResource(Res.string.notflix_seekr_key_title), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Text(
            stringResource(Res.string.notflix_seekr_key_desc),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SettingsSecretTextField(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.fillMaxWidth(),
            label = stringResource(Res.string.notflix_seekr_key_title),
        )
        Button(
            onClick = {
                NotflixSeekr.setApiKey(profileId, draft)
                saved = draft.trim()
            },
            enabled = draft.trim() != saved,
        ) { Text(stringResource(Res.string.action_save)) }
    }
}
