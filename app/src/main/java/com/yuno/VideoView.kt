package com.yuno

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.os.Build
import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.ModeComment
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlinx.coroutines.CoroutineScope
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import java.util.Locale
import com.yuno.icons.SfIcons

/**
 * The video with its overlay controls — shared by the portrait player and fullscreen.
 * A tap toggles the controls; they auto-hide while playing. Double-tap seek, the loading
 * spinner, the SponsorBlock Ask pill / skipped note and errors stay on the video.
 * [controlsAlpha] lets the morph hold them back until the video has landed.
 */
@Composable
fun VideoContent(
    state: PlayerState,
    fullscreen: Boolean,
    onCollapse: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
    controlsAlpha: () -> Float = { 1f },
    /** False while the player collapses: no controls, and a tap calls [onInactiveTap]. */
    interactive: Boolean = true,
    onInactiveTap: () -> Unit = {},
    /** Portrait: seam scrubber on the morphing stage (not a screen-fixed overlay). */
    portraitEdgeScrub: Boolean = false,
    /** False while the picture still lives in the mini slot. Taking the view earlier blanks that slot. */
    liveSurface: Boolean = true,
    /** Fullscreen zoom & pan state shared with [FullscreenPlayer]'s single-finger pan handler. */
    zoomState: FullscreenZoomState? = null,
    /** Ultra-brightness frame boost multiplier (`1f` normally, up to `1.35f` at 150% Ultra). */
    brightnessBoost: () -> Float = { 1f },
    /** Invoked when tapping while fullscreen Screen Lock is active. */
    onLockedTap: () -> Unit = {},
    /** Opens the fullscreen "More videos" drawer. */
    onOpenMoreVideos: (() -> Unit)? = null,
) {
    // Hidden until the video is tapped: opening the player (from the mini-player too) and
    // rotating in or out of fullscreen never pop the controls up.
    var controlsVisible by remember { mutableStateOf(false) }
    var drop by remember { mutableStateOf<DropKind?>(null) }
    BackHandler(enabled = drop != null) { drop = null }
    var touchedAt by remember { mutableLongStateOf(0L) }
    fun touched() { touchedAt = System.nanoTime() }
    LaunchedEffect(controlsVisible, state.isPlaying, touchedAt) {
        if (controlsVisible && state.isPlaying) {
            delay(Motion.ControlsHideMs)
            controlsVisible = false
        }
    }
    LaunchedEffect(state.ended, state.autoplayCountdown, interactive) {
        if (interactive && state.ended && state.autoplayCountdown == 0 && state.error == null) {
            controlsVisible = true
        }
    }
    LaunchedEffect(fullscreen, state.screenLocked, state.moreVideosOpen) {
        if (fullscreen && (state.screenLocked || state.moreVideosOpen)) {
            controlsVisible = false
            drop = null
            state.endHoldSpeed()
            state.endScrubDragging()
        }
    }
    val reduced = rememberReducedMotion()
    val visibleAlpha by animateFloatAsState(
        targetValue = if (controlsVisible) 1f else 0f,
        animationSpec = if (reduced) tween(0) else tween(160, easing = Motion.Emphasized),
        label = "controlsAlpha",
    )

    // Double-tap seek: a double tap on the left/right 40% starts a burst of -/+10 s; each
    // further tap on that side within SeekBurstWindowMs adds 10 s more (DoubleTapSeekRipple).
    var burstSide by remember { mutableIntStateOf(1) }
    var burstSeconds by remember { mutableIntStateOf(0) }
    var burstTaps by remember { mutableIntStateOf(0) }
    var burstActive by remember { mutableStateOf(false) }
    var burstTapOrigin by remember { mutableStateOf(Offset.Unspecified) }
    LaunchedEffect(burstTaps) {
        if (burstTaps == 0) return@LaunchedEffect
        delay(SeekBurstWindowMs)
        burstActive = false
    }
    // Each tap nudges the picture a few dp the way it seeks (scaled up so no edge shows).
    val nudge = remember { Animatable(0f) }
    LaunchedEffect(burstTaps) {
        if (burstTaps > 0 && !reduced) nudge.animateTo(0f, keyframes { durationMillis = 440; 1f at 130 })
    }
    val peekAlpha by animateFloatAsState(
        targetValue = if (burstActive) 1f else 0f,
        animationSpec = if (reduced) tween(0) else tween(200, easing = Motion.Emphasized),
        label = "seekPeek",
    )
    LaunchedEffect(interactive) {
        if (!interactive) {
            controlsVisible = false
            burstActive = false
            state.endScrubDragging()
            state.endHoldSpeed()
        }
    }
    val currentInteractive by androidx.compose.runtime.rememberUpdatedState(interactive)
    val currentInactiveTap by androidx.compose.runtime.rememberUpdatedState(onInactiveTap)
    var jumpTarget by remember { mutableStateOf<SponsorBlock.JumpTarget?>(null) }
    LaunchedEffect(jumpTarget) {
        if (jumpTarget != null) {
            delay(4_000)
            jumpTarget = null
        }
    }
    val currentHaptic by rememberUpdatedState(LocalHapticFeedback.current)
    fun toggleControls() { controlsVisible = !controlsVisible; touched() }
    fun seekStep(side: Int, tapOrigin: Offset = Offset.Unspecified) {
        if (state.live && !state.liveDvr) return
        currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        if (tapOrigin.isSpecified) burstTapOrigin = tapOrigin
        val moved = state.seekBy(side * SeekStep.ms)
        burstSeconds += ((abs(moved) + 500) / 1000).toInt()
        burstTaps++
        jumpTarget = if (side > 0) state.jumpAheadTarget() else null
    }
    val pip = LocalPictureInPicture.current
    val view = LocalView.current
    val currentView by rememberUpdatedState(view)
    val fullscreenControlsScrub = fullscreen && !portraitEdgeScrub
    val scrubbing = state.scrubDragging
    val scrubPreviewMs = state.scrubPreviewMs
    val activeZoom = if (fullscreen) (zoomState ?: rememberFullscreenZoomState(state)) else null
    SideEffect { activeZoom?.reducedMotion = reduced }
    var stage by remember { mutableStateOf(IntSize.Zero) }
    LaunchedEffect(activeZoom, fullscreen, state.current?.id, FullscreenZoom.fill) {
        activeZoom?.resetToDefault(FullscreenZoom.fill)
    }
    LaunchedEffect(activeZoom, stage, state.videoAspect) {
        activeZoom?.syncDimensions(stage, state.videoAspect)
    }
    LaunchedEffect(activeZoom, activeZoom?.pinching, activeZoom?.lastGestureAt) {
        val z = activeZoom ?: return@LaunchedEffect
        if (!z.pinching && z.hudVisible) {
            delay(1_000)
            z.hudVisible = false
        }
    }
    val currentZoomed by rememberUpdatedState(activeZoom?.isZoomedForPan == true)
    LaunchedEffect(state.current?.id) {
        state.current?.id?.let { ScrubStoryboards.preload(it) }
    }
    Box(
        modifier.background(Color.Black)
            .then(if (fullscreen) Modifier.clipToBounds() else Modifier)
            .onSizeChanged {
                stage = it
                activeZoom?.syncDimensions(it, state.videoAspect)
            }
            .onGloballyPositioned { if (pip?.active != true) pip?.videoBounds = it.boundsInWindow() }
            .then(if (!fullscreen || activeZoom == null) Modifier else Modifier.pointerInput(state, activeZoom) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    var event = awaitPointerEvent(PointerEventPass.Initial)
                    while (event.changes.count { it.pressed } < 2) {
                        if (event.changes.none { it.pressed }) return@awaitEachGesture
                        event = awaitPointerEvent(PointerEventPass.Initial)
                    }
                    if (state.holdSpeedActive || state.error != null || !currentInteractive || (fullscreen && state.screenLocked)) return@awaitEachGesture
                    val startScale = activeZoom.scale.value
                    val startMode = activeZoom.mode
                    var total = 1f
                    var panAccum = Offset.Zero
                    var started = false
                    var firstTwoFingerEvent = true
                    try {
                        do {
                            val zoomDelta = if (firstTwoFingerEvent) 1f else event.calculateZoom()
                            total *= zoomDelta
                            val currCentroid = event.calculateCentroid(useCurrent = true)
                            val prevCentroid = event.calculateCentroid(useCurrent = false)
                            if (!firstTwoFingerEvent && currCentroid.isSpecified && prevCentroid.isSpecified) {
                                panAccum += currCentroid - prevCentroid
                            }
                            if (!started && (
                                abs(1f - total) * event.calculateCentroidSize(useCurrent = false) > viewConfiguration.touchSlop ||
                                    panAccum.getDistance() > viewConfiguration.touchSlop
                                )
                            ) {
                                started = true
                                activeZoom.pinching = true
                                activeZoom.hudVisible = true
                                controlsVisible = false
                                burstActive = false
                            }
                            if (started) {
                                event.changes.forEach { it.consume() }
                                if (!firstTwoFingerEvent) {
                                    activeZoom.pinchStep(zoomDelta, currCentroid, prevCentroid)
                                }
                            }
                            firstTwoFingerEvent = false
                            event = awaitPointerEvent(PointerEventPass.Initial)
                        } while (event.changes.count { it.pressed } >= 2)
                        if (!started) return@awaitEachGesture
                        val snapped = activeZoom.finishPinch(startScale, startMode)
                        if (snapped) currentHaptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    } finally {
                        activeZoom.pinching = false
                    }
                    while (event.changes.any { it.pressed }) {
                        event.changes.forEach { it.consume() }
                        event = awaitPointerEvent(PointerEventPass.Initial)
                    }
                }
            })
            .pointerInput(state, portraitEdgeScrub) {
        val doubleTapMs = viewConfiguration.doubleTapTimeoutMillis
        val holdSpeedMs = Motion.HoldSpeedMs
        coroutineScope {
            // Side taps show/hide controls at once; a second tap on that side inside the double-tap window seeks.
            var seekWindow: Job? = null
            var pendingSide = 0
            var pendingAt = 0L
            awaitEachGesture {
                val down = awaitFirstDown()
                if (portraitEdgeScrub && down.position.y >= size.height - EdgeScrubTouchPadAbove.roundToPx()) {
                    return@awaitEachGesture
                }
                if (!currentInteractive) {
                    down.consume()
                    waitForUpOrCancellation()
                    currentInactiveTap()
                    return@awaitEachGesture
                }
                if (state.error != null) {
                    down.consume()
                    waitForUpOrCancellation()
                    return@awaitEachGesture
                }
                if (fullscreen && state.screenLocked) {
                    down.consume()
                    waitForUpOrCancellation()?.consume()
                    onLockedTap()
                    return@awaitEachGesture
                }
                // A vertical drag belongs to the stage's sheet scroll, the same
                // one the title uses. In fullscreen when zoomed past fill, any drag
                // belongs to single-finger pan. A finger inside the slop is still a tap,
                // and one that holds is still 2×.
                val slop = viewConfiguration.touchSlop
                var mode = 0
                val upOrHold = withTimeoutOrNull(holdSpeedMs) {
                    var latest = down
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull latest
                        if (change.pressed && mode == 0) {
                            val moved = change.position - down.position
                            if (moved.getDistance() >= slop) {
                                if (currentZoomed || kotlin.math.abs(moved.y) > kotlin.math.abs(moved.x)) {
                                    mode = 1
                                    return@withTimeoutOrNull change
                                } else {
                                    mode = 2
                                }
                            }
                        }
                        if (mode != 0) change.consume()
                        latest = change
                        if (!change.pressed) return@withTimeoutOrNull change
                    }
                    @Suppress("UNREACHABLE_CODE")
                    latest
                }
                if (mode == 1) return@awaitEachGesture
                if (mode == 2) {
                    waitForUpOrCancellation()
                    return@awaitEachGesture
                }
                down.consume()
                val up = upOrHold
                if (up == null) {
                    seekWindow?.cancel()
                    if (!state.scrubDragging && state.beginHoldSpeed()) {
                        currentView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
                        controlsVisible = false
                        burstActive = false
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            change.consume()
                            if (!change.pressed) break
                        }
                        state.endHoldSpeed()
                    } else {
                        waitForUpOrCancellation()?.consume()
                    }
                    return@awaitEachGesture
                }
                up.consume()
                val x = up.position.x / size.width
                val side = if (x < 0.4f) -1 else if (x > 0.6f) 1 else 0
                if (burstActive && side == burstSide) { seekStep(side, up.position); return@awaitEachGesture }
                burstActive = false
                // A lone tap waits out the double-tap timeout before the controls come up, so a second
                // tap on that side only seeks (Skipii pendingTap).
                val follows = seekWindow?.isActive == true && side != 0 && side == pendingSide && up.uptimeMillis - pendingAt < doubleTapMs
                seekWindow?.cancel()
                if (follows) {
                    controlsVisible = false
                    burstSide = side
                    burstSeconds = 0
                    burstActive = true
                    seekStep(side, up.position)
                } else {
                    pendingSide = side
                    pendingAt = up.uptimeMillis
                    seekWindow = launch { delay(doubleTapMs); toggleControls() }
                }
            }
        }
    }) {
        Box(
            Modifier
                // Letterbox/pillarbox inside the stage. As large as fits; bars appear past its limits.
                .fillMaxSize()
                .aspectFit(state.videoAspect),
        ) {
            // Zoomed, the picture (and its clip) grows past this box to cover the stage; the captions
            // and the burst line below stay on the unzoomed box. (Skipii VideoView)
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val s = activeZoom?.scale?.value ?: 1f
                        val o = activeZoom?.offset?.value ?: Offset.Zero
                        translationX = o.x
                        translationY = o.y
                        scaleX = s
                        scaleY = s
                    }
                    .clipToBounds(),
            ) {
                val boostEffectCache = remember {
                    object {
                        var lastBoost = 1f
                        var lastEffect: androidx.compose.ui.graphics.RenderEffect? = null
                    }
                }
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val n = nudge.value
                        translationX = burstSide * 5.dp.toPx() * n
                        scaleX = 1f + 0.03f * n
                        scaleY = 1f + 0.03f * n
                        val b = if (fullscreen) brightnessBoost().coerceIn(1f, 1.35f) else 1f
                        if (b > 1.005f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            if (kotlin.math.abs(b - boostEffectCache.lastBoost) > 0.002f || boostEffectCache.lastEffect == null) {
                                val lift = ((b - 1f) / 0.35f) * 4f
                                val cm = ColorMatrix(
                                    floatArrayOf(
                                        b, 0f, 0f, 0f, lift,
                                        0f, b, 0f, 0f, lift,
                                        0f, 0f, b, 0f, lift,
                                        0f, 0f, 0f, 1f, 0f,
                                    ),
                                )
                                boostEffectCache.lastBoost = b
                                boostEffectCache.lastEffect = android.graphics.RenderEffect
                                    .createColorFilterEffect(ColorMatrixColorFilter(cm))
                                    .asComposeRenderEffect()
                            }
                            renderEffect = boostEffectCache.lastEffect
                        } else {
                            renderEffect = null
                        }
                    },
                ) {
                    // Switching videos: nothing of the last one, and not the next one's poster.
                    // Black until its own frame is ready.
                    if (state.coverWithPoster) {
                        Thumbnail(
                            state.current?.thumbnail,
                            Modifier.fillMaxSize(),
                            radius = 0,
                        )
                    } else if (state.blankUntilFrame) {
                        Box(Modifier.fillMaxSize().background(Color.Black))
                    } else if (state.hidesStaleVideo || HeldFrame.image == null) {
                        // The captured frame sits under the live view. The poster is a
                        // different picture and flashed through whenever the view moved.
                        Thumbnail(
                            state.current?.thumbnail,
                            Modifier.fillMaxSize().graphicsLayer { alpha = if (scrubbing) 0f else 1f },
                            radius = 0,
                        )
                    } else {
                        HeldFrameImage(Modifier.fillMaxSize().graphicsLayer { alpha = if (scrubbing) 0f else 1f })
                    }
                    if (liveSurface) {
                        LocalVideoSurface.current(
                            if (fullscreen) VideoSurfaceSlot.FULLSCREEN else VideoSurfaceSlot.PORTRAIT,
                            Modifier.fillMaxSize().hideStaleVideo(state),
                        )
                    }
                    if (scrubbing && scrubPreviewMs != null) {
                        ScrubVideoPreview(
                            state.current?.id,
                            scrubPreviewMs,
                            Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            if (state.error == null) {
                val captionLift by animateDpAsState(
                    when {
                        controlsVisible && interactive -> if (fullscreen) 72.dp else 56.dp
                        state.askSegment != null -> 50.dp
                        else -> if (fullscreen) 22.dp else 12.dp
                    },
                    if (reduced) tween(0) else spring(dampingRatio = 0.9f, stiffness = 380f),
                    label = "captionLift",
                )
                CaptionLayer(state, bottom = captionLift, alpha = { if (scrubbing) 0f else 1f })
            }
            // Where the burst has got to, while the controls (and their scrubber) are hidden.
            Canvas(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(3.dp).graphicsLayer { alpha = peekAlpha }) {
                drawRect(Color.White.copy(alpha = 0.28f))
                val played = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
                drawRect(Color.White, size = Size(size.width * played, size.height))
            }
        }
        if (!scrubbing) {
            DoubleTapSeekRipple(
                side = burstSide,
                seconds = burstSeconds,
                taps = burstTaps,
                active = burstActive,
                fullscreen = fullscreen,
                tapOrigin = burstTapOrigin,
            )
        }
        if (!scrubbing) {
            jumpTarget?.let { target ->
                JumpAheadPill(
                    target = target,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 14.dp, bottom = if (controlsVisible || fullscreen) 72.dp else 28.dp),
                ) {
                    touched()
                    state.jumpAhead(target)
                    jumpTarget = null
                    burstActive = false
                }
            }
        }
        if (state.holdSpeedActive) {
            HoldSpeedPill(Modifier.align(Alignment.TopCenter).padding(top = 12.dp).graphicsLayer { alpha = controlsAlpha() })
        }
        if (PlaybackStats.enabled && state.error == null) {
            StatsForNerdsOverlay(
                state = state,
                fullscreen = fullscreen,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(
                        start = if (fullscreen) 18.dp else 10.dp,
                        top = if (fullscreen) 54.dp else 10.dp,
                    ),
            )
        }

        val error = state.error
        if (error != null) {
            ErrorPanel(error, state, onCollapse = onCollapse)
            return@Box
        }

        val enabled = controlsVisible && interactive && !(fullscreen && state.screenLocked)
        // With the controls hidden, loading still shows: a small spinner in the middle.
        if (!scrubbing && !controlsVisible && !state.openingFromPage && (state.isBuffering || state.hidesStaleVideo || state.blankUntilFrame || (state.loading && state.details == null))) {
            CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.align(Alignment.Center).size(36.dp))
        }
        // Waiting out a bot check (BotCheck): the spinner says why this is taking a while.
        val botWait by animateFloatAsState(
            if (!controlsVisible && BotCheck.waiting != null && BotCheck.waiting == state.current?.id) 1f else 0f,
            label = "botWait",
        )
        if (botWait > 0f) {
            Text(
                "YouTube is checking this connection. Trying again…",
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                style = LocalTextStyle.current.copy(shadow = Shadow(Color.Black.copy(alpha = 0.6f), blurRadius = 8f)),
                modifier = Modifier.align(Alignment.Center).padding(top = 76.dp, start = 32.dp, end = 32.dp).graphicsLayer { alpha = botWait },
            )
        }
        if (!scrubbing && !(fullscreen && (state.screenLocked || state.moreVideosOpen))) {
            SkippedNote(state, Modifier.align(Alignment.TopCenter).padding(top = 12.dp).graphicsLayer { alpha = controlsAlpha() })
        }
        // The Ask pill stays reachable while the controls are hidden.
        if (!scrubbing && !controlsVisible && !(fullscreen && (state.screenLocked || state.moreVideosOpen))) {
            state.askSegment?.let { segment ->
                SkipSegmentPill(segment, enabled = true, modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, top = 12.dp, bottom = 40.dp)) {
                    touched(); state.skipSegment(segment)
                }
            }
        }
        if (!scrubbing && !(fullscreen && state.screenLocked) && state.abLoopStartMs != null) {
            AbLoopBadgePill(
                startMs = state.abLoopStartMs!!,
                endMs = state.abLoopEndMs,
                onClear = { state.clearAbLoop() },
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(
                        start = 12.dp,
                        top = if (fullscreen && controlsVisible) 58.dp else 12.dp,
                    )
                    .zIndex(12f),
            )
        }
        val chromeAlpha = if (scrubbing || (fullscreen && (state.screenLocked || state.moreVideosOpen))) 0f else visibleAlpha * controlsAlpha()
        VideoControlsOverlay.dimAlpha = chromeAlpha
        DisposableEffect(Unit) { onDispose { VideoControlsOverlay.dimAlpha = 0f } }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = chromeAlpha }) {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.45f),
                        0.24f to Color.Transparent,
                        0.74f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.56f),
                    ),
                ),
            )
            // Skipii's on-video controls: tonal tiles, seek step from Settings, cards in fullscreen.
            val tool = if (fullscreen) 40.dp else 36.dp
            val inset = if (fullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout).padding(horizontal = 12.dp, vertical = 8.dp) else Modifier
            val dropAnchors = remember { arrayOfNulls<LayoutCoordinates>(4) }
            var dropAnchor by remember { mutableStateOf(Rect.Zero) }
            var dropRoom by remember { mutableFloatStateOf(0f) }
            fun toggleDrop(kind: DropKind, slot: Int): Boolean {
                val box = dropAnchors[0]
                val pill = dropAnchors[slot]
                if (!fullscreen || box == null || pill == null || !box.isAttached || !pill.isAttached) return false
                dropAnchor = box.localBoundingBoxOf(pill, clipBounds = false)
                dropRoom = box.size.height.toFloat()
                drop = if (drop == kind) null else kind
                return true
            }
            Box(Modifier.fillMaxSize().then(inset).onGloballyPositioned { dropAnchors[0] = it }) {
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth().padding(if (fullscreen) 10.dp else 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(if (fullscreen) 8.dp else 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (fullscreen) {
                        Text(
                            state.current?.title.orEmpty(),
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .pressable(enabled = enabled) {
                                    touched()
                                    state.sheet = PlayerSheet.Description
                                }
                                .padding(horizontal = 4.dp, vertical = 2.dp),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .then(if (fullscreen) Modifier else Modifier.weight(1f))
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(if (fullscreen) 8.dp else 6.dp, Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                    AutoplayOverlayToggle(
                        checked = AutoplayEnabled.on,
                        enabled = enabled,
                        onToggle = { touched(); state.toggleAutoplay() },
                    )
                    val stickySpeed = PlaybackSpeed.remember && !PlaybackSpeed.isNormal(state.speed)
                    OverlayPill(
                        PlaybackSpeed.label(state.speed) + "×", stringResource(R.string.video_playback_speed), enabled, tool, filled = stickySpeed,
                        modifier = Modifier.onGloballyPositioned { dropAnchors[2] = it },
                    ) {
                        touched()
                        if (!toggleDrop(DropKind.Speed, 2)) state.sheet = PlayerSheet.Speed
                    }
                    if (state.captions.tracks.isNotEmpty()) {
                        OverlayTile(
                            stringResource(R.string.video_captions), enabled, tool, filled = state.captions.on,
                            modifier = Modifier.onGloballyPositioned { dropAnchors[3] = it },
                            onClick = {
                                touched()
                                state.captions.turn(true)
                                if (!toggleDrop(DropKind.Captions, 3)) state.sheet = PlayerSheet.Captions
                            },
                        ) { ink -> Icon(Icons.Rounded.ClosedCaption, null, tint = ink, modifier = Modifier.size(tool * 0.52f)) }
                    }
                    (state.decodedHeight?.let { "${it}p" } ?: state.details?.quality)?.let { quality ->
                        OverlayPill(
                            if (QualityPreference.height == null) stringResource(R.string.video_quality_auto) + " · $quality" else quality, stringResource(R.string.video_quality), enabled, tool,
                            modifier = Modifier.onGloballyPositioned { dropAnchors[1] = it },
                        ) {
                            touched()
                            if (!toggleDrop(DropKind.Quality, 1)) state.sheet = PlayerSheet.Quality
                        }
                    }
                    if (pip?.supported == true && state.playbackMode == PlaybackMode.VIDEO) {
                        OverlayTile(stringResource(R.string.video_pip), enabled, tool, onClick = {
                            controlsVisible = false
                            if (!pip.enter(state.videoWidth, state.videoHeight, state.videoAspect)) {
                                state.actionMessage = str(R.string.video_pip_off)
                            }
                        }) { ink -> Icon(Icons.Rounded.PictureInPictureAlt, null, tint = ink, modifier = Modifier.size(tool * 0.5f)) }
                    }
                    OverlayTile(
                        if (state.muted) "Unmute" else "Mute",
                        enabled,
                        tool,
                        filled = state.muted,
                        onClick = { touched(); state.toggleMute() },
                    ) { ink ->
                        Icon(
                            if (state.muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                            null,
                            tint = ink,
                            modifier = Modifier.size(tool * 0.52f),
                        )
                    }
                    OverlayTile(
                        "Player settings",
                        enabled,
                        tool,
                        filled = SleepTimer.active || StableVolume.on,
                        onClick = { touched(); state.sheet = PlayerSheet.Settings },
                    ) { ink -> Icon(Icons.Rounded.Settings, null, tint = ink, modifier = Modifier.size(tool * 0.5f)) }
                    }
                }
                val seek = if (fullscreen) 60.dp else 51.dp
                val canSeek = enabled && (!state.live || state.liveDvr)
                Row(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalArrangement = Arrangement.spacedBy(if (fullscreen) 32.dp else 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OverlaySeek(-1, canSeek, seek) { touched(); state.seekBy(-SeekStep.ms) }
                    OverlayPlay(
                        playing = state.isPlaying,
                        ended = state.ended,
                        buffering = state.isBuffering || (state.loading && state.details == null),
                        size = if (fullscreen) 78.dp else 66.dp,
                        enabled = enabled,
                    ) { touched(); state.togglePlay() }
                    OverlaySeek(1, canSeek, seek) { touched(); state.seekBy(SeekStep.ms) }
                }
                Column(
                    Modifier.align(Alignment.BottomStart).fillMaxWidth()
                        .padding(
                            start = 14.dp,
                            end = 8.dp,
                            bottom = EdgeScrubTimeRowBottomPad + if (fullscreenControlsScrub) FullscreenControlsLift else 0.dp,
                        ),
                ) {
                    val shownMs = state.scrubPreviewMs ?: state.positionMs
                    val lockedLive = state.live && !state.liveDvr
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            if (lockedLive) {
                                LiveChip(atEdge = true, enabled = false, onClick = {})
                            } else {
                                Text(formatDuration(shownMs), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                Text(
                                    " / " + formatDuration(state.durationMs),
                                    color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                                )
                                if (state.live) {
                                    Spacer(Modifier.width(10.dp))
                                    LiveChip(state.durationMs - state.positionMs <= 20_000) { touched(); state.jumpToLiveEdge() }
                                }
                            }
                            state.chapterAt(shownMs)?.let { chapterName ->
                                Text(
                                    " · $chapterName ›",
                                    color = Color.White.copy(alpha = 0.86f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .pressable(enabled = enabled) {
                                            touched()
                                            state.sheet = PlayerSheet.Chapters
                                        }
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                )
                            }
                        }
                        state.askSegment?.let { segment ->
                            SkipSegmentPill(segment, enabled = true) { touched(); state.skipSegment(segment) }
                        }
                        if (state.hasNext || (!state.live && state.upNextVideo != null)) {
                            OverlayTile(stringResource(R.string.video_next), enabled, 34.dp, onClick = { touched(); state.playNextUp() }) { ink ->
                                Icon(Icons.Rounded.SkipNext, null, tint = ink, modifier = Modifier.size(20.dp))
                            }
                        }
                        OverlayTile(
                            stringResource(if (fullscreen) R.string.video_exit_fullscreen else R.string.video_fullscreen),
                            enabled,
                            if (fullscreen) 36.dp else 38.dp,
                            tile = Color.Black.copy(alpha = 0.48f),
                            onClick = onToggleFullscreen,
                        ) { _ ->
                            Icon(
                                if (fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
                if (fullscreen) {
                    FullscreenBottomBar(
                        state = state,
                        enabled = enabled,
                        previewItem = state.upNextVideo ?: state.relatedVideos.firstOrNull { it.id != state.current?.id },
                        onTouched = ::touched,
                        onLock = {
                            state.screenLocked = true
                            controlsVisible = false
                        },
                        onOpenMoreVideos = {
                            touched()
                            controlsVisible = false
                            onOpenMoreVideos?.invoke()
                        },
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 2.dp),
                    )
                }
                if (fullscreen) {
                    QualityDrop(state, drop == DropKind.Quality, dropAnchor, dropRoom, onClose = { drop = null })
                    SpeedDrop(state, drop == DropKind.Speed, dropAnchor, dropRoom, onClose = { drop = null })
                    CaptionsDrop(state, drop == DropKind.Captions, dropAnchor, dropRoom, onClose = { drop = null })
                }
            }
        }
        // Portrait keeps the thin edge bar when controls are hidden; fullscreen hides the scrubber until controls (or a drag) show.
        if (state.error == null && !(fullscreen && (state.screenLocked || state.moreVideosOpen)) && (!fullscreenControlsScrub || controlsVisible || scrubbing)) {
            val scrubActive = controlsVisible && interactive
            val morphFade = controlsAlpha()
            val scrubFade = if (scrubbing) 1f else morphFade
            val segments = if (SponsorBlock.enabled) state.segments.filter { it.action != SponsorBlock.Action.Off } else emptyList()
            val chapters = state.resolvedChapters()
            val scrubModifier = when {
                portraitEdgeScrub -> Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    // Fixed on the stage/page seam; the morph layer moves it with the video.
                    .offset(y = EdgeScrubTouchPadBelow)
                    .height(EdgeScrubTouchHeight)
                    .graphicsLayer { alpha = scrubFade }
                fullscreenControlsScrub -> Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fullscreenControlsHorizontalInsets()
                    .padding(bottom = FullscreenScrubBottomPad + FullscreenControlsLift)
                    .height(FullscreenScrubTouchHeight)
                    .graphicsLayer { alpha = scrubFade }
                else -> Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(EdgeScrubTouchPadAbove * 2)
                    .graphicsLayer { alpha = scrubFade }
            }
            val lockedLive = state.live && !state.liveDvr
            Scrubber(
                segments = if (lockedLive) emptyList() else segments,
                chapters = if (lockedLive) emptyList() else chapters,
                heatmap = if (lockedLive) emptyList() else state.heatmapMarkers,
                abLoopStartMs = state.abLoopStartMs,
                abLoopEndMs = state.abLoopEndMs,
                positionMs = if (lockedLive) 1L else state.positionMs,
                bufferedMs = if (lockedLive) 1L else state.bufferedMs,
                durationMs = if (lockedLive) 1L else state.durationMs,
                enabled = interactive && !lockedLive,
                active = scrubActive,
                relativeDrag = true,
                edgeToEdge = portraitEdgeScrub,
                tapToSeek = false,
                edgeTouchPadAbove = EdgeScrubTouchPadAbove,
                trackHeight = if (fullscreenControlsScrub) FullscreenScrubTrackHeight else 4.dp,
                touchHeight = when {
                    portraitEdgeScrub -> EdgeScrubTouchHeight
                    fullscreenControlsScrub -> FullscreenScrubTouchHeight
                    else -> EdgeScrubTouchPadAbove * 2
                },
                knob = if (fullscreenControlsScrub) FullscreenScrubKnob else 7.dp,
                knobDragging = if (fullscreenControlsScrub) FullscreenScrubKnobDragging else 9.dp,
                onPreview = { ms, frac, filmstrip ->
                    state.scrubPreviewMs = ms
                    state.scrubFraction = frac
                    state.scrubFilmstripOpen = filmstrip
                    touched()
                },
                onSeek = { state.endScrubDragging(it); touched() },
                onDraggingChanged = { dragging ->
                    if (dragging) state.beginScrubDragging()
                    else state.endScrubDragging()
                },
                modifier = scrubModifier.zIndex(10f),
            )
        }
        if (scrubbing && scrubPreviewMs != null) {
            ScrubPreviewOverlay(
                state = state,
                previewMs = scrubPreviewMs,
                fraction = state.scrubFraction,
                filmstripOpen = state.scrubFilmstripOpen,
                fullscreen = fullscreen,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .then(
                        if (fullscreenControlsScrub) Modifier.fullscreenControlsHorizontalInsets() else Modifier,
                    )
                    .padding(
                        bottom = if (fullscreenControlsScrub) {
                            FullscreenTimeRowBottomFromEdge + 6.dp
                        } else {
                            EdgeScrubTimeRowBottomPad + 4.dp
                        },
                    )
                    .zIndex(11f),
            )
        }
        state.autoplayStatusBanner?.let { banner ->
            AutoplayBannerPill(
                text = banner,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = if (fullscreen) 58.dp else 14.dp)
                    .zIndex(12f),
            )
        }
        val upNext = state.upNextVideo
        if (interactive && state.error == null && state.ended && state.autoplayCountdown > 0 && upNext != null) {
            UpNextCountdownOverlay(
                upNext = upNext,
                secondsRemaining = state.autoplayCountdown,
                fullscreen = fullscreen,
                onPlayNow = { state.playAutoplayNow() },
                onCancel = { state.cancelAutoplayCountdown(rememberDismissal = true) },
                onToggleAutoplay = { state.toggleAutoplay() },
                modifier = Modifier.fillMaxSize().zIndex(13f),
            )
        }
    }
}


/**
 * Hides the picture while the shared surface still holds an old frame
 * after video is turned back on ([PlayerState.hidesStaleVideo]); the thumbnail underneath shows
 * instead, and the fresh frame fades in.
 */
@Composable
fun Modifier.hideStaleVideo(state: PlayerState): Modifier {
    val hide = state.hidesStaleVideo || state.blankUntilFrame || state.coverWithPoster
    val alpha by animateFloatAsState(
        targetValue = if (hide) 0f else 1f,
        animationSpec = if (hide || rememberReducedMotion()) tween(0) else tween(220, easing = Motion.Emphasized),
        label = "freshVideo",
    )
    return graphicsLayer { this.alpha = alpha }
}

/**
 * Lays the content out at [aspect], centred: as large as fits inside the incoming box, or
 * with [cover] as small as covers it (the overflow is for the caller to clip).
 */
fun Modifier.aspectFit(aspect: Float, cover: Boolean = false) = layout { measurable, constraints ->
    val boxW = constraints.maxWidth.toFloat()
    val boxH = if (constraints.hasBoundedHeight) constraints.maxHeight.toFloat() else boxW / aspect
    // Height decides when the box is wider than the content (fit) or narrower (cover).
    val byHeight = (boxW / boxH > aspect) != cover
    val w = (if (byHeight) boxH * aspect else boxW).roundToInt()
    val h = (if (byHeight) boxH else boxW / aspect).roundToInt()
    val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
    layout(boxW.roundToInt(), boxH.roundToInt()) {
        placeable.place(((boxW - w) / 2f).roundToInt(), ((boxH - h) / 2f).roundToInt())
    }
}

/**
 * Fullscreen (landscape, or upright for a vertical video). Swipe down (or Back, or the exit button) returns to portrait.
 * System bars are hidden by the caller while this is shown.
 */
@Composable
fun FullscreenPlayer(state: PlayerState, onExit: () -> Unit) {
    val reduced = rememberReducedMotion()
    val haptic = LocalHapticFeedback.current
    val videoMenu = LocalVideoMenu.current
    var drag by remember { mutableStateOf(0f) }
    var lockPillVisible by remember { mutableStateOf(false) }
    var lockPillTapToken by remember { mutableIntStateOf(0) }
    var lastLockedBackAt by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.screenLocked) {
        if (state.screenLocked) {
            state.moreVideosOpen = false
            lockPillVisible = true
            lockPillTapToken++
        } else {
            lockPillVisible = false
        }
    }
    LaunchedEffect(state.screenLocked, lockPillVisible, lockPillTapToken) {
        if (state.screenLocked && lockPillVisible) {
            delay(3_000L)
            lockPillVisible = false
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            state.screenLocked = false
            state.moreVideosOpen = false
        }
    }
    // Up/down on the left = brightness, on the right = volume; the middle swipes down to exit.
    // When zoomed past fillScale, single-finger drags pan the zoomed video instead.
    val sidePanelSheet = state.sheet?.takeIf {
        it == PlayerSheet.Comments || it == PlayerSheet.Chapters ||
            it == PlayerSheet.Description || it == PlayerSheet.Queue
    }
    BackHandler(enabled = state.screenLocked || state.moreVideosOpen || sidePanelSheet != null) {
        if (sidePanelSheet != null) {
            state.sheet = null
        } else if (state.moreVideosOpen) {
            state.moreVideosOpen = false
        } else if (state.screenLocked) {
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastLockedBackAt <= 2_000L) {
                state.screenLocked = false
                onExit()
            } else {
                lastLockedBackAt = now
                lockPillVisible = true
                lockPillTapToken++
            }
        }
    }
    val sliders = rememberFullscreenSliders(
        playerProvider = { state.controller },
        isMuted = { state.muted },
    )
    val fullscreenView = androidx.compose.ui.platform.LocalView.current
    val pipController = LocalPictureInPicture.current
    DisposableEffect(sliders, state, pipController, fullscreenView) {
        val prev = FullscreenVolumeKeys.handler
        val handler: (Int, Boolean) -> Boolean = { direction, isDown ->
            val active = state.current != null && pipController?.active != true
            if (!active) {
                false
            } else if (!isDown) {
                true
            } else {
                sliders.stepVolumeByKey(direction) {
                    fullscreenView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
        }
        FullscreenVolumeKeys.handler = handler
        onDispose {
            if (FullscreenVolumeKeys.handler === handler) {
                FullscreenVolumeKeys.handler = prev
            }
        }
    }
    val zoomState = rememberFullscreenZoomState(state)
    val screenW = LocalConfiguration.current.screenWidthDp.dp
    val targetPanelW = maxOf(340.dp, screenW * 0.42f).coerceAtMost(420.dp)
    val sidePanelOpen = sidePanelSheet != null && !state.screenLocked
    var lastPanelSheet by remember { mutableStateOf<PlayerSheet?>(null) }
    if (sidePanelSheet != null) lastPanelSheet = sidePanelSheet
    val sidePanelW by animateDpAsState(
        targetValue = if (sidePanelOpen) targetPanelW else 0.dp,
        animationSpec = if (reduced) tween(0) else tween(220, easing = Motion.Emphasized),
        label = "sidePanelW",
    )
    val sidePanelModalBlock = sidePanelOpen
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxHeight()) {
                VideoContent(
                    state = state,
                    fullscreen = true,
                    onCollapse = onExit,
                    onToggleFullscreen = onExit,
                    zoomState = zoomState,
                    brightnessBoost = { sliders.videoBrightnessBoost },
                    onLockedTap = {
                        lockPillVisible = true
                        lockPillTapToken++
                    },
                    onOpenMoreVideos = {
                        if (!state.screenLocked) state.moreVideosOpen = true
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .fullscreenGestures(
                            sliders = sliders,
                            isLocked = { state.screenLocked || state.moreVideosOpen || sidePanelModalBlock || state.holdSpeedActive },
                            isZoomed = { zoomState.isZoomedForPan },
                            isPinching = { zoomState.pinching },
                            onPan = { zoomState.panBy(it) },
                            onSwipeUpBottom = {
                                if (!state.screenLocked && !sidePanelModalBlock) state.moreVideosOpen = true
                            },
                            onPull = { drag = it },
                            onSwipeDown = {
                                if (!state.screenLocked && !state.moreVideosOpen && !sidePanelModalBlock) onExit()
                            },
                            onBoundaryHaptic = {
                                fullscreenView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            },
                        )
                        .then(
                            // A layer around the picture for the whole time it's fullscreen
                            // stops the video using the screen's own plane, so it stutters.
                            if (reduced || drag == 0f) Modifier
                            else Modifier.graphicsLayer { translationY = drag * 0.35f },
                        ),
                )
                if (!state.screenLocked && !state.moreVideosOpen) {
                    ZoomHudPill(zoomState, reduced, Modifier.align(Alignment.TopCenter))
                    BrightnessVolumeHud(sliders = sliders, valueProvider = { sliders.level })
                }
                if (state.screenLocked && lockPillVisible) {
                    ScreenLockedPill(
                        onUnlock = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            state.screenLocked = false
                            lockPillVisible = false
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 26.dp)
                            .zIndex(20f),
                    )
                }
            }
            if (sidePanelW > 1.dp && lastPanelSheet != null) {
                FullscreenRightSidePanel(
                    state = state,
                    sheet = lastPanelSheet!!,
                    onDismiss = { state.sheet = null },
                    modifier = Modifier.width(sidePanelW).fillMaxHeight(),
                )
            }
        }
        if (state.moreVideosOpen && !state.screenLocked) {
            FullscreenMoreVideosOverlay(
                state = state,
                onDismiss = { state.moreVideosOpen = false },
                onPlayVideo = { picked ->
                    state.moreVideosOpen = false
                    state.open(picked, expand = false)
                },
                onVideoMenu = videoMenu,
            )
        }
    }
}

/**
 * Continuous YouTube-style fullscreen zoom & pan state:
 * Original (`1.0x`), magnetic `Zoomed to fill` (`fillScale`), and free zoom up to `8.0x`
 * with strictly clamped panning.
 */
@Stable
class FullscreenZoomState(private val scope: CoroutineScope) {
    enum class Mode { Original, Fill, Free }

    val scale = Animatable(1f, visibilityThreshold = 0.0005f)
    val offset = Animatable(Offset.Zero, Offset.VectorConverter)
    var pinching by mutableStateOf(false)
    var mode by mutableStateOf(if (FullscreenZoom.fill) Mode.Fill else Mode.Original)
    var stageSize by mutableStateOf(IntSize.Zero)
        private set
    var videoAspect by mutableFloatStateOf(16f / 9f)
        private set
    var hudVisible by mutableStateOf(false)
    var lastGestureAt by mutableLongStateOf(0L)
        private set
    var reducedMotion by mutableStateOf(false)

    private var animJob: Job? = null

    val rawFillScale: Float
        get() = fillScale(stageSize.width.toFloat(), stageSize.height.toFloat(), videoAspect)
    val hasFill: Boolean
        get() = rawFillScale > 1.01f
    val effectiveFillScale: Float
        get() = if (hasFill) rawFillScale else 1f
    val isZoomedForPan: Boolean
        get() = scale.value > effectiveFillScale + 0.02f

    fun maxPanFor(currentScale: Float): Offset {
        val sw = stageSize.width.toFloat()
        val sh = stageSize.height.toFloat()
        val aspect = videoAspect
        if (sw <= 0f || sh <= 0f || aspect <= 0f || currentScale <= 1.01f) return Offset.Zero
        val stageAspect = sw / sh
        val fitW = if (stageAspect > aspect) sh * aspect else sw
        val fitH = if (stageAspect > aspect) sh else sw / aspect
        return Offset(
            ((fitW * currentScale - sw) / 2f).coerceAtLeast(0f),
            ((fitH * currentScale - sh) / 2f).coerceAtLeast(0f),
        )
    }

    fun clampOffset(candidate: Offset, currentScale: Float): Offset {
        val max = maxPanFor(currentScale)
        return Offset(
            candidate.x.coerceIn(-max.x, max.x),
            candidate.y.coerceIn(-max.y, max.y),
        )
    }

    fun resetToDefault(defaultFill: Boolean) {
        animJob?.cancel()
        pinching = false
        hudVisible = false
        mode = if (defaultFill) Mode.Fill else Mode.Original
        val targetScale = if (defaultFill && hasFill) rawFillScale else 1f
        scope.launch {
            scale.snapTo(targetScale)
            offset.snapTo(Offset.Zero)
        }
    }

    fun syncDimensions(newStage: IntSize, newAspect: Float) {
        if (newStage == stageSize && newAspect == videoAspect) return
        stageSize = newStage
        videoAspect = newAspect
        if (pinching) return
        when (mode) {
            Mode.Original -> scope.launch {
                if (scale.value != 1f) scale.snapTo(1f)
                if (offset.value != Offset.Zero) offset.snapTo(Offset.Zero)
            }
            Mode.Fill -> scope.launch {
                val target = effectiveFillScale
                if (scale.value != target) scale.snapTo(target)
                if (offset.value != Offset.Zero) offset.snapTo(Offset.Zero)
            }
            Mode.Free -> {
                val clamped = clampOffset(offset.value, scale.value)
                if (clamped != offset.value) {
                    scope.launch { offset.snapTo(clamped) }
                }
            }
        }
    }

    fun panBy(delta: Offset) {
        if (pinching || scale.value <= 1.01f) return
        animJob?.cancel()
        val clamped = clampOffset(offset.value + delta, scale.value)
        scope.launch { offset.snapTo(clamped) }
    }

    fun pinchStep(zoomDelta: Float, currCentroid: Offset, prevCentroid: Offset) {
        animJob?.cancel()
        val currentScale = scale.value
        val nextScale = (currentScale * zoomDelta).coerceIn(1f, MaxZoomScale)
        val stageCenter = Offset(stageSize.width / 2f, stageSize.height / 2f)
        val rawOffset = if (currCentroid.isSpecified && prevCentroid.isSpecified) {
            val relCurr = currCentroid - stageCenter
            val relPrev = prevCentroid - stageCenter
            val effectiveZoom = if (currentScale > 0f) nextScale / currentScale else 1f
            relCurr - (relPrev - offset.value) * effectiveZoom
        } else {
            offset.value
        }
        val clamped = clampOffset(rawOffset, nextScale)
        hudVisible = true
        lastGestureAt = System.nanoTime()
        scope.launch {
            scale.snapTo(nextScale)
            offset.snapTo(clamped)
        }
    }

    /** Snaps to Original / Fill / Free on pinch release; returns true when a magnetic snap occurred. */
    fun finishPinch(startScale: Float, startMode: Mode): Boolean {
        val released = scale.value
        val fill = effectiveFillScale
        val targetMode = if (!hasFill) {
            if (released <= 1.06f) Mode.Original else Mode.Free
        } else {
            when {
                released <= 1.05f -> Mode.Original
                startScale <= 1.02f && released <= fill + FillSnapUpper -> Mode.Fill
                abs(startScale - fill) <= 0.03f && released < fill - 0.04f -> Mode.Original
                abs(startScale - fill) <= 0.03f && released <= fill + FillSnapUpper -> Mode.Fill
                startScale > fill + 0.03f && released in (fill - FillSnapLower)..(fill + FillSnapUpper) -> Mode.Fill
                startScale > fill + 0.03f && released < fill - FillSnapLower -> Mode.Original
                else -> Mode.Free
            }
        }
        mode = targetMode
        val targetScale = when (targetMode) {
            Mode.Original -> 1f
            Mode.Fill -> fill
            Mode.Free -> released.coerceIn(if (hasFill) fill else 1.01f, MaxZoomScale)
        }
        val targetOffset = when (targetMode) {
            Mode.Original, Mode.Fill -> Offset.Zero
            Mode.Free -> clampOffset(offset.value, targetScale)
        }
        lastGestureAt = System.nanoTime()
        hudVisible = true
        animJob?.cancel()
        animJob = scope.launch {
            if (reducedMotion) {
                scale.snapTo(targetScale)
                offset.snapTo(targetOffset)
            } else {
                val scaleSpec = spring<Float>(dampingRatio = 0.8f, stiffness = 450f, visibilityThreshold = 0.0005f)
                val offsetSpec = spring<Offset>(dampingRatio = 0.8f, stiffness = 450f)
                coroutineScope {
                    launch { scale.animateTo(targetScale, scaleSpec) }
                    launch { offset.animateTo(targetOffset, offsetSpec) }
                }
            }
        }
        return targetMode != Mode.Free && (targetMode != startMode || abs(released - targetScale) > 0.02f)
    }
}

@Composable
fun rememberFullscreenZoomState(state: PlayerState): FullscreenZoomState {
    val scope = rememberCoroutineScope()
    return remember(state, scope) { FullscreenZoomState(scope) }
}

@Composable
private fun ZoomHudPill(zoomState: FullscreenZoomState, reduced: Boolean, modifier: Modifier = Modifier) {
    val alpha by animateFloatAsState(
        targetValue = if (zoomState.hudVisible) 1f else 0f,
        animationSpec = if (reduced) tween(0) else tween(if (zoomState.hudVisible) 120 else 260, easing = Motion.Emphasized),
        label = "zoomHudAlpha",
    )
    if (alpha <= 0f) return
    val label = if (zoomState.pinching) {
        val s = zoomState.scale.value
        when {
            s <= 1.03f -> "Original"
            zoomState.hasFill && abs(s - zoomState.effectiveFillScale) <= 0.06f -> "Zoomed to fill"
            else -> String.format(Locale.US, "%.1fx", s)
        }
    } else {
        when (zoomState.mode) {
            FullscreenZoomState.Mode.Original -> "Original"
            FullscreenZoomState.Mode.Fill -> "Zoomed to fill"
            FullscreenZoomState.Mode.Free -> String.format(Locale.US, "%.1fx", zoomState.scale.value)
        }
    }
    Box(
        modifier
            .windowInsetsPadding(WindowInsets.displayCutout)
            .padding(top = 16.dp)
            .graphicsLayer { this.alpha = alpha }
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.65f))
            .padding(horizontal = 14.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun HoldSpeedPill(modifier: Modifier = Modifier) {
    Text(
        "2×",
        color = Color.White,
        fontSize = 13.sp,
        fontWeight = FontWeight.Black,
        lineHeight = 13.sp,
        modifier = modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.55f))
            .padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

/** "Skip sponsor ›" — shown while playback is inside a segment set to Ask. */
@Composable
private fun SkipSegmentPill(segment: SponsorBlock.Segment, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .height(32.dp)
            .pressable(enabled = enabled, onClick = onClick)
            .clip(CircleShape)
            .background(segment.category.color.copy(alpha = 0.92f))
            .padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val ink = if (segment.category.color.luminance() > 0.45f) Color(0xFF151515) else Color.White
        Text("Skip ${segment.category.short}", color = ink, fontSize = 12.sp, fontWeight = FontWeight.Black)
        Icon(SfIcons.SkipNext, null, tint = ink, modifier = Modifier.size(18.dp))
    }
}

/** "Skipped 1:12 sponsor · Undo" after an automatic skip; fades after a few seconds. */
@Composable
private fun SkippedNote(state: PlayerState, modifier: Modifier) {
    val skip = SponsorBlock.lastSkip?.takeIf { it.videoId == state.current?.id } ?: return
    LaunchedEffect(skip) {
        delay(4_000)
        if (SponsorBlock.lastSkip == skip) SponsorBlock.lastSkip = null
    }
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(start = 14.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "Skipped ${formatDuration(skip.segment.lengthMs)} ${skip.segment.category.short}",
            color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        )
        Text(
            "Undo",
            color = skip.segment.category.color, fontSize = 12.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.pressable { state.undoSkip(skip) }.padding(horizontal = 10.dp, vertical = 8.dp),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QualitySheet(state: PlayerState, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val details = state.details ?: return
    val chosen = QualityPreference.height
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surfaceContainerLow,
    ) {
        // Scrolls: in fullscreen (landscape) only the first few rows fit (GitHub issue #1).
        Column(Modifier.verticalScroll(rememberScrollState())) {
        Text(
            "Quality",
            fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp,
            modifier = Modifier.padding(start = PageGutter, end = PageGutter, bottom = 8.dp),
        )
        state.playingFormat?.let {
            Text(
                "Playing $it",
                color = c.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(start = PageGutter, end = PageGutter, bottom = 8.dp),
            )
        }
        SheetRow("Auto", "Best up to 1080p" + ((state.decodedHeight?.let { "${it}p" } ?: details.quality)?.let { " · playing $it" } ?: ""), chosen == null) {
            state.setQuality(null); onDismiss()
        }
        details.qualities.forEach { h ->
            SheetRow("${h}p", qualityTag(h), chosen == h) { state.setQuality(h); onDismiss() }
        }
        Spacer(Modifier.height(28.dp))
        }
    }
}

/** The speed ruler (SpeedPanel.kt) on its own, opened from the controls' speed pill. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeedSheet(state: PlayerState, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surfaceContainerLow,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(
                "Speed",
                fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp,
                modifier = Modifier.padding(start = PageGutter, end = PageGutter, bottom = 8.dp),
            )
            SpeedPanelContent(state)
            Spacer(Modifier.height(20.dp))
        }
    }
}

/** The video's chapters, the one playing marked; picking one seeks there and closes the sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChaptersSheet(state: PlayerState, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val chapters = state.resolvedChapters()
    if (chapters.isEmpty()) return
    val current = chapters.indexOfLast { it.startMs <= state.positionMs }.coerceAtLeast(0)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surfaceContainerLow,
    ) {
        Text(
            "Chapters",
            fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp,
            modifier = Modifier.padding(start = PageGutter, end = PageGutter, bottom = 8.dp),
        )
        Text(
            "${current + 1} of ${chapters.size}",
            color = c.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = PageGutter, end = PageGutter, bottom = 8.dp),
        )
        // Scrolls: a long chapter list must stay reachable in landscape, where the sheet is short.
        LazyColumn(Modifier.height(340.dp)) {
            itemsIndexed(chapters) { index, chapter ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressable(pressedScale = 0.98f) {
                            state.seekTo(chapter.startMs)
                            if (!ChaptersStayOpen.on) onDismiss()
                        }
                        .padding(horizontal = PageGutter, vertical = 4.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (index == current) c.primaryContainer else Color.Transparent)
                        .padding(horizontal = 10.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!chapter.thumbnailUrl.isNullOrBlank()) {
                        Box(
                            Modifier
                                .width(72.dp)
                                .aspectRatio(16f / 9f)
                                .clip(RoundedCornerShape(8.dp)),
                        ) {
                            Thumbnail(chapter.thumbnailUrl, Modifier.fillMaxSize(), radius = 8)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            chapter.title,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = if (index == current) c.onPrimaryContainer else c.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            formatDuration(chapter.startMs),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (index == current) c.onPrimaryContainer.copy(alpha = 0.78f) else c.onSurfaceVariant,
                        )
                    }
                    if (index == current) Icon(SfIcons.Check, "Selected", tint = c.onPrimaryContainer)
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}

@Composable
private fun JumpAheadPill(target: SponsorBlock.JumpTarget, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .height(36.dp)
            .frostedSurface(CircleShape, dark = true, containerColor = Color(0xEB181818), elevation = 6.dp)
            .pressable(onClick = onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(Icons.Rounded.FastForward, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        Text("Jump ahead · ${target.label}", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlayerSettingsSheet(state: PlayerState, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surfaceContainerLow,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                "Playback settings",
                fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp,
                modifier = Modifier.padding(start = PageGutter, end = PageGutter, bottom = 10.dp),
            )
            val qualityLabel = if (QualityPreference.height == null) {
                "Auto" + (state.decodedHeight?.let { " · ${it}p" } ?: "")
            } else "${QualityPreference.height}p"
            SheetRow("Quality", qualityLabel, selected = false) {
                state.sheet = PlayerSheet.Quality
            }
            val currentAudio = state.audioTracks.firstOrNull { it.key == state.selectedAudioTrackKey }?.label
                ?: if (OriginalAudioLock.on) "Original" else "Default"
            if (state.audioTracks.isNotEmpty()) {
                SheetRow("Audio track", currentAudio, selected = false) {
                    state.sheet = PlayerSheet.AudioTrack
                }
            }
            SheetRow("Playback speed", PlaybackSpeed.label(state.speed) + "×", selected = false) {
                state.sheet = PlayerSheet.Speed
            }
            SheetRow(
                "Loop video",
                if (state.loopVideo) "On · repeating this video" else "Off",
                selected = state.loopVideo,
            ) {
                state.toggleLoopVideo()
            }
            AbLoopSettingsRow(state)
            if (state.resolvedChapters().isNotEmpty()) {
                SheetRow(
                    "Chapters",
                    state.chapterAt(state.positionMs) ?: "${state.resolvedChapters().size} chapters",
                    selected = false,
                ) {
                    state.sheet = PlayerSheet.Chapters
                }
            }
            SheetRow("Ambient mode", if (AmbientMode.on) "On · portrait glow" else "Off", selected = AmbientMode.on) {
                AmbientMode.set(!AmbientMode.on)
            }
            SheetRow("Stable Volume", if (StableVolume.on) "On · balanced loudness" else "Off", selected = StableVolume.on) {
                state.setStableVolume(!StableVolume.on)
            }
            SheetRow("Sleep timer", SleepTimer.statusLabel(), selected = SleepTimer.active) {
                state.sheet = PlayerSheet.SleepTimer
            }
            SheetRow("Show captions when muted", if (AutoCaptionsOnMute.on) "On" else "Off", selected = AutoCaptionsOnMute.on) {
                AutoCaptionsOnMute.set(!AutoCaptionsOnMute.on)
            }
            SheetRow("SponsorBlock", if (SponsorBlock.enabled) "Enabled" else "Off", selected = SponsorBlock.enabled) {
                SponsorBlock.updateEnabled(!SponsorBlock.enabled)
            }
            SheetRow(
                "Stats for nerds",
                if (PlaybackStats.enabled) "On · live codec & network overlay" else "Off",
                selected = PlaybackStats.enabled,
            ) {
                val next = !PlaybackStats.enabled
                PlaybackStats.enabled = next
                if (next) onDismiss()
            }
            if (state.fullscreen) {
                SheetRow("Lock screen", "Disable accidental taps and swipes", selected = state.screenLocked) {
                    state.screenLocked = true
                    onDismiss()
                }
            }
        }
    }
}

@Composable
private fun StatsForNerdsOverlay(
    state: PlayerState,
    fullscreen: Boolean,
    modifier: Modifier = Modifier,
) {
    var bufferAheadSec by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(PlaybackStats.enabled, state.current?.id) {
        while (PlaybackStats.enabled) {
            val ctrl = state.controller
            bufferAheadSec = if (ctrl != null) {
                ((ctrl.bufferedPosition - ctrl.currentPosition).coerceAtLeast(0L)) / 1000f
            } else {
                0f
            }
            kotlinx.coroutines.delay(500L)
        }
    }

    val w = PlaybackStats.videoWidth
    val h = PlaybackStats.videoHeight
    val fps = PlaybackStats.videoFps
    val resText = if (w > 0 && h > 0) {
        if (fps > 0f) "${w}x${h}@${fps.toInt()}" else "${w}x${h}"
    } else {
        state.decodedHeight?.let { "${it}p" } ?: "—"
    }
    val hwTag = when (PlaybackStats.isHardwareDecoder) {
        true -> "HW"
        false -> "SW"
        null -> "—"
    }
    val codecLine = "$resText · ${PlaybackStats.shortCodecLabel()} ($hwTag)"
    val decoderLine = PlaybackStats.videoDecoderName.ifBlank { "pending" }
    val dnsText = com.yuno.engine.FastDns.activeDnsStatusLabel()
    val bitrateText = if (PlaybackStats.bitrateMbps > 0f) {
        String.format(java.util.Locale.US, "%.1f Mbps", PlaybackStats.bitrateMbps)
    } else {
        "—"
    }
    val bufferText = String.format(java.util.Locale.US, "%.1fs", bufferAheadSec)

    Column(
        modifier = modifier
            .widthIn(min = 210.dp, max = if (fullscreen) 320.dp else 270.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .border(0.75.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Stats for nerds",
                color = Color(0xFFFF3B5C),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            Icon(
                imageVector = Icons.Rounded.Close,
                contentDescription = "Close stats for nerds",
                tint = Color.White.copy(alpha = 0.85f),
                modifier = Modifier
                    .size(16.dp)
                    .clickable { PlaybackStats.enabled = false },
            )
        }
        StatsLine("Engine", PlaybackStats.engineLabel)
        StatsLine("Video", codecLine)
        StatsLine("Decoder", decoderLine)
        StatsLine("Network", "$bitrateText · $dnsText")
        StatsLine("Buffer ahead", bufferText)
        StatsLine("Dropped", "${PlaybackStats.droppedFrames} frames")
    }
}

@Composable
private fun StatsLine(label: String, value: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "$label:",
            color = Color.White.copy(alpha = 0.60f),
            fontSize = 10.sp,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
        )
        Text(
            text = value,
            color = Color.White.copy(alpha = 0.94f),
            fontSize = 10.sp,
            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AudioTrackSheet(state: PlayerState, onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val tracks = state.audioTracks
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surfaceContainerLow,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                "Audio track",
                fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp,
                modifier = Modifier.padding(start = PageGutter, end = PageGutter, bottom = 8.dp),
            )
            SheetRow(
                "Lock to original audio",
                if (OriginalAudioLock.on) "On — never auto-switches to AI dubs" else "Off",
                selected = OriginalAudioLock.on,
            ) {
                state.setOriginalAudioLock(!OriginalAudioLock.on)
            }
            tracks.forEach { track ->
                SheetRow(
                    track.label,
                    track.language,
                    selected = track.key == state.selectedAudioTrackKey,
                ) {
                    state.setAudioTrack(track.key)
                    onDismiss()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SleepTimerSheet(onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surfaceContainerLow,
    ) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                "Sleep timer",
                fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp,
                modifier = Modifier.padding(start = PageGutter, end = PageGutter, bottom = 8.dp),
            )
            SheetRow("Off", null, selected = SleepTimer.mode == SleepTimer.Mode.Off) {
                SleepTimer.cancel(); onDismiss()
            }
            SleepTimer.PRESET_MINUTES.forEach { min ->
                SheetRow("$min minutes", null, selected = SleepTimer.mode == SleepTimer.Mode.Timed && (SleepTimer.remainingMs in ((min - 1) * 60_000L + 1)..(min * 60_000L))) {
                    SleepTimer.selectMinutes(min); onDismiss()
                }
            }
            SheetRow("End of video", "Pause cleanly when this video finishes", selected = SleepTimer.mode == SleepTimer.Mode.EndOfVideo) {
                SleepTimer.selectEndOfVideo(); onDismiss()
            }
        }
    }
}

/** How much the picture grows to cover a stage when it's laid out to fit it at [aspect]. */
private fun fillScale(w: Float, h: Float, aspect: Float): Float {
    if (w <= 0f || h <= 0f || aspect <= 0f) return 1f
    val stage = w / h
    return max(stage / aspect, aspect / stage)
}

private const val MaxZoomScale = 8f
private const val FillSnapLower = 0.10f
private const val FillSnapUpper = 0.14f

private fun qualityTag(height: Int): String? = when {
    height >= 2160 -> "4K"
    height >= 1440 -> "QHD"
    height >= 1080 -> "Full HD"
    height >= 720 -> "HD"
    height <= 240 -> "Data saver"
    else -> null
}

@Composable
private fun SheetRow(title: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(pressedScale = 0.98f, onClick = onClick)
            .padding(horizontal = PageGutter, vertical = 2.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) c.primaryContainer else c.primaryContainer.copy(alpha = 0f))
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = if (selected) c.onPrimaryContainer else c.onSurface)
            if (subtitle != null) {
                Text(subtitle, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if (selected) c.onPrimaryContainer.copy(alpha = 0.75f) else c.onSurfaceVariant)
            }
        }
        if (selected) Icon(SfIcons.Check, "Selected", tint = c.onPrimaryContainer)
    }
}

