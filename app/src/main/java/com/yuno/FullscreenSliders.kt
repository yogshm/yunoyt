package com.yuno

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.WindowManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.yuno.icons.SfIcons
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Bridges hardware volume key presses in active Fullscreen windows to the live [FullscreenSliders] HUD. */
object FullscreenVolumeKeys {
    @Volatile
    var handler: ((direction: Int, isDown: Boolean) -> Boolean)? = null

    fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val dir = when (event.keyCode) {
            android.view.KeyEvent.KEYCODE_VOLUME_UP -> 1
            android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> -1
            else -> return false
        }
        val active = handler ?: return false
        val isDown = event.action == android.view.KeyEvent.ACTION_DOWN
        val isUp = event.action == android.view.KeyEvent.ACTION_UP
        if (!isDown && !isUp) return false
        return active(dir, isDown)
    }
}

/**
 * MX / Just Player-grade fullscreen Brightness (0%–150%) and Volume (0%–200%) controller:
 * - Direct continuous float accumulation (`0f..1.5f` / `0f..2.0f`) read only in Canvas draw phase.
 * - Throttled Binder IPC: `AudioManager` steps only on integer step change; `LoudnessEnhancer`
 *   only when delta >= 25 mB (0..1500 mB); `WindowManager` brightness only when delta >= 0.008f.
 * - Single `Settings.System` / `AudioManager` read on touch-down, zero queries inside the drag loop.
 */
