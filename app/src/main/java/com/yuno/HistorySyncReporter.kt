package com.yuno

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * Reports playback starts (`stats/playback` once > 2s active play elapses) and continuous
 * watch progress (`stats/watchtime` every ~30s, plus pause, seek, item change, and completion)
 * strictly on a single background I/O thread using [InnerTube]'s isolated authenticated client.
 *
 * Never touches [Net] and never blocks playback on errors or slow networks.
 */
class HistorySyncReporter {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var activeId: String? = null
    private var durationSec: Double = 0.0
    private var session: InnerTube.WatchSession? = null
    private var resolving = false
    private var playbackPingSent = false
    private var startRequested = false
    private var generation = 0L

    private var startedElapsedMs = 0L
    private var playAccumulatedMs = 0L
    private var lastPlayResumeMs = 0L
    private var isCurrentlyPlaying = false

    private val starts = ArrayList<Double>()
    private val ends = ArrayList<Double>()
    private var stretchFromMs: Long? = null

    private val playbackThresholdRunnable = Runnable { checkStartSync() }
    private val periodicTickRunnable = Runnable { onPeriodicTick() }

    private var currentPosProvider: () -> Long = { 0L }
    private var currentDurProvider: () -> Long = { 0L }

    fun attachPositionProviders(positionMs: () -> Long, durationMs: () -> Long) {
        currentPosProvider = positionMs
        currentDurProvider = durationMs
    }

    /** Called when playback transitions to a new [videoId]. Deduplicates identical IDs (e.g. recovery). */
    fun onTrackStarted(videoId: String?, durationMs: Long, isPlaying: Boolean, positionMs: Long) {
        val clean = videoId?.trim()?.ifBlank { null }
        if (clean == activeId) {
            if (durationMs > 0) durationSec = durationMs / 1000.0
            return
        }
        finishCurrent(currentPosProvider(), currentDurProvider())
        activeId = clean
        generation++
        if (clean == null) return

        durationSec = if (durationMs > 0) durationMs / 1000.0 else 0.0
        startedElapsedMs = SystemClock.elapsedRealtime()
        playAccumulatedMs = 0L
        isCurrentlyPlaying = isPlaying
        if (isPlaying) {
            lastPlayResumeMs = SystemClock.elapsedRealtime()
            stretchFromMs = positionMs.coerceAtLeast(0L)
            scheduleStartThreshold()
            schedulePeriodicTick()
        }
    }

    fun onPlayingChanged(isPlaying: Boolean, positionMs: Long, durationMs: Long) {
        if (durationMs > 0) durationSec = durationMs / 1000.0
        val id = activeId ?: return
        if (isPlaying == isCurrentlyPlaying) return
        val now = SystemClock.elapsedRealtime()
        if (isPlaying) {
            isCurrentlyPlaying = true
            lastPlayResumeMs = now
            stretchFromMs = positionMs.coerceAtLeast(0L)
            if (!playbackPingSent) scheduleStartThreshold()
            schedulePeriodicTick()
        } else {
            if (lastPlayResumeMs > 0L) {
                playAccumulatedMs += max(0L, now - lastPlayResumeMs)
                lastPlayResumeMs = 0L
            }
            isCurrentlyPlaying = false
            main.removeCallbacks(playbackThresholdRunnable)
            main.removeCallbacks(periodicTickRunnable)
            endStretch(positionMs)
            // If >2s had already accumulated before pausing, flush playback + watchtime immediately.
            if (!startRequested && playAccumulatedMs >= START_PLAY_THRESHOLD_MS) {
                resolveAndStart(id, generation, positionMs, final = false, flushPaused = true)
            } else if (playbackPingSent) {
                flushWatchtime(positionMs, playing = false, final = false)
            }
        }
    }

    fun onPositionDiscontinuity(oldPositionMs: Long, newPositionMs: Long, sameItem: Boolean) {
        if (activeId == null) return
        if (stretchFromMs != null) {
            endStretch(oldPositionMs)
        }
        if (sameItem && isCurrentlyPlaying) {
            stretchFromMs = newPositionMs.coerceAtLeast(0L)
        }
    }

    fun finishCurrent(positionMs: Long, durationMs: Long) {
        if (durationMs > 0) durationSec = durationMs / 1000.0
        main.removeCallbacks(playbackThresholdRunnable)
        main.removeCallbacks(periodicTickRunnable)
        val id = activeId ?: run {
            resetInternal()
            return
        }
        if (isCurrentlyPlaying && lastPlayResumeMs > 0L) {
            playAccumulatedMs += max(0L, SystemClock.elapsedRealtime() - lastPlayResumeMs)
        }
        if (stretchFromMs != null) {
            endStretch(positionMs)
        }
        if (playbackPingSent) {
            flushWatchtime(positionMs, playing = false, final = true)
        } else if (startRequested && session != null && playAccumulatedMs >= START_PLAY_THRESHOLD_MS) {
            flushWatchtime(positionMs, playing = false, final = true)
        } else if (resolving && playAccumulatedMs >= START_PLAY_THRESHOLD_MS) {
            // Session request still in flight while user played >= 2s: allow completion ping if ready,
            // otherwise cancel silently on rapid skips (< 2s).
        }
        resetInternal()
        Log.d(TAG, "Finished history reporter session for $id")
    }

