package com.yuno

import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.TextureView
import android.view.View
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Priority slots for video playback surfaces.
 * Only the single highest-priority active surface owns [Player.setVideoSurface].
 */
enum class VideoSurfaceSlot(val priority: Int) {
    MINI_PLAYER(1),
    PORTRAIT(2),
    FULLSCREEN(3),
    PIP(4),
}

/** Provides the active app video surface for a given [VideoSurfaceSlot]. */
val LocalVideoSurface = androidx.compose.runtime.staticCompositionLocalOf<@Composable (VideoSurfaceSlot, Modifier) -> Unit> {
    { slot, m -> VideoSurface(null, slot, m) }
}

/** Draws nothing: where the video must not show (picture-in-picture shows it elsewhere). */
val NoVideoSurface: @Composable (VideoSurfaceSlot, Modifier) -> Unit = { _, _ -> }

/**
 * Centralized single-owner coordinator for Media3 video surfaces.
 *
 * Each [VideoSurface] owns its own native [TextureView], [SurfaceTexture], and [Surface] inside its
 * own Android Window instead of moving a single [SurfaceTexture] across windows.
 * Only the highest-priority active & available slot binds `player.setVideoSurface(mySurface)`.
 * Releasing or destroying a surface clears ONLY that exact surface (`player.clearVideoSurface(surface)`)
 * and immediately promotes the next waiting active surface.
 */
object VideoSurfaceCoordinator {
    private class Entry(
        val ownerId: Long,
        val slot: VideoSurfaceSlot,
        val view: TextureView,
        var surface: Surface?,
    )

    private var nextId = 1L
    private val entries = LinkedHashMap<Long, Entry>()
    private var currentPlayer: Player? = null
    private var boundOwnerId: Long? = null
    private var boundSurface: Surface? = null
    private var boundPlayer: Player? = null

    fun nextOwnerId(): Long = nextId++

    fun setPlayer(player: Player?) {
        if (currentPlayer === player) return
        val oldSurface = boundSurface
        val oldPlayer = boundPlayer
        if (oldPlayer != null && oldSurface != null) {
            runCatching { oldPlayer.clearVideoSurface(oldSurface) }
        }
        currentPlayer = player
        boundOwnerId = null
        boundSurface = null
        boundPlayer = null
        syncActiveSurface(force = true)
    }

    fun register(ownerId: Long, slot: VideoSurfaceSlot, view: TextureView, surface: Surface) {
        if (!surface.isValid) return
        entries[ownerId] = Entry(ownerId, slot, view, surface)
        syncActiveSurface(force = false)
    }

    fun unregister(ownerId: Long, surface: Surface?, view: TextureView?) {
        val existing = entries[ownerId]
        val removedSurface = surface ?: existing?.surface
        if (existing != null && (view == null || existing.view === view)) {
            entries.remove(ownerId)
        }
        val wasBound = (boundOwnerId == ownerId) || (removedSurface != null && boundSurface === removedSurface)
        if (!wasBound) return

        val next = pickHighestPriority()
        if (next != null) {
            // Seamlessly hot-swap MediaCodec to the replacement surface with zero null gap.
            bind(next, force = true)
            return
        }

        val activePlayer = boundPlayer ?: currentPlayer
        if (activePlayer != null && removedSurface != null) {
            runCatching { activePlayer.clearVideoSurface(removedSurface) }
        }
        boundOwnerId = null
        boundSurface = null
        boundPlayer = null
    }

    /** Re-asserts that the highest-priority active surface is bound to ExoPlayer. */
    fun reassert(player: Player? = currentPlayer) {
        if (player != null) currentPlayer = player
        syncActiveSurface(force = true)
    }

    fun onSurfaceFrameRendered(ownerId: Long) {
        AvSync.onFrameDrawn()
        VideoTopSampler.onVideoFrame()
        if (boundOwnerId == ownerId || boundOwnerId == null) {
            HeldFrame.clear()
        }
    }

    private fun pickHighestPriority(): Entry? = entries.values
        .filter { it.surface?.isValid == true && it.view.isAvailable }
        .maxWithOrNull(compareBy<Entry> { it.slot.priority }.thenBy { it.ownerId })

    private fun syncActiveSurface(force: Boolean) {
        val next = pickHighestPriority() ?: return
        bind(next, force = force)
    }

    private fun bind(entry: Entry, force: Boolean) {
        val surface = entry.surface?.takeIf { it.isValid } ?: return
        val player = currentPlayer
        val sameBinding = boundOwnerId == entry.ownerId && boundSurface === surface && boundPlayer === player
        if (sameBinding && !force) return

        val surfaceChanged = boundSurface !== surface
        boundOwnerId = entry.ownerId
        boundSurface = surface
        boundPlayer = player
        if (surfaceChanged) {
            AvSync.reset()
        }
        if (player != null) {
            runCatching { player.setVideoSurface(surface) }
        }
    }

    private fun activeView(): TextureView? {
        val bound = boundOwnerId?.let { entries[it] }?.view?.takeIf { it.isAvailable && it.width >= 2 && it.height >= 2 }
        return bound ?: pickHighestPriority()?.view?.takeIf { it.isAvailable && it.width >= 2 && it.height >= 2 }
    }

