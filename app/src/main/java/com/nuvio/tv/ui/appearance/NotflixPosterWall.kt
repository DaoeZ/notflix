package com.nuvio.tv.ui.appearance

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import coil3.compose.AsyncImage
import com.nuvio.tv.core.tmdb.TmdbService
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@HiltViewModel
internal class NotflixPosterWallViewModel @Inject constructor(tmdbService: TmdbService) : ViewModel() {
    private val _posters = MutableStateFlow<List<String>>(emptyList())
    val posters: StateFlow<List<String>> = _posters

    init {
        viewModelScope.launch {
            _posters.value = tmdbService.fetchTrendingWeek(Locale.getDefault().language).mapNotNull { it.poster }
        }
    }
}

/**
 * Sign-in background: this week's TMDB posters, tilted and darkened. Static (cheap TVs);
 * with no network or no TMDB key it is plain black.
 */
@Composable
internal fun NotflixPosterWall(modifier: Modifier = Modifier, columns: Int = 10, rows: Int = 4) {
    val viewModel: NotflixPosterWallViewModel = hiltViewModel()
    val posters by viewModel.posters.collectAsStateWithLifecycle()
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black)) {
        if (posters.isNotEmpty()) {
            // Wider than the screen so the tilt leaves no empty corners.
            Column(
                modifier = Modifier
                    .requiredWidth(maxWidth * 1.24f)
                    .offset(y = -maxHeight * 0.22f)
                    .rotate(-9f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                repeat(rows) { r ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        repeat(columns) { c ->
                            AsyncImage(
                                model = posters[(r * columns + c) % posters.size],
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(2f / 3f)
                                    .clip(RoundedCornerShape(4.dp)),
                            )
                        }
                    }
                }
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.radialGradient(listOf(Color.Black.copy(alpha = 0.55f), Color.Black.copy(alpha = 0.92f))))
                .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.7f), 0.25f to Color.Transparent, 0.7f to Color.Transparent, 1f to Color.Black))
        )
    }
}
