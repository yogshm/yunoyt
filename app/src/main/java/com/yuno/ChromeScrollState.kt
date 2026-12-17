package com.yuno

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Shared scroll-collapse controller driving both the floating Top Bar + Chips
 * and the Bottom Navigation Bar in sync at 120Hz via GPU `graphicsLayer` transforms.
 */
@Stable
class ChromeScrollState(
    private val scope: CoroutineScope,
    private val defaultSpanPx: Float,
    private val reducedMotion: Boolean,
) {
    private val progressAnim = Animatable(0f)
    private var settleJob: Job? = null
    private var flingSettlingTarget: Float? = null

    /** 0f = fully expanded, 1f = fully collapsed off-screen. */
    val collapseProgress: Float get() = progressAnim.value

    /** True once bars are mostly hidden (> 90%) so invisible controls ignore taps. */
    val isCollapsedForInput: Boolean by derivedStateOf { collapseProgress > 0.9f }

    /** Measured height of the floating top header + chips container in pixels. */
    var topBarHeightPx by mutableFloatStateOf(0f)
        private set

    /** Measured height of the bottom navigation bar in pixels. */
    var bottomBarHeightPx by mutableFloatStateOf(0f)
        private set

    /** Enables scroll-driven collapse on the currently active root screen. */
    var enabled by mutableStateOf(true)

    /** Controls whether the top bar translates away when scrolling down. */
    var collapseTopBar by mutableStateOf(true)

    /** Controls whether the bottom bar translates away when scrolling down. */
    var collapseBottomBar by mutableStateOf(true)

    private val snapSpec = spring<Float>(
        dampingRatio = 0.88f,
        stiffness = Spring.StiffnessMediumLow,
    )

    fun updateTopBarHeight(px: Float) {
        if (px > 0f && abs(px - topBarHeightPx) > 0.5f) {
            topBarHeightPx = px
        }
    }

    fun updateBottomBarHeight(px: Float) {
        if (px > 0f && abs(px - bottomBarHeightPx) > 0.5f) {
            bottomBarHeightPx = px
        }
    }

    private fun effectiveSpanPx(): Float =
        when {
            collapseTopBar && topBarHeightPx > 1f -> topBarHeightPx
            bottomBarHeightPx > 1f -> (bottomBarHeightPx * 1.15f).coerceAtLeast(defaultSpanPx)
            else -> defaultSpanPx
        }

    fun resetExpanded(immediate: Boolean = false) {
        flingSettlingTarget = null
        if (progressAnim.value <= 0.001f && settleJob?.isActive != true) {
            if (progressAnim.value != 0f) {
                scope.launch(start = CoroutineStart.UNDISPATCHED) { progressAnim.snapTo(0f) }
            }
            return
        }
        settleJob?.cancel()
        settleJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (immediate || reducedMotion) {
                progressAnim.snapTo(0f)
            } else {
                progressAnim.animateTo(0f, snapSpec)
            }
        }
    }

    private fun animateToTarget(target: Float) {
        val clamped = target.coerceIn(0f, 1f)
        if (abs(progressAnim.value - clamped) <= 0.001f && settleJob?.isActive != true) {
            if (progressAnim.value != clamped) {
                scope.launch(start = CoroutineStart.UNDISPATCHED) { progressAnim.snapTo(clamped) }
            }
            return
        }
        settleJob?.cancel()
        settleJob = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            if (reducedMotion) {
                progressAnim.snapTo(clamped)
            } else {
                progressAnim.animateTo(clamped, snapSpec)
            }
        }
    }

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            if (source == NestedScrollSource.UserInput) {
                flingSettlingTarget = null
            }
            return Offset.Zero
        }

        override fun onPostScroll(
            consumed: Offset,
            available: Offset,
            source: NestedScrollSource,
        ): Offset {
            if (!enabled || (!collapseTopBar && !collapseBottomBar)) return Offset.Zero
            val dy = consumed.y
            if (dy == 0f) return Offset.Zero
            if (source != NestedScrollSource.UserInput && flingSettlingTarget != null) {
                return Offset.Zero
            }
            val span = effectiveSpanPx()
            if (span <= 1f) return Offset.Zero

            if (source == NestedScrollSource.UserInput) {
                settleJob?.cancel()
                flingSettlingTarget = null
            }
            // consumed.y < 0 means user scrolled down the feed -> advance 0f -> 1f.
            // consumed.y > 0 means user scrolled up -> reverse 1f -> 0f immediately.
            val delta = -dy / span
            val next = (progressAnim.value + delta).coerceIn(0f, 1f)
            if (next != progressAnim.value) {
                scope.launch(start = CoroutineStart.UNDISPATCHED) {
                    progressAnim.snapTo(next)
                }
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (!enabled || (!collapseTopBar && !collapseBottomBar)) return Velocity.Zero
            val p = progressAnim.value
            if (p > 0.005f && p < 0.995f && abs(available.y) > 450f) {
                val target = if (available.y > 0f) 0f else 1f
                flingSettlingTarget = target
                animateToTarget(target)
            }
            return Velocity.Zero
        }

        override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
            flingSettlingTarget = null
            if (!enabled || (!collapseTopBar && !collapseBottomBar)) {
                resetExpanded()
                return Velocity.Zero
            }
            val p = progressAnim.value
            if (p > 0.005f && p < 0.995f) {
                val totalVy = consumed.y + available.y
                val target = when {
                    totalVy > 250f -> 0f
                    totalVy < -250f -> 1f
                    p < 0.45f -> 0f
                    else -> 1f
                }
                animateToTarget(target)
            }
            return Velocity.Zero
        }
    }

    /** Auto-resets to expanded whenever the feed returns to the very top or cannot scroll. */
    @Composable
    fun BindListState(listState: LazyListState, active: Boolean = true) {
        LaunchedEffect(listState, active) {
            if (!active) return@LaunchedEffect
            snapshotFlow {
                val atTop = listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0
                val cantScroll = !listState.canScrollForward && !listState.canScrollBackward
                atTop || cantScroll
            }
                .distinctUntilChanged()
                .collect { shouldExpand ->
                    if (shouldExpand && collapseProgress > 0.001f) {
                        resetExpanded()
                    }
                }
        }
    }
}