@Composable
private fun BoxScope.ErrorPanel(message: String, state: PlayerState, onCollapse: () -> Unit) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)))
    Column(
        Modifier.align(Alignment.Center).padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(SfIcons.ErrorOutline, null, tint = Color.White, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(8.dp))
        if (state.botCheck) {
            Text(stringResource(R.string.player_error_bot_check), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            Text(stringResource(R.string.player_error_bot_check_hint), color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center)
        } else {
            Text(message, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 19.sp, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.pressable(onClick = state::retry).clip(CircleShape).background(Color.White).padding(horizontal = 18.dp, vertical = 9.dp),
            ) { Text(stringResource(R.string.video_try_again), color = Color(0xFF141414), fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1) }
            if (state.botCheck) {
                Box(
                    Modifier.pressable { state.openInYouTube(context) }.clip(CircleShape).background(Color.White.copy(alpha = 0.2f)).padding(horizontal = 18.dp, vertical = 9.dp),
                ) { Text(stringResource(R.string.video_open_in_youtube), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1) }
            }
        }
        state.errorDetail?.takeIf { it.isNotBlank() }?.let { detail ->
            Spacer(Modifier.height(10.dp))
            Text(
                text = detail.take(120),
                color = Color.White.copy(alpha = 0.62f),
                fontSize = 11.sp,
                lineHeight = 14.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun GlassButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 38.dp,
    iconSize: Dp = 22.dp,
    tinted: Boolean = true,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .size(size)
            .pressable(enabled = enabled, onClick = onClick)
            .clip(CircleShape)
            .background(
                when {
                    active -> c.primary
                    tinted -> Color.Black.copy(alpha = 0.38f)
                    else -> Color.Black.copy(alpha = 0f)
                },
            ),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = if (active) c.onPrimary else Color.White, modifier = Modifier.size(iconSize)) }
}

@Composable
private fun OverlayTile(
    description: String,
    enabled: Boolean,
    size: Dp,
    filled: Boolean = false,
    tile: Color = MaterialTheme.colorScheme.surfaceVariant,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    content: @Composable (ink: Color) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val view = LocalView.current
    Box(
        modifier
            .squishOn(filled)
            .size(size)
            .pressable(enabled = enabled) { view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); onClick() }
            .clip(CircleShape)
            .background(if (filled) c.primary else tile)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content(if (filled) c.onPrimary else if (tile.luminance() < 0.25f) Color.White else c.onSurface) }
}