    /** Captures the currently displayed frame so a handoff never falls back to a stale poster. */
    fun captureFrame() {
        val view = activeView() ?: return
        val edge = max(view.width, view.height)
        val scale = min(1f, 1080f / edge)
        val w = (view.width * scale).roundToInt().coerceAtLeast(1)
        val h = (view.height * scale).roundToInt().coerceAtLeast(1)
        val shot = runCatching { view.getBitmap(w, h) }.getOrNull() ?: return
        HeldFrame.show(shot.asImageBitmap())
    }

    /** Top [statusBarPx] strip used for blurred status-bar edge blending. */
    fun captureStatusStrip(statusBarPx: Int): Bitmap? {
        val view = activeView() ?: return null
        if (statusBarPx <= 0) return null
        val edge = max(view.width, view.height)
        val scale = min(1f, 240f / edge)
        val sampleWidth = (view.width * scale).roundToInt().coerceAtLeast(1)
        val fullH = (sampleWidth.toLong() * view.height / view.width).toInt().coerceAtLeast(1)
        val full = runCatching { view.getBitmap(sampleWidth, fullH) }.getOrNull() ?: return null
        val bandH = (fullH.toLong() * statusBarPx / view.height).toInt().coerceIn(1, fullH)
        val strip = Bitmap.createBitmap(full, 0, 0, sampleWidth, bandH)
        if (full !== strip) full.recycle()
        val matrix = Matrix().apply { postScale(1f, -1f, strip.width / 2f, bandH / 2f) }
        return Bitmap.createBitmap(strip, 0, 0, strip.width, bandH, matrix, true).also {
            if (it !== strip) strip.recycle()
        }
    }
}

/**
 * Independent [TextureView] slot backed by its own [SurfaceTexture] and [Surface],
 * coordinated exclusively via [VideoSurfaceCoordinator].
 */
@Composable
fun VideoSurface(player: Player?, slot: VideoSurfaceSlot, modifier: Modifier = Modifier) {
    val ownerId = remember(slot) { VideoSurfaceCoordinator.nextOwnerId() }
    var viewRef by remember(ownerId) { mutableStateOf<TextureView?>(null) }
    var surfaceRef by remember(ownerId) { mutableStateOf<Surface?>(null) }

    LaunchedEffect(player) {
        VideoSurfaceCoordinator.setPlayer(player)
    }

    DisposableEffect(ownerId, slot, player) {
        VideoSurfaceCoordinator.setPlayer(player)
        val view = viewRef
        val surface = surfaceRef
        if (view != null && surface != null && surface.isValid && view.isAvailable && view.isAttachedToWindow) {
            VideoSurfaceCoordinator.register(ownerId, slot, view, surface)
        }
        onDispose {
            VideoSurfaceCoordinator.unregister(ownerId, surfaceRef, viewRef)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            TextureView(context).apply {
                viewRef = this
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                        val previous = surfaceRef
                        val fresh = Surface(st)
                        surfaceRef = fresh
                        if (previous != null && previous !== fresh) {
                            VideoSurfaceCoordinator.unregister(ownerId, previous, this@apply)
                            runCatching { previous.release() }
                        }
                        VideoSurfaceCoordinator.register(ownerId, slot, this@apply, fresh)
                    }

                    override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                        val s = surfaceRef
                        if (s != null && s.isValid && isAvailable) {
                            VideoSurfaceCoordinator.register(ownerId, slot, this@apply, s)
                        }
                    }

                    override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                        val old = surfaceRef
                        surfaceRef = null
                        VideoSurfaceCoordinator.unregister(ownerId, old, this@apply)
                        runCatching { old?.release() }
                        return true
                    }

                    override fun onSurfaceTextureUpdated(st: SurfaceTexture) {
                        VideoSurfaceCoordinator.onSurfaceFrameRendered(ownerId)
                    }
                }
                addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        val s = surfaceRef
                        if (s != null && s.isValid && isAvailable) {
                            VideoSurfaceCoordinator.register(ownerId, slot, this@apply, s)
                        }
                    }

                    override fun onViewDetachedFromWindow(v: View) {
                        // Detach ownership immediately so lower/waiting surfaces can promote without waiting.
                        VideoSurfaceCoordinator.unregister(ownerId, surfaceRef, this@apply)
                    }
                })
            }
        },
    )
}

/** Last captured video frame, auto-cleared on first live frame or after a 250ms fail-safe timeout. */
object HeldFrame {
    var image by mutableStateOf<ImageBitmap?>(null)
        private set
    var token by mutableIntStateOf(0)
        private set

    fun show(bitmap: ImageBitmap) {
        image = bitmap
        token++
    }

    fun clear() {
        if (image != null) image = null
    }
}

@Composable
fun HeldFrameImage(modifier: Modifier = Modifier) {
    val image = HeldFrame.image ?: return
    Image(bitmap = image, contentDescription = null, modifier = modifier, contentScale = ContentScale.FillBounds)
}
