package com.yuno

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

private const val PULL_BIAS = 1.5f
private val PULL_LIFT_EASE = 72.dp
/** How far a slow swipe down must travel before it closes the video. A flick closes sooner. */
private val DISMISS_DISTANCE = 56.dp
private const val DISMISS_FLICK = 1400f

private fun pullLift(pulled: Float, ease: Float): Float =
    if (pulled <= 0f || ease <= 0f) 0f else 0.5f * 2f * ease * (sqrt(1f + pulled / ease) - 1f)

@Composable
fun Modifier.playerDockArt(dock: PlayerDock?, corner: Dp): Modifier {
    if (dock == null) return this
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    DisposableEffect(dock) {
        onDispose { placed[0]?.let(dock::releaseMiniArt) }
    }
    return this
        .onPlaced { coordinates ->
            placed[0] = coordinates
            dock.reportMiniArt(coordinates, corner)
        }
        .graphicsLayer { alpha = if (dock.coversMiniArt) 0f else 1f }
}

/** Safe screen corners that the floating mini-player card snaps to. */
enum class MiniCorner { BottomRight, BottomLeft, TopRight, TopLeft }

/**
 * State & physics for the floating YouTube-style mini-player card:
 * free 2D dragging, 4-corner spring snapping inside safe system/nav insets,
 * two-finger pinch-to-resize (`0.55..0.85` screen width), swipe-off-edge/down dismiss,
 * and swipe-up expand.
 */
@Stable
class FloatingMiniPlayerState(private val scope: CoroutineScope) {
    val posX = Animatable(0f)
    val posY = Animatable(0f)

    var corner by mutableStateOf(MiniCorner.BottomRight)
        private set
    var initialized by mutableStateOf(false)
        private set
    var dragging by mutableStateOf(false)
    var pinching by mutableStateOf(false)
    var dismissing by mutableStateOf(false)
        private set
    var widthFraction by mutableFloatStateOf(MiniPlayerSize.widthFraction)
        private set

    var chromeBottomDrop: () -> Float = { 0f }

    private var containerSize = IntSize.Zero
    private var cardSize = IntSize.Zero
    private var minX = 0f
    private var maxX = 0f
    private var minY = 0f
    private var maxY = 0f
    private var animJob: Job? = null

    fun syncLayout(
        container: IntSize,
        card: IntSize,
        leftSafePx: Float,
        topSafePx: Float,
        rightMarginPx: Float,
        bottomSafePx: Float,
    ) {
        containerSize = container
        cardSize = card
        minX = leftSafePx
        maxX = (container.width - rightMarginPx - card.width).coerceAtLeast(minX)
        minY = topSafePx
        maxY = (container.height - bottomSafePx - card.height).coerceAtLeast(minY)
        if (container.width <= 0 || container.height <= 0 || card.width <= 0 || card.height <= 0) return
        val target = anchorFor(corner)
        if (!initialized) {
            initialized = true
            scope.launch {
                posX.snapTo(target.x)
                posY.snapTo(target.y)
            }
        } else if (!dragging && !dismissing && animJob?.isActive != true) {
            scope.launch {
                posX.snapTo(target.x)
                posY.snapTo(target.y)
            }
        }
    }

    private fun isBottomCorner(c: MiniCorner): Boolean =
        c == MiniCorner.BottomLeft || c == MiniCorner.BottomRight

    fun activeBottomDropPx(): Float =
        if (!dragging && !dismissing && isBottomCorner(corner)) chromeBottomDrop() else 0f

    private fun anchorFor(c: MiniCorner): Offset = when (c) {
        MiniCorner.TopLeft -> Offset(minX, minY)
        MiniCorner.TopRight -> Offset(maxX, minY)
        MiniCorner.BottomLeft -> Offset(minX, maxY)
        MiniCorner.BottomRight -> Offset(maxX, maxY)
    }

    fun onPinchStep(zoomDelta: Float) {
        if (dismissing) return
        pinching = true
        widthFraction = (widthFraction * zoomDelta).coerceIn(
            MiniPlayerSize.MIN_FRACTION,
            MiniPlayerSize.MAX_FRACTION,
        )
    }

    fun onPinchEnd() {
        pinching = false
        MiniPlayerSize.set(widthFraction)
        if (!dragging && !dismissing && initialized) {
            snapAnimated(corner, Offset.Zero)
        }
    }

