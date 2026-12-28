package com.notflix.mobile.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.notflix.mobile.appearance.NotflixColors
import com.notflix.mobile.shell.NotflixFullScreen
import com.nuvio.app.features.details.MetaVideo

/**
 * W4: seasons across, episodes down, each cell the episode's IMDb rating coloured by score
 * (the usual "series graph" view). Tapping a cell goes to that episode in the list.
 */
@Composable
internal fun NotflixEpisodeRatingsGrid(
    title: String,
    seasons: List<Int>,
    episodesBySeason: Map<Int, List<MetaVideo>>,
    ratings: Map<Pair<Int, Int>, Double>,
    onBack: () -> Unit,
    onEpisode: (MetaVideo) -> Unit,
) {
    NotflixFullScreen(title = "IMDb · $title", onBack = onBack) {
        val maxEpisode = remember(seasons, episodesBySeason) {
            seasons.maxOfOrNull { s -> episodesBySeason[s].orEmpty().maxOfOrNull { it.episode ?: 0 } ?: 0 } ?: 0
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(CellGap),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(CellGap)) {
                HeaderCell("")
                seasons.forEach { HeaderCell("$it") }
            }
            for (episode in 1..maxEpisode) {
                Row(horizontalArrangement = Arrangement.spacedBy(CellGap)) {
                    HeaderCell("$episode")
                    seasons.forEach { season ->
                        val video = episodesBySeason[season].orEmpty().firstOrNull { it.episode == episode }
                        RatingCell(
                            rating = if (video != null) ratings[season to episode] else null,
                            exists = video != null,
                            modifier = if (video == null) Modifier else Modifier
                                .clickable(role = Role.Button) { onEpisode(video) }
                                .semantics { contentDescription = "S$season E$episode" },
                        )
                    }
                }
            }
        }
    }
}

private val CellWidth = 44.dp
private val CellHeight = 30.dp
private val CellGap = 3.dp

@Composable
private fun HeaderCell(text: String) {
    Box(Modifier.size(CellWidth, CellHeight), contentAlignment = Alignment.Center) {
        Text(text, color = NotflixColors.Secondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RatingCell(rating: Double?, exists: Boolean, modifier: Modifier = Modifier) {
    Box(
        Modifier
            .size(CellWidth, CellHeight)
            .clip(RoundedCornerShape(4.dp))
            .background(if (exists) ratingTierColor(rating) else Color.Transparent)
            .then(modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (rating != null) {
            val tenths = kotlin.math.round(rating * 10).toInt()
            Text("${tenths / 10}.${tenths % 10}", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        } else if (exists) {
            Text("–", color = NotflixColors.Secondary, fontSize = 12.sp)
        }
    }
}

/** 0 = no rating, 1 = under 6, 2 = 6–6.9, 3 = 7–7.9, 4 = 8–8.9, 5 = 9 and up. */
internal fun ratingTier(rating: Double?): Int = when {
    rating == null || rating <= 0.0 -> 0
    rating >= 9.0 -> 5
    rating >= 8.0 -> 4
    rating >= 7.0 -> 3
    rating >= 6.0 -> 2
    else -> 1
}

private fun ratingTierColor(rating: Double?): Color = when (ratingTier(rating)) {
    5 -> Color(0xFF1B7F3B)
    4 -> Color(0xFF3FA34D)
    3 -> Color(0xFFB8A21E)
    2 -> Color(0xFFD27A1F)
    1 -> Color(0xFFB83A2E)
    else -> Color(0xFF2A2A2A)
}
