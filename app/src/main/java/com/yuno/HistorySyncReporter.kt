package com.yuno

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlin.math.max

/**
 * Reports playback starts (`stats/playback` once > 2s active play elapses) and continuous
 * watch progress (`stats/watchtime` every 15s, plus pause, seek, item change, background, and completion)
 * strictly inside an immortal [CoroutineScope] owned by `PlaybackService` using [InnerTube] /
 * `YouTubeMusicApi` authenticated clients.
 *
 * Never touches [Net] and never blocks playback on errors or slow networks.
 */
class HistorySyncReporter {
    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var activeId: String? = null
    private var activeIsMusic: Boolean = false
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

    private var segmentStartSec: Double = 0.0
    private var pendingEndReport: PendingFinalReport? = null

    private val playbackThresholdRunnable = Runnable { checkStartSync() }
    private val periodicTickRunnable = Runnable { onPeriodicTick() }

    private var currentPosProvider: () -> Long = { 0L }
    private var currentDurProvider: () -> Long = { 0L }

    private data class PendingFinalReport(
        val positionSec: Double,
        val startSec: Double,
        val elapsedSec: Double,
        val durationSec: Double,
        val playing: Boolean,
        val ended: Boolean,
    )

    fun attachPositionProviders(positionMs: () -> Long, durationMs: () -> Long) {
        currentPosProvider = positionMs
        currentDurProvider = durationMs
    }

    /** Called when playback transitions to a new [videoId]. Deduplicates identical IDs (e.g. recovery). */
    fun onTrackStarted(
        videoId: String?,
        durationMs: Long,
        isPlaying: Boolean,
        positionMs: Long,
        isMusic: Boolean = false,
    ) {
        val clean = videoId?.trim()?.ifBlank { null }
        if (clean == activeId) {
            activeIsMusic = activeIsMusic || isMusic
            if (durationMs > 0) durationSec = durationMs / 1000.0
            return
        }
        finishCurrent(currentPosProvider(), currentDurProvider(), ended = false)
        activeId = clean
        activeIsMusic = isMusic
        generation++
        if (clean == null) return

        durationSec = if (durationMs > 0) durationMs / 1000.0 else 0.0
        startedElapsedMs = SystemClock.elapsedRealtime()
        playAccumulatedMs = 0L
        isCurrentlyPlaying = isPlaying
        segmentStartSec = max(0.0, positionMs / 1000.0)
        if (isPlaying) {
            lastPlayResumeMs = SystemClock.elapsedRealtime()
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
            segmentStartSec = max(0.0, positionMs / 1000.0)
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

            val posSec = max(0.0, positionMs / 1000.0)
            if (!startRequested && playAccumulatedMs >= START_PLAY_THRESHOLD_MS) {
                resolveAndStart(id, generation, posSec, flushFinal = true, ended = false)
            } else if (playbackPingSent) {
                flushSegment(posSec, playing = false, final = true, ended = false, forceFlushEvenIfShort = true)
            } else if (resolving && playAccumulatedMs >= START_PLAY_THRESHOLD_MS) {
                pendingEndReport = PendingFinalReport(
                    positionSec = posSec,
                    startSec = segmentStartSec,
                    elapsedSec = elapsedRealSec(),
                    durationSec = effectiveDurationSec(),
                    playing = false,
                    ended = false,
                )
            }
            segmentStartSec = posSec
        }
    }

    fun onPositionDiscontinuity(oldPositionMs: Long, newPositionMs: Long, sameItem: Boolean) {
        if (activeId == null) return
        val oldSec = max(0.0, oldPositionMs / 1000.0)
        val newSec = max(0.0, newPositionMs / 1000.0)
        if (sameItem) {
            if (playbackPingSent && oldSec > segmentStartSec + MIN_SEGMENT_SEC) {
                flushSegment(oldSec, playing = isCurrentlyPlaying, final = false, ended = false, forceFlushEvenIfShort = false)
            }
            segmentStartSec = newSec
        }
    }

