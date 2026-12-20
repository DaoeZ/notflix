package com.notflix.mobile.appearance

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.intl.Locale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.nuvio.app.features.tmdb.TmdbMetadataService
import kotlin.coroutines.cancellation.CancellationException

/**
 * Sign-in background: this week's TMDB posters, tilted, darkened and drifting slowly upwards.
 * With no network or no TMDB key it stays plain black.
 */
@Composable
internal fun NotflixPosterWall(modifier: Modifier = Modifier, columns: Int = 4, rows: Int = 7) {
    val posters by produceState(emptyList<String>()) {
        value = try {
            TmdbMetadataService.fetchTrendingPreviews(Locale.current.language).mapNotNull { it.poster }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }
    val drift by rememberInfiniteTransition(label = "posterWall").animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(40_000, easing = LinearEasing), RepeatMode.Reverse),
        label = "posterWallDrift",
    )
    BoxWithConstraints(modifier.fillMaxSize().background(Color.Black)) {
        if (posters.isNotEmpty()) {
            // Wider than the screen so the tilt leaves no empty corners.
            Column(
                modifier = Modifier
                    .requiredWidth(maxWidth * 1.3f)
                    .graphicsLayer {
                        rotationZ = -9f
                        translationY = -size.height * 0.12f - drift * size.height * 0.08f
                    },
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                repeat(rows) { r ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
