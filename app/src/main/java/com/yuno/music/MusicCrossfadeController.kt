package com.yuno.music

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.MediaSource
import com.yuno.AutoplayEngine
import com.yuno.MusicAudioSettings
import com.yuno.PlaybackSpeed
import com.yuno.PlayerAudioEngine
import com.yuno.QueueItem
import com.yuno.QueueManager
import com.yuno.SleepTimer
import com.yuno.StreamCache
import com.yuno.YouTube
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pure Kotlin/Media3 seamless Music Mode engine (`MUSIC_AUDIO_ONLY` only):
 * - When `crossfadeSeconds == 0`: feeds pre-resolved upcoming songs directly into ExoPlayer's native
 *   timeline (`player.addMediaItem(...)`) for true 0ms gapless transitions.
 * - When `crossfadeSeconds in 1..12`: runs dual-ExoPlayer equal-power crossfading (`cos` / `sin`)
 *   at ~120fps both near track end (`duration - crossfadeSeconds`) and on manual Skip Next.
 * - Strictly isolated from Video Mode: leaving Music Mode immediately cancels any fade, releases/stops
 *   the secondary player, clears extra gapless timeline items, and restores Video playback seamlessly.
 */
@OptIn(UnstableApi::class)
class MusicCrossfadeController(
    private val context: Context,
    val videoDeck: ExoPlayer,
    private val mediaSourceFactory: MediaSource.Factory,
    private val attachPrimaryListeners: (ExoPlayer) -> Unit,
    private val detachPrimaryListeners: (ExoPlayer) -> Unit,
    private val onActiveDeckSwapped: (newActive: ExoPlayer) -> Unit,
    private val onSwitchToVideoReload: (currentItem: MediaItem, positionMs: Long, playWhenReady: Boolean) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var secondaryDeck: ExoPlayer? = null

    var activeDeck: ExoPlayer = videoDeck
        private set

    private var outgoingDeck: ExoPlayer? = null
    private var fadeActive = false
    @Volatile
    var isTransitioning = false
        private set
    private var fadeStartMs = 0L
    private var fadeDurationMs = 4_000L
    private var autoCrossfadeTriggeredForId: String? = null
    private var lastSyncedGaplessSourceId: String? = null

    private val pollRunnable = object : Runnable {
        override fun run() {
            checkAutoCrossfade()
            if (PlayerAudioEngine.isMusicMode && MusicAudioSettings.crossfadeSeconds > 0 && activeDeck.isPlaying) {
                main.postDelayed(this, 250L)
            }
        }
    }

    private val fadeTickRunnable = object : Runnable {
        override fun run() {
            if (!fadeActive) return
            try {
                val outgoing = outgoingDeck ?: run { finishFade(); return }
                val incoming = activeDeck

                if (!incoming.isPlaying && incoming.playbackState != Player.STATE_BUFFERING && !incoming.playWhenReady) {
                    // User paused during crossfade: stop outgoing immediately with no echo.
                    finishFade(immediateStop = true)
                    return
                }

                val elapsed = SystemClock.uptimeMillis() - fadeStartMs
                if (elapsed >= fadeDurationMs) {
                    finishFade()
                    return
                }
                val progress = (elapsed.toFloat() / fadeDurationMs.toFloat()).coerceIn(0f, 1f)
                val angle = progress * (PI.toFloat() / 2f)
                val outNorm = normalizedGainFor(outgoing)
                val inNorm = normalizedGainFor(incoming)
                runCatching {
                    outgoing.volume = (cos(angle) * outNorm).coerceIn(0f, 1f)
                    incoming.volume = (sin(angle) * inNorm).coerceIn(0f, 1f)
                }

                main.postDelayed(this, 8L) // ~120fps equal-power ramp
            } catch (t: Throwable) {
                Log.w(TAG, "Crossfade tick failed; recovering cleanly", t)
                finishFade(immediateStop = true)
            }
        }
    }

    private fun normalizedGainFor(player: ExoPlayer): Float {
        if (!PlayerAudioEngine.isMusicMode) return 1f
        return MusicLoudnessCache.gainFor(
            player.currentMediaItem?.mediaId,
            MusicAudioSettings.normalizeVolume,
        )
    }

    fun syncConfig() {
        val music = PlayerAudioEngine.isMusicMode
        runCatching {
            activeDeck.skipSilenceEnabled = if (music) MusicAudioSettings.skipSilence else false
            if (!fadeActive) activeDeck.volume = normalizedGainFor(activeDeck)
        }
        if (music) {
            if (MusicAudioSettings.crossfadeSeconds == 0) {
                cancelFadeOnly()
                syncGaplessTimeline()
            } else {
                trimGaplessUpcoming(activeDeck)
                schedulePoll()
            }
        } else {
            cancelFadeOnly()
            trimGaplessUpcoming(videoDeck)
        }
    }

    fun onActiveDeckPlayingChanged(isPlaying: Boolean) {
        if (isPlaying && PlayerAudioEngine.isMusicMode) {
            if (MusicAudioSettings.crossfadeSeconds > 0) schedulePoll()
            activeDeck.currentMediaItem?.mediaId?.let { id ->
                MusicSeamlessEngine.scheduleLookahead(context, id)
            }
        } else {
            main.removeCallbacks(pollRunnable)
        }
    }

    fun onActiveDeckMediaTransition(mediaItem: MediaItem?, reason: Int) {
        val vid = mediaItem?.mediaId?.ifBlank { null } ?: return
        autoCrossfadeTriggeredForId = null
        lastSyncedGaplessSourceId = null
        if (!PlayerAudioEngine.isMusicMode) return

        // Only auto-advance QueueManager when ExoPlayer moved natively on 0s gapless timeline.
        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
            QueueManager.syncToNextIfMatches(vid)
        }
        runCatching {
            activeDeck.skipSilenceEnabled = MusicAudioSettings.skipSilence
            if (!fadeActive) activeDeck.volume = normalizedGainFor(activeDeck)
        }
        MusicSeamlessEngine.scheduleLookahead(context, vid)
        if (MusicAudioSettings.crossfadeSeconds == 0) {
            syncGaplessTimeline()
        }
    }

    /**
     * Feeds up to 2 already-resolved upcoming QueueManager items directly onto [activeDeck]'s native
     * timeline when `crossfadeSeconds == 0`, enabling 0ms gapless transitions in Media3.
     */
    fun syncGaplessTimeline() {
        if (!PlayerAudioEngine.isMusicMode || MusicAudioSettings.crossfadeSeconds != 0 || fadeActive) return
        val curId = activeDeck.currentMediaItem?.mediaId?.ifBlank { null } ?: return
        val upcoming = QueueManager.peekUpcoming(2)
            .filter { it.videoId != curId && StreamCache.get(it.videoId) != null }
        val curIdx = activeDeck.currentMediaItemIndex.coerceAtLeast(0)
        val existingIds = buildList {
            for (i in (curIdx + 1) until activeDeck.mediaItemCount) {
                add(activeDeck.getMediaItemAt(i).mediaId)
            }
        }
        val desiredIds = upcoming.map { it.videoId }
        if (existingIds == desiredIds) return

        trimGaplessUpcoming(activeDeck)
        if (upcoming.isNotEmpty()) {
            activeDeck.addMediaItems(upcoming.map { musicMediaItemFor(it) })
            lastSyncedGaplessSourceId = curId
            Log.d(TAG, "Gapless timeline synced for $curId -> $desiredIds")
        }
    }

    /**
     * Crossfades to [targetItem] when it is already cached and `crossfadeSeconds > 0`.
     * Returns true if crossfade took ownership; false if caller should perform immediate swap.
     */
    fun crossfadeToResolved(targetItem: QueueItem): Boolean {
        if (!PlayerAudioEngine.isMusicMode) return false
        val cfSec = MusicAudioSettings.crossfadeSeconds
        if (cfSec <= 0 || !activeDeck.isPlaying) return false
        if (StreamCache.get(targetItem.videoId) == null) return false
        return startCrossfadeTo(targetItem, durationMs = minOf(cfSec * 1_000L, 1_800L))
    }

    /** Immediately stops any active crossfade & standby audio before an explicit jump or uncached load. */
    fun cancelForImmediateJump() {
        try {
            cancelFadeOnly()
            trimGaplessUpcoming(activeDeck)
        } finally {
            fadeActive = false
            isTransitioning = false
        }
    }

    /**
     * Manual Next skip with equal-power crossfade when `crossfadeSeconds > 0` and the next track is resolved.
     * Returns true if crossfade handled the skip; false to let caller perform standard instant skip.
     */
    fun tryManualSkipCrossfade(): Boolean {
        if (!PlayerAudioEngine.isMusicMode) return false
        val cfSec = MusicAudioSettings.crossfadeSeconds
        if (cfSec <= 0 || !activeDeck.isPlaying) return false
        val next = QueueManager.peekNext() ?: return false
        if (StreamCache.get(next.videoId) == null) return false
        val advanced = QueueManager.advanceNext() ?: return false
        return startCrossfadeTo(advanced, durationMs = minOf(cfSec * 1_000L, 1_800L))
    }

    /**
     * Handles `Song -> Video` handoff cleanly: cancels fades, stops/clears secondary audio player,
     * switches session back onto [videoDeck] if needed, and reloads the track with Video + Audio tracks.
     */
    fun onMusicModeChanged(isMusic: Boolean) {
        if (!isMusic) {
            MusicSeamlessEngine.cancel()
            main.removeCallbacks(pollRunnable)
            val currentItem = activeDeck.currentMediaItem
            val pos = activeDeck.currentPosition.coerceAtLeast(0L)
            val wasPlaying = activeDeck.playWhenReady

            cancelFadeOnly()
            if (activeDeck !== videoDeck) {
                val sec = activeDeck
                detachPrimaryListeners(sec)
                runCatching {
                    sec.volume = 1f
                    sec.stop()
                    sec.clearMediaItems()
                }
                activeDeck = videoDeck
                attachPrimaryListeners(videoDeck)
                onActiveDeckSwapped(videoDeck)
            } else {
                trimGaplessUpcoming(videoDeck)
            }
            runCatching {
                videoDeck.volume = 1f
                videoDeck.skipSilenceEnabled = false
            }
            // Reload Video+Audio MergingMediaSource at the exact millisecond (StreamCache is already hot).
            if (currentItem != null && currentItem.mediaId.isNotBlank()) {
                onSwitchToVideoReload(currentItem, pos, wasPlaying)
            }
        } else {
            runCatching { activeDeck.skipSilenceEnabled = MusicAudioSettings.skipSilence }
            activeDeck.currentMediaItem?.mediaId?.let {
                MusicSeamlessEngine.scheduleLookahead(context, it)
            }
            if (MusicAudioSettings.crossfadeSeconds == 0) {
                syncGaplessTimeline()
            } else {
                schedulePoll()
            }
        }
    }

    private fun schedulePoll() {
        main.removeCallbacks(pollRunnable)
        main.postDelayed(pollRunnable, 250L)
    }

    private fun checkAutoCrossfade() {
        if (!PlayerAudioEngine.isMusicMode || fadeActive) return
        val cfSec = MusicAudioSettings.crossfadeSeconds
        if (cfSec <= 0 || !activeDeck.isPlaying) return
        if (QueueManager.repeatMode.value == QueueManager.RepeatMode.ONE) return
        if (SleepTimer.mode == SleepTimer.Mode.EndOfVideo) return

        val curId = activeDeck.currentMediaItem?.mediaId?.ifBlank { null } ?: return
        if (autoCrossfadeTriggeredForId == curId) return

        val dur = activeDeck.duration
        val pos = activeDeck.currentPosition
        val cfMs = cfSec * 1_000L
        if (dur <= cfMs + 2_000L) return

        val remaining = dur - pos
        if (remaining in 300L..cfMs) {
            val next = QueueManager.peekNext() ?: return
            if (StreamCache.get(next.videoId) == null) return
            autoCrossfadeTriggeredForId = curId
            val advanced = QueueManager.advanceNext() ?: return
            startCrossfadeTo(advanced, durationMs = remaining.coerceIn(800L, cfMs))
        }
    }

    private fun startCrossfadeTo(nextItem: QueueItem, durationMs: Long): Boolean {
        if (isTransitioning) {
            cancelFadeOnly()
        }
        isTransitioning = true
        try {
            cancelFadeOnly()
            val outgoing = activeDeck
            val incoming = obtainStandbyDeck(outgoing)

            AutoplayEngine.recordPlayed(outgoing.currentMediaItem?.mediaId)
            AutoplayEngine.recordPlayed(nextItem.videoId)

            detachPrimaryListeners(outgoing)
            outgoingDeck = outgoing

            // Swap ownership and attach listeners BEFORE preparing incoming so transitions never miss listeners.
            activeDeck = incoming
            attachPrimaryListeners(incoming)
            onActiveDeckSwapped(incoming)

            incoming.volume = 0f
            incoming.skipSilenceEnabled = MusicAudioSettings.skipSilence
            incoming.repeatMode = if (QueueManager.repeatMode.value == QueueManager.RepeatMode.ONE) {
                Player.REPEAT_MODE_ONE
            } else {
                Player.REPEAT_MODE_OFF
            }
            val speed = PlaybackSpeed.forNewVideo(true)
            incoming.setPlaybackSpeed(speed)
            incoming.setMediaItem(musicMediaItemFor(nextItem), 0L)
            incoming.prepare()
            incoming.playWhenReady = true

            fadeDurationMs = durationMs.coerceAtLeast(400L)
            fadeStartMs = SystemClock.uptimeMillis()
            fadeActive = true
            main.post(fadeTickRunnable)
            return true
        } catch (t: Throwable) {
            Log.w(TAG, "startCrossfadeTo failed for ${nextItem.videoId}", t)
            cancelForImmediateJump()
            return false
        } finally {
            isTransitioning = false
        }
    }

    private fun obtainStandbyDeck(current: ExoPlayer): ExoPlayer {
        if (current !== videoDeck) {
            trimGaplessUpcoming(videoDeck)
            return videoDeck
        }
        secondaryDeck?.let { return it }
        return ExoPlayer.Builder(context, MusicAudioRenderersFactory(context))
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(15_000, 90_000, 800, 1_500)
                    .setBackBuffer(60_000, true)
                    .build(),
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ false,
            )
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .also { secondaryDeck = it }
    }

    private fun finishFade(immediateStop: Boolean = false) {
        try {
            main.removeCallbacks(fadeTickRunnable)
            outgoingDeck?.let { out ->
                runCatching {
                    out.volume = 1f
                    out.stop()
                    out.clearMediaItems()
                }
            }
            outgoingDeck = null
            if (!immediateStop) {
                runCatching { activeDeck.volume = normalizedGainFor(activeDeck) }
            }
        } finally {
            fadeActive = false
            isTransitioning = false
        }
    }

    private fun cancelFadeOnly() {
        try {
            main.removeCallbacks(fadeTickRunnable)
            outgoingDeck?.let { out ->
                runCatching {
                    out.volume = 1f
                    out.stop()
                    out.clearMediaItems()
                }
            }
            outgoingDeck = null
            runCatching { activeDeck.volume = normalizedGainFor(activeDeck) }
        } finally {
            fadeActive = false
            isTransitioning = false
        }
    }

    private fun trimGaplessUpcoming(player: ExoPlayer) {
        runCatching {
            val curIdx = player.currentMediaItemIndex.coerceAtLeast(0)
            if (player.mediaItemCount > curIdx + 1) {
                player.removeMediaItems(curIdx + 1, player.mediaItemCount)
            }
        }
    }

    private fun musicMediaItemFor(item: QueueItem): MediaItem = MediaItem.Builder()
        .setMediaId(item.videoId)
        .setUri(YouTube.watchUrl(item.videoId))
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(item.title)
                .setArtist(item.channelName)
                .setArtworkUri(YouTubeMusicApi.upgradeArtworkUrl(item.thumbnailUrl, 1200).takeIf { it.isNotBlank() }?.toUri())
                .setDurationMs(item.durationSec.takeIf { it > 0 }?.times(1000))
                .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .build(),
        )
        .build()

    fun release() {
        MusicSeamlessEngine.cancel()
        main.removeCallbacksAndMessages(null)
        cancelFadeOnly()
        secondaryDeck?.let { sec ->
            runCatching {
                sec.stop()
                sec.release()
            }
        }
        secondaryDeck = null
    }

    private companion object {
        const val TAG = "YunoCrossfade"
    }
}