    fun onDrag(delta: Offset) {
        if (pinching || dismissing) return
        animJob?.cancel()
        val wasDragging = dragging
        dragging = true
        val absorbed = if (!wasDragging && isBottomCorner(corner)) chromeBottomDrop() else 0f
        scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
            posX.snapTo(posX.value + delta.x)
            posY.snapTo(posY.value + absorbed + delta.y)
        }
    }

    fun onDragEnd(
        velocity: Offset,
        onDismiss: () -> Unit,
        onExpand: () -> Unit,
    ) {
        if (!dragging || dismissing) return
        val w = cardSize.width.toFloat().coerceAtLeast(1f)
        val x = posX.value
        val y = posY.value
        val midX = (minX + maxX) * 0.5f
        val midY = (minY + maxY) * 0.5f

        val dismissLeft = x < minX - w * 0.25f ||
            (velocity.x < -1100f && x <= midX && abs(velocity.x) > abs(velocity.y))
        val dismissRight = x > maxX + w * 0.25f ||
            (velocity.x > 1100f && x >= midX && abs(velocity.x) > abs(velocity.y))
        val dismissDown = y > maxY + chromeBottomDrop() + 96f ||
            (velocity.y > 1400f && y >= midY && abs(velocity.y) > abs(velocity.x))

        if (dismissLeft || dismissRight || dismissDown) {
            dragging = false
            dismissing = true
            animJob?.cancel()
            animJob = scope.launch {
                val spec = spring<Float>(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium)
                coroutineScope {
                    when {
                        dismissLeft -> launch { posX.animateTo(minX - w - 64f, spec, initialVelocity = velocity.x) }
                        dismissRight -> launch { posX.animateTo(containerSize.width + 64f, spec, initialVelocity = velocity.x) }
                        else -> launch { posY.animateTo(containerSize.height + 64f, spec, initialVelocity = velocity.y) }
                    }
                }
                dismissing = false
                reset()
                onDismiss()
            }
            return
        }

        val expandUp = y < minY - 72f ||
            (velocity.y < -1600f && abs(velocity.y) > abs(velocity.x) * 1.8f)
        if (expandUp) {
            val drop = if (isBottomCorner(corner)) chromeBottomDrop() else 0f
            dragging = false
            if (drop != 0f) {
                scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                    posY.snapTo(posY.value - drop)
                }
            }
            snapAnimated(corner, Offset.Zero)
            onExpand()
            return
        }

        val projX = x + velocity.x * 0.08f
        val projY = y + velocity.y * 0.08f
        val nearest = MiniCorner.entries.minByOrNull { c ->
            val a = anchorFor(c)
            val dropC = if (isBottomCorner(c)) chromeBottomDrop() else 0f
            hypot(projX - a.x, projY - (a.y + dropC))
        } ?: corner
        val dropAtEnd = if (isBottomCorner(nearest)) chromeBottomDrop() else 0f
        corner = nearest
        dragging = false
        if (dropAtEnd != 0f) {
            scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                posY.snapTo(posY.value - dropAtEnd)
            }
        }
        snapAnimated(nearest, velocity)
    }

    private fun snapAnimated(targetCorner: MiniCorner, velocity: Offset) {
        val target = anchorFor(targetCorner)
        animJob?.cancel()
        animJob = scope.launch {
            val spec = spring<Float>(dampingRatio = 0.78f, stiffness = 420f)
            coroutineScope {
                launch { posX.animateTo(target.x, spec, initialVelocity = velocity.x) }
                launch { posY.animateTo(target.y, spec, initialVelocity = velocity.y) }
            }
        }
    }

    fun reset() {
        animJob?.cancel()
        dragging = false
        pinching = false
        dismissing = false
        initialized = false
        corner = MiniCorner.BottomRight
    }
}

@Composable
fun rememberFloatingMiniPlayerState(): FloatingMiniPlayerState {
    val scope = rememberCoroutineScope()
    return remember(scope) { FloatingMiniPlayerState(scope) }
}

/**
 * Attaches two-finger pinch-to-resize (`PointerEventPass.Initial`) and free single-finger drag
 * (`PointerEventPass.Main`) to the floating mini-player card.
 */
fun Modifier.floatingMiniPlayerGestures(
    miniState: FloatingMiniPlayerState,
    onDismiss: () -> Unit,
    onExpand: () -> Unit,
): Modifier = composed {
    val currentDismiss by rememberUpdatedState(onDismiss)
    val currentExpand by rememberUpdatedState(onExpand)
    this
        .pointerInput(miniState) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                var event = awaitPointerEvent(PointerEventPass.Initial)
                while (event.changes.count { it.pressed } < 2) {
                    if (event.changes.none { it.pressed }) return@awaitEachGesture
                    event = awaitPointerEvent(PointerEventPass.Initial)
                }
                var total = 1f
                var started = false
                var first = true
                try {
                    do {
                        val zoomDelta = if (first) 1f else event.calculateZoom()
                        total *= zoomDelta
                        if (!started && abs(1f - total) * event.calculateCentroidSize(useCurrent = false) > viewConfiguration.touchSlop) {
                            started = true
                        }
                        if (started) {
                            event.changes.forEach { it.consume() }
                            if (!first) miniState.onPinchStep(zoomDelta)
                        }
                        first = false
                        event = awaitPointerEvent(PointerEventPass.Initial)
                    } while (event.changes.count { it.pressed } >= 2)
                } finally {
                    if (started) miniState.onPinchEnd()
                }
                while (event.changes.any { it.pressed }) {
                    event.changes.forEach { it.consume() }
                    event = awaitPointerEvent(PointerEventPass.Initial)
                }
            }
        }
        .pointerInput(miniState) {
            val maxVel = viewConfiguration.maximumFlingVelocity
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                if (miniState.pinching || miniState.dismissing) return@awaitEachGesture
                var over = Offset.Zero
                val start = awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
                    if (!miniState.pinching) {
                        change.consume()
                        over = overSlop
                    }
                } ?: return@awaitEachGesture
                if (miniState.pinching) return@awaitEachGesture
                val tracker = VelocityTracker()
                tracker.addPointerInputChange(down)
                tracker.addPointerInputChange(start)
                miniState.onDrag(over)
                val finished = drag(start.id) { change ->
                    if (miniState.pinching || change.isConsumed) return@drag
                    tracker.addPointerInputChange(change)
                    miniState.onDrag(change.positionChange())
                    change.consume()
                }
                val vel = if (finished) {
                    val v = tracker.calculateVelocity()
                    Offset(v.x.coerceIn(-maxVel, maxVel), v.y.coerceIn(-maxVel, maxVel))
                } else {
                    Offset.Zero
                }
                miniState.onDragEnd(vel, onDismiss = currentDismiss, onExpand = currentExpand)
            }
        }
}

