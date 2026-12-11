package com.yuno

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.yuno.icons.SfIcons
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * VLC-smooth fullscreen Brightness (0%–150% Ultra) and Volume (0%–200% Ultra) controller:
 * - Continuous float tracking starting seamlessly from current real brightness/volume on touch-down.
 * - Volume 0%–100% smoothly interpolates ExoPlayer's `volume` between integer hardware AudioManager steps;
 *   101%–200% locks hardware stream max and drives PlaybackService's `LoudnessEnhancer` up to +1200 mB.
 * - Brightness 0%–100% smoothly maps onto Android's perceptual window brightness curve;
 *   101%–150% enables Android 14+ HDR peak headroom and applies a subtle video gain boost (1.0x–1.35x).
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

    /** Subtle real-time exposure boost (1.0..1.35) applied to video frames above 100% brightness. */
    var videoBrightnessBoost by mutableFloatStateOf(1f)
        private set

    var touchedAt by mutableStateOf(0L)
        private set
    var shown by mutableStateOf<Kind?>(null)
        private set

    private var persistedBoostBrightness = -1f
    private var persistedVolumeLevel = -1f
    private var lastAppliedHwVolume = -1

    fun begin(kind: Kind): Boolean {
        if (kind == Kind.Volume && (audio == null || audio.isVolumeFixed)) return false
        level = when (kind) {
            Kind.Brightness -> if (persistedBoostBrightness > 1f) persistedBoostBrightness else currentBrightness()
            Kind.Volume -> {
                val boost = PlayerAudioEngine.ultraBoostMb
                val hwStep = audio!!.getStreamVolume(AudioManager.STREAM_MUSIC)
                lastAppliedHwVolume = hwStep
                when {
                    boost > 0 -> (1f + boost / 1200f).coerceIn(1f, 2f)
                    persistedVolumeLevel in 0f..1f && ceil((persistedVolumeLevel * maxVolume).toDouble()).toInt().coerceIn(0, maxVolume) == hwStep ->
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

    /** Applies continuous delta fraction without quantization snapping. */
    fun move(fraction: Float) {
        val kind = active ?: return
        val cap = if (kind == Kind.Brightness) 1.5f else 2.0f
        level = (level + fraction).coerceIn(0f, cap)
        touchedAt = System.nanoTime()
        when (kind) {
            Kind.Brightness -> applyBrightness(level)
            Kind.Volume -> applyVolume(level)
        }
    }

    fun end() {
        active = null
        touchedAt = System.nanoTime()
    }

    fun hide() {
        if (active == null) shown = null
    }

    private fun applyVolume(volLevel: Float) {
        persistedVolumeLevel = volLevel
        val mgr = audio ?: return
        val player = playerProvider()
        if (volLevel <= 1.0f) {
            PlayerAudioEngine.setUltraBoostMb(0)
            val exactStep = volLevel * maxVolume
            val hwStep = ceil(exactStep.toDouble()).toInt().coerceIn(0, maxVolume)
            if (hwStep != lastAppliedHwVolume || hwStep != mgr.getStreamVolume(AudioManager.STREAM_MUSIC)) {
                mgr.setStreamVolume(AudioManager.STREAM_MUSIC, hwStep, 0)
                lastAppliedHwVolume = hwStep
            }
            if (!isMuted()) {
                val fine = if (hwStep <= 0) 0f else (exactStep / hwStep).coerceIn(0.05f, 1f)
                player?.volume = fine
            }
        } else {
            if (lastAppliedHwVolume != maxVolume || mgr.getStreamVolume(AudioManager.STREAM_MUSIC) != maxVolume) {
                mgr.setStreamVolume(AudioManager.STREAM_MUSIC, maxVolume, 0)
                lastAppliedHwVolume = maxVolume
            }
            if (!isMuted()) player?.volume = 1f
            val boostMb = ((volLevel - 1.0f) * 1200f).roundToInt().coerceIn(0, 1200)
            PlayerAudioEngine.setUltraBoostMb(boostMb)
        }
    }

    private fun currentBrightness(): Float {
        val own = window?.attributes?.screenBrightness ?: -1f
        if (own >= 0f) return toSlider(own)
        val system = runCatching { Settings.System.getInt(activity?.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128)
        return toSlider(((system - 1) / 254f).coerceIn(0f, 1f))
    }

    private fun applyBrightness(slider: Float) {
        val host = window ?: return
        if (slider <= 1.0f) {
            persistedBoostBrightness = -1f
            videoBrightnessBoost = 1f
            host.attributes = host.attributes.apply {
                screenBrightness = fromSlider(slider).coerceAtLeast(0.002f)
                if (Build.VERSION.SDK_INT >= 34) {
                    runCatching { desiredHdrHeadroom = 0f }
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching { host.colorMode = ActivityInfo.COLOR_MODE_DEFAULT }
            }
        } else {
            persistedBoostBrightness = slider
            val extraFrac = ((slider - 1.0f) / 0.5f).coerceIn(0f, 1f)
            videoBrightnessBoost = 1f + extraFrac * 0.35f
            host.attributes = host.attributes.apply {
                screenBrightness = 1.0f
                if (Build.VERSION.SDK_INT >= 34) {
                    runCatching { desiredHdrHeadroom = 1f + extraFrac * 2f }
                }
            }
            if (Build.VERSION.SDK_INT >= 34) {
                runCatching { host.colorMode = ActivityInfo.COLOR_MODE_HDR }
            }
        }
    }

    /** Cleanly resets window brightness, HDR override, video brightness boost, and Ultra Volume boost. */
    fun releaseAll() {
        persistedBoostBrightness = -1f
        persistedVolumeLevel = -1f
        videoBrightnessBoost = 1f
        PlayerAudioEngine.setUltraBoostMb(0)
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

private const val SwipeRangeShare = 0.45f
private const val SideShare = 0.36f
private val EdgeGuard = 28.dp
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
            delay(900)
            sliders.hide()
        }
    }
    return sliders
}

/**
 * Fullscreen vertical drag gestures:
 * - Left third: VLC-smooth Brightness (`0%..150%` Ultra).
 * - Right third: VLC-smooth Volume (`0%..200%` Ultra).
 * - Center: swipe down to exit fullscreen.
 * - When zoomed past `fillScale`, single-finger drags pan the zoomed video instead.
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
) = pointerInput(sliders) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = true)
        if (isLocked() || isPinching()) return@awaitEachGesture
        val guard = EdgeGuard.toPx()
        val bottomEdgeZone = 64.dp.toPx()
        if (!isZoomed() && down.position.y >= size.height - bottomEdgeZone) {
            var over = 0f
            val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                if (!isLocked() && !isPinching() && overSlop < 0f) {
                    change.consume()
                    over = overSlop
                }
            } ?: return@awaitEachGesture
            if (over < 0f && !isLocked() && !isPinching()) {
                val tracker = VelocityTracker()
                tracker.addPosition(start.uptimeMillis, start.position)
                var pulledUp = -over
                val finished = verticalDrag(start.id) { change ->
                    if (isLocked() || isPinching()) return@verticalDrag
                    tracker.addPosition(change.uptimeMillis, change.position)
                    pulledUp += -change.positionChange().y
                    change.consume()
                }
                if (finished && (pulledUp > 48.dp.toPx() || tracker.calculateVelocity().y < -ExitFlick)) {
                    onSwipeUpBottom()
                }
            }
            return@awaitEachGesture
        }
        if (down.position.y < guard || down.position.y > size.height - guard) return@awaitEachGesture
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
        val x = down.position.x / size.width
        val kind = when {
            x < SideShare -> FullscreenSliders.Kind.Brightness
            x > 1f - SideShare -> FullscreenSliders.Kind.Volume
            else -> null
        }
        var over = 0f
        val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
            if (!isPinching()) {
                change.consume()
                over = overSlop
            }
        } ?: return@awaitEachGesture
        if (isPinching()) return@awaitEachGesture
        val range = (size.height * SwipeRangeShare).coerceAtLeast(1f)
        if (kind != null && sliders.begin(kind)) {
            val scale = if (kind == FullscreenSliders.Kind.Brightness) 1.5f else 2.0f
            sliders.move((-over / range) * scale)
            try {
                verticalDrag(start.id) { change ->
                    if (isPinching()) return@verticalDrag
                    sliders.move((-change.positionChange().y / range) * scale)
                    change.consume()
                }
            } finally {
                sliders.end()
            }
        } else {
            val tracker = VelocityTracker()
            tracker.addPosition(start.uptimeMillis, start.position)
            var pulled = over.coerceAtLeast(0f)
            onPull(pulled)
            val finished = try {
                verticalDrag(start.id) { change ->
                    if (isPinching()) return@verticalDrag
                    tracker.addPosition(change.uptimeMillis, change.position)
                    pulled = (pulled + change.positionChange().y).coerceAtLeast(0f)
                    onPull(pulled)
                    change.consume()
                }
            } finally {
                onPull(0f)
            }
            if (finished && !isPinching() && (pulled > ExitDistancePx || tracker.calculateVelocity().y > ExitFlick)) onSwipeDown()
        }
    }
}

private val UltraAmber = Color(0xFFFFB300)
private val UltraVolumeAccent = Color(0xFFFF6D00)

/** VLC-style translucent HUD capsule showing icon, smooth vertical progress bar, exact %, and ULTRA tag. */
@Composable
fun BoxScope.SliderLevel(sliders: FullscreenSliders) {
    val reduced = rememberReducedMotion()
    val kind = sliders.shown
    val alpha by animateFloatAsState(
        if (kind != null) 1f else 0f,
        if (reduced) tween(0) else tween(if (kind != null) 100 else 260, easing = Motion.Emphasized),
        label = "sliderLevel",
    )
    var side by remember { mutableStateOf(FullscreenSliders.Kind.Brightness) }
    if (kind != null) side = kind
    if (alpha <= 0f) return
    val level = sliders.level
    val maxRange = if (side == FullscreenSliders.Kind.Brightness) 1.5f else 2.0f
    val pct = (level * 100f).roundToInt().coerceIn(0, (maxRange * 100f).toInt())
    val isUltra = pct > 100
    val accent = when {
        !isUltra -> Color.White
        side == FullscreenSliders.Kind.Brightness -> UltraAmber
        else -> UltraVolumeAccent
    }
    val icon = when (side) {
        FullscreenSliders.Kind.Brightness -> when {
            level < 0.34f -> SfIcons.BrightnessLow
            level < 0.67f -> SfIcons.BrightnessMedium
            else -> SfIcons.BrightnessHigh
        }
        FullscreenSliders.Kind.Volume -> when {
            level <= 0.005f -> SfIcons.VolumeOff
            level < 0.5f -> SfIcons.VolumeDown
            else -> SfIcons.VolumeUp
        }
    }
    Column(
        Modifier
            .align(if (side == FullscreenSliders.Kind.Brightness) Alignment.CenterStart else Alignment.CenterEnd)
            .windowInsetsPadding(WindowInsets.displayCutout)
            .padding(horizontal = 36.dp)
            .graphicsLayer { this.alpha = alpha }
            .clip(RoundedCornerShape(22.dp))
            .background(Color.Black.copy(alpha = 0.64f))
            .padding(horizontal = 12.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "${pct}%",
            color = accent,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
        Box(
            Modifier
                .width(7.dp)
                .height(136.dp)
                .drawBehind {
                    val r = CornerRadius(size.width / 2f)
                    drawRoundRect(Color.White.copy(alpha = 0.24f), cornerRadius = r)
                    val totalFrac = (level / maxRange).coerceIn(0f, 1f)
                    val baseMarkFrac = 1.0f / maxRange
                    val baseFillFrac = totalFrac.coerceAtMost(baseMarkFrac)
                    val baseH = size.height * baseFillFrac
                    if (baseH > 0f) {
                        drawRoundRect(
                            color = Color.White,
                            topLeft = Offset(0f, size.height - baseH),
                            size = Size(size.width, baseH),
                            cornerRadius = r,
                        )
                    }
                    if (totalFrac > baseMarkFrac) {
                        val ultraH = size.height * (totalFrac - baseMarkFrac)
                        val baseTop = size.height * (1f - baseMarkFrac)
                        drawRoundRect(
                            color = accent,
                            topLeft = Offset(0f, baseTop - ultraH),
                            size = Size(size.width, ultraH),
                            cornerRadius = r,
                        )
                    }
                    // Subtle tick mark at 100% boundary.
                    val tickY = size.height * (1f - baseMarkFrac)
                    drawLine(
                        Color.White.copy(alpha = 0.55f),
                        start = Offset(-2.dp.toPx(), tickY),
                        end = Offset(size.width + 2.dp.toPx(), tickY),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                },
        )
        Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
        if (isUltra) {
            Text(
                text = if (side == FullscreenSliders.Kind.Volume) "MAX+" else "ULTRA",
                color = accent,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.5.sp,
                maxLines = 1,
            )
        }
    }
}
