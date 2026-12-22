package com.notflix.mobile.trailers

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import com.notflix.mobile.age.NotflixAgeLimit
import com.notflix.mobile.age.NotflixAgeRatings
import com.notflix.mobile.age.isAllowed
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.hidden.NotflixHiddenTitles
import com.notflix.mobile.home.NotflixCountryPreference
import com.nuvio.app.core.build.AppFeaturePolicy
import com.nuvio.app.core.build.TrailerPlaybackMode
import com.nuvio.app.features.details.components.HeroTrailerPlayerSurface
import com.nuvio.app.features.home.MetaPreview
import com.nuvio.app.features.library.LibraryRepository
import com.nuvio.app.features.library.toLibraryItem
import com.nuvio.app.features.profiles.ProfileRepository
import com.nuvio.app.features.tmdb.TmdbEntityMediaType
import com.nuvio.app.features.tmdb.TmdbMetadataService
import com.nuvio.app.features.trailer.TrailerPlaybackResolver
import com.nuvio.app.features.trailer.TrailerPlaybackSource
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.random.Random
import nuvio.composeapp.generated.resources.Res
import nuvio.composeapp.generated.resources.action_retry
import nuvio.composeapp.generated.resources.media_movie
import nuvio.composeapp.generated.resources.media_series
import nuvio.composeapp.generated.resources.notflix_details
import nuvio.composeapp.generated.resources.notflix_in_my_list
import nuvio.composeapp.generated.resources.notflix_my_list
import nuvio.composeapp.generated.resources.notflix_nav_trailers
import nuvio.composeapp.generated.resources.notflix_trailers_empty
import nuvio.composeapp.generated.resources.notflix_trailers_fullscreen
import nuvio.composeapp.generated.resources.notflix_trailers_search
import nuvio.composeapp.generated.resources.notflix_trailers_sound_off
import nuvio.composeapp.generated.resources.notflix_trailers_sound_on
import org.jetbrains.compose.resources.stringResource

/** The "Trailers" tab (promoter 30-11): full-screen trailers of what is popular, one swipe each. */
object NotflixTrailerFeed {
    /** Only where trailers play inside the app; the Play Store build opens YouTube instead. */
    val supported: Boolean
        get() = AppFeaturePolicy.heroTrailerPlaybackSupported &&
            AppFeaturePolicy.trailerPlaybackMode == TrailerPlaybackMode.IN_APP

    /** Top 10 movies and series taking turns, then the week's trends; only TMDB titles (they have trailers), each once. */
    fun order(
        topMovies: List<MetaPreview>,
        topSeries: List<MetaPreview>,
        trending: List<MetaPreview>,
        isHidden: (MetaPreview) -> Boolean,
    ): List<MetaPreview> {
        val top = (0 until maxOf(topMovies.size, topSeries.size))
            .flatMap { listOfNotNull(topMovies.getOrNull(it), topSeries.getOrNull(it)) }
        return (top + trending)
            .filter { it.id.startsWith("tmdb:") }
            .distinctBy { "${it.type}:${it.id}" }
            .filterNot(isHidden)
    }

    /**
     * One batch of the endless feed (promoter 01-12: "12 hours of trailers"): TMDB page [page] of the popular,
     * trending, new and own-language lists, with the Top 10 on the first. Empty only when TMDB has no more pages.
     */
    internal suspend fun load(countryCode: String, language: String, profileId: Int, page: Int, first: Boolean): List<MetaPreview> = coroutineScope {
        val movies = async {
            if (!first) emptyList()
            else runCatching { TmdbMetadataService.fetchTop10ByCountry(TmdbEntityMediaType.MOVIE, countryCode, language) }
                .getOrDefault(emptyList())
        }
        val series = async {
            if (!first) emptyList()
            else runCatching { TmdbMetadataService.fetchTop10ByCountry(TmdbEntityMediaType.TV, countryCode, language) }
                .getOrDefault(emptyList())
        }
        val trending = async {
            runCatching { TmdbMetadataService.fetchTrendingPreviews(language, page = page) }.getOrDefault(emptyList())
        }
        // Shuffled on every visit (promoter 01-12: "always the same list").
        allowedFor(profileId, order(movies.await(), series.await(), trending.await()) { false }.shuffled())
    }

    /** Search results for the Trailers tab (M1), in TMDB's order. */
    internal suspend fun search(query: String, language: String, profileId: Int): List<MetaPreview> =
        allowedFor(profileId, order(emptyList(), emptyList(), runCatching { TmdbMetadataService.searchFeedPreviews(query, language) }.getOrDefault(emptyList())) { false })

