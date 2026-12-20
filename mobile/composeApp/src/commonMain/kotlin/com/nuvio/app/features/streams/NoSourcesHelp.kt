package com.nuvio.app.features.streams

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.features.addons.AddonRepository
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.servers.ServerRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.no_sources_body
import nuvio.composeapp.generated.resources.no_sources_guide
import nuvio.composeapp.generated.resources.no_sources_ok
import nuvio.composeapp.generated.resources.no_sources_title
import org.jetbrains.compose.resources.stringResource

/** The site's bilingual add-on guide (Bootstrapper preset, then the Nuvio account). */
internal const val ADDON_GUIDE_URL = "https://daoez.github.io/addons/"

/** U1–U3: the "no sources yet" help, opened from Play and once per launch when nothing can stream. */
internal object NoSourcesHelp {
    private val visible = MutableStateFlow(false)
    private var shownThisLaunch = false

    fun show() {
        visible.value = true
    }

    /** False when nothing at all can give a stream: no source add-on, scraper or media server. */
    fun hasAnySource(): Boolean =
        AddonRepository.uiState.value.addons.any { addon ->
            addon.enabled && addon.manifest?.resources?.any { it.name == "stream" } == true
        } ||
            (AppFeaturePolicy.pluginsEnabled && PluginRepository.uiState.value.let { plugins ->
                plugins.pluginsEnabled && plugins.scrapers.any { it.enabled }
            }) ||
            ServerRepository.uiState.value.enabledConnections.isNotEmpty()

    @Composable
    fun Host() {
        val isVisible by visible.collectAsStateWithLifecycle()
        val addons by AddonRepository.uiState.collectAsStateWithLifecycle()
        LaunchedEffect(addons) {
            if (shownThisLaunch || hasAnySource()) return@LaunchedEffect
            delay(2_500) // stored and synced add-ons load after start; only nag if still none
            if (!shownThisLaunch && !hasAnySource()) {
                shownThisLaunch = true
                show()
            }
        }
        if (!isVisible) return
        val uriHandler = LocalUriHandler.current
        val dismiss = { visible.value = false }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(Res.string.no_sources_title)) },
            text = { Text(stringResource(Res.string.no_sources_body)) },
            confirmButton = {
                TextButton(onClick = {
                    dismiss()
                    runCatching { uriHandler.openUri(ADDON_GUIDE_URL) }
                }) { Text(stringResource(Res.string.no_sources_guide)) }
            },
            dismissButton = {
                TextButton(onClick = dismiss) { Text(stringResource(Res.string.no_sources_ok)) }
            },
        )
    }
}
