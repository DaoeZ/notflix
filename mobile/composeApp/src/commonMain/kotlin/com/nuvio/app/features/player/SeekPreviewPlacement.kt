package com.nuvio.app.features.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/**
 * Where the timeline's track is on screen (root coordinates), so the seek preview can sit above the point
 * being dragged, as on YouTube (promoter 20-12). Null while the controls are hidden.
 *
 * shortcut: one app-wide holder; fine while only one player is on screen at a time.
 */
internal object PlayerSeekBarGeometry {
    var trackInRoot by mutableStateOf<Rect?>(null)
}

/**
 * Places the preview box (measured at its own size) above [fraction] of the timeline track, kept inside the
 * screen. Without a visible timeline (a swipe on the video with the controls hidden) it goes the same way
 * along the bottom of the screen. [parentInRoot] is where the full-screen box holding it starts.
 */
internal fun Modifier.seekPreviewPlacement(fraction: Float, parentInRoot: Offset): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(Constraints())
    val width = constraints.maxWidth
    val height = constraints.maxHeight
    layout(width, height) {
        val margin = 8.dp.roundToPx()
        val track = PlayerSeekBarGeometry.trackInRoot
        val f = fraction.coerceIn(0f, 1f)
        val centerX: Float
        val bottom: Float
        if (track != null) {
            centerX = track.left + track.width * f - parentInRoot.x
            // The track line is drawn 35dp into the slider's 48dp box; the preview ends a little above it.
            bottom = track.top + 20.dp.toPx() - parentInRoot.y
        } else {
            val side = 24.dp.toPx()
            centerX = side + (width - 2 * side) * f
            bottom = height - 72.dp.toPx()
        }
        val x = (centerX - placeable.width / 2f).roundToInt()
            .coerceIn(margin, (width - placeable.width - margin).coerceAtLeast(margin))
        val y = (bottom - placeable.height).roundToInt().coerceAtLeast(margin)
        placeable.place(x, y)
    }
}
