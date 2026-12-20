package com.yuno

import android.view.HapticFeedbackConstants
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView

/**
 * Shared 120Hz motion vocabulary for GYTube (pure Compose, zero extra animation libraries).
 */
object UiMotion {
    val FastOutSlowEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val FastOutSlowMotion = tween<Float>(durationMillis = 220, easing = FastOutSlowEasing)
    val TactileSpring = spring<Float>(dampingRatio = 0.78f, stiffness = 520f)

    const val TabFadeMs = 160
    const val RouteEnterMs = 220
    const val RouteExitMs = 180

    fun tabTransitionSpec(): ContentTransform =
        fadeIn(tween(TabFadeMs, easing = FastOutSlowEasing)) togetherWith
            fadeOut(tween(TabFadeMs, easing = FastOutSlowEasing))

    fun routeTransitionSpec(forward: Boolean = true): ContentTransform {
        val enterOffset: (Int) -> Int = { fullWidth -> if (forward) fullWidth / 12 else -fullWidth / 14 }
        val exitOffset: (Int) -> Int = { fullWidth -> if (forward) -fullWidth / 14 else fullWidth / 12 }
        return (slideInHorizontally(tween(RouteEnterMs, easing = FastOutSlowEasing), enterOffset) +
            fadeIn(tween(RouteEnterMs, easing = FastOutSlowEasing))) togetherWith
            (slideOutHorizontally(tween(RouteExitMs, easing = FastOutSlowEasing), exitOffset) +
                fadeOut(tween(RouteExitMs, easing = FastOutSlowEasing)))
    }
}

/**
 * Physical press-scale feedback executed strictly in draw phase (`graphicsLayer`), causing zero
 * layout invalidation during fast taps or list flings.
 */
fun Modifier.tactilePress(
    enabled: Boolean = true,
    scaleDown: Float = 0.97f,
    hapticOnPress: Boolean = false,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val reduced = rememberReducedMotion()
    val view = LocalView.current
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !reduced) scaleDown else 1f,
        animationSpec = UiMotion.TactileSpring,
        label = "tactilePressScale",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClick = {
                if (hapticOnPress) {
                    view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
                onClick()
            },
        )
}