    private fun checkStartSync() {
        val id = activeId ?: return
        if (!Account.signedIn || WatchHistorySettings.paused) return
        val totalPlayed = playAccumulatedMs + if (isCurrentlyPlaying && lastPlayResumeMs > 0L) {
            max(0L, SystemClock.elapsedRealtime() - lastPlayResumeMs)
        } else 0L
        if (totalPlayed < START_PLAY_THRESHOLD_MS) {
            val remaining = (START_PLAY_THRESHOLD_MS - totalPlayed).coerceAtLeast(100L)
            main.removeCallbacks(playbackThresholdRunnable)
            main.postDelayed(playbackThresholdRunnable, remaining)
            return
        }
        if (!startRequested) {
            resolveAndStart(id, generation, currentPosProvider(), final = false, flushPaused = !isCurrentlyPlaying)
        }
    }

    private fun resolveAndStart(
        id: String,
        ticket: Long,
        posMs: Long,
        final: Boolean,
        flushPaused: Boolean,
    ) {
        if (!Account.signedIn || WatchHistorySettings.paused) return
        startRequested = true
        resolving = true
        val dur = max(durationSec, (currentDurProvider().takeIf { it > 0 } ?: 0L) / 1000.0)
        io.execute {
            val resolved = runCatching { InnerTube.resolveWatchSession(id) }
                .onFailure { Log.w(TAG, "watch tracking resolve failed for $id", it) }
                .getOrNull()
            if (resolved != null) {
                runCatching { InnerTube.pingPlaybackStart(resolved) }
                    .onFailure { Log.w(TAG, "stats/playback failed for $id", it) }
            }
            main.post {
                if (ticket != generation || activeId != id) return@post
                resolving = false
                session = resolved
                if (resolved != null) {
                    playbackPingSent = true
                    if (dur > 0.0 && durationSec <= 0.0) durationSec = dur
                    if (flushPaused || starts.isNotEmpty() || final) {
                        flushWatchtime(posMs, playing = isCurrentlyPlaying, final = final)
                    }
                }
            }
        }
    }

    private fun onPeriodicTick() {
        val id = activeId ?: return
        val durMs = currentDurProvider()
        if (durMs > 0) durationSec = durMs / 1000.0
        val nowMs = currentPosProvider()
        if (isCurrentlyPlaying) {
            endStretch(nowMs)
            stretchFromMs = nowMs.coerceAtLeast(0L)
            if (!playbackPingSent && !startRequested) {
                checkStartSync()
            } else if (playbackPingSent) {
                flushWatchtime(nowMs, playing = true, final = false)
            }
            schedulePeriodicTick()
        }
    }

    private fun flushWatchtime(positionMs: Long, playing: Boolean, final: Boolean) {
        if (!Account.signedIn || WatchHistorySettings.paused) {
            starts.clear(); ends.clear()
            return
        }
        val s = session ?: return
        if (starts.isEmpty() && !final) return
        val posSec = max(0.0, positionMs / 1000.0)
        val elapsedSec = max(0.1, (SystemClock.elapsedRealtime() - startedElapsedMs) / 1000.0)
        val st = starts.toList()
        val et = ends.toList()
        starts.clear()
        ends.clear()
        val dur = max(durationSec, (currentDurProvider().takeIf { it > 0 } ?: 0L) / 1000.0)
        io.execute {
            runCatching {
                InnerTube.pingWatchtime(
                    session = s,
                    positionSec = posSec,
                    starts = st,
                    ends = et,
                    playing = playing,
                    elapsedSec = elapsedSec,
                    final = final,
                    durationSec = dur,
                )
            }.onFailure { Log.w(TAG, "stats/watchtime failed for ${s.videoId}", it) }
        }
    }

    private fun endStretch(atMs: Long) {
        val from = stretchFromMs ?: return
        stretchFromMs = null
        val safeAt = atMs.coerceAtLeast(0L)
        if (safeAt > from + 250L) {
            starts += from / 1000.0
            ends += safeAt / 1000.0
        }
    }

    private fun scheduleStartThreshold() {
        main.removeCallbacks(playbackThresholdRunnable)
        main.postDelayed(playbackThresholdRunnable, START_PLAY_THRESHOLD_MS)
    }

    private fun schedulePeriodicTick() {
        main.removeCallbacks(periodicTickRunnable)
        main.postDelayed(periodicTickRunnable, PERIODIC_WATCHTIME_MS)
    }

    private fun resetInternal() {
        activeId = null
        durationSec = 0.0
        session = null
        resolving = false
        playbackPingSent = false
        startRequested = false
        startedElapsedMs = 0L
        playAccumulatedMs = 0L
        lastPlayResumeMs = 0L
        isCurrentlyPlaying = false
        starts.clear()
        ends.clear()
        stretchFromMs = null
    }

    companion object {
        private const val TAG = "HistorySyncReporter"
        private const val START_PLAY_THRESHOLD_MS = 2_000L
        private const val PERIODIC_WATCHTIME_MS = 30_000L

        private val shortScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Reports a Short playback cleanly on [Dispatchers.IO] without touching [Net]. */
        fun reportShortPlay(videoId: String, playedMs: Long, durationMs: Long) {
            if (!Account.signedIn || WatchHistorySettings.paused || videoId.isBlank()) return
            shortScope.launch {
                runCatching {
                    val s = InnerTube.resolveWatchSession(videoId) ?: return@runCatching
                    InnerTube.pingPlaybackStart(s)
                    val endSec = (playedMs.coerceAtLeast(2_000L) / 1000.0)
                    val durSec = (durationMs.takeIf { it > 0L } ?: playedMs) / 1000.0
                    InnerTube.pingWatchtime(
                        session = s,
                        positionSec = endSec,
                        starts = listOf(0.0),
                        ends = listOf(endSec),
                        playing = false,
                        elapsedSec = endSec,
                        final = true,
                        durationSec = durSec,
                    )
                }.onFailure { Log.w(TAG, "short history sync failed for $videoId", it) }
            }
        }
    }
}
