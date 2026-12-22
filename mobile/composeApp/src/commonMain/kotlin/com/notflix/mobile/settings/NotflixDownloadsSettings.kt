package com.notflix.mobile.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.notflix.mobile.downloads.NotflixDownloadLocation
import com.notflix.mobile.downloads.NotflixSmartDownloads
import com.nuvio.app.core.ui.Chip
import com.nuvio.app.features.downloads.DownloadsRepository
import com.nuvio.app.features.settings.SettingsChipRow
import com.nuvio.app.features.settings.SettingsSwitchRow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.extras_download_location_free
import nuvio.composeapp.generated.resources.extras_download_location_internal
import nuvio.composeapp.generated.resources.extras_download_location_sd
import nuvio.composeapp.generated.resources.extras_download_location_title
import nuvio.composeapp.generated.resources.extras_smart_downloads_addons
import nuvio.composeapp.generated.resources.extras_smart_downloads_addons_all
import nuvio.composeapp.generated.resources.extras_smart_downloads_auto_delete
import nuvio.composeapp.generated.resources.extras_smart_downloads_cap
import nuvio.composeapp.generated.resources.extras_smart_downloads_cap_unlimited
import nuvio.composeapp.generated.resources.extras_smart_downloads_desc
import nuvio.composeapp.generated.resources.extras_smart_downloads_own_kept
import nuvio.composeapp.generated.resources.extras_smart_downloads_title
import nuvio.composeapp.generated.resources.extras_smart_downloads_wifi_only
import org.jetbrains.compose.resources.stringResource

private val STORAGE_CAP_OPTIONS_GB = listOf(8, 16, 32, 64, 128, 0)

@Composable
internal fun NotflixDownloadsSettings() {
    LaunchedEffect(Unit) { NotflixSmartDownloads.ensureLoaded() }
    val settings by NotflixSmartDownloads.settings.collectAsStateWithLifecycle()

    SettingsSwitchRow(
        title = stringResource(Res.string.extras_smart_downloads_title),
        description = stringResource(Res.string.extras_smart_downloads_desc),
        checked = settings.enabled,
        isTablet = false,
        onCheckedChange = { checked ->
            NotflixSmartDownloads.update { it.copy(enabled = checked) }
            if (checked) DownloadsRepository.enforceSmartStorageCap()
        },
    )

    SettingsSwitchRow(
        title = stringResource(Res.string.extras_smart_downloads_auto_delete),
        description = stringResource(Res.string.extras_smart_downloads_own_kept),
        checked = settings.autoDeleteWatched,
        isTablet = false,
        onCheckedChange = { checked ->
            NotflixSmartDownloads.update { it.copy(autoDeleteWatched = checked) }
        },
    )

    SettingsSwitchRow(
        title = stringResource(Res.string.extras_smart_downloads_wifi_only),
        description = "",
        checked = settings.wifiOnly,
        isTablet = false,
        onCheckedChange = { checked ->
            NotflixSmartDownloads.update { it.copy(wifiOnly = checked) }
        },
    )

    val capTitle = if (settings.isUnlimited) {
        stringResource(Res.string.extras_smart_downloads_cap_unlimited)
    } else {
        stringResource(Res.string.extras_smart_downloads_cap, settings.maxStorageGb)
    }
    SettingsChipRow(
        title = capTitle,
        description = stringResource(Res.string.extras_smart_downloads_own_kept),
        isTablet = false,
    ) {
        STORAGE_CAP_OPTIONS_GB.forEach { gb ->
            val label = if (gb == 0) "∞" else "$gb GB"
            Chip(
                label = label,
                selected = settings.maxStorageGb == gb,
                onClick = {
                    NotflixSmartDownloads.update { it.copy(maxStorageGb = gb) }
                    if (settings.enabled) DownloadsRepository.enforceSmartStorageCap()
                },
            )
        }
    }

    // M5: which add-ons automatic downloads search; nothing chosen means all of them.
    val addonState by com.nuvio.app.features.addons.AddonRepository.uiState.collectAsStateWithLifecycle()
    val streamAddons = remember(addonState.addons) {
        addonState.addons
            .filter { it.enabled }
            .mapNotNull { addon ->
                val manifest = addon.manifest ?: return@mapNotNull null
                if (manifest.resources.none { it.name == "stream" }) return@mapNotNull null
                manifest.id to addon.displayTitle.ifBlank { manifest.name }
            }
            .distinctBy { it.first }
    }
    if (streamAddons.size > 1) {
        SettingsChipRow(
            title = stringResource(Res.string.extras_smart_downloads_addons),
            description = "",
            isTablet = false,
        ) {
            Chip(
                label = stringResource(Res.string.extras_smart_downloads_addons_all),
                selected = settings.addonIds.isEmpty(),
                onClick = { NotflixSmartDownloads.update { it.copy(addonIds = emptySet()) } },
            )
            streamAddons.forEach { (id, name) ->
                Chip(
                    label = name,
                    selected = id in settings.addonIds,
                    onClick = {
                        NotflixSmartDownloads.update {
                            it.copy(addonIds = if (id in it.addonIds) it.addonIds - id else it.addonIds + id)
                        }
                    },
                )
            }
        }
    }

    val storageLocations = remember { NotflixDownloadLocation.availableLocations() }
    if (storageLocations.isNotEmpty()) {
        var selectedLocationId by remember { mutableStateOf(NotflixDownloadLocation.selectedLocationId()) }
        SettingsChipRow(
            title = stringResource(Res.string.extras_download_location_title),
            description = "",
            isTablet = false,
        ) {
            storageLocations.forEach { option ->
                val baseName = if (option.isRemovable) {
                    stringResource(Res.string.extras_download_location_sd)
                } else {
                    stringResource(Res.string.extras_download_location_internal)
                }
                val freeLabel = stringResource(
                    Res.string.extras_download_location_free,
                    NotflixSmartDownloads.formatBytes(option.freeBytes),
                )
                Chip(
                    label = "$baseName · $freeLabel",
                    selected = selectedLocationId == option.id,
                    onClick = {
                        NotflixDownloadLocation.selectLocation(option.id)
                        selectedLocationId = option.id
                    },
                )
            }
        }
    }
}