fun Modifier.miniPlayerPullGestures(pull: MiniPlayerPull?, onDismiss: (() -> Unit)? = null): Modifier = composed {
    if (pull == null && onDismiss == null) return@composed this
    val currentPull by rememberUpdatedState(pull)
    val currentDismiss by rememberUpdatedState(onDismiss)
    val pinMini by remember(pull) { derivedStateOf { pull?.pinsMini == true } }
    val scope = rememberCoroutineScope()
    val lift = remember { mutableFloatStateOf(0f) }
    val drop = remember { mutableFloatStateOf(0f) }
    val settle = remember { arrayOfNulls<Job>(1) }
    pointerInput(Unit) {
        val liftEase = PULL_LIFT_EASE.toPx()
        val dismissPx = DISMISS_DISTANCE.toPx()
        val maxVelocity = viewConfiguration.maximumFlingVelocity
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val pointer = down.id
            var start: PointerInputChange? = null
            var upward = false
            while (start == null) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == pointer } ?: return@awaitEachGesture
                if (!change.pressed || change.isConsumed) return@awaitEachGesture
                val moved = change.position - down.position
                if (moved.getDistance() < viewConfiguration.touchSlop) continue
                upward = moved.y < 0f && abs(moved.x) < -moved.y * PULL_BIAS
                val downward = moved.y > 0f && abs(moved.x) < moved.y * PULL_BIAS
                // Down closes the video. Up opens it. Anything else is a tap or a sideways scroll.
                if (!upward && !downward) return@awaitEachGesture
                if (downward && (currentDismiss == null || pinMini)) return@awaitEachGesture
                if (upward && currentPull == null) return@awaitEachGesture
                change.consume()
                start = change
            }
            val slopped = start ?: return@awaitEachGesture
            settle[0]?.cancel()
            val tracker = VelocityTracker()
            tracker.addPointerInputChange(down)
            tracker.addPointerInputChange(slopped)
            if (!upward) {
                var dropped = (slopped.position.y - down.position.y).coerceAtLeast(0f)
                drop.floatValue = dropped
                val finished = drag(pointer) { change ->
                    val delta = change.positionChange().y
                    change.consume()
                    tracker.addPointerInputChange(change)
                    dropped = (dropped + delta).coerceAtLeast(0f)
                    drop.floatValue = dropped
                }
                val velocity = if (finished) tracker.calculateVelocity().y.coerceIn(-maxVelocity, maxVelocity) else 0f
                val dismiss = finished && (dropped >= dismissPx || velocity >= DISMISS_FLICK)
                val from = drop.floatValue
                val close = currentDismiss
                settle[0] = scope.launch {
                    if (dismiss && close != null) {
                        animate(
                            initialValue = from,
                            targetValue = from + dismissPx,
                            animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMedium),
                        ) { value, _ -> drop.floatValue = value }
                        close()
                        drop.floatValue = 0f
                    } else {
                        animate(
                            initialValue = from,
                            targetValue = 0f,
                            animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow),
                        ) { value, _ -> drop.floatValue = value }
                    }
                }
                return@awaitEachGesture
            }
            val target = currentPull ?: return@awaitEachGesture
            target.drag(slopped.position.y - down.position.y)
            var pulled = 0f
            val finished = drag(pointer) { change ->
                val delta = change.positionChange().y
                change.consume()
                tracker.addPointerInputChange(change)
                pulled -= delta
                target.drag(delta)
                lift.floatValue = pullLift(pulled, liftEase)
            }
            target.release(
                if (finished) tracker.calculateVelocity().y.coerceIn(-maxVelocity, maxVelocity) else 0f,
            )
            val from = lift.floatValue
            settle[0] = scope.launch {
                animate(
                    initialValue = from,
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMediumLow),
                ) { value, _ -> lift.floatValue = value }
            }
        }
    }.graphicsLayer { translationY = if (pinMini) 0f else drop.floatValue - lift.floatValue }
}