    /** Drops hidden titles and, for a profile with an age limit, titles whose rating is unknown or above it. */
    private suspend fun allowedFor(profileId: Int, items: List<MetaPreview>): List<MetaPreview> = coroutineScope {
        val hidden = NotflixHiddenTitles.dataFor(profileId)
        val visible = items.filterNot { hidden.isHidden(it.type, it.id) }
        val limit = NotflixAgeLimit.limit(profileId) ?: return@coroutineScope visible
        visible.map { item -> async { item.takeIf { isAllowed(limit, NotflixAgeRatings.resolve(item.type, item.id)) } } }
            .awaitAll()
            .filterNotNull()
    }
}

/** The feed's titles, one TMDB page at a time; it starts on a random page so each visit differs. */
private class FeedPages(
    val countryCode: String,
    val language: String,
    val profileId: Int,
    /** Non-null: the feed holds only this search's results, loaded once. */
    val search: String? = null,
) {
    val items = mutableStateListOf<MetaPreview>()
    var exhausted by mutableStateOf(false)
        private set
    private var loading = false
    private var loaded = 0
    private var emptyInARow = 0
    private val firstPage = Random.nextInt(1, 4)
    private val seen = mutableSetOf<String>()

    suspend fun loadMore() {
        if (loading || exhausted) return
        loading = true
        try {
            if (search != null) {
                items += NotflixTrailerFeed.search(search, language, profileId)
                exhausted = true
                return
            }
            // Pages whose titles were all seen already are skipped; three empty pages in a row (or TMDB's
            // page limit) end the feed, so being offline shows the empty message instead of spinning.
            while (!exhausted) {
                val page = firstPage + loaded
                val batch = NotflixTrailerFeed.load(countryCode, language, profileId, page, first = loaded == 0)
                loaded++
                emptyInARow = if (batch.isEmpty()) emptyInARow + 1 else 0
                if (emptyInARow >= 3 || page >= MAX_TMDB_PAGE) exhausted = true
                val fresh = batch.filter { seen.add("${it.type}:${it.id}") }
                if (fresh.isNotEmpty()) {
                    items += fresh
                    return
                }
            }
        } finally {
            loading = false
        }
    }

    /** Starts over after an empty feed, usually the network. */
    fun retry() {
        loaded = 0
        emptyInARow = 0
        exhausted = false
    }

    private companion object {
        const val MAX_TMDB_PAGE = 500
    }
}

private sealed interface FeedTrailer {
    data object Loading : FeedTrailer
    data class Ready(val source: TrailerPlaybackSource) : FeedTrailer
}

@Composable
fun NotflixTrailerFeedScreen(
    onOpenDetails: (MetaPreview) -> Unit,
    playing: Boolean,
    modifier: Modifier = Modifier,
) {
    val selectedAppLanguage by com.nuvio.app.features.settings.ThemeSettingsRepository.selectedAppLanguage
        .collectAsStateWithLifecycle()
    val deviceLocale = androidx.compose.ui.text.intl.Locale.current
    val language = remember(selectedAppLanguage, deviceLocale) {
        if (selectedAppLanguage != com.nuvio.app.features.settings.AppLanguage.DEVICE) selectedAppLanguage.code
        else deviceLocale.toLanguageTag()
    }
    val countryOverride by NotflixCountryPreference.selectedCountry.collectAsStateWithLifecycle()
    val countryCode = remember(deviceLocale, countryOverride) {
        NotflixCountryPreference.resolveCountryCode(deviceLocale.region, countryOverride)
    }
    val profileState by ProfileRepository.state.collectAsStateWithLifecycle()
    val profileId = remember(profileState) { ProfileRepository.activeProfileId }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var search by remember { mutableStateOf<String?>(null) }
    // Searches once typing pauses, not on every letter.
    LaunchedEffect(query, searchOpen) {
        val trimmed = query.trim()
        if (!searchOpen || trimmed.length < 2) {
            search = null
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(450)
        search = trimmed
    }
    val feed = remember(countryCode, language, profileId, search) { FeedPages(countryCode, language, profileId, search) }
    val scope = rememberCoroutineScope()

    Box(modifier.fillMaxSize().background(Color.Black).testTag("notflix-trailer-feed")) {
        // Keyed so a new search starts at its first result.
        androidx.compose.runtime.key(feed) {
            TrailerPager(feed, language, playing, onOpenDetails, onNeedMore = { scope.launch { feed.loadMore() } })
        }
        androidx.compose.foundation.layout.Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        ) {
            if (searchOpen) {
                TrailerSearchField(query = query, onQueryChange = { query = it }, modifier = Modifier.weight(1f))
            } else {
                Text(
                    text = stringResource(Res.string.notflix_nav_trailers),
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
            }
            androidx.compose.material3.IconButton(onClick = {
                searchOpen = !searchOpen
                if (!searchOpen) query = ""
            }) {
                Icon(
                    imageVector = if (searchOpen) androidx.compose.material.icons.Icons.Filled.Close
                    else androidx.compose.material.icons.Icons.Filled.Search,
                    contentDescription = stringResource(Res.string.notflix_trailers_search),
                    tint = Color.White,
                )
            }
        }
    }
}

@Composable
private fun TrailerSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    Box(
        modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.16f))
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        if (query.isEmpty()) {
            Text(stringResource(Res.string.notflix_trailers_search), color = Color.White.copy(alpha = 0.6f))
        }
        androidx.compose.foundation.text.BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = Color.White),
            cursorBrush = androidx.compose.ui.graphics.SolidColor(Color.White),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
        )
    }
}