/** A worded control on the video (speed, quality): a capsule [height] tall, otherwise [OverlayTile]'s look. */
/** MeeTube's live chip: YouTube red, full at the edge, dimmed while a rewindable stream is behind it. */
@Composable
private fun LiveChip(atEdge: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        stringResource(R.string.player_live),
        color = Color.White.copy(alpha = if (atEdge) 1f else 0.55f),
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xE6CC0000))
            .pressable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun OverlayPill(
    label: String,
    description: String,
    enabled: Boolean,
    height: Dp,
    filled: Boolean = false,
    tile: Color = MaterialTheme.colorScheme.surfaceVariant,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val view = LocalView.current
    Box(
        modifier
            .squishOn(filled)
            .height(height)
            .widthIn(min = height)
            .pressable(enabled = enabled) { view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); onClick() }
            .clip(CircleShape)
            .background(if (filled) c.primary else tile)
            .padding(horizontal = 11.dp)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (filled) c.onPrimary else c.onSurface, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
    }
}

/** −10 / +10 on the video, as on the pill: the arrow kicks the way it seeks. */
@Composable
private fun OverlaySeek(side: Int, enabled: Boolean, size: Dp, tile: Color = MaterialTheme.colorScheme.surfaceVariant, onSeek: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val reduced = rememberReducedMotion()
    val spin = remember { Animatable(0f) }
    Box(
        Modifier
            .size(size)
            .pressable(enabled = enabled) {
                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onSeek()
                if (!reduced) scope.launch { spin.animateTo(0f, keyframes { durationMillis = 420; side * 50f at 150 }) }
            }
            .clip(CircleShape)
            .background(tile),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            seekIcon(forward = side > 0),
            contentDescription = seekLabel(side),
            tint = c.onSurface,
            modifier = Modifier.size(size * 0.51f).graphicsLayer { rotationZ = spin.value },
        )
    }
}