@Composable
fun rememberChromeScrollState(): ChromeScrollState {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val reduced = rememberReducedMotion()
    val defaultSpanPx = with(density) { 104.dp.toPx() }
    return remember(scope, defaultSpanPx, reduced) {
        ChromeScrollState(scope = scope, defaultSpanPx = defaultSpanPx, reducedMotion = reduced)
    }
}

/** Provides the shared [ChromeScrollState] across root tabs and overlays. */
val LocalChromeScrollState = staticCompositionLocalOf<ChromeScrollState?> { null }

/** False while the floating top chrome is collapsed off-screen (> 90%) so hidden controls ignore taps. */
val LocalChromeInteractive = staticCompositionLocalOf { true }

/**
 * Thin status-bar readability gradient pinned above scrolling feeds so the clock,
 * Wi-Fi, network speed, and battery icons stay crisp over bright thumbnails.
 */
@Composable
fun StatusBarScrim(modifier: Modifier = Modifier) {
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    if (statusTop <= 0.dp) return
    val dark = isDarkTheme()
    val bg = MaterialTheme.colorScheme.background
    val brush = remember(dark, bg) {
        val topColor = if (dark) Color.Black.copy(alpha = 0.72f) else bg.copy(alpha = 0.85f)
        val midColor = if (dark) Color.Black.copy(alpha = 0.36f) else bg.copy(alpha = 0.42f)
        Brush.verticalGradient(
            0f to topColor,
            0.72f to midColor,
            1f to Color.Transparent,
        )
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(statusTop + 10.dp)
            .drawBehind { drawRect(brush) },
    )
}
