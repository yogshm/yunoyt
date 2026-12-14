package com.yuno.music

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yuno.PlayerState
import com.yuno.rememberArtworkPalette
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import com.yuno.MiniPlayerPull
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * BitChord / Apple Music-inspired compact floating mini player strictly for `MUSIC_AUDIO_ONLY` mode:
 * - Docked cleanly `6.dp` above the bottom navigation bar with `10.dp` horizontal margins;
 * - Subtle album-tinted frosted dark surface (`ArtworkPalette` 18% blend, zero Haze overdraw);
 * - Tap or swipe up -> expand full `MusicPlayerScreen`;
 * - Swipe left / right -> Next / Previous track;
 * - Swipe down -> dismiss & stop playback cleanly.
 */
@Composable
fun MusicMiniPlayer(
    state: PlayerState,
    onExpand: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    pull: MiniPlayerPull? = null,
    dockOpenFraction: () -> Float = { 0f },
) {
    val item = state.current ?: return
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    val coverUrl = remember(item.thumbnail) {
        YouTubeMusicApi.upgradeArtworkUrl(item.thumbnail, targetSize = 300).ifBlank { item.thumbnail.orEmpty() }
    }
    val artRequest = remember(coverUrl, context) {
        ImageRequest.Builder(context)
            .data(coverUrl)
            .size(300)
            .crossfade(160)
            .build()
    }

    val palette = rememberArtworkPalette(coverUrl.ifBlank { item.thumbnail }, item.thumbnail)
    val baseTint = remember { Color(0xEB1C1C1E) }
    val tintedSurface by animateColorAsState(
        targetValue = lerp(baseTint, palette.wash.copy(alpha = 0.94f), 0.18f),
        animationSpec = tween(550),
        label = "miniBg",
    )
    val accentColor by animateColorAsState(
        targetValue = palette.accent,
        animationSpec = tween(550),
        label = "miniAccent",
    )

    val offsetX = remember { Animatable(0f) }
    val offsetY = remember { Animatable(0f) }

    val latestExpand by rememberUpdatedState(onExpand)
    val latestDismiss by rememberUpdatedState(onDismiss)
    val latestPull by rememberUpdatedState(pull)
    val latestNext by rememberUpdatedState { state.skipToNextSong() }
    val latestPrev by rememberUpdatedState { state.skipToPreviousSong(fromSwipeGesture = true) }

    val progress = if (state.durationMs > 0L) {
        (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp)
            .height(60.dp)
            .graphicsLayer {
                translationX = offsetX.value
                translationY = offsetY.value
                val open = dockOpenFraction().coerceIn(0f, 1f)
                alpha = (1f - open * 1.35f).coerceIn(0f, 1f)
            }
            .shadow(14.dp, shape, ambientColor = Color.Black.copy(alpha = 0.45f), spotColor = Color.Black.copy(alpha = 0.55f))
            .clip(shape)
            .background(tintedSurface, shape)
            .border(0.6.dp, Color.White.copy(alpha = 0.12f), shape)
            .pointerInput(item.id) {
                val swipeThresholdPx = 68.dp.toPx()
                val upExpandPx = 46.dp.toPx()
                val downDismissPx = 56.dp.toPx()
                val touchSlop = viewConfiguration.touchSlop

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    var decidedAxis = 0 // 0 = undecided, 1 = horizontal, 2 = vertical
                    var totalX = 0f
                    var totalY = 0f
                    var pullingSheet = false
                    val velocityTracker = VelocityTracker()
                    velocityTracker.addPointerInputChange(down)

                    val completed = drag(down.id) { change ->
                        velocityTracker.addPointerInputChange(change)
                        val delta = change.positionChange()
                        totalX += delta.x
                        totalY += delta.y
                        if (decidedAxis == 0) {
                            if (abs(totalX) > touchSlop || abs(totalY) > touchSlop) {
                                decidedAxis = if (abs(totalX) >= abs(totalY)) 1 else 2
                                if (decidedAxis == 2 && totalY < 0f && latestPull != null) {
                                    pullingSheet = true
                                }
                            }
                        }
                        if (decidedAxis == 1) {
                            change.consume()
                            scope.launch { offsetX.snapTo(totalX * 0.45f) }
                        } else if (decidedAxis == 2) {
                            change.consume()
                            if (pullingSheet) {
                                latestPull?.drag(delta.y)
                            } else {
                                val clampedY = if (totalY < 0f) totalY * 0.35f else totalY * 0.55f
                                scope.launch { offsetY.snapTo(clampedY) }
                            }
                        }
                    }

                    if (decidedAxis == 0) {
                        return@awaitEachGesture
                    }

                    val vy = velocityTracker.calculateVelocity().y
                    if (pullingSheet) {
                        latestPull?.release(vy)
                    } else if (completed) {
                        when {
                            decidedAxis == 1 && totalX <= -swipeThresholdPx -> {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                latestNext()
                            }
                            decidedAxis == 1 && totalX >= swipeThresholdPx -> {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                latestPrev()
                            }
                            decidedAxis == 2 && (totalY <= -upExpandPx || vy < -850f) -> {
                                latestExpand()
                            }
                            decidedAxis == 2 && totalY >= downDismissPx -> {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                latestDismiss()
                            }
                        }
                    }

                    scope.launch {
                        offsetX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium))
                    }
                    scope.launch {
                        offsetY.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium))
                    }
                }
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onExpand,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = artRequest,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.08f)),
            )

            Spacer(Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    0f to Color.White,
                                    0.90f to Color.White,
                                    1f to Color.Transparent,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                ) {
                    Text(
                        text = item.title.ifBlank { "Loading..." },
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier
                            .fillMaxWidth()
                            .basicMarquee(
                                iterations = Int.MAX_VALUE,
                                initialDelayMillis = 2_000,
                                spacing = MarqueeSpacing(40.dp),
                            ),
                    )
                }
                Text(
                    text = item.channel.ifBlank { "YouTube Music" },
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.68f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.width(6.dp))

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .miniPressScale {
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        state.togglePlay()
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (state.isBuffering || state.loading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        color = Color.White,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .miniPressScale {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        state.skipToNextSong()
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Next",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        // Sleek 2.dp bottom progress hairline inset smoothly inside rounded bar
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .height(2.dp)
                .clip(RoundedCornerShape(1.dp))
                .background(Color.White.copy(alpha = 0.16f)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(progress)
                    .fillMaxHeight()
                    .background(if (progress > 0f) lerp(Color.White, accentColor, 0.25f) else Color.Transparent),
            )
        }
    }
}

private fun Modifier.miniPressScale(
    pressedScale: Float = 0.85f,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 500f),
        label = "miniBtnScale",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            onClick = onClick,
        )
}
