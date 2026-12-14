package com.yuno.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.yuno.PlayerSheetMotion
import com.yuno.PlayerState

/**
 * Interactive BitChord / Apple Music sheet wrapper around [MusicPlayerScreen]:
 * - Tracks continuous vertical pull distance from top grab handle, `Song | Video` header, and album art.
 * - Smoothly rounds the top corners (`0.dp -> 24.dp`) and cross-dissolves backdrop opacity into [MusicMiniPlayer].
 * - Commits minimize when dragged past `22%` of screen height or flicked faster than `900.dp/s`.
 */
@Composable
fun MusicPlayerSheet(
    state: PlayerState,
    sheetMotion: PlayerSheetMotion?,
    onCollapse: () -> Unit,
    onSwitchToVideo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val musicFlingPx = remember(density) { with(density) { 900.dp.toPx() } }

    fun collapseProgress(): Float {
        val m = sheetMotion ?: return 0f
        val travel = m.currentTravelPx().coerceAtLeast(1f)
        val pos = m.position().takeUnless { it.isNaN() } ?: 0f
        return (pos / travel).coerceIn(0f, 1f)
    }

    val p = collapseProgress()
    val cornerRadius = lerp(0.dp, 24.dp, (p * 2.2f).coerceIn(0f, 1f))
    val shape = RoundedCornerShape(topStart = cornerRadius, topEnd = cornerRadius)

    Box(
        modifier = modifier
            .fillMaxSize()
            .then(if (cornerRadius > 0.dp) Modifier.clip(shape) else Modifier),
    ) {
        MusicPlayerScreen(
            state = state,
            onCollapse = onCollapse,
            onSwitchToVideo = onSwitchToVideo,
            backdropAlpha = { (1f - collapseProgress() * 0.72f).coerceIn(0.28f, 1f) },
            onSheetDragDelta = { dy -> sheetMotion?.drag(dy) },
            onSheetDragEnd = { vy ->
                val m = sheetMotion
                if (m != null) {
                    m.releaseWithThreshold(
                        velocity = vy,
                        dismissFraction = 0.22f,
                        minFlingVelocityPx = musicFlingPx,
                    )
                } else {
                    onCollapse()
                }
            },
        )
    }
}