@Composable
private fun TrailerPager(
    feed: FeedPages,
    language: String,
    playing: Boolean,
    onOpenDetails: (MetaPreview) -> Unit,
    onNeedMore: () -> Unit,
) {
    val items = feed.items
    val trailers = remember(feed) { mutableStateMapOf<String, FeedTrailer>() }
    // Titles whose trailer cannot be found or played leave the feed, so swiping never lands on a dead page.
    val missing = remember(feed) { mutableStateMapOf<String, Boolean>() }
    val shown = remember(feed, items.size, missing.size) { items.filterNot { missing[it.feedKey] == true } }
    if (shown.isEmpty()) {
        if (!feed.exhausted) {
            LaunchedEffect(feed, items.size, missing.size) { onNeedMore() }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = NotflixColors.Accent)
            }
            return
        }
        Column(
            Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = stringResource(Res.string.notflix_trailers_empty),
                color = NotflixColors.Secondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp, vertical = 16.dp),
            )
            // Nothing arrived at all (not "every trailer was unplayable"): loading again is worth a try.
            if (items.isEmpty()) {
                androidx.compose.material3.TextButton(onClick = feed::retry) {
                    Text(stringResource(Res.string.action_retry), color = Color.White)
                }
            }
        }
        return
    }
    val currentShown by rememberUpdatedState(shown)
    val pagerState = rememberPagerState { currentShown.size }
    val scope = rememberCoroutineScope()
    var muted by remember { mutableStateOf(false) }
    val libraryState by LibraryRepository.uiState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { LibraryRepository.ensureLoaded() }
    // The next TMDB page is fetched well before the end, so the feed never runs out.
    LaunchedEffect(feed, pagerState.currentPage, shown.size) {
        if (shown.size - pagerState.currentPage < 15) onNeedMore()
    }

    // The trailer on screen and the next five are looked up ahead (promoter 01-12: slow to load; titles
    // without a trailer in the app language drop out); each address is resolved once.
    LaunchedEffect(feed, pagerState.currentPage, shown) {
        (pagerState.currentPage..pagerState.currentPage + 5)
            .mapNotNull(shown::getOrNull)
            .filter { it.feedKey !in trailers }
            .forEach { item ->
                trailers[item.feedKey] = FeedTrailer.Loading
                // Not this effect's scope: a swipe restarts the effect and must not leave the lookup half done.
                scope.launch {
                    val source = runCatching {
                        TmdbMetadataService.fetchFeedTrailerUrl(item.id, item.type, language, anyLanguageFallback = feed.search != null)
                            ?.let { TrailerPlaybackResolver.resolveFromYouTubeUrl(it) }
                    }.getOrNull()
                    if (source != null) trailers[item.feedKey] = FeedTrailer.Ready(source) else missing[item.feedKey] = true
                }
            }
    }

    VerticalPager(
        state = pagerState,
        key = { shown[it].feedKey },
        // The next page is composed off screen so its trailer can buffer before the swipe.
        beyondViewportPageCount = 1,
        modifier = Modifier.fillMaxSize(),
    ) { page ->
        val item = shown[page]
        // The feed's ids are TMDB ones but the details page saves the IMDb id, so My List would hold the title
        // twice and details would not see it as saved (promoter 03-12): the feed saves under the IMDb id too.
        val imdbId by androidx.compose.runtime.produceState<String?>(null, item.feedKey) {
            value = item.id.removePrefix("tmdb:").toIntOrNull()
                ?.let { runCatching { com.nuvio.app.features.tmdb.TmdbService.tmdbToImdb(it, item.type) }.getOrNull() }
        }
        val savedImdb = remember(libraryState.items, imdbId) { imdbId?.let { LibraryRepository.isSaved(it, item.type) } == true }
        val savedTmdb = remember(libraryState.items, item.id) { LibraryRepository.isSaved(item.id, item.type) }
        val saved = savedImdb || savedTmdb
        val libraryEntry = when {
            savedImdb -> item.copy(id = imdbId!!)
            savedTmdb -> item
            else -> item.copy(id = imdbId ?: item.id)
        }
        TrailerPage(
            item = item,
            trailer = trailers[item.feedKey],
            active = playing && page == pagerState.settledPage,
            preload = playing && page == pagerState.settledPage + 1,
            muted = muted,
            saved = saved,
            onToggleMuted = { muted = !muted },
            onToggleSaved = { scope.launch { runCatching { LibraryRepository.toggleSaved(libraryEntry.toLibraryItem(0L)) } } },
            onOpenDetails = { onOpenDetails(item) },
            onEnded = {
                if (page + 1 < shown.size) scope.launch { pagerState.animateScrollToPage(page + 1) }
            },
            onError = { missing[item.feedKey] = true },
        )
    }
}