@Stable
class FullscreenSliders(
    context: Context,
    playerWindow: android.view.Window? = null,
    private val playerProvider: () -> Player? = { null },
    private val isMuted: () -> Boolean = { false },
) {
    enum class Kind { Brightness, Volume }

    private val activity = context.findActivity()
    private val window = playerWindow ?: activity?.window
    private val audio = context.getSystemService(AudioManager::class.java)
    private val maxVolume = audio?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 1

    /** Currently dragged control; null when idle. */
    var active by mutableStateOf<Kind?>(null)
        private set

    /** Continuous level: Brightness 0.0..1.5, Volume 0.0..2.0. */
    var level by mutableFloatStateOf(0f)
        private set

    /** Subtle exposure boost (1.0..1.35) applied at draw phase above 100% brightness. */
    var videoBrightnessBoost by mutableFloatStateOf(1f)
        private set

    var touchedAt by mutableLongStateOf(0L)
        private set
    var shown by mutableStateOf<Kind?>(null)
        private set

    private var persistedBoostBrightness = -1f
    private var persistedVolumeLevel = -1f
    private var lastAppliedHwStep = -1
    private var lastAppliedBoostMb = 0
    private var lastAppliedBrightness = -1f
    private var lastAppliedHdrHeadroom = -1f
    private var lastHdrModeActive = false

    fun begin(kind: Kind): Boolean {
        if (kind == Kind.Volume && (audio == null || audio.isVolumeFixed)) return false
        level = when (kind) {
            Kind.Brightness -> {
                if (persistedBoostBrightness > 1f) persistedBoostBrightness else readInitialBrightnessOnce()
            }
            Kind.Volume -> {
                val mgr = audio ?: return false
                val hwStep = mgr.getStreamVolume(AudioManager.STREAM_MUSIC)
                val boostMb = PlayerAudioEngine.ultraBoostMb
                lastAppliedHwStep = hwStep
                lastAppliedBoostMb = boostMb
                when {
                    boostMb > 0 && hwStep >= maxVolume -> (1f + boostMb / 1500f).coerceIn(1f, 2f)
                    persistedVolumeLevel in 0f..1f &&
                        (persistedVolumeLevel * maxVolume).roundToInt().coerceIn(0, maxVolume) == hwStep ->
                        persistedVolumeLevel
                    else -> hwStep.toFloat() / maxVolume
                }
            }
        }
        active = kind
        shown = kind
        touchedAt = System.nanoTime()
        return true
    }

    /** Accumulates continuous delta directly without step quantization. */
    fun move(deltaLevel: Float, onBoundaryHaptic: (() -> Unit)? = null) {
        val kind = active ?: return
        val cap = if (kind == Kind.Brightness) 1.5f else 2.0f
        val oldLevel = level
        val next = (oldLevel + deltaLevel).coerceIn(0f, cap)
        if (next == oldLevel) return
        level = next
        touchedAt = System.nanoTime()

        val crossedZero = oldLevel > 0.001f && next <= 0.001f
        val crossedHundred = (oldLevel < 1.0f && next >= 1.0f) || (oldLevel > 1.0f && next <= 1.0f)
        val crossedMaxBoost = kind == Kind.Volume && oldLevel < 1.999f && next >= 1.999f
        if (crossedZero || crossedHundred || crossedMaxBoost) {
            onBoundaryHaptic?.invoke()
        }

        when (kind) {
            Kind.Brightness -> applyBrightness(next)
            Kind.Volume -> applyVolume(next)
        }
    }

    fun end() {
        active = null
        touchedAt = System.nanoTime()
    }

    fun hide() {
        if (active == null) shown = null
    }

    /**
     * Steps volume smoothly from hardware volume keys while in Fullscreen, keeping the same
     * continuous HUD & IPC throttling synced while suppressing Android's system volume overlay.
     */
    fun stepVolumeByKey(direction: Int, onBoundaryHaptic: (() -> Unit)? = null): Boolean {
        val mgr = audio ?: return false
        if (mgr.isVolumeFixed || direction == 0) return false
        val hwStep = mgr.getStreamVolume(AudioManager.STREAM_MUSIC)
        val boostMb = PlayerAudioEngine.ultraBoostMb
        lastAppliedHwStep = hwStep
        lastAppliedBoostMb = boostMb

        val current = when {
            shown == Kind.Volume -> level
            boostMb > 0 && hwStep >= maxVolume -> (1f + boostMb / 1500f).coerceIn(1f, 2f)
            persistedVolumeLevel in 0f..1f &&
                (persistedVolumeLevel * maxVolume).roundToInt().coerceIn(0, maxVolume) == hwStep ->
                persistedVolumeLevel
            else -> hwStep.toFloat() / maxVolume
        }

        val next = when {
            current > 1.005f && direction < 0 -> (current - 0.10f).let { if (it <= 1.02f) 1.0f else it }
            current > 1.005f && direction > 0 -> (current + 0.10f).coerceAtMost(2.0f)
            else -> {
                val baseStep = current * maxVolume
                val stepped = if (direction > 0) (baseStep.roundToInt() + 1) else (baseStep.roundToInt() - 1)
                (stepped.coerceIn(0, maxVolume) / maxVolume.toFloat()).coerceIn(0f, 1.0f)
            }
        }

        val crossedZero = current > 0.001f && next <= 0.001f
        val crossedHundred = (current < 1.0f && next >= 1.0f) || (current > 1.0f && next <= 1.0f)
        val crossedMaxBoost = current < 1.999f && next >= 1.999f
        if (crossedZero || crossedHundred || crossedMaxBoost) {
            onBoundaryHaptic?.invoke()
        }

        level = next
        active = null
        shown = Kind.Volume
        touchedAt = System.nanoTime()
        applyVolume(next, forceBoostUpdate = true)
        return true
    }

    private fun applyVolume(volLevel: Float, forceBoostUpdate: Boolean = false) {
        persistedVolumeLevel = volLevel
        val mgr = audio ?: return
        val player = playerProvider()
        if (volLevel <= 1.0f) {
            if (lastAppliedBoostMb != 0) {
                runCatching { PlayerAudioEngine.setUltraBoostMb(0) }
                lastAppliedBoostMb = 0
            }
            val targetStep = (volLevel * maxVolume).roundToInt().coerceIn(0, maxVolume)
            if (targetStep != lastAppliedHwStep) {
                runCatching { mgr.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0) }
                lastAppliedHwStep = targetStep
            }
            if (!isMuted() && player != null && player.volume != 1f) {
                player.volume = 1f
            }
        } else {
            if (lastAppliedHwStep != maxVolume) {
                runCatching { mgr.setStreamVolume(AudioManager.STREAM_MUSIC, maxVolume, 0) }
                lastAppliedHwStep = maxVolume
            }
            if (!isMuted() && player != null && player.volume != 1f) {
                player.volume = 1f
            }
            val boostMb = ((volLevel - 1.0f) * 1500f).roundToInt().coerceIn(0, 1500)
            val significant = forceBoostUpdate ||
                abs(boostMb - lastAppliedBoostMb) >= 25 ||
                (boostMb == 1500 && lastAppliedBoostMb != 1500) ||
                (boostMb == 0 && lastAppliedBoostMb != 0)
            if (significant) {
                runCatching { PlayerAudioEngine.setUltraBoostMb(boostMb) }
                lastAppliedBoostMb = boostMb
            }
        }
    }

    private fun readInitialBrightnessOnce(): Float {
        val own = window?.attributes?.screenBrightness ?: -1f
        lastAppliedBrightness = own
        if (own >= 0f) return toSlider(own)
        val system = runCatching {
            Settings.System.getInt(activity?.contentResolver, Settings.System.SCREEN_BRIGHTNESS)
        }.getOrDefault(128)
        return toSlider((system / 255f).coerceIn(0.01f, 1.0f))
    }

    private fun applyBrightness(slider: Float) {
        val host = window ?: return
        if (slider <= 1.0f) {
            persistedBoostBrightness = -1f
            videoBrightnessBoost = 1f
            val targetWin = fromSlider(slider).coerceIn(0.01f, 1.0f)
            val hitEnd = (slider <= 0.005f && lastAppliedBrightness > 0.012f) ||
                (slider >= 0.995f && lastAppliedBrightness < 0.998f)
            val needsWinUpdate = lastAppliedBrightness < 0f ||
                abs(targetWin - lastAppliedBrightness) >= 0.008f ||
                hitEnd ||
                lastHdrModeActive
            if (needsWinUpdate) {
                host.attributes = host.attributes.apply {
                    screenBrightness = targetWin
                    if (Build.VERSION.SDK_INT >= 34 && lastHdrModeActive) {
                        runCatching { desiredHdrHeadroom = 0f }
                    }
                }
                lastAppliedBrightness = targetWin
                lastAppliedHdrHeadroom = 0f
                if (lastHdrModeActive) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        runCatching { host.colorMode = ActivityInfo.COLOR_MODE_DEFAULT }
                    }
                    lastHdrModeActive = false
                }
            }
        } else {
            persistedBoostBrightness = slider
            val extraFrac = ((slider - 1.0f) / 0.5f).coerceIn(0f, 1f)
            videoBrightnessBoost = 1f + extraFrac * 0.35f
            val targetHeadroom = 1f + extraFrac * 2f
            val needScreen = lastAppliedBrightness < 0.999f
            val needHeadroom = Build.VERSION.SDK_INT >= 34 &&
                (lastAppliedHdrHeadroom < 0f || abs(targetHeadroom - lastAppliedHdrHeadroom) >= 0.05f)
            if (needScreen || needHeadroom || !lastHdrModeActive) {
                host.attributes = host.attributes.apply {
                    screenBrightness = 1.0f
                    if (Build.VERSION.SDK_INT >= 34) {
                        runCatching { desiredHdrHeadroom = targetHeadroom }
                    }
                }
                lastAppliedBrightness = 1.0f
                lastAppliedHdrHeadroom = targetHeadroom
                if (!lastHdrModeActive && Build.VERSION.SDK_INT >= 34) {
                    runCatching { host.colorMode = ActivityInfo.COLOR_MODE_HDR }
                    lastHdrModeActive = true
                }
            }
        }
    }

    /** Cleanly resets window brightness, HDR override, video brightness boost, and Ultra Volume boost. */
    fun releaseAll() {
        persistedBoostBrightness = -1f
        persistedVolumeLevel = -1f
        videoBrightnessBoost = 1f
        lastAppliedHwStep = -1
        lastAppliedBoostMb = 0
        lastAppliedBrightness = -1f
        lastAppliedHdrHeadroom = -1f
        lastHdrModeActive = false
        runCatching { PlayerAudioEngine.setUltraBoostMb(0) }
        if (!isMuted()) playerProvider()?.volume = 1f
        val host = window ?: return
        host.attributes = host.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            if (Build.VERSION.SDK_INT >= 34) {
                runCatching { desiredHdrHeadroom = 0f }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { host.colorMode = ActivityInfo.COLOR_MODE_DEFAULT }
        }
    }
}