/** Play / pause on the video: a full-primary circle [size] across (Derek, 2026-10-31); a spinner while loading. */
@Composable
private fun OverlayPlay(playing: Boolean, ended: Boolean, buffering: Boolean, size: Dp, enabled: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val view = LocalView.current
    Box(
        Modifier
            .size(size)
            .pressable(enabled = enabled) { view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK); onClick() }
            .clip(CircleShape)
            .background(c.primary),
        contentAlignment = Alignment.Center,
    ) {
        if (buffering) {
            CircularProgressIndicator(color = c.onPrimary, strokeWidth = 3.dp, modifier = Modifier.size(size * 0.4f))
        } else {
            Icon(
                when {
                    playing -> Icons.Rounded.Pause
                    ended -> Icons.Rounded.Replay
                    else -> Icons.Rounded.PlayArrow
                },
                when {
                    playing -> stringResource(R.string.video_pause)
                    ended -> "Replay"
                    else -> stringResource(R.string.video_play)
                },
                tint = c.onPrimary,
                modifier = Modifier.size(size * 0.46f).squishOn(playing),
            )
        }
    }
}

/**
 * YouTube's compact top-bar Autoplay toggle pill: slides a circular play/pause thumb with light haptics.
 */
@Composable
private fun AutoplayOverlayToggle(
    checked: Boolean,
    enabled: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptic = LocalHapticFeedback.current
    val reduced = rememberReducedMotion()
    val thumbX by animateDpAsState(
        targetValue = if (checked) 16.dp else 0.dp,
        animationSpec = if (reduced) tween(0) else spring(dampingRatio = 0.78f, stiffness = 500f),
        label = "autoplayThumb",
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) Color.White.copy(alpha = 0.90f) else Color.Black.copy(alpha = 0.56f),
        animationSpec = if (reduced) tween(0) else tween(160),
        label = "autoplayTrack",
    )
    Box(
        modifier = modifier
            .size(width = 40.dp, height = 24.dp)
            .clip(CircleShape)
            .background(trackColor)
            .border(1.dp, Color.White.copy(alpha = if (checked) 0.15f else 0.35f), CircleShape)
            .pressable(enabled = enabled) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onToggle()
            }
            .padding(2.dp)
            .semantics { contentDescription = if (checked) "Autoplay is on" else "Autoplay is off" },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier
                .offset(x = thumbX)
                .size(20.dp)
                .clip(CircleShape)
                .background(if (checked) Color(0xFF0F0F0F) else Color.White.copy(alpha = 0.92f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (checked) Icons.Rounded.PlayArrow else Icons.Rounded.Pause,
                null,
                tint = if (checked) Color.White else Color(0xFF0F0F0F),
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

@Composable
private fun AutoplayBannerPill(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(CircleShape)
            .background(Color(0xE0141414))
            .border(0.6.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            .padding(horizontal = 14.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * YouTube Premium-style foreground "Up next in 5..." countdown card over the ended player.
 */
@Composable
private fun UpNextCountdownOverlay(
    upNext: VideoItem,
    secondsRemaining: Int,
    fullscreen: Boolean,
    onPlayNow: () -> Unit,
    onCancel: () -> Unit,
    onToggleAutoplay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val progress = remember(upNext.id) { Animatable(1f) }
    LaunchedEffect(upNext.id) {
        progress.snapTo(1f)
        progress.animateTo(0f, tween(durationMillis = 5_000, easing = androidx.compose.animation.core.LinearEasing))
    }
    Box(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.64f))
            .pointerInput(Unit) { detectTapGestures { /* consume touches behind overlay */ } }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = if (fullscreen) 410.dp else 360.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xEB161616))
                .border(0.8.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(16.dp))
                .padding(if (fullscreen) 16.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawArc(
                                color = Color.White.copy(alpha = 0.22f),
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                style = Stroke(width = 2.5.dp.toPx()),
                            )
                            drawArc(
                                color = Color(0xFFFF0033),
                                startAngle = -90f,
                                sweepAngle = 360f * progress.value,
                                useCenter = false,
                                style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round),
                            )
                        }
                        Text(
                            secondsRemaining.toString(),
                            color = Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        "Up next in ${secondsRemaining}...",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Autoplay", color = Color(0xFFAAAAAA), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    AutoplayOverlayToggle(checked = AutoplayEnabled.on, enabled = true, onToggle = onToggleAutoplay)
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .pressable(onClick = onPlayNow),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(
                            width = if (fullscreen) 136.dp else 112.dp,
                            height = if (fullscreen) 76.dp else 63.dp,
                        )
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.Black),
                ) {
                    Thumbnail(upNext.thumbnail, Modifier.fillMaxSize(), radius = 0)
                    if (upNext.durationSec > 0) {
                        Box(
                            Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(Color.Black.copy(alpha = 0.78f))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        ) {
                            Text(
                                formatDuration(upNext.durationSec * 1000),
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                    }
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        upNext.title.ifBlank { "Next recommended video" },
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (upNext.channel.isNotBlank()) {
                        Text(
                            upNext.channel,
                            color = Color(0xFFAAAAAA),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                        .pressable(onClick = onCancel),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("Cancel", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Row(
                    Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .pressable(onClick = onPlayNow),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF0F0F0F), modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Play now", color = Color(0xFF0F0F0F), fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/**
 * Hides the picture while the shared surface still holds an old frame
 * after video is turned back on ([PlayerState.hidesStaleVideo]); the thumbnail underneath shows
 * instead, and the fresh frame fades in.
 */

private enum class DropKind { Quality, Speed, Captions }

/**
 * Fullscreen's captions card (docs/design/captions.html), the quality card's twin hanging from the CC tile: Off, every
 * track, then the translations made on the phone. A pick lands its check and the card folds; picking a translation
 * that still has to download starts it (the captions say so on the video).
 */
@Composable
private fun BoxScope.CaptionsDrop(state: PlayerState, open: Boolean, anchor: Rect, boxHeight: Float, onClose: () -> Unit) {
    val shown = dropShown(open)
    if (shown <= 0f || anchor == Rect.Zero) return
    val currentClose by androidx.compose.runtime.rememberUpdatedState(onClose)
    val cap = state.captions
    // Fixed while the card is up, so a pick never reshuffles the rows under the finger.
    val options = remember { captionOptions(cap, all = false).filterIsInstance<CaptionOption.Pick>() }
    OverlayDrop(open, shown, anchor, boxHeight, stringResource(R.string.video_drop_captions), openAt = { if (!cap.on) 0 else 1 + options.indexOfFirst { cap.shows(it) } }, onClose = onClose) { scope ->
        DropRow(title = stringResource(R.string.video_captions_off), tag = null, selected = !cap.on) {
            if (!open) return@DropRow
            cap.turn(false)
            scope.launch { delay(420); currentClose() }
        }
        options.forEach { option ->
            DropRow(
                title = option.title,
                tag = when {
                    option.choice.translateTo == null -> if (option.choice.track.auto) stringResource(R.string.video_captions_tag_auto) else null
                    option.busy -> stringResource(R.string.video_captions_tag_downloading)
                    option.ready -> stringResource(R.string.video_captions_tag_translated)
                    else -> stringResource(R.string.video_captions_tag_download)
                },
                selected = cap.shows(option),
            ) {
                if (!open) return@DropRow
                cap.pick(option.choice)
                scope.launch { delay(420); currentClose() }
            }
        }
    }
}

/**
 * Fullscreen's quality picker (GitHub #25; Derek picked A "Drop" in `docs/design/fullscreen-quality.html`): a small
 * card of the overlay's glass hanging from the quality pill instead of a sheet over the whole video. Auto, then every
 * height with its tag. A pick lands its check, then the card folds after 420 ms.
 */
@Composable
private fun BoxScope.QualityDrop(state: PlayerState, open: Boolean, anchor: Rect, boxHeight: Float, onClose: () -> Unit) {
    val details = state.details ?: return
    val shown = dropShown(open)
    if (shown <= 0f || anchor == Rect.Zero) return
    val currentClose by androidx.compose.runtime.rememberUpdatedState(onClose)
    val rows = remember(details) { listOf<Int?>(null) + details.qualities }
    var picked by remember { mutableStateOf(QualityPreference.height) }
    OverlayDrop(open, shown, anchor, boxHeight, stringResource(R.string.video_drop_quality), openAt = { rows.indexOf(picked) }, onClose = onClose) { scope ->
        val playing = state.decodedHeight?.let { "${it}p" } ?: details.quality
        rows.forEach { h ->
            DropRow(
                title = if (h == null) stringResource(R.string.video_quality_auto) else "${h}p",
                tag = if (h == null) playing else qualityTag(h),
                selected = picked == h,
            ) {
                if (!open) return@DropRow
                picked = h
                if (h != QualityPreference.height) state.setQuality(h)
                scope.launch { delay(420); currentClose() }
            }
        }
    }
}

/**
 * Fullscreen's speed picker (GitHub #31: the ruler's sheet filled the landscape screen): the quality card's look,
 * hanging from the speed pill, with preset speeds. A speed set on the ruler (portrait) that isn't a preset shows as
 * its own "Custom" row. Under them, "Every video" is the ruler's "Remember for every video" (it stays open on that one).
 */
@Composable
private fun BoxScope.SpeedDrop(state: PlayerState, open: Boolean, anchor: Rect, boxHeight: Float, onClose: () -> Unit) {
    val shown = dropShown(open)
    if (shown <= 0f || anchor == Rect.Zero) return
    val currentClose by androidx.compose.runtime.rememberUpdatedState(onClose)
    var picked by remember { mutableFloatStateOf(PlaybackSpeed.snap(state.speed)) }
    // Fixed while the card is up, so a pick never reshuffles the rows under the finger.
    val rows = remember {
        val custom = picked.takeIf { s -> SpeedPresets.none { abs(it - s) < PlaybackSpeed.STEP / 2 } }
        (SpeedPresets + listOfNotNull(custom)).sorted()
    }
    fun same(a: Float, b: Float) = abs(a - b) < PlaybackSpeed.STEP / 2
    OverlayDrop(open, shown, anchor, boxHeight, stringResource(R.string.video_drop_speed), openAt = { rows.indexOfFirst { same(it, picked) } }, onClose = onClose) { scope ->
        rows.forEach { s ->
            DropRow(
                title = PlaybackSpeed.label(s) + "×",
                tag = when {
                    PlaybackSpeed.isNormal(s) -> stringResource(R.string.video_speed_normal)
                    SpeedPresets.none { same(it, s) } -> stringResource(R.string.video_speed_custom)
                    else -> null
                },
                selected = same(picked, s),
            ) {
                if (!open) return@DropRow
                picked = s
                state.commitSpeed(s)
                scope.launch { delay(420); currentClose() }
            }
        }
        Spacer(Modifier.height(5.dp))
        DropRow(title = stringResource(R.string.video_speed_every_video), tag = null, selected = PlaybackSpeed.remember) { if (open) state.toggleRememberSpeed() }
    }
}

/** 0.25–4.0×, matching YouTube Premium's full speed range. */
private val SpeedPresets = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f, 3.5f, 4f)

/**
 * The card both pickers share ([shown] from [dropShown]): the overlay's glass, hanging 8 dp under its pill ([anchor], in this box's pixels;
 * [boxHeight] = that box's), right edges aligned, popping out of the pill. It scrolls when the rows are taller than the
 * room above the scrubber, opening scrolled to row [openAt] (centred). A tap anywhere else (a layer BEHIND the card,
 * which keeps its own touches) closes it; Back too (VideoContent).
 */
/** How far a card is out (0 gone … 1 open); its state starts over each time it opens from 0. */
@Composable
private fun dropShown(open: Boolean): Float {
    val reduced = rememberReducedMotion()
    val shown by animateFloatAsState(
        targetValue = if (open) 1f else 0f,
        animationSpec = if (reduced) tween(0) else if (open) tween(420, easing = Motion.Pop) else tween(220, easing = Motion.Exit),
        label = "overlayDrop",
    )
    return shown
}

@Composable
private fun BoxScope.OverlayDrop(
    open: Boolean,
    shown: Float,
    anchor: Rect,
    boxHeight: Float,
    title: String,
    openAt: () -> Int,
    onClose: () -> Unit,
    rows: @Composable ColumnScope.(CoroutineScope) -> Unit,
) {
    val currentClose by androidx.compose.runtime.rememberUpdatedState(onClose)
    if (open) {
        Box(
            Modifier.fillMaxSize().pointerInput(Unit) {
                awaitEachGesture {
                    // Everything this touch does is taken, so a tap beside the card only closes it.
                    awaitFirstDown(requireUnconsumed = false).consume()
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                    currentClose()
                }
            },
        )
    }
    val density = LocalDensity.current
    val gap = with(density) { 8.dp.toPx() }
    val width = with(density) { DropWidth.toPx() }
    // Never over the time row and scrubber.
    val room = with(density) { (boxHeight - anchor.bottom - gap).toDp() } - DropBottomReserve
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    LaunchedEffect(Unit) {
        // Open scrolled to the chosen row, centred when the list scrolls.
        withFrameNanos { }
        val index = openAt().coerceAtLeast(0)
        val row = with(density) { (DropRowHeight + DropRowGap).toPx() }
        val top = with(density) { DropHeaderHeight.toPx() } + index * row
        scroll.scrollTo((top - (scroll.viewportSize - row) / 2f).roundToInt().coerceAtLeast(0))
    }
    Column(
        Modifier
            .offset { IntOffset((anchor.right - width).roundToInt(), (anchor.bottom + gap).roundToInt()) }
            .width(DropWidth)
            .heightIn(max = room.coerceAtLeast(DropHeaderHeight + DropRowHeight * 2))
            .graphicsLayer {
                val s = 0.4f + 0.6f * shown
                scaleX = s
                scaleY = s
                alpha = (shown * 3f).coerceIn(0f, 1f)
                // Grows out of the pill, from under its middle.
                transformOrigin = TransformOrigin(1f - anchor.width / 2f / size.width, -10.dp.toPx() / size.height)
                shape = RoundedCornerShape(22.dp)
                clip = true
            }
            .background(Color(0xFF121216).copy(alpha = 0.72f))
            .verticalScroll(scroll)
            .padding(6.dp),
    ) {
        Text(
            title,
            color = Color.White.copy(alpha = 0.55f), fontSize = 10.5.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp,
            maxLines = 1,
            modifier = Modifier.height(DropHeaderHeight).padding(start = 12.dp, top = 6.dp),
        )
        rows(scope)
    }
}

@Composable
private fun DropRow(title: String, tag: String?, selected: Boolean, onClick: () -> Unit) {
    val reduced = rememberReducedMotion()
    val check by animateFloatAsState(
        if (selected) 1f else 0f,
        if (reduced) tween(0) else if (selected) tween(380, easing = Motion.Pop) else tween(150),
        label = "dropCheck",
    )
    val fill by animateFloatAsState(if (selected) 0.16f else 0f, tween(if (reduced) 0 else 250), label = "dropFill")
    Row(
        Modifier
            .padding(bottom = DropRowGap)
            .fillMaxWidth()
            .height(DropRowHeight)
            .pressable(pressedScale = 0.97f, onClick = onClick)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = fill))
            .padding(start = 12.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
        Spacer(Modifier.width(8.dp))
        Text(
            tag.orEmpty(),
            color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            Icons.Rounded.Check, if (selected) stringResource(R.string.video_selected) else null, tint = Color.White,
            modifier = Modifier.size(18.dp).graphicsLayer {
                scaleX = 0.3f + 0.7f * check
                scaleY = 0.3f + 0.7f * check
                alpha = check.coerceIn(0f, 1f)
            },
        )
    }
}

private val DropWidth = 184.dp
private val DropRowHeight = 38.dp
private val DropRowGap = 1.dp
private val DropHeaderHeight = 24.dp
/** Kept clear under the card: the time row and the scrubber. */
private val DropBottomReserve = 64.dp

/** A labelled pill in the controls' top row (chapters, speed, quality), the same glass as the buttons. */
@Composable
private fun ControlPill(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .pressable(enabled = enabled, onClick = onClick)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.38f))
            .padding(horizontal = 11.dp, vertical = 7.dp),
    ) { Text(label, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Black) }
}

/** A burst stays open this long after its last tap; further taps on that side add to it. */
private const val SeekBurstWindowMs = 600L

/**
 * Official YouTube double-tap seek ripple: translucent radial semi-circle overlay on the tapped side,
 * three staggered animated chevrons, cumulative jump total, and tap-origin splash feedback.
 */
@Composable
private fun DoubleTapSeekRipple(
    side: Int,
    seconds: Int,
    taps: Int,
    active: Boolean,
    fullscreen: Boolean,
    tapOrigin: Offset,
) {
    val reduced = rememberReducedMotion()
    val alpha by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(if (reduced) 0 else if (active) 120 else 220, easing = Motion.Emphasized),
        label = "seekRippleAlpha",
    )
    if (alpha <= 0.01f && !active) return

    val splash = remember { Animatable(0f) }
    val chevronWave = remember { Animatable(0f) }
    LaunchedEffect(taps) {
        if (taps == 0 || reduced) return@LaunchedEffect
        launch { splash.snapTo(0f); splash.animateTo(1f, tween(450, easing = Motion.Emphasized)) }
        launch { chevronWave.snapTo(0f); chevronWave.animateTo(1f, tween(520, easing = androidx.compose.animation.core.LinearEasing)) }
    }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { this.alpha = alpha }
            .drawBehind {
                val halfW = size.width * 0.48f
                val arcCenterX = if (side < 0) -size.height * 0.18f else size.width + size.height * 0.18f
                val arcRadius = max(halfW + size.height * 0.22f, size.height * 0.72f)
                drawCircle(
                    brush = Brush.radialGradient(
                        0f to Color.White.copy(alpha = 0.22f),
                        0.72f to Color.White.copy(alpha = 0.14f),
                        1f to Color.Transparent,
                        center = Offset(arcCenterX, size.height * 0.5f),
                        radius = arcRadius,
                    ),
                    radius = arcRadius,
                    center = Offset(arcCenterX, size.height * 0.5f),
                )
                val origin = if (tapOrigin.isSpecified) tapOrigin else Offset(
                    if (side < 0) size.width * 0.24f else size.width * 0.76f,
                    size.height * 0.5f,
                )
                val t = splash.value
                if (!reduced && t < 1f) {
                    val rippleR = (28.dp.toPx() + 92.dp.toPx() * t)
                    drawCircle(
                        color = Color.White.copy(alpha = 0.24f * (1f - t)),
                        radius = rippleR,
                        center = origin,
                    )
                }
            },
    ) {
        val chevronOrder = if (side < 0) listOf(2, 1, 0) else listOf(0, 1, 2)
        val wave = if (reduced) 0.5f else chevronWave.value
        Column(
            modifier = Modifier
                .align(if (side < 0) Alignment.CenterStart else Alignment.CenterEnd)
                .fillMaxWidth(0.42f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy((-6).dp), verticalAlignment = Alignment.CenterVertically) {
                chevronOrder.forEach { stepIdx ->
                    val phase = (wave * 3f - stepIdx).coerceIn(0f, 1.4f)
                    val cAlpha = if (reduced) 0.85f else (0.28f + 0.72f * sin((phase / 1.4f) * PI).toFloat()).coerceIn(0.28f, 1f)
                    Icon(
                        if (side < 0) Icons.Rounded.ChevronLeft else Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = cAlpha),
                        modifier = Modifier.size(if (fullscreen) 28.dp else 24.dp),
                    )
                }
            }
            Text(
                text = if (side < 0) "-${seconds}s" else "+${seconds}s",
                color = Color.White,
                fontSize = if (fullscreen) 16.sp else 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun AbLoopBadgePill(
    startMs: Long,
    endMs: Long?,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = if (endMs != null) {
        "A–B ${formatDuration(startMs)}–${formatDuration(endMs)}"
    } else {
        "Loop A: ${formatDuration(startMs)}"
    }
    Row(
        modifier = modifier
            .height(30.dp)
            .clip(CircleShape)
            .background(Color(0xE0141414))
            .border(0.75.dp, Color(0xFF40C4FF).copy(alpha = 0.65f), CircleShape)
            .pressable(onClick = onClear)
            .padding(start = 10.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(Icons.Rounded.RepeatOne, contentDescription = null, tint = Color(0xFF40C4FF), modifier = Modifier.size(15.dp))
        Text(label, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        Icon(Icons.Rounded.Close, contentDescription = "Clear A-B loop", tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun AbLoopSettingsRow(state: PlayerState) {
    val c = MaterialTheme.colorScheme
    val aMs = state.abLoopStartMs
    val bMs = state.abLoopEndMs
    val status = when {
        aMs != null && bMs != null -> "${formatDuration(aMs)} → ${formatDuration(bMs)}"
        aMs != null -> "A: ${formatDuration(aMs)} (tap Set B)"
        else -> "Off · repeat a custom segment"
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = PageGutter, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(Icons.Rounded.Repeat, contentDescription = null, tint = if (state.abLoopActive) c.primary else c.onSurfaceVariant, modifier = Modifier.size(20.dp))
            Column(Modifier.weight(1f)) {
                Text("A–B Loop", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = c.onSurface)
                Text(status, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.onSurfaceVariant)
            }
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AbPillButton(
                label = if (aMs != null) "A: ${formatDuration(aMs)}" else "Set A",
                active = aMs != null,
                modifier = Modifier.weight(1f),
                onClick = state::setLoopPointA,
            )
            AbPillButton(
                label = if (bMs != null) "B: ${formatDuration(bMs)}" else "Set B",
                active = bMs != null,
                modifier = Modifier.weight(1f),
                onClick = state::setLoopPointB,
            )
            if (aMs != null || bMs != null) {
                AbPillButton(
                    label = "Clear",
                    active = false,
                    modifier = Modifier.weight(0.8f),
                    onClick = state::clearAbLoop,
                )
            }
        }
    }
}

@Composable
private fun AbPillButton(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (active) c.primaryContainer else c.surfaceContainerHigh)
            .pressable(onClick = onClick)
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (active) c.onPrimaryContainer else c.onSurface,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Play/pause that changes shape with state: a squircle while playing, a circle when
 * paused (Material 3 Expressive shape morph). Shows a spinner while buffering.
 *
 * [filled] swaps in Apple's solid glyphs for the outlined ones — for the bare button in
 * the mini-player, where nothing but the glyph carries the play/pause state.
 */
@Composable
fun MorphPlayButton(
    playing: Boolean,
    buffering: Boolean,
    size: Dp,
    container: Color,
    content: Color,
    enabled: Boolean = true,
    filled: Boolean = false,
    backdrop: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val reduced = rememberReducedMotion()
    val radius by animateDpAsState(
        targetValue = if (playing) size * 0.33f else size / 2,
        animationSpec = if (reduced) tween(0) else spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "playShape",
    )
    Box(
        modifier = Modifier
            .size(size)
            .pressable(enabled = enabled, onClick = onClick)
            .clip(RoundedCornerShape(radius))
            .then(backdrop)
            .background(container),
        contentAlignment = Alignment.Center,
    ) {
        if (buffering) {
            CircularProgressIndicator(color = content, strokeWidth = 3.dp, modifier = Modifier.size(size * 0.42f))
        } else {
            Icon(
                when {
                    playing -> if (filled) SfIcons.PauseFill else SfIcons.Pause
                    else -> if (filled) SfIcons.PlayFill else SfIcons.Play
                },
                if (playing) "Pause" else "Play",
                tint = content,
                modifier = Modifier.size(size * 0.46f),
            )
        }
    }
}

/** Touch above the bar (on the video) and below it (into the page — the list must not steal this). */
internal val EdgeScrubTouchPadAbove = 14.dp
internal val EdgeScrubTouchPadBelow = 36.dp
internal val EdgeScrubTouchHeight = EdgeScrubTouchPadAbove + EdgeScrubTouchPadBelow
/** Current / total row above the bar (fullscreen chip sets the row height). */
private val EdgeScrubTimeRowBottomPad = EdgeScrubTouchPadAbove + 6.dp
/** Landscape fullscreen: shared horizontal inset for the time row and scrubber. */
private val FullscreenControlsHorizontalPad = 20.dp

/** Equal left/right margin: notch cutout often hits one side only — balance to the larger inset. */
private fun Modifier.fullscreenControlsHorizontalInsets(): Modifier = composed {
    val layoutDirection = LocalLayoutDirection.current
    val cutout = WindowInsets.displayCutout.asPaddingValues()
    val balanced = maxOf(
        cutout.calculateStartPadding(layoutDirection),
        cutout.calculateEndPadding(layoutDirection),
    )
    padding(
        start = balanced + FullscreenControlsHorizontalPad,
        end = balanced + FullscreenControlsHorizontalPad,
    )
}
private val FullscreenControlsVerticalPad = 8.dp
private val FullscreenScrubTrackHeight = 4.dp
private val FullscreenScrubTouchHeight = 30.dp
private val FullscreenScrubBottomPad = 6.dp
private val FullscreenControlsLift = 48.dp
/** Bottom of the time row from the video edge (controls overlay includes [FullscreenControlsVerticalPad]). */
private val FullscreenTimeRowBottomFromEdge: Dp
    get() = FullscreenControlsVerticalPad + EdgeScrubTimeRowBottomPad + FullscreenControlsLift
/** Knob radii (not diameters). */
private val FullscreenScrubKnob = 5.dp
private val FullscreenScrubKnobDragging = 6.dp

@Composable
private fun FullscreenBottomBar(
    state: PlayerState,
    enabled: Boolean,
    previewItem: VideoItem?,
    onTouched: () -> Unit,
    onLock: () -> Unit,
    onOpenMoreVideos: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val like = state.accountState?.like ?: LikeStatus.None
    val item = state.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .weight(1f, fill = false)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FullscreenActionPill(
                icon = if (like == LikeStatus.Like) SfIcons.ThumbUpFill else SfIcons.ThumbUp,
                label = state.displayLikes.takeIf { it > 0 }?.let { formatCount(it) },
                description = "Like",
                enabled = enabled,
                active = like == LikeStatus.Like,
            ) { onTouched(); state.setLike(LikeStatus.Like) }
            FullscreenActionPill(
                icon = if (like == LikeStatus.Dislike) SfIcons.ThumbDownFill else SfIcons.ThumbDown,
                label = state.displayDislikes?.let { formatCount(it) },
                description = "Dislike",
                enabled = enabled,
                active = like == LikeStatus.Dislike,
            ) { onTouched(); state.setLike(LikeStatus.Dislike) }
            FullscreenActionPill(
                icon = Icons.Rounded.ModeComment,
                label = state.comments.total.takeIf { it > 0 }?.let { formatCount(it.toLong()) },
                description = "Comments",
                enabled = enabled,
            ) { onTouched(); state.sheet = PlayerSheet.Comments }
            FullscreenActionPill(
                icon = SfIcons.LibraryAdd,
                label = "Save",
                description = "Save to playlist",
                enabled = enabled && item != null,
            ) { onTouched(); item?.let(state::openPlaylists) }
            FullscreenActionPill(
                icon = SfIcons.Share,
                label = "Share",
                description = "Share",
                enabled = enabled && item != null,
            ) { onTouched(); item?.let { shareLink(context, "https://youtu.be/${it.id}", it.title) } }
            FullscreenActionPill(
                icon = Icons.Rounded.Lock,
                label = null,
                description = "Lock screen",
                enabled = enabled,
            ) { onTouched(); onLock() }
        }
        Spacer(Modifier.width(10.dp))
        val upcomingQueueCount = (state.queueItems.size - (state.queueIndex + 1)).coerceAtLeast(0)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .frostedSurface(
                        shape = RoundedCornerShape(24.dp),
                        dark = true,
                        containerColor = if (upcomingQueueCount > 0) Color(0xEB2A141A) else Color(0xD91A1A1A),
                        borderColor = Color.White.copy(alpha = if (upcomingQueueCount > 0) 0.28f else 0.14f),
                        elevation = 4.dp,
                    )
                    .pressable(enabled = enabled) {
                        onTouched()
                        state.sheet = PlayerSheet.Queue
                    }
                    .padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    SfIcons.PlaylistPlay,
                    contentDescription = "Queue",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    if (upcomingQueueCount > 0) "Queue · $upcomingQueueCount" else "Queue",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            Row(
                modifier = Modifier
                    .height(36.dp)
                    .frostedSurface(
                        shape = RoundedCornerShape(24.dp),
                        dark = true,
                        containerColor = Color(0xD91A1A1A),
                        borderColor = Color.White.copy(alpha = 0.14f),
                        elevation = 4.dp,
                    )
                    .pressable(enabled = enabled, onClick = onOpenMoreVideos)
                    .padding(start = 6.dp, end = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (previewItem != null) {
                    Thumbnail(
                        url = previewItem.thumbnail,
                        videoId = previewItem.id,
                        radius = 6,
                        modifier = Modifier.width(42.dp).height(24.dp),
                    )
                }
                Text(
                    "More videos",
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
                Icon(
                    Icons.Rounded.ExpandLess,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun FullscreenActionPill(
    icon: ImageVector,
    label: String?,
    description: String,
    enabled: Boolean,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = if (active) Color.White else Color.Black.copy(alpha = 0.44f)
    val ink = if (active) Color(0xFF0F0F0F) else Color.White
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(bg)
            .border(0.5.dp, Color.White.copy(alpha = if (active) 0f else 0.12f), CircleShape)
            .pressable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (label != null) 11.dp else 9.dp)
            .semantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, contentDescription = null, tint = ink, modifier = Modifier.size(17.dp))
        if (label != null) {
            Text(label, color = ink, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun ScreenLockedPill(
    onUnlock: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .frostedSurface(
                shape = CircleShape,
                dark = true,
                containerColor = Color(0xEB161616),
                borderColor = Color.White.copy(alpha = 0.16f),
                elevation = 10.dp,
            )
            .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Lock, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
        Text("Screen locked", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Row(
            modifier = Modifier
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.16f))
                .pressable(onClick = onUnlock)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(Icons.Rounded.LockOpen, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
            Text("Tap to unlock", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun FullscreenMoreVideosOverlay(
    state: PlayerState,
    onDismiss: () -> Unit,
    onPlayVideo: (VideoItem) -> Unit,
    onVideoMenu: (VideoItem) -> Unit,
) {
    val chips = remember(state.relatedChips) {
        if (state.relatedChips.isNotEmpty()) state.relatedChips
        else listOf(InnerTube.RelatedChip("All", selected = true, continuationToken = null))
    }
    val videos = remember(state.relatedVideos, state.current?.id) {
        val currentId = state.current?.id
        state.relatedVideos.filter { it.id.isNotBlank() && it.id != currentId }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.85f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .windowInsetsPadding(WindowInsets.displayCutout)
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .zIndex(18f),
    ) {
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "More videos",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.ExtraBold,
                    )
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .pressable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White, modifier = Modifier.size(20.dp))
                    }
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 12.dp),
                ) {
                    items(chips, key = { it.label }) { chip ->
                        val selected = chip.label == state.selectedRelatedChip
                        Box(
                            modifier = Modifier
                                .height(32.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Color.White else Color.White.copy(alpha = 0.14f))
                                .pressable { state.selectRelatedChip(chip) }
                                .padding(horizontal = 14.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                chip.label,
                                color = if (selected) Color(0xFF0F0F0F) else Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
            if (state.relatedLoading && videos.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(30.dp))
                }
            } else if (videos.isEmpty()) {
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("No related videos right now.", color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp)
                }
            } else {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(end = 16.dp),
                ) {
                    items(videos, key = { it.id }, contentType = { "fullscreen_more_card" }) { item ->
                        MoreVideosDrawerCard(
                            item = item,
                            onClick = { onPlayVideo(item) },
                            onMenu = { onVideoMenu(item) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreVideosDrawerCard(
    item: VideoItem,
    onClick: () -> Unit,
    onMenu: () -> Unit,
) {
    Column(
        modifier = Modifier
            .width(240.dp)
            .pressable(pressedScale = 0.98f, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(10.dp)),
        ) {
            Thumbnail(
                url = item.thumbnail,
                videoId = item.id,
                radius = 10,
                modifier = Modifier.fillMaxSize(),
            )
            if (item.live) {
                Text(
                    "LIVE",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xE6CC0000))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                )
            } else if (item.durationSec > 0) {
                Text(
                    formatDuration(item.durationSec * 1000L),
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xCC000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChannelAvatar(item.avatar, item.channel, size = 30)
            Column(Modifier.weight(1f)) {
                Text(
                    item.title,
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildList {
                    if (item.channel.isNotBlank()) add(item.channel)
                    if (item.views >= 0) add("${formatCount(item.views)} views")
                    item.uploaded?.takeIf { it.isNotBlank() }?.let(::add)
                }.joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        meta,
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .pressable(onClick = onMenu),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "More", tint = Color.White.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
            }
        }
    }
}