    fun finishCurrent(positionMs: Long, durationMs: Long, ended: Boolean = false) {
        if (durationMs > 0) durationSec = durationMs / 1000.0
        main.removeCallbacks(playbackThresholdRunnable)
        main.removeCallbacks(periodicTickRunnable)
        val id = activeId ?: run {
            resetInternal()
            return
        }
        if (isCurrentlyPlaying && lastPlayResumeMs > 0L) {
            playAccumulatedMs += max(0L, SystemClock.elapsedRealtime() - lastPlayResumeMs)
            lastPlayResumeMs = 0L
        }
        val rawEndSec = max(0.0, positionMs / 1000.0)
        val endSec = if (ended && durationSec > 0.0) max(rawEndSec, durationSec) else rawEndSec

        if (playbackPingSent) {
            flushSegment(endSec, playing = false, final = true, ended = ended, forceFlushEvenIfShort = true)
        } else if (playAccumulatedMs >= START_PLAY_THRESHOLD_MS) {
            if (resolving) {
                pendingEndReport = PendingFinalReport(
                    positionSec = endSec,
                    startSec = segmentStartSec,
                    elapsedSec = elapsedRealSec(),
                    durationSec = effectiveDurationSec(),
                    playing = false,
                    ended = ended,
                )
            } else if (!startRequested) {
                resolveAndStart(id, generation, endSec, flushFinal = true, ended = ended)
            }
        }
        resetInternal()
        Log.d(TAG, "Finished history reporter session for $id (ended=$ended)")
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
            val posSec = max(0.0, currentPosProvider() / 1000.0)
            resolveAndStart(id, generation, posSec, flushFinal = !isCurrentlyPlaying, ended = false)
        }
    }

    private fun resolveAndStart(
        id: String,
        ticket: Long,
        posSec: Double,
        flushFinal: Boolean,
        ended: Boolean,
    ) {
        if (!Account.signedIn || WatchHistorySettings.paused) return
        startRequested = true
        resolving = true
        val capturedStartSec = segmentStartSec
        val capturedMusic = activeIsMusic
        val dur = effectiveDurationSec()
        val elapsed = elapsedRealSec()
        scope.launch {
            val resolved = runCatching {
                if (capturedMusic) {
                    com.yuno.music.YouTubeMusicApi.resolveMusicWatchSession(id)
                        ?: InnerTube.resolveWatchSession(id)
                } else {
                    InnerTube.resolveWatchSession(id)
                }
            }
                .onFailure { Log.w(TAG, "watch tracking resolve failed for $id", it) }
                .getOrNull()
            if (resolved != null) {
                runCatching { InnerTube.pingPlaybackStart(resolved, elapsedSec = elapsed, durationSec = dur) }
                    .onFailure { Log.w(TAG, "stats/playback failed for $id", it) }
            }
            main.post {
                if (ticket != generation || activeId != id) {
                    // User already moved on while resolving: flush final watchtime for old track if valid!
                    val deferred = pendingEndReport
                    if (resolved != null && deferred != null && deferred.positionSec >= deferred.startSec) {
                        sendWatchtimeAsync(
                            s = resolved,
                            posSec = deferred.positionSec,
                            st = deferred.startSec,
                            et = max(deferred.startSec, deferred.positionSec),
                            playing = deferred.playing,
                            elapsedSec = deferred.elapsedSec,
                            final = true,
                            dur = deferred.durationSec,
                            ended = deferred.ended,
                        )
                    }
                    return@post
                }
                resolving = false
                session = resolved
                if (resolved != null) {
                    playbackPingSent = true
                    if (dur > 0.0 && durationSec <= 0.0) durationSec = dur
                    val curPosSec = max(posSec, currentPosProvider() / 1000.0)
                    if (flushFinal && curPosSec > capturedStartSec + MIN_SEGMENT_SEC) {
                        sendWatchtimeAsync(
                            s = resolved,
                            posSec = curPosSec,
                            st = capturedStartSec,
                            et = curPosSec,
                            playing = isCurrentlyPlaying,
                            elapsedSec = elapsedRealSec(),
                            final = true,
                            dur = effectiveDurationSec(),
                            ended = ended,
                        )
                        segmentStartSec = curPosSec
                    }
                }
            }
        }
    }

    private fun onPeriodicTick() {
        val id = activeId ?: return
        val durMs = currentDurProvider()
        if (durMs > 0) durationSec = durMs / 1000.0
        val nowSec = max(0.0, currentPosProvider() / 1000.0)
        if (isCurrentlyPlaying) {
            if (!playbackPingSent && !startRequested) {
                checkStartSync()
            } else if (playbackPingSent && nowSec > segmentStartSec + MIN_SEGMENT_SEC) {
                flushSegment(nowSec, playing = true, final = false, ended = false, forceFlushEvenIfShort = false)
                segmentStartSec = nowSec
            }
            schedulePeriodicTick()
        }
    }

    private fun flushSegment(
        endSec: Double,
        playing: Boolean,
        final: Boolean,
        ended: Boolean,
        forceFlushEvenIfShort: Boolean,
    ) {
        if (!Account.signedIn || WatchHistorySettings.paused) return
        val s = session ?: return
        val safeEnd = max(segmentStartSec, endSec)
        if (!forceFlushEvenIfShort && safeEnd <= segmentStartSec + MIN_SEGMENT_SEC) return
        if (!final && safeEnd <= segmentStartSec + MIN_SEGMENT_SEC) return
        val st = segmentStartSec
        val dur = effectiveDurationSec()
        val elapsed = elapsedRealSec()
        segmentStartSec = safeEnd
        sendWatchtimeAsync(
            s = s,
            posSec = safeEnd,
            st = st,
            et = safeEnd,
            playing = playing,
            elapsedSec = elapsed,
            final = final,
            dur = dur,
            ended = ended,
        )
    }

    private fun sendWatchtimeAsync(
        s: InnerTube.WatchSession,
        posSec: Double,
        st: Double,
        et: Double,
        playing: Boolean,
        elapsedSec: Double,
        final: Boolean,
        dur: Double,
        ended: Boolean,
    ) {
        scope.launch {
            runCatching {
                InnerTube.pingWatchtime(
                    session = s,
                    positionSec = posSec,
                    starts = listOf(st),
                    ends = listOf(max(st, et)),
                    playing = playing,
                    elapsedSec = elapsedSec,
                    final = final,
                    durationSec = dur,
                    ended = ended,
                )
            }.onFailure { Log.w(TAG, "stats/watchtime failed for ${s.videoId}", it) }
        }
    }

    private fun elapsedRealSec(): Double =
        if (startedElapsedMs > 0L) max(0.1, (SystemClock.elapsedRealtime() - startedElapsedMs) / 1000.0) else 0.1

    private fun effectiveDurationSec(): Double {
        val provDur = (currentDurProvider().takeIf { it > 0 } ?: 0L) / 1000.0
        return max(durationSec, provDur)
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
        activeIsMusic = false
        durationSec = 0.0
        session = null
        resolving = false
        playbackPingSent = false
        startRequested = false
        startedElapsedMs = 0L
        playAccumulatedMs = 0L
        lastPlayResumeMs = 0L
        isCurrentlyPlaying = false
        segmentStartSec = 0.0
        pendingEndReport = null
    }

    companion object {
        private const val TAG = "HistorySyncReporter"
        private const val START_PLAY_THRESHOLD_MS = 2_000L
        private const val PERIODIC_WATCHTIME_MS = 15_000L
        private const val MIN_SEGMENT_SEC = 0.5

        private val shortScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Reports a Short playback cleanly inside [shortScope] without touching [Net]. */
        fun reportShortPlay(videoId: String, playedMs: Long, durationMs: Long) {
            if (!Account.signedIn || WatchHistorySettings.paused || videoId.isBlank()) return
            shortScope.launch {
                runCatching {
                    val s = InnerTube.resolveWatchSession(videoId) ?: return@runCatching
                    val endSec = (playedMs.coerceAtLeast(2_000L) / 1000.0)
                    val durSec = (durationMs.takeIf { it > 0L } ?: playedMs) / 1000.0
                    InnerTube.pingPlaybackStart(s, elapsedSec = endSec, durationSec = durSec)
                    InnerTube.pingWatchtime(
                        session = s,
                        positionSec = endSec,
                        starts = listOf(0.0),
                        ends = listOf(endSec),
                        playing = false,
                        elapsedSec = endSec,
                        final = true,
                        durationSec = durSec,
                        ended = durationMs > 0L && playedMs >= (durationMs * 0.92f).toLong(),
                    )
                }.onFailure { Log.w(TAG, "short history sync failed for $videoId", it) }
            }
        }
    }
}
