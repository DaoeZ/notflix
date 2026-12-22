package com.nuvio.app.features.player

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** The seek preview box shared by the Android and iOS frame loaders; dimmed when the picture is only a close one. */
@Composable
internal fun SeekThumbnailFrame(bitmap: ImageBitmap, positionMs: Long, modifier: Modifier, exact: Boolean = true) {
    Box(
        modifier
            .size(192.dp, 108.dp)
            .clip(RoundedCornerShape(8.dp))
            .border(2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(8.dp))
            .background(Color.Black),
    ) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            alpha = if (exact) 1f else 0.6f,
            modifier = Modifier.matchParentSize(),
        )
        Text(
            text = formatPlaybackTime(positionMs),
            color = Color.White,
            fontSize = 12.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 4.dp)
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(3.dp))
                .padding(horizontal = 6.dp, vertical = 1.dp),
        )
    }
}
