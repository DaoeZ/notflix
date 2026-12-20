package com.nuvio.tv.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.qr.QrCodeGenerator
import com.nuvio.tv.ui.screens.detail.requestFocusAfterFrames
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionButton
import com.nuvio.tv.ui.screens.settings.SettingsDialogActionRow
import com.nuvio.tv.ui.theme.NuvioTheme

/** The site's bilingual add-on guide (Bootstrapper preset, then the Nuvio account). */
internal const val ADDON_GUIDE_URL = "https://daoez.github.io/addons/"

/** Opens the "no sources yet" help. Provided by [PlaybackAvailabilityProvider]. */
internal val LocalNoSourcesHelp = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
internal fun NoSourcesDialog(onDismiss: () -> Unit) {
    val closeFocusRequester = remember { FocusRequester() }
    val qr = remember { runCatching { QrCodeGenerator.generate(ADDON_GUIDE_URL, 420, margin = 1) }.getOrNull() }
    LaunchedEffect(Unit) { closeFocusRequester.requestFocusAfterFrames() }
    NuvioDialog(
        onDismiss = onDismiss,
        title = stringResource(R.string.no_sources_title),
        width = 640.dp,
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.xl),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (qr != null) {
                Image(
                    bitmap = qr.asImageBitmap(),
                    contentDescription = stringResource(R.string.no_sources_scan),
                    modifier = Modifier.size(168.dp).clip(RoundedCornerShape(NuvioTheme.radii.md)),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(NuvioTheme.spacing.md),
            ) {
                Text(
                    text = stringResource(R.string.no_sources_body),
                    style = MaterialTheme.typography.bodyLarge,
                    color = NuvioTheme.colors.TextPrimary,
                )
                Text(
                    text = stringResource(R.string.no_sources_scan),
                    style = MaterialTheme.typography.bodySmall,
                    color = NuvioTheme.colors.TextSecondary,
                )
            }
        }
        SettingsDialogActionRow {
            Box(modifier = Modifier.focusRequester(closeFocusRequester)) {
                SettingsDialogActionButton(
                    text = stringResource(R.string.no_sources_ok),
                    onClick = onDismiss,
                    primary = true,
                )
            }
        }
    }
}