@Composable
private fun TrailerPage(
    item: MetaPreview,
    trailer: FeedTrailer?,
    active: Boolean,
    preload: Boolean,
    muted: Boolean,
    saved: Boolean,
    onToggleMuted: () -> Unit,
    onToggleSaved: () -> Unit,
    onOpenDetails: () -> Unit,
    onEnded: () -> Unit,
    onError: () -> Unit,
) {
    var ready by remember(item.id) { mutableStateOf(false) }
    // GitHub #9: the feed's 16:9 frame can be opened in the detail's landscape full-screen trailer player.
    var fullscreen by remember(item.feedKey) { mutableStateOf(false) }
    val source = (trailer as? FeedTrailer.Ready)?.source
    // The player is released when neither on screen nor next; coming back, a new one has to load again.
    LaunchedEffect(active, preload, fullscreen) { if ((!active && !preload) || fullscreen) ready = false }
    val videoAlpha by animateFloatAsState(if (ready && active) 1f else 0f, label = "feedTrailerAlpha")
    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = item.banner ?: item.poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().alpha(0.35f),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.6f), 0.4f to Color.Transparent, 1f to Color.Black),
            ),
        )
        Box(
            Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .background(Color.Black)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onToggleMuted),
        ) {
            AsyncImage(
                model = item.banner ?: item.poster,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            // The settled page plays and the next one buffers paused and silent (promoter 01-12: "like TikTok");
            // at most two decoders, none for pages swiped past. Released while the full-screen player has the
            // trailer: a second player on the same YouTube stream could fail and drop the title from the feed.
            if ((active || preload) && source != null && !fullscreen) {
                HeroTrailerPlayerSurface(
                    sourceUrl = source.videoUrl,
                    sourceAudioUrl = source.audioUrl,
                    playWhenReady = active,
                    muted = muted || !active,
                    modifier = Modifier.fillMaxSize().alpha(videoAlpha),
                    onReady = { ready = true },
                    onEnded = onEnded,
                    onError = onError,
                )
            }
            if (active && !ready) {
                CircularProgressIndicator(
                    color = Color.White,
                    strokeWidth = 2.dp,
                    modifier = Modifier.align(Alignment.Center).size(28.dp),
                )
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 16.dp, end = 88.dp, bottom = 24.dp + com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding.current),
        ) {
            Text(
                text = item.name,
                color = Color.White,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val kind = stringResource(if (item.type == "series") Res.string.media_series else Res.string.media_movie)
            Text(
                text = listOfNotNull(item.releaseInfo, kind).joinToString(" · "),
                color = NotflixColors.Secondary,
                style = MaterialTheme.typography.bodyMedium,
            )
            item.description?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = it,
                    color = Color.White.copy(alpha = 0.85f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 24.dp + com.nuvio.app.core.ui.LocalNuvioBottomNavigationOverlayPadding.current),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            FeedAction(
                icon = if (saved) Icons.Filled.Check else Icons.Filled.Add,
                label = stringResource(if (saved) Res.string.notflix_in_my_list else Res.string.notflix_my_list),
                onClick = onToggleSaved,
            )
            FeedAction(Icons.Filled.Info, stringResource(Res.string.notflix_details), onOpenDetails)
            if (source != null) {
                FeedAction(Icons.Filled.Fullscreen, stringResource(Res.string.notflix_trailers_fullscreen)) { fullscreen = true }
            }
            FeedAction(
                icon = if (muted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                label = stringResource(if (muted) Res.string.notflix_trailers_sound_off else Res.string.notflix_trailers_sound_on),
                onClick = onToggleMuted,
            )
        }
    }
    com.nuvio.app.features.details.components.TrailerPlayerPopup(
        visible = fullscreen && source != null,
        trailerTitle = "",
        trailerType = "",
        contentTitle = item.name,
        playbackSource = source,
        isLoading = false,
        errorMessage = null,
        onDismiss = { fullscreen = false },
        startFullscreen = true,
    )
}

@Composable
private fun FeedAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier
            .width(72.dp)
            .clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// A film and a series can share a TMDB number, so the feed keys titles by type as well.
private val MetaPreview.feedKey: String get() = "$type:$id"
