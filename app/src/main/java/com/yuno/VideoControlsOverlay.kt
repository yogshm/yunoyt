package com.yuno

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/** Controls dim on the full video ([VideoContent]) and a flat wash on the status-bar blur. */
object VideoControlsOverlay {
    val scrim = Brush.verticalGradient(
        0f to Color.Black.copy(alpha = 0.45f),
        0.24f to Color.Transparent,
        0.74f to Color.Transparent,
        1f to Color.Black.copy(alpha = 0.56f),
    )

    /** Flat dim on the status-bar blur — same strength as the top of [scrim], not the gradient. */
    val statusBarDimColor = Color.Black.copy(alpha = 0.45f)

    /** 0 hidden, 1 fully shown — set from [VideoContent] during composition; read in [VideoTopStatusBlur]. */
    var dimAlpha by mutableFloatStateOf(0f)
}