private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (true) {
        when (current) {
            is Activity -> return current
            is android.content.ContextWrapper -> current = current.baseContext
            else -> return null
        }
    }
}

private const val CurveR = 0.5f
private const val CurveA = 0.17883277f
private const val CurveB = 0.28466892f
private const val CurveC = 0.55991073f

internal fun toSlider(linear: Float): Float {
    val n = linear.coerceIn(0f, 1f) * 12f
    val g = if (n <= 1f) sqrt(n) * CurveR else CurveA * ln(n - CurveB) + CurveC
    return g.coerceIn(0f, 1f)
}

internal fun fromSlider(slider: Float): Float {
    val g = slider.coerceIn(0f, 1f)
    val n = if (g <= CurveR) (g / CurveR) * (g / CurveR) else exp((g - CurveC) / CurveA) + CurveB
    return (n / 12f).coerceIn(0f, 1f)
}

/** Dragging 58% of the player height sweeps cleanly from 0% -> 100%. */
private const val FullSweepHeightShare = 0.58f
private const val LeftZoneMax = 0.34f
private const val RightZoneMin = 0.66f
private val TopEdgeGuard = 36.dp
private val BottomEdgeGuard = 40.dp
private val SideEdgeGuard = 16.dp
private val AxisLockSlop = 8.dp
private const val VerticalDominanceRatio = 1.25f
private const val ExitDistancePx = 120f
private const val ExitFlick = 1400f

