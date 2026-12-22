package com.nuvio.app.features.settings

// Notflix: presentation IDs and workspace hooks; Nuvio keeps the original rendering path.

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nuvio.app.core.build.AppVersionConfig
import com.notflix.mobile.appearance.isNotflixAppearance
import com.notflix.mobile.shell.NotflixWordmark
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.about_licenses_attributions_subtitle
import nuvio.composeapp.generated.resources.about_supporters_contributors_subtitle
import nuvio.composeapp.generated.resources.compose_about_made_with
import nuvio.composeapp.generated.resources.compose_about_version_format
import nuvio.composeapp.generated.resources.community_open_github
import nuvio.composeapp.generated.resources.extras_bug_report_desc
import nuvio.composeapp.generated.resources.extras_bug_report_post_body
import nuvio.composeapp.generated.resources.extras_bug_report_title
import nuvio.composeapp.generated.resources.notflix_app_mark
import nuvio.composeapp.generated.resources.compose_settings_page_licenses_attributions
import nuvio.composeapp.generated.resources.compose_settings_page_privacy_policy
import nuvio.composeapp.generated.resources.compose_settings_page_supporters_contributors
import nuvio.composeapp.generated.resources.compose_settings_root_about_section
import nuvio.composeapp.generated.resources.compose_settings_root_check_updates_description
import nuvio.composeapp.generated.resources.compose_settings_root_check_updates_title
import nuvio.composeapp.generated.resources.compose_settings_root_privacy_policy_description
import nuvio.composeapp.generated.resources.notflix_report_subtitle
import nuvio.composeapp.generated.resources.notflix_report_title
import nuvio.composeapp.generated.resources.updates_debug_test_description
import nuvio.composeapp.generated.resources.updates_debug_test_title
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.painterResource

private const val PRIVACY_POLICY_URL = "https://nuvio.tv/privacy-policy"

