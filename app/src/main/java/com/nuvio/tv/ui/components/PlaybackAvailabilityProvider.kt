package com.nuvio.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.tv.core.build.AppFeaturePolicy
import com.nuvio.tv.core.streams.PlaybackAvailability
import com.nuvio.tv.data.local.PluginDataStore
import com.nuvio.tv.data.mediaserver.ServerRepository
import com.nuvio.tv.data.mediaserver.ServerStreams
import com.nuvio.tv.domain.repository.AddonRepository
import com.nuvio.tv.domain.repository.MetaRepository
import com.nuvio.tv.ui.screens.home.ContinueWatchingItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

internal val LocalPlaybackAvailability = compositionLocalOf { PlaybackAvailability() }

@HiltViewModel
internal class PlaybackAvailabilityViewModel @Inject constructor(
    addonRepository: AddonRepository,
    pluginDataStore: PluginDataStore,
    metaRepository: MetaRepository,
    serverRepository: ServerRepository,
    serverStreams: ServerStreams
) : ViewModel() {
    private val enabledScrapers = if (AppFeaturePolicy.pluginsEnabled) {
        combine(
            pluginDataStore.scrapers,
            pluginDataStore.repositories,
            pluginDataStore.pluginsEnabled
        ) { scrapers, repos, enabled ->
            if (!enabled) return@combine emptyList()
            val repoIds = repos.mapTo(HashSet(repos.size)) { it.id }
            scrapers.filter { it.enabled && it.repositoryId in repoIds }
        }
    } else {
        flowOf(emptyList())
    }

    val availability = combine(
        addonRepository.getInstalledAddons(),
        enabledScrapers,
        serverRepository.uiState
    ) { addons, scrapers, servers ->
        PlaybackAvailability(
            addons,
            scrapers,
            isLoaded = true,
            hasServers = servers.enabledConnections.isNotEmpty(),
            cachedMeta = metaRepository::getCachedMeta,
            serverStreams = serverStreams::canServe
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), PlaybackAvailability())
}

@Composable
internal fun PlaybackAvailabilityProvider(content: @Composable () -> Unit) {
    val viewModel: PlaybackAvailabilityViewModel = hiltViewModel()
    val availability by viewModel.availability.collectAsStateWithLifecycle()
    var helpVisible by rememberSaveable { mutableStateOf(false) }
    var helpShownAtStart by rememberSaveable { mutableStateOf(false) }
    // Stable lambda: a new one would invalidate the whole tree under this static local.
    val showHelp = remember { { helpVisible = true } }
    val noSources = availability.isLoaded && !availability.hasAnySource
    // U2: once per launch, explain why nothing plays before the first Play press.
    LaunchedEffect(noSources) {
        if (!noSources || helpShownAtStart) return@LaunchedEffect
        delay(1_500) // let a synced account's add-ons arrive first
        helpShownAtStart = true
        helpVisible = true
    }
    CompositionLocalProvider(
        LocalPlaybackAvailability provides availability,
        LocalNoSourcesHelp provides showHelp,
        content = content
    )
    if (helpVisible) NoSourcesDialog(onDismiss = { helpVisible = false })
}

internal fun PlaybackAvailability.canStream(item: ContinueWatchingItem): Boolean = when (item) {
    is ContinueWatchingItem.InProgress -> canStream(
        item.progress.contentType, item.progress.videoId, item.progress.contentId
    )
    is ContinueWatchingItem.NextUp -> canStream(
        item.info.contentType, item.info.videoId, item.info.contentId
    )
}