@Composable
fun rememberFullscreenSliders(
    playerProvider: () -> Player? = { null },
    isMuted: () -> Boolean = { false },
): FullscreenSliders {
    val context = LocalContext.current
    val playerWindow = LocalPlayerWindow.current
    val sliders = remember(context, playerWindow) {
        FullscreenSliders(context, playerWindow, playerProvider, isMuted)
    }
    DisposableEffect(sliders) { onDispose { sliders.releaseAll() } }
    LaunchedEffect(sliders.touchedAt, sliders.active) {
        if (sliders.active == null && sliders.shown != null) {
            delay(650L)
            sliders.hide()
        }
    }
    return sliders
}

/**
 * Raw 120Hz pointer gesture engine for fullscreen gestures:
 * - Left zone (`16dp .. 34%`): Brightness (`0%..150%`).
 * - Right zone (`66% .. width - 16dp`): Volume (`0%..200%`).
 * - Center zone: swipe down to exit fullscreen.
 * - Bottom edge swipe up: "More videos" drawer.
 * - Zoomed past fillScale: single-finger pan.
 * - Multi-touch / locked state: aborts immediately for 8x pinch-to-zoom or Lock Screen.
 */
fun Modifier.fullscreenGestures(
    sliders: FullscreenSliders,
    isLocked: () -> Boolean = { false },
    isZoomed: () -> Boolean = { false },
    isPinching: () -> Boolean = { false },
    onPan: (Offset) -> Unit = {},
    onSwipeUpBottom: () -> Unit = {},
    onPull: (Float) -> Unit,
    onSwipeDown: () -> Unit,
    onBoundaryHaptic: () -> Unit = {},
) = pointerInput(sliders) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        if (isLocked() || isPinching()) return@awaitEachGesture

        val topGuardPx = TopEdgeGuard.toPx()
        val bottomGuardPx = BottomEdgeGuard.toPx()
        val sideGuardPx = SideEdgeGuard.toPx()
        val bottomMoreVideosZonePx = 64.dp.toPx()
        val lockSlopPx = AxisLockSlop.toPx()

        // Bottom-edge upward swipe opens the fullscreen "More videos" drawer cleanly.
        if (!isZoomed() && down.position.y >= size.height - bottomMoreVideosZonePx) {
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            var pulledUp = 0f
            var lockedUp = false
            var cancelled = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Main)
                if (isLocked() || isPinching() || event.changes.count { it.pressed } >= 2) {
                    cancelled = true
                    break
                }
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                tracker.addPosition(change.uptimeMillis, change.position)
                if (!lockedUp) {
                    val dx = change.position.x - down.position.x
                    val dy = change.position.y - down.position.y
                    if (hypot(dx, dy) >= lockSlopPx) {
                        if (dy < 0f && abs(dy) > abs(dx) * VerticalDominanceRatio) {
                            lockedUp = true
                            pulledUp = -dy
                            change.consume()
                        } else {
                            cancelled = true
                            break
                        }
                    }
                } else {
                    pulledUp += -change.positionChange().y
                    change.consume()
                }
            }
            if (!cancelled && lockedUp && (pulledUp > 48.dp.toPx() || tracker.calculateVelocity().y < -ExitFlick)) {
                onSwipeUpBottom()
            }
            return@awaitEachGesture
        }

        // Ignore touches starting inside Android system gesture/status/navigation edge zones.
        if (down.position.y < topGuardPx || down.position.y > size.height - bottomGuardPx) {
            return@awaitEachGesture
        }

        // Zoomed single-finger pan takes priority cleanly over sliders and exit swipe.
        if (isZoomed()) {
            var over = Offset.Zero
            val start = awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
                if (!isPinching()) {
                    change.consume()
                    over = overSlop
                }
            } ?: return@awaitEachGesture
            if (isPinching()) return@awaitEachGesture
            onPan(over)
            drag(start.id) { change ->
                if (isPinching() || change.isConsumed) return@drag
                onPan(change.positionChange())
                change.consume()
            }
            return@awaitEachGesture
        }

        val w = size.width.toFloat().coerceAtLeast(1f)
        val x = down.position.x
        val kind = when {
            x >= sideGuardPx && x <= w * LeftZoneMax -> FullscreenSliders.Kind.Brightness
            x >= w * RightZoneMin && x <= w - sideGuardPx -> FullscreenSliders.Kind.Volume
            x > w * LeftZoneMax && x < w * RightZoneMin -> null // Center exit swipe zone
            else -> return@awaitEachGesture // Outer 16dp Android back-swipe guard
        }

        // Lock cleanly into vertical drag once distance >= 8dp AND |dy| > |dx| * 1.25f.
        var verticalLocked = false
        var initialDeltaY = 0f
        var activeChange = down
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Main)
            if (isLocked() || isPinching() || event.changes.count { it.pressed } >= 2) {
                return@awaitEachGesture
            }
            val change = event.changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
            if (!change.pressed) return@awaitEachGesture
            if (change.isConsumed) return@awaitEachGesture
            val dx = change.position.x - down.position.x
            val dy = change.position.y - down.position.y
            if (hypot(dx, dy) >= lockSlopPx) {
                if (abs(dy) > abs(dx) * VerticalDominanceRatio) {
                    verticalLocked = true
                    initialDeltaY = dy
                    activeChange = change
                    change.consume()
                }
                break
            }
        }
        if (!verticalLocked) return@awaitEachGesture

        val sensitivitySpanPx = (size.height * FullSweepHeightShare).coerceAtLeast(1f)
        if (kind != null && sliders.begin(kind)) {
            try {
                sliders.move(-initialDeltaY / sensitivitySpanPx, onBoundaryHaptic)
                var prevPos = activeChange.position
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    if (isLocked() || isPinching() || event.changes.count { it.pressed } >= 2) {
                        break
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    val deltaY = change.position.y - prevPos.y
                    prevPos = change.position
                    change.consume()
                    if (deltaY != 0f) {
                        sliders.move(-deltaY / sensitivitySpanPx, onBoundaryHaptic)
                    }
                }
            } finally {
                sliders.end()
            }
        } else if (kind == null) {
            val tracker = VelocityTracker()
            tracker.addPosition(activeChange.uptimeMillis, activeChange.position)
            var pulled = initialDeltaY.coerceAtLeast(0f)
            onPull(pulled)
            var prevPos = activeChange.position
            var completedCleanly = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    if (isLocked() || isPinching() || event.changes.count { it.pressed } >= 2) {
                        break
                    }
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (!change.pressed) {
                        completedCleanly = true
                        break
                    }
                    val deltaY = change.position.y - prevPos.y
                    prevPos = change.position
                    pulled = (pulled + deltaY).coerceAtLeast(0f)
                    onPull(pulled)
                    change.consume()
                }
            } finally {
                onPull(0f)
            }
            if (completedCleanly &&
                !isLocked() &&
                !isPinching() &&
                (pulled > ExitDistancePx || tracker.calculateVelocity().y > ExitFlick)
            ) {
                onSwipeDown()
            }
        }
    }
}