internal fun LazyListScope.aboutSettingsContent(
    isTablet: Boolean,
    onSupportersContributorsClick: () -> Unit,
    onLicensesAttributionsClick: () -> Unit,
    onCheckForUpdatesClick: (() -> Unit)?,
    onTestUpdateBannerClick: (() -> Unit)?,
    showSupportersContributorsPage: Boolean,
) {
    item {
        val uriHandler = LocalUriHandler.current
        val notflix = isNotflixAppearance
        SettingsSection(
            title = stringResource(Res.string.compose_settings_root_about_section),
            isTablet = isTablet,
        ) {
            SettingsGroup(isTablet = isTablet) {
                if (showSupportersContributorsPage) {
                    SettingsNavigationRow(
                        settingId = "AboutSettingsPage.compose_settings_page_supporters_contributors",
                        title = stringResource(Res.string.compose_settings_page_supporters_contributors),
                        description = stringResource(Res.string.about_supporters_contributors_subtitle),
                        icon = SettingsPage.SupportersContributors.icon,
                        isTablet = isTablet,
                        onClick = onSupportersContributorsClick,
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                }
                SettingsNavigationRow(
                    settingId = "AboutSettingsPage.compose_settings_page_privacy_policy",
                    title = stringResource(if (notflix) Res.string.community_open_github else Res.string.compose_settings_page_privacy_policy),
                    description = if (notflix) null else stringResource(Res.string.compose_settings_root_privacy_policy_description),
                    icon = Icons.Rounded.Policy,
                    isTablet = isTablet,
                    onClick = { uriHandler.openUri(if (notflix) "https://github.com/DaoeZ/notflix" else PRIVACY_POLICY_URL) },
                )
                SettingsGroupDivider(isTablet = isTablet)
                if (notflix) {
                    // U4: opens a prefilled post in r/NotflixTV (device and version only).
                    val bugReportBody = stringResource(
                        Res.string.extras_bug_report_post_body,
                        com.notflix.mobile.settings.NotflixBugReport.deviceLine(),
                    )
                    SettingsNavigationRow(
                        settingId = "AboutSettingsPage.extras_bug_report_title",
                        title = stringResource(Res.string.extras_bug_report_title),
                        description = stringResource(Res.string.extras_bug_report_desc),
                        icon = Icons.Default.BugReport,
                        isTablet = isTablet,
                        onClick = { uriHandler.openUri(com.notflix.mobile.settings.NotflixBugReport.url(bugReportBody)) },
                    )
                    SettingsGroupDivider(isTablet = isTablet)
                    var showReport by remember { mutableStateOf(false) }
                    SettingsNavigationRow(
                        settingId = "AboutSettingsPage.notflix_report_title",
                        title = stringResource(Res.string.notflix_report_title),
                        description = stringResource(Res.string.notflix_report_subtitle),
                        icon = Icons.Default.BugReport,
                        isTablet = isTablet,
                        onClick = { showReport = true },
                    )
                    if (showReport) {
                        val report = remember { com.notflix.mobile.player.NotflixPlaybackReport.last() }
                        com.notflix.mobile.player.NotflixPlaybackReportDialog(report) { showReport = false }
                    }
                    SettingsGroupDivider(isTablet = isTablet)
                }
                SettingsNavigationRow(
                    settingId = "AboutSettingsPage.compose_settings_page_licenses_attributions",
                    title = stringResource(Res.string.compose_settings_page_licenses_attributions),
                    description = stringResource(Res.string.about_licenses_attributions_subtitle),
                    icon = SettingsPage.LicensesAttributions.icon,
                    isTablet = isTablet,
                    onClick = onLicensesAttributionsClick,
                )
                if (onCheckForUpdatesClick != null) {
                    SettingsGroupDivider(isTablet = isTablet)
                    UpdateChannelSettingsRow(isTablet = isTablet)
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        settingId = "AboutSettingsPage.compose_settings_root_check_updates_title",
                        title = stringResource(Res.string.compose_settings_root_check_updates_title),
                        description = stringResource(Res.string.compose_settings_root_check_updates_description),
                        icon = SettingsSearchTarget.CheckForUpdates.icon,
                        isTablet = isTablet,
                        onClick = onCheckForUpdatesClick,
                    )
                }
                if (onTestUpdateBannerClick != null) {
                    SettingsGroupDivider(isTablet = isTablet)
                    SettingsNavigationRow(
                        settingId = "AboutSettingsPage.updates_debug_test_title",
                        title = stringResource(Res.string.updates_debug_test_title),
                        description = stringResource(Res.string.updates_debug_test_description),
                        icon = Icons.Default.BugReport,
                        isTablet = isTablet,
                        onClick = onTestUpdateBannerClick,
                    )
                }
            }
        }
    }
    settingsFooterContent(isTablet)
}

internal fun LazyListScope.settingsFooterContent(isTablet: Boolean) {
    item {
        if (com.notflix.mobile.settings.LocalNotflixSettingsRows.current?.only != null) return@item
        androidx.compose.foundation.layout.Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = if (isTablet) 20.dp else 16.dp),
        ) {
            if (isNotflixAppearance) {
                Image(
                    painterResource(Res.drawable.notflix_app_mark),
                    contentDescription = null,
                    modifier = Modifier.align(Alignment.CenterHorizontally).size(44.dp),
                )
                NotflixWordmark(Modifier.align(Alignment.CenterHorizontally), sizeSp = 28)
            } else {
                MemberBrandWordmark(
                    height = if (isTablet) 30.dp else 26.dp,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
            androidx.compose.foundation.layout.Spacer(
                modifier = Modifier.height(if (isTablet) 10.dp else 8.dp),
            )
            Text(
                text = if (isNotflixAppearance) "DaoeZ" else stringResource(Res.string.compose_about_made_with),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Text(
                text = stringResource(
                    Res.string.compose_about_version_format,
                    AppVersionConfig.VERSION_NAME,
                    com.nuvio.app.core.build.platformBuildLabel(),
                ),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
