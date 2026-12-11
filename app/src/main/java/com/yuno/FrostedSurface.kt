package com.yuno

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Lightweight translucent frosted surface tuned for zero-drop 120Hz rendering:
 * high-opacity Material 3 fill + subtle 0.6dp hairline border + soft elevation, with
 * zero per-card blur or RuntimeShader backdrop capture passes.
 */
@Composable
fun Modifier.frostedSurface(
    shape: Shape,
    dark: Boolean = isDarkTheme(),
    containerColor: Color = if (dark) Color(0xE6141414) else Color(0xEBFFFFFF),
    borderColor: Color = if (dark) Color.White.copy(alpha = 0.09f) else Color.Black.copy(alpha = 0.08f),
    elevation: Dp = 8.dp,
): Modifier = this
    .then(if (elevation > 0.dp) Modifier.shadow(elevation = elevation, shape = shape, clip = false) else Modifier)
    .clip(shape)
    .background(containerColor, shape)
    .border(0.6.dp, borderColor, shape)

/** Scroll connection for folding/expanding search result chips without heavyweight backdrop tracking. */
class ChipFoldScrollConnection : NestedScrollConnection {
    var isInline by mutableStateOf(false)
        private set

    fun expand() {
        isInline = false
    }

    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        if (source == NestedScrollSource.UserInput) {
            if (available.y < -8f) isInline = true
            else if (available.y > 8f) isInline = false
        }
        return Offset.Zero
    }
}

@Composable
fun rememberChipFoldScrollConnection(): ChipFoldScrollConnection = remember { ChipFoldScrollConnection() }