private val HudPillBg = Color(0xCC141416)
private val HudPillBorder = Color.White.copy(alpha = 0.14f)
private val UltraAmber = Color(0xFFFFB300)
private val UltraVolumeAccent = Color(0xFFFF6D00)

/**
 * Draw-phase 120Hz MX / Just Player-style Brightness (0–150%) and Volume (0–200%) HUD capsule.
 * Reads [valueProvider] strictly inside `Canvas` so dragging runs with zero recomposition lag.
 */
@Composable
fun BoxScope.BrightnessVolumeHud(
    sliders: FullscreenSliders,
    valueProvider: () -> Float = { sliders.level },
) {
    val reduced = rememberReducedMotion()
    val kind = sliders.shown
    val alpha by animateFloatAsState(
        targetValue = if (kind != null) 1f else 0f,
        animationSpec = if (reduced) tween(0) else tween(if (kind != null) 90 else 250, easing = Motion.Emphasized),
        label = "brightnessVolumeHud",
    )
    var side by remember { mutableStateOf(FullscreenSliders.Kind.Brightness) }
    if (kind != null) side = kind
    if (alpha <= 0.005f) return

    val maxRange = if (side == FullscreenSliders.Kind.Brightness) 1.5f else 2.0f
    val accentColor = if (side == FullscreenSliders.Kind.Brightness) UltraAmber else UltraVolumeAccent
    val iconTier by remember(side) {
        derivedStateOf {
            val v = valueProvider()
            when (side) {
                FullscreenSliders.Kind.Brightness -> when {
                    v > 1.005f -> 3
                    v < 0.34f -> 0
                    v < 0.67f -> 1
                    else -> 2
                }
                FullscreenSliders.Kind.Volume -> when {
                    v <= 0.005f -> 0
                    v > 1.005f -> 3
                    v < 0.5f -> 1
                    else -> 2
                }
            }
        }
    }
    val icon = when (side) {
        FullscreenSliders.Kind.Brightness -> when (iconTier) {
            0 -> SfIcons.BrightnessLow
            1 -> SfIcons.BrightnessMedium
            else -> SfIcons.BrightnessHigh
        }
        FullscreenSliders.Kind.Volume -> when (iconTier) {
            0 -> SfIcons.VolumeOff
            1 -> SfIcons.VolumeDown
            else -> SfIcons.VolumeUp
        }
    }
    val iconTint = if (iconTier == 3) accentColor else Color.White

    val textMeasurer = rememberTextMeasurer(cacheSize = 16)
    val pctTextStyle = remember {
        TextStyle(
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            fontFeatureSettings = "tnum",
        )
    }
    val shape = remember { RoundedCornerShape(22.dp) }

    Column(
        modifier = Modifier
            .align(if (side == FullscreenSliders.Kind.Brightness) Alignment.CenterStart else Alignment.CenterEnd)
            .windowInsetsPadding(WindowInsets.displayCutout)
            .padding(horizontal = 34.dp)
            .width(44.dp)
            .height(180.dp)
            .graphicsLayer { this.alpha = alpha }
            .clip(shape)
            .background(HudPillBg, shape)
            .border(0.8.dp, HudPillBorder, shape)
            .padding(vertical = 12.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(20.dp),
        )

        // Vertical 6dp track drawn purely in Canvas draw phase
        Canvas(
            modifier = Modifier
                .width(12.dp)
                .weight(1f)
                .padding(vertical = 8.dp),
        ) {
            val v = valueProvider().coerceIn(0f, maxRange)
            val totalFrac = (v / maxRange).coerceIn(0f, 1f)
            val baseMarkFrac = 1.0f / maxRange
            val trackW = 6.dp.toPx().coerceAtMost(size.width)
            val trackX = (size.width - trackW) * 0.5f
            val r = CornerRadius(trackW * 0.5f)

            drawRoundRect(
                color = Color.White.copy(alpha = 0.22f),
                topLeft = Offset(trackX, 0f),
                size = Size(trackW, size.height),
                cornerRadius = r,
            )

            val baseFillFrac = totalFrac.coerceAtMost(baseMarkFrac)
            val baseH = size.height * baseFillFrac
            if (baseH > 0f) {
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(trackX, size.height - baseH),
                    size = Size(trackW, baseH),
                    cornerRadius = r,
                )
            }

            if (totalFrac > baseMarkFrac) {
                val ultraH = size.height * (totalFrac - baseMarkFrac)
                val baseTop = size.height * (1f - baseMarkFrac)
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(trackX, baseTop - ultraH),
                    size = Size(trackW, ultraH),
                    cornerRadius = r,
                )
            }

            // Hairline notch marking the 100% boundary
            val notchY = size.height * (1f - baseMarkFrac)
            drawLine(
                color = Color.White.copy(alpha = 0.6f),
                start = Offset(trackX - 2.dp.toPx(), notchY),
                end = Offset(trackX + trackW + 2.dp.toPx(), notchY),
                strokeWidth = 1.2.dp.toPx(),
            )
        }

        // Tabular percentage drawn purely in Canvas draw phase (0 recompositions)
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(16.dp),
        ) {
            val v = valueProvider().coerceIn(0f, maxRange)
            val pct = (v * 100f).roundToInt().coerceIn(0, (maxRange * 100f).toInt())
            val color = if (pct > 100) accentColor else Color.White
            val measured = textMeasurer.measure(
                text = "${pct}%",
                style = pctTextStyle,
                maxLines = 1,
            )
            val tx = (size.width - measured.size.width) * 0.5f
            val ty = (size.height - measured.size.height) * 0.5f
            drawText(
                textLayoutResult = measured,
                color = color,
                topLeft = Offset(tx, ty),
            )
        }
    }
}

/** Legacy alias retained for callers expecting [SliderLevel]. */
@Composable
fun BoxScope.SliderLevel(sliders: FullscreenSliders) {
    BrightnessVolumeHud(sliders = sliders, valueProvider = { sliders.level })
}
