package com.yuno

import android.app.ActivityManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.PlaybackException
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Timeline
import androidx.media3.common.Player
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.DefaultDashChunkSource
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.dash.manifest.AdaptationSet
import androidx.media3.exoplayer.dash.manifest.DashManifest
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.dash.manifest.Period
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import androidx.media3.exoplayer.upstream.Allocator
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.Stream
import java.io.ByteArrayInputStream
import java.util.concurrent.Executors

/**
 * Owns the one ExoPlayer. Living in a service (not the activity) is what makes background
 * playback and the media notification work; the UI talks to it through a MediaController.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val resolver = MoreExecutors.listeningDecorator(Executors.newFixedThreadPool(2))

    override fun onCreate() {
        super.onCreate()
        setMediaNotificationProvider(
            androidx.media3.session.DefaultMediaNotificationProvider.Builder(this)
                .setChannelName(R.string.gytube_playback_channel)
                .build()
                .apply { setSmallIcon(R.drawable.ic_stat_yuno) },
        )
        val bandwidthMeter = DefaultBandwidthMeter.Builder(this)
            .setInitialBitrateEstimate(C.NETWORK_TYPE_WIFI, 25_000_000L)
            .setInitialBitrateEstimate(C.NETWORK_TYPE_5G_NSA, 25_000_000L)
            .setInitialBitrateEstimate(C.NETWORK_TYPE_5G_SA, 25_000_000L)
            .setInitialBitrateEstimate(C.NETWORK_TYPE_4G, 10_000_000L)
            .build()
        // The video renderer runs on AvSync's clock offset (TextureView lip sync).
        val sources = YouTubeMediaSourceFactory(this, bandwidthMeter)
        val loadControl = AdaptiveBufferingLoadControl()
        val trackSelector = DefaultTrackSelector(
            this,
            AdaptiveTrackSelection.Factory(
                /* minDurationForQualityIncreaseMs = */ 2_000,
                /* maxDurationForQualityDecreaseMs = */ 8_000,
                /* minDurationToRetainAfterDiscardMs = */ 25_000,
                /* bandwidthFraction = */ 0.85f,
            ),
        ).apply {
            // YouTube's 60 fps HD rungs can need a different decoder configuration
            // than the 30 fps SD rungs; by default the player then drops them from
            // the adaptive set and Auto is stuck at 480p. Allow switching across them.
            setParameters(
                buildUponParameters()
                    .setAllowVideoMixedDecoderSupportAdaptiveness(true)
                    .setAllowVideoNonSeamlessAdaptiveness(true)
                    .setPreferredVideoMimeTypes(*VideoCodecPreference.resolvedMimePreferences()),
            )
        }
        VideoCodecPreference.onChanged = {
            trackSelector.setParameters(
                trackSelector.buildUponParameters()
                    .setPreferredVideoMimeTypes(*VideoCodecPreference.resolvedMimePreferences()),
            )
        }
        val player = ExoPlayer.Builder(this, SyncedRenderersFactory(this))
            .setMediaSourceFactory(sources)
            .setBandwidthMeter(bandwidthMeter)
            // Auto quality climbs after 2 s of buffer instead of the default 10 s, so a
            // video that starts low reaches HD within a few seconds (YouTube-like).
            .setTrackSelector(trackSelector)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true)
            // Keeps CPU and Wi-Fi awake while playing, so background audio isn't cut off
            // when the phone sleeps.
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setVideoChangeFrameRateStrategy(C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS)
            .setSeekBackIncrementMs(SeekStep.ms)
            .setSeekForwardIncrementMs(SeekStep.ms)
            .build()
        val openApp = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        player.setVideoFrameMetadataListener { _, releaseTimeNs, _, _ -> AvSync.onFrameReleased(releaseTimeNs) }
        val activeDeckProvider: () -> ExoPlayer = { crossfadeController?.activeDeck ?: player }
        val sponsorSkipper = SponsorSkipper(activeDeckProvider)
        val speedKeeper = SpeedKeeper(activeDeckProvider)
        val streamRecoverer = StreamRecoverer(this, activeDeckProvider, sources, resolver)
        val localResumeSaver = ResumeSaver(player).also { resumeSaver = it }
        val sessionSaver = SessionSaver()
        val localWatchTime = WatchTimeReporter(activeDeckProvider).also { watchTime = it }
        val localStableVolume = StableVolumeController(activeDeckProvider).also {
            stableVolume = it
            StableVolume.onChanged = { _ -> it.sync() }
            PlayerAudioEngine.onBoostChanged = { it.sync() }
        }
        val eqListener = object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) =
                com.yuno.music.AudioEffectsManager.sync(audioSessionId)

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val deck = activeDeckProvider()
                if (isPlaying && com.yuno.music.AudioEffectsManager.enabled) {
                    com.yuno.music.AudioEffectsManager.sync(deck.audioSessionId)
                }
            }
        }
        audioEffectsListener = eqListener
        val localSleepTimer = SleepTimerController(activeDeckProvider).also {
            sleepTimer = it
            SleepTimer.onChanged = { it.sync() }
        }
        val preloader = QueuePreloader(
            context = this,
            getPlayer = activeDeckProvider,
            io = resolver,
            cancelCrossfade = { crossfadeController?.cancelForImmediateJump() },
        ).also {
            queuePreloader = it
        }
        lateinit var crossfade: com.yuno.music.MusicCrossfadeController
        val musicDeckListener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = crossfade.onActiveDeckPlayingChanged(isPlaying)
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) =
                crossfade.onActiveDeckMediaTransition(mediaItem, reason)
        }
        val analyticsListener = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onVideoDecoderInitialized(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                decoderName: String,
                initializedTimestampMs: Long,
                initializationDurationMs: Long,
            ) {
                PlaybackStats.videoDecoderName = decoderName
                PlaybackStats.isHardwareDecoder = PlaybackStats.isHardwareDecoderName(decoderName)
            }

            override fun onVideoInputFormatChanged(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                format: androidx.media3.common.Format,
                decoderReuseEvaluation: androidx.media3.exoplayer.DecoderReuseEvaluation?,
            ) {
                PlaybackStats.videoWidth = format.width.coerceAtLeast(0)
                PlaybackStats.videoHeight = format.height.coerceAtLeast(0)
                PlaybackStats.videoFps = format.frameRate.takeIf { it > 0f } ?: 0f
                PlaybackStats.videoCodecMime = format.codecs?.takeIf { it.isNotBlank() }
                    ?: format.sampleMimeType.orEmpty()
            }

            override fun onDroppedVideoFrames(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                droppedFrames: Int,
                elapsedMs: Long,
            ) {
                PlaybackStats.droppedFrames += droppedFrames
            }

            override fun onBandwidthEstimate(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime,
                totalLoadTimeMs: Int,
                totalBytesLoaded: Long,
                bitrateEstimate: Long,
            ) {
                if (bitrateEstimate > 0L) {
                    PlaybackStats.bitrateMbps = bitrateEstimate / 1_000_000f
                }
            }
        }
        val statsResetListener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                PlaybackStats.droppedFrames = 0
                PlaybackStats.videoDecoderName = ""
                PlaybackStats.isHardwareDecoder = null
                PlaybackStats.engineLabel = sources.routeLabel(mediaItem?.mediaId)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val id = activeDeckProvider().currentMediaItem?.mediaId
                PlaybackStats.engineLabel = sources.routeLabel(id)
            }
        }
        fun attachListeners(deck: ExoPlayer) {
            deck.addListener(sponsorSkipper)
            deck.addListener(speedKeeper)
            deck.addListener(streamRecoverer)
            if (deck === player) deck.addListener(localResumeSaver)
            deck.addListener(sessionSaver)
            deck.addListener(localWatchTime)
            deck.addListener(localStableVolume)
            deck.addListener(eqListener)
            deck.addListener(localSleepTimer)
            deck.addListener(preloader)
            deck.addListener(musicDeckListener)
            deck.addListener(statsResetListener)
            deck.addAnalyticsListener(analyticsListener)
        }
        fun detachListeners(deck: ExoPlayer) {
            deck.removeListener(sponsorSkipper)
            deck.removeListener(speedKeeper)
            deck.removeListener(streamRecoverer)
            if (deck === player) deck.removeListener(localResumeSaver)
            deck.removeListener(sessionSaver)
            deck.removeListener(localWatchTime)
            deck.removeListener(localStableVolume)
            deck.removeListener(eqListener)
            deck.removeListener(localSleepTimer)
            deck.removeListener(preloader)
            deck.removeListener(musicDeckListener)
            deck.removeListener(statsResetListener)
            deck.removeAnalyticsListener(analyticsListener)
        }
        val mainHandler = Handler(Looper.getMainLooper())
        crossfade = com.yuno.music.MusicCrossfadeController(
            context = this,
            videoDeck = player,
            mediaSourceFactory = sources,
            attachPrimaryListeners = ::attachListeners,
            detachPrimaryListeners = ::detachListeners,
            onActiveDeckSwapped = { newDeck ->
                localStableVolume.sync()
                com.yuno.music.AudioEffectsManager.sync(newDeck.audioSessionId)
                localSleepTimer.sync()
                val nextForwarder = AutoplayForwardingPlayer(newDeck, preloader, crossfade)
                sessionPlayer = nextForwarder
                session?.setPlayer(nextForwarder)
            },
            onSwitchToVideoReload = { item, pos, playWhenReady ->
                player.setMediaItem(item, pos)
                player.prepare()
                player.playWhenReady = playWhenReady
            },
        )
        crossfadeController = crossfade
        attachListeners(player)
        player.repeatMode = if (QueueManager.repeatMode.value == QueueManager.RepeatMode.ONE) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        QueueManager.onRepeatModeChanged = { mode ->
            mainHandler.post {
                val deck = activeDeckProvider()
                deck.repeatMode = if (mode == QueueManager.RepeatMode.ONE) {
                    Player.REPEAT_MODE_ONE
                } else {
                    Player.REPEAT_MODE_OFF
                }
                crossfade.syncConfig()
            }
        }
        com.yuno.music.MusicSeamlessEngine.onLookaheadReady = { _ ->
            mainHandler.post { crossfade.syncGaplessTimeline() }
        }
        PlayerAudioEngine.onMusicAudioConfigChanged = {
            mainHandler.post { crossfade.syncConfig() }
        }
        PlayerAudioEngine.onMusicModeChanged = { isMusic ->
            mainHandler.post { crossfade.onMusicModeChanged(isMusic) }
        }
        PlayerAudioEngine.onMusicCrossfadeTo = { item ->
            crossfade.crossfadeToResolved(item)
        }
        PlayerAudioEngine.onMusicCancelCrossfade = {
            crossfade.cancelForImmediateJump()
        }
        val forwarder = AutoplayForwardingPlayer(player, preloader, crossfade)
        sessionPlayer = forwarder
        AutoplayEnabled.onChanged = { sessionPlayer?.notifyCommandsChanged() }
        QueueManager.onQueueChanged = {
            sessionPlayer?.notifyCommandsChanged()
            mainHandler.post { crossfade.syncGaplessTimeline() }
        }
        session = MediaSession.Builder(this, forwarder)
            .setSessionActivity(openApp)
            .setCallback(SessionCallback())
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        // A window the app has moved on from (a bubble left for the app opened from Home) gets its
        // task removed by System UI; the open window keeps playing. Its task is still listed, as
        // the removed one no longer is by now.
        val open = MainActivity.openTaskId()
        if (open != null && getSystemService(ActivityManager::class.java).appTasks.any { it.taskInfo?.taskId == open }) {
            Log.i("Yuno", "an older window's task was removed; still open in task $open, playing on")
            return
        }
        // Swiping the app away from Recents pauses and ends the session, playing or not
        // (Derek, 2026-10-10; it used to keep playing). onDestroy saves the resume point.
        Log.i("Yuno", "task removed: pausing and stopping")
        pauseAllPlayersAndStopSelf()
    }

    private var resumeSaver: ResumeSaver? = null
    private var watchTime: WatchTimeReporter? = null
    private var stableVolume: StableVolumeController? = null
    private var audioEffectsListener: Player.Listener? = null
    private var sleepTimer: SleepTimerController? = null
    private var queuePreloader: QueuePreloader? = null
    private var sessionPlayer: AutoplayForwardingPlayer? = null
    private var crossfadeController: com.yuno.music.MusicCrossfadeController? = null

    override fun onDestroy() {
        StableVolume.onChanged = null
        PlayerAudioEngine.onBoostChanged = null
        PlayerAudioEngine.onMusicAudioConfigChanged = null
        PlayerAudioEngine.onMusicModeChanged = null
        PlayerAudioEngine.onMusicCrossfadeTo = null
        PlayerAudioEngine.onMusicCancelCrossfade = null
        PlayerAudioEngine.setUltraBoostMb(0)
        com.yuno.music.MusicSeamlessEngine.onLookaheadReady = null
        SleepTimer.onChanged = null
        AutoplayEnabled.onChanged = null
        VideoCodecPreference.onChanged = null
        QueueManager.onQueueChanged = null
        QueueManager.onRepeatModeChanged = null
        audioEffectsListener = null
        crossfadeController?.release()
        crossfadeController = null
        com.yuno.music.AudioEffectsManager.release()
        stableVolume?.release()
        sleepTimer?.release()
        queuePreloader?.release()
        resumeSaver?.saveNow()
        watchTime?.finish()
        session?.run {
            player.release()
            release()
        }
        session = null
        resolver.shutdown()
        super.onDestroy()
    }

    /**
     * Controllers send items carrying only a video ID (Media3 strips URIs crossing the
     * controller boundary). Each one is resolved here into a playable item; the actual
     * streams come from [StreamCache] in [YouTubeMediaSourceFactory].
     */
    private inner class SessionCallback : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> = resolver.submit<MutableList<MediaItem>> {
            mediaItems.map { item ->
                // An opened video is already loaded (the player waited for it); this resolves
                // restored and queued items, which nobody is waiting for yet.
                val trySabr = !PlayerAudioEngine.isMusicMode &&
                    com.yuno.engine.RouteMemory.preferredRoute(this@PlaybackService) == com.yuno.engine.PlaybackRoute.NEWTUBE_SABR &&
                    !com.yuno.engine.SabrCache.isBypassed(item.mediaId)
                val sabr = if (trySabr) {
                    try {
                        com.yuno.engine.NewTubeSabrResolver.resolve(item.mediaId).also {
                            if (!it.isLive) {
                                com.yuno.engine.RouteMemory.recordSuccess(
                                    com.yuno.engine.PlaybackRoute.NEWTUBE_SABR,
                                    this@PlaybackService,
                                )
                            }
                        }
                    } catch (e: com.yuno.engine.NewTubeSabrResolver.SabrResolveException) {
                        if (!e.isLiveStream) {
                            com.yuno.engine.RouteMemory.recordSabrFailure(
                                "${e.code}: ${e.message}",
                                this@PlaybackService,
                            )
                            com.yuno.engine.SabrCache.markBypassed(item.mediaId)
                        }
                        null
                    } catch (e: Exception) {
                        com.yuno.engine.RouteMemory.recordSabrFailure(
                            e.message ?: "sabr_error",
                            this@PlaybackService,
                        )
                        com.yuno.engine.SabrCache.markBypassed(item.mediaId)
                        null
                    }
                } else null

                if (sabr != null && !sabr.isLive) {
                    val artworkUri = item.mediaMetadata.artworkUri ?: sabr.thumbnail.toUri()
                    item.buildUpon()
                        .setUri(YouTube.watchUrl(item.mediaId))
                        .setMediaMetadata(
                            item.mediaMetadata.buildUpon()
                                .setTitle(item.mediaMetadata.title ?: sabr.title)
                                .setArtist(item.mediaMetadata.artist ?: sabr.channel)
                                .setArtworkUri(artworkUri)
                                .setDurationMs(item.mediaMetadata.durationMs ?: sabr.durationSec.takeIf { it > 0 }?.times(1000))
                                .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
                                .build(),
                        )
                        .build()
                } else {
                    val info = BotCheck.withoutWaiting(item.mediaId) { StreamCache.getOrLoad(item.mediaId) }
                    val artworkUri = item.mediaMetadata.artworkUri
                        ?: info.thumbnails.maxByOrNull { it.width * it.height }?.url?.toUri()
                    item.buildUpon()
                        .setUri(YouTube.watchUrl(item.mediaId))
                        .setMediaMetadata(
                            item.mediaMetadata.buildUpon()
                                .setTitle(item.mediaMetadata.title ?: info.name)
                                .setArtist(item.mediaMetadata.artist ?: info.uploaderName)
                                .setArtworkUri(artworkUri)
                                // Kept with the saved session, so a restored queue shows lengths.
                                .setDurationMs(item.mediaMetadata.durationMs ?: info.duration.takeIf { it > 0 }?.times(1000))
                                .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
                                .build(),
                        )
                        .build()
                }
            }.toMutableList()
        }
    }
}

/** [StreamRecoverer]'s progress, for the UI (same process, so plain Compose state). */
object StreamRecovery {
    /** Video whose links are being refetched: the player shows its spinner, not the error. */
    var recovering by mutableStateOf<String?>(null)
        internal set

    /** Refetching failed: video ID and why, shown in the error panel. */
    var failed by mutableStateOf<Pair<String, Throwable>?>(null)
        internal set
}

/** Live diagnostic state for the optional "Stats for nerds" overlay (off by default). */
object PlaybackStats {
    var enabled by mutableStateOf(false)
    var engineLabel by mutableStateOf("—")
        internal set
    var videoWidth by mutableStateOf(0)
        internal set
    var videoHeight by mutableStateOf(0)
        internal set
    var videoFps by mutableStateOf(0f)
        internal set
    var videoCodecMime by mutableStateOf("")
        internal set
    var videoDecoderName by mutableStateOf("")
        internal set
    var isHardwareDecoder by mutableStateOf<Boolean?>(null)
        internal set
    var bitrateMbps by mutableStateOf(0f)
        internal set
    var droppedFrames by mutableStateOf(0)
        internal set

    fun shortCodecLabel(): String {
        val raw = videoCodecMime.lowercase(java.util.Locale.ROOT)
        return when {
            raw.contains("vp09") || raw.contains("vp9") -> "vp09"
            raw.contains("av01") || raw.contains("av1") -> "av01"
            raw.contains("avc") || raw.contains("h264") -> "avc1"
            raw.contains("hev") || raw.contains("hvc") -> "hevc"
            raw.isNotBlank() -> raw.substringAfter('/').substringBefore('.')
            else -> "—"
        }
    }

    internal fun isHardwareDecoderName(name: String): Boolean {
        val lower = name.lowercase(java.util.Locale.ROOT)
        if (lower.startsWith("omx.google.") || lower.startsWith("c2.android.") || lower.contains(".sw.") || lower.contains("dav1d")) {
            return false
        }
        return runCatching {
            val list = android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS)
            val info = list.codecInfos.firstOrNull { !it.isEncoder && it.name.equals(name, ignoreCase = true) }
            if (info != null && android.os.Build.VERSION.SDK_INT >= 29) {
                info.isHardwareAccelerated && !info.isSoftwareOnly
            } else {
                true
            }
        }.getOrDefault(true)
    }
}

/**
 * Adaptive LoadControl that starts fast (500ms / 1500ms, 15s ahead) on Auto/<=1080p and switches
 * immediately to deeper buffers (1000ms / 2000ms, 25s ahead, 64 MB cap) when 1440p/2160p is locked.
 */
@OptIn(UnstableApi::class)
private class AdaptiveBufferingLoadControl(
    private val targetBytes: Int = 64 * 1024 * 1024,
    private val inner: DefaultLoadControl = DefaultLoadControl.Builder()
        .setAllocator(DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE))
        .setTargetBufferBytes(targetBytes)
        .setBufferDurationsMs(
            /* minBufferMs = */ 25_000,
            /* maxBufferMs = */ 60_000,
            /* bufferForPlaybackMs = */ 500,
            /* bufferForPlaybackAfterRebufferMs = */ 1_500,
        )
        .setPrioritizeTimeOverSizeThresholds(false)
        .setBackBuffer(180_000, /* retainBackBufferFromKeyframe = */ true)
        .build(),
) : LoadControl {
    override fun onPrepared(playerId: PlayerId) = inner.onPrepared(playerId)
    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = inner.onTracksSelected(parameters, trackGroups, trackSelections)
    override fun onStopped(playerId: PlayerId) = inner.onStopped(playerId)
    override fun onReleased(playerId: PlayerId) = inner.onReleased(playerId)
    override fun getAllocator(playerId: PlayerId): Allocator = inner.getAllocator(playerId)
    override fun getBackBufferDurationUs(playerId: PlayerId) = inner.getBackBufferDurationUs(playerId)
    override fun retainBackBufferFromKeyframe(playerId: PlayerId) = inner.retainBackBufferFromKeyframe(playerId)
    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
    ) = inner.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        val isHighResPinned = (QualityPreference.height ?: 0) >= 1440
        if (!isHighResPinned) return inner.shouldStartPlayback(parameters)
        val requiredMs = if (parameters.rebuffering) 2_000L else 1_000L
        val speed = maxOf(1f, parameters.playbackSpeed)
        val neededUs = (requiredMs * 1_000L * speed).toLong()
        return parameters.bufferedDurationUs >= neededUs
    }

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        val isHighResPinned = (QualityPreference.height ?: 0) >= 1440
        val minAheadMs = if (isHighResPinned) 25_000L else 15_000L
        val minAheadUs = (minAheadMs * 1_000L * maxOf(1f, parameters.playbackSpeed)).toLong()
        if (parameters.bufferedDurationUs >= minAheadUs &&
            inner.getAllocator(parameters.playerId).totalBytesAllocated >= targetBytes
        ) {
            return false
        }
        return inner.shouldContinueLoading(parameters)
    }
}

/**
 * YouTube refuses a stream URL (HTTP 403) once it expires or the phone's address changes —
 * mobile data does that mid-video without the default network changing. Fetches fresh
 * links and resumes at the same spot; in the service, so background audio recovers too.
 * Again only after [PROGRESS_MS] more of the video: a stream refused twice at the same
 * spot is really refused, and the error stands.
 */
@OptIn(UnstableApi::class)
private class StreamRecoverer(
    private val context: Context,
    private val getPlayer: () -> ExoPlayer,
    private val sources: YouTubeMediaSourceFactory,
    private val resolver: java.util.concurrent.Executor,
) : Player.Listener {
    private val appContext = context.applicationContext
    private val player: ExoPlayer get() = getPlayer()
    private val main = Handler(Looper.getMainLooper())
    private var lastId: String? = null
    private var lastPositionMs = 0L
    private var lastAttemptMs = 0L
    private var failoverInFlightId: String? = null
    private var stallStartedMs = 0L
    private var stallLastBufferedMs = -1L

    private val stallWatchdog = object : Runnable {
        override fun run() {
            val id = player.currentMediaItem?.mediaId?.ifBlank { null }
            if (id != null &&
                sources.isSabrActive(id) &&
                player.playbackState == Player.STATE_BUFFERING &&
                player.playWhenReady &&
                !player.isCurrentMediaItemLive &&
                failoverInFlightId != id
            ) {
                val now = android.os.SystemClock.elapsedRealtime()
                val buffered = player.bufferedPosition
                if (buffered > stallLastBufferedMs + 128L) {
                    stallLastBufferedMs = buffered
                    stallStartedMs = now
                } else if (stallStartedMs == 0L) {
                    stallStartedMs = now
                    stallLastBufferedMs = buffered
                } else if (now - stallStartedMs >= SABR_STALL_THRESHOLD_MS) {
                    val item = player.currentMediaItem
                    if (item != null) {
                        Log.w("Yuno", "SABR stalled >6s at 0 KB/s for $id; failing over to Official Yuno")
                        triggerSabrFailover(
                            id = id,
                            item = item,
                            positionMs = player.currentPosition,
                            reason = "mid_stream_stall_6s",
                            fromWatchdog = true,
                        )
                        return
                    }
                }
                main.postDelayed(this, WATCHDOG_POLL_MS)
            } else {
                stallStartedMs = 0L
                stallLastBufferedMs = -1L
            }
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        stallStartedMs = 0L
        stallLastBufferedMs = -1L
        main.removeCallbacks(stallWatchdog)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        val id = player.currentMediaItem?.mediaId?.ifBlank { null }
        when (playbackState) {
            Player.STATE_READY -> {
                stallStartedMs = 0L
                stallLastBufferedMs = -1L
                main.removeCallbacks(stallWatchdog)
                if (id != null && sources.isSabrActive(id)) {
                    com.yuno.engine.RouteMemory.recordSuccess(
                        com.yuno.engine.PlaybackRoute.NEWTUBE_SABR,
                        appContext,
                    )
                }
            }
            Player.STATE_BUFFERING -> {
                if (id != null && sources.isSabrActive(id) && player.playWhenReady && !player.isCurrentMediaItemLive) {
                    if (stallStartedMs == 0L) {
                        stallStartedMs = android.os.SystemClock.elapsedRealtime()
                        stallLastBufferedMs = player.bufferedPosition
                    }
                    main.removeCallbacks(stallWatchdog)
                    main.postDelayed(stallWatchdog, WATCHDOG_POLL_MS)
                }
            }
            else -> {
                stallStartedMs = 0L
                stallLastBufferedMs = -1L
                main.removeCallbacks(stallWatchdog)
            }
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        val item = player.currentMediaItem ?: return
        val id = item.mediaId
        val isSabrErr = sources.isSabrActive(id) || hasCause(error, com.yuno.engine.sabr.SabrException::class.java)
        if (isSabrErr && id.isNotBlank() && !com.yuno.engine.SabrCache.isBypassed(id)) {
            val detail = error.cause?.message ?: error.errorCodeName
            Log.w("Yuno", "SABR error for $id ($detail); failing over to Official Yuno")
            triggerSabrFailover(
                id = id,
                item = item,
                positionMs = player.currentPosition,
                reason = detail,
                fromWatchdog = false,
            )
            return
        }
        if (error.errorCode != PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS) return
        val position = player.currentPosition
        val live = player.isCurrentMediaItemLive
        val now = android.os.SystemClock.elapsedRealtime()
        if (live) {
            // A live refusal reloads the manifest at the edge. Another one inside 15s is a real stop.
            if (id == lastId && now - lastAttemptMs < LIVE_RETRY_MS) {
                Log.w("Yuno", "live stream refused again for $id; giving up")
                StreamRecovery.recovering = null
                StreamRecovery.failed = id to java.io.IOException("YouTube refused the stream")
                return
            }
        } else if (id == lastId && position < lastPositionMs + PROGRESS_MS) {
            Log.w("Yuno", "stream refused again for $id at ${position / 1000}s; giving up")
            return
        }
        lastId = id
        lastPositionMs = position
        lastAttemptMs = now
        Log.i("Yuno", "stream refused for $id; re-extracting" + if (live) " at the live edge" else " and resuming at ${position / 1000}s")
        StreamRecovery.failed = null
        StreamRecovery.recovering = id
        StreamCache.invalidate(id)
        resolver.execute {
            val result = runCatching { BotCheck.retryingBlocking(id) { StreamCache.getOrLoad(id) } }
            main.post {
                StreamRecovery.recovering = null
                // The user moved on (another video, Try again) while the links loaded.
                if (player.currentMediaItem?.mediaId != id || player.playerError == null) return@post
                result
                    .onSuccess { resume(item, if (live) C.TIME_UNSET else position) }
                    .onFailure {
                        Log.w("Yuno", "re-extracting $id failed", it)
                        StreamRecovery.failed = id to it
                    }
            }
        }
    }

    private fun triggerSabrFailover(
        id: String,
        item: MediaItem,
        positionMs: Long,
        reason: String,
        fromWatchdog: Boolean,
    ) {
        if (failoverInFlightId == id) return
        failoverInFlightId = id
        stallStartedMs = 0L
        main.removeCallbacks(stallWatchdog)
        com.yuno.engine.RouteMemory.recordSabrFailure(reason, appContext)
        com.yuno.engine.SabrCache.markBypassed(id)
        StreamRecovery.failed = null
        StreamRecovery.recovering = id
        StreamCache.invalidate(id)
        val resumePos = positionMs.coerceAtLeast(0L)
        resolver.execute {
            val result = runCatching { BotCheck.retryingBlocking(id) { StreamCache.getOrLoad(id) } }
            main.post {
                failoverInFlightId = null
                StreamRecovery.recovering = null
                if (player.currentMediaItem?.mediaId != id) return@post
                if (!fromWatchdog && player.playerError == null && !sources.isSabrActive(id)) return@post
                result
                    .onSuccess {
                        com.yuno.engine.RouteMemory.recordSuccess(
                            com.yuno.engine.PlaybackRoute.OFFICIAL_YUNO_NEWPIPE,
                            appContext,
                        )
                        val resumeAt = if (player.isCurrentMediaItemLive) C.TIME_UNSET else resumePos
                        resume(item, resumeAt)
                        player.play()
                    }
                    .onFailure {
                        Log.w("Yuno", "SABR failover to Official Yuno failed for $id", it)
                        StreamRecovery.failed = id to it
                    }
            }
        }
    }

    private fun hasCause(throwable: Throwable?, target: Class<*>): Boolean {
        var cur: Throwable? = throwable
        var depth = 0
        while (cur != null && depth++ < 8) {
            if (target.isInstance(cur)) return true
            cur = cur.cause
        }
        return false
    }

    /**
     * A fresh source for the same item: added behind the refused one, which is then dropped
     * so the new one takes its index (no transient jump the UI's queue trimming could see).
     */
    private fun resume(item: MediaItem, positionMs: Long) {
        val index = player.currentMediaItemIndex
        player.addMediaSource(index + 1, sources.createMediaSource(item))
        player.removeMediaItem(index)
        player.seekTo(index, positionMs)
        player.prepare()
    }

    private companion object {
        const val PROGRESS_MS = 30_000L
        const val LIVE_RETRY_MS = 15_000L
        const val WATCHDOG_POLL_MS = 1_500L
        const val SABR_STALL_THRESHOLD_MS = 6_000L
    }
}

/**
 * Tells the signed-in account what was actually watched, as the web player does: when a
 * video starts, the playback ping (it joins watch history); while it plays, watch-time pings
 * at 10, 20 and 30 s and then every 40 s, plus on pause, seek and moving on, each carrying
 * the stretches played since the last one. YouTube builds its recommendations on watch time;
 * with only the start ping, every video looked abandoned at 0 s (Derek, 2026-10-10: Home's
 * suggestions were worse than the app's). In the service, so background audio counts too.
 */
@OptIn(UnstableApi::class)
private class WatchTimeReporter(private val getPlayer: () -> ExoPlayer) : Player.Listener {
    private val player: ExoPlayer get() = getPlayer()
    private val reporter = HistorySyncReporter().apply {
        attachPositionProviders(
            positionMs = { player.currentPosition.coerceAtLeast(0L) },
            durationMs = { player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L },
        )
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val id = mediaItem?.mediaId?.ifBlank { null }
        val dur = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
        reporter.onTrackStarted(id, dur, player.isPlaying, player.currentPosition, isMusic = PlayerAudioEngine.isMusicMode)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        val dur = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
        reporter.onPlayingChanged(isPlaying, player.currentPosition, dur)
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        val sameItem = oldPosition.mediaItemIndex == newPosition.mediaItemIndex &&
            oldPosition.mediaItem?.mediaId == newPosition.mediaItem?.mediaId
        reporter.onPositionDiscontinuity(oldPosition.positionMs, newPosition.positionMs, sameItem)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState == Player.STATE_ENDED) {
            val dur = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
            val pos = if (dur > 0L) dur else player.currentPosition.coerceAtLeast(0L)
            reporter.finishCurrent(pos, dur, ended = true)
        }
    }

    /** The video is over for this session (moved on, closed, service ending): last ping. */
    fun finish() {
        val dur = player.duration.takeIf { it > 0 && it != C.TIME_UNSET } ?: 0L
        reporter.finishCurrent(player.currentPosition.coerceAtLeast(0L), dur)
    }
}

/**
 * Keeps the last 3 minutes of the video in memory (rewinds and replays within them are
 * instant) and loads ahead as far as a memory budget allows, topping up continuously.
 *
 * The budget covers the back buffer too (the allocator counts both), so it is 60% of the
 * app's large heap (largeHeap is on): ~300 MB on a Pixel. At 1080p (~7 Mbps) that is 3 min
 * behind + ~2 min ahead; far more ahead at lower qualities.
 * However full the budget, the player always loads [MIN_AHEAD_MS] ahead, so a full back
 * buffer can never starve playback.
 * Starting needs 1 s of media (2 s after a stall): at 1080p60 that halves what must download
 * before the first frame.
 */
@OptIn(UnstableApi::class)
private class MemoryBudgetLoadControl(
    context: Context,
    private val budgetBytes: Long = context.getSystemService(ActivityManager::class.java)
        .largeMemoryClass * 1024L * 1024L * 60 / 100,
    private val inner: DefaultLoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(MIN_AHEAD_MS, Int.MAX_VALUE, 500, 1_500)
        .setBackBuffer(BACK_BUFFER_MS, /* retainBackBufferFromKeyframe = */ true)
        .setPrioritizeTimeOverSizeThresholds(false)
        .setTargetBufferBytes(budgetBytes.toInt())
        .build(),
) : LoadControl {
    // Forwarded one by one: Kotlin's `by` delegation skips Java default methods, and every
    // method the player calls is one (the old defaults throw "not implemented").
    override fun onPrepared(playerId: PlayerId) = inner.onPrepared(playerId)
    override fun onTracksSelected(
        parameters: LoadControl.Parameters,
        trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection?>,
    ) = inner.onTracksSelected(parameters, trackGroups, trackSelections)
    override fun onStopped(playerId: PlayerId) = inner.onStopped(playerId)
    override fun onReleased(playerId: PlayerId) = inner.onReleased(playerId)
    override fun getAllocator(playerId: PlayerId): Allocator = inner.getAllocator(playerId)
    override fun getBackBufferDurationUs(playerId: PlayerId) = inner.getBackBufferDurationUs(playerId)
    override fun retainBackBufferFromKeyframe(playerId: PlayerId) =
        inner.retainBackBufferFromKeyframe(playerId)
    override fun shouldStartPlayback(parameters: LoadControl.Parameters) =
        inner.shouldStartPlayback(parameters)
    override fun shouldContinuePreloading(
        playerId: PlayerId,
        timeline: Timeline,
        mediaPeriodId: MediaSource.MediaPeriodId,
        bufferedDurationUs: Long,
    ) = inner.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)

    override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
        // Media time drains faster at higher speeds; keep the same wall-clock cushion.
        val minAheadUs = (MIN_AHEAD_MS * 1_000L * maxOf(1f, parameters.playbackSpeed)).toLong()
        if (parameters.bufferedDurationUs < minAheadUs) return true
        return inner.getAllocator(parameters.playerId).totalBytesAllocated < budgetBytes
    }

    companion object {
        const val MIN_AHEAD_MS = 15_000
        const val BACK_BUFFER_MS = 3 * 60_000
    }
}

/**
 * Each video starts at 1×, or at the remembered speed ([PlaybackSpeed]). Only a new video
 * resets it: fresh links (StreamRecoverer) or a quality switch reload the same video and keep
 * the speed it was playing at.
 */
private class SpeedKeeper(private val getPlayer: () -> ExoPlayer) : Player.Listener {
    private val player: ExoPlayer get() = getPlayer()
    private var videoId: String? = null

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val id = mediaItem?.mediaId?.ifBlank { null } ?: return
        if (id == videoId) return
        videoId = id
        AudioTrackPreference.reset()
        // Resolved before it was added (onAddMediaItems), so its details are in the cache by now.
        val music = StreamCache.get(id)?.let(YouTube::isMusic)
            ?: (com.yuno.engine.SabrCache.get(id)?.isMusic == true)
        val speed = PlaybackSpeed.forNewVideo(music)
        player.setPlaybackSpeed(speed)
        if (music) Log.i("Yuno", "speed for $id: ${speed}× (music)")
    }
}

/**
 * Schedules SponsorBlock auto-skips for each video as it becomes current. Runs in the
 * service, so skips happen while the app is in the background too.
 *
 * Each auto-skip segment gets a PlayerMessage at its start (delivered once, so seeking
 * back into a segment plays it — the user's choice wins). On delivery the audio fades out
 * (300 ms), the player jumps to the segment end, and fades back in (450 ms): never a hard cut.
 */
@OptIn(UnstableApi::class)
private class SponsorSkipper(private val getPlayer: () -> ExoPlayer) : Player.Listener {
    private val player: ExoPlayer get() = getPlayer()
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val id = mediaItem?.mediaId?.takeIf { it.isNotBlank() } ?: return
        io.execute {
            val segments = SponsorBlock.fetch(id)
            main.post {
                SponsorBlock.forUi[id] = segments
                // Still the same item? (The user may have moved on during the lookup.)
                if (player.currentMediaItem?.mediaId != id) return@post
                val index = player.currentMediaItemIndex
                segments.forEach { segment ->
                    player.createMessage { _, _ -> skip(id, segment) }
                        .setLooper(Looper.getMainLooper())
                        .setPosition(index, segment.startMs)
                        .send()
                }
            }
        }
    }

    private fun skip(videoId: String, segment: SponsorBlock.Segment) {
        // Settings are read at the moment of the skip, so changing them applies immediately.
        if (!SponsorBlock.enabled || segment.action != SponsorBlock.Action.Auto) return
        if (player.currentMediaItem?.mediaId != videoId) return
        if (player.currentPosition > segment.endMs - 500) return
        Log.i("Yuno", "SponsorBlock: skipping ${segment.category.key} ${segment.startMs}-${segment.endMs} in $videoId")
        ramp(from = 1f, to = 0f, durationMs = 300) {
            player.seekTo(segment.endMs)
            SponsorBlock.lastSkip = SponsorBlock.Skip(videoId, segment)
            ramp(from = 0f, to = 1f, durationMs = 450) {}
        }
    }

    private fun ramp(from: Float, to: Float, durationMs: Long, then: () -> Unit) {
        val start = android.os.SystemClock.uptimeMillis()
        val step = object : Runnable {
            override fun run() {
                val t = ((android.os.SystemClock.uptimeMillis() - start).toFloat() / durationMs).coerceIn(0f, 1f)
                player.volume = from + (to - from) * t
                if (t < 1f) main.postDelayed(this, 16) else then()
            }
        }
        main.post(step)
    }
}

/**
 * Builds the media source for a video ID. YouTube serves video and audio as separate
 * streams, so they're merged. Each is wrapped in a generated DASH manifest — the same
 * technique NewPipe uses — which makes ExoPlayer fetch in ranged chunks; requesting a
 * whole stream in one go gets throttled to a crawl. The Shorts players (Shorts.kt) use it too.
 */
@OptIn(UnstableApi::class)
internal class YouTubeMediaSourceFactory(
    context: Context,
    private val bandwidthMeter: androidx.media3.exoplayer.upstream.BandwidthMeter? = null,
) : MediaSource.Factory {
    private val appContext = context.applicationContext
    // Dedicated HTTP/2 + HTTP/1.1 client for Media3 playback (isolated from Net.kt) so 4K video,
    // Opus audio, and SABR chunk requests multiplex cleanly without head-of-line stalling.
    private val playbackClient = Net.client.newBuilder()
        .dns(com.yuno.engine.FastDns)
        .protocols(listOf(okhttp3.Protocol.HTTP_2, okhttp3.Protocol.HTTP_1_1))
        .connectionPool(okhttp3.ConnectionPool(10, 5, java.util.concurrent.TimeUnit.MINUTES))
        .dispatcher(okhttp3.Dispatcher().apply { maxRequestsPerHost = 12 })
        .build().also { client ->
            com.yuno.engine.FastDns.warmPlaybackPool(client)
        }
    // Uncached, non-redirecting HTTP/2+HTTP/1.1 transport dedicated directly to stateful SABR POST responses.
    private val sabrClient = playbackClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(25, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    private val activeRoutes = java.util.concurrent.ConcurrentHashMap<String, com.yuno.engine.PlaybackRoute>()
    private val activeRouteLabels = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val upstreamDataSourceFactory: DataSource.Factory = DefaultDataSource.Factory(
        appContext,
        OkHttpDataSource.Factory(playbackClient).setUserAgent(Net.USER_AGENT),
    )
    // Anti-throttle ~9.5 MB ranged chunking strictly for direct non-SABR googlevideo.com URLs.
    private val chunkedUpstreamDataSourceFactory: DataSource.Factory =
        com.yuno.engine.YoutubeChunkedDataSource.Factory(upstreamDataSourceFactory)
    // Disk cache kept strictly for Music, Shorts, audio, and <= 1080p streams (bypassed for SABR and >= 1440p).
    private val dataSourceFactory: DataSource.Factory =
        com.yuno.engine.MediaCacheManager.wrapFactory(appContext, chunkedUpstreamDataSourceFactory)
    private val fallback = DefaultMediaSourceFactory(dataSourceFactory)

    fun isSabrActive(videoId: String?): Boolean =
        videoId != null && activeRoutes[videoId] == com.yuno.engine.PlaybackRoute.NEWTUBE_SABR

    fun routeLabel(videoId: String?): String =
        if (videoId == null) "—" else activeRouteLabels[videoId] ?: "NewPipe (Chunked HTTP)"

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory =
        apply { fallback.setDrmSessionManagerProvider(provider) }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory =
        apply { fallback.setLoadErrorHandlingPolicy(policy) }

    override fun getSupportedTypes(): IntArray = fallback.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val id = mediaItem.mediaId
        // Strictly scoped to Music Mode (`MUSIC_AUDIO_ONLY`): prefer the dedicated 100 MB audio cache
        // when StreamCache is ready so Gapless/Crossfade keep working uninterrupted; fallback to SABR if needed.
        if (PlayerAudioEngine.isMusicMode) {
            StreamCache.get(id)?.let { musicInfo ->
                com.yuno.music.MusicAudioCache.createAudioMediaSource(appContext, musicInfo, mediaItem)?.let {
                    activeRoutes[id] = com.yuno.engine.PlaybackRoute.OFFICIAL_YUNO_NEWPIPE
                    activeRouteLabels[id] = "Music Audio"
                    return it
                }
            }
        }
        val canUseSabr = bandwidthMeter != null &&
            com.yuno.engine.PlaybackEnginePreference.useSabr &&
            !com.yuno.engine.SabrCache.isBypassed(id) &&
            (!PlayerAudioEngine.isMusicMode || StreamCache.get(id) == null) &&
            com.yuno.engine.RouteMemory.preferredRoute(appContext) == com.yuno.engine.PlaybackRoute.NEWTUBE_SABR
        if (canUseSabr) {
            val sabrResolved = com.yuno.engine.SabrCache.get(id)
            if (sabrResolved != null && !sabrResolved.isLive) {
                val sabrInfo = runCatching {
                    sabrResolved.buildStreamInfo(
                        qualityHeight = QualityPreference.height,
                        preferredAudioKey = AudioTrackPreference.selectedTrackKey,
                        originalAudioLock = OriginalAudioLock.on,
                        highQualityAudio = HighQualityAudio.on,
                    )
                }.getOrNull()
                if (sabrInfo != null) {
                    val sabrTransport = OkHttpDataSource.Factory(sabrClient)
                        .setUserAgent(sabrResolved.mediaUserAgent)
                    val minBwBps = if (com.yuno.engine.RouteMemory.networkBucket(appContext) == "wifi") {
                        25_000_000L
                    } else {
                        0L
                    }
                    activeRoutes[id] = com.yuno.engine.PlaybackRoute.NEWTUBE_SABR
                    activeRouteLabels[id] = "SABR (${sabrResolved.clientName})"
                    PlaybackStats.engineLabel = activeRouteLabels[id] ?: "SABR"
                    Log.i("Yuno", "media source $id: NewTube SABR (${sabrInfo.tracks.size} tracks via ${sabrResolved.clientName})")
                    return com.yuno.engine.sabr.SabrMediaSource(sabrInfo, sabrTransport, bandwidthMeter!!, minBwBps)
                }
            }
        }
        activeRoutes[id] = com.yuno.engine.PlaybackRoute.OFFICIAL_YUNO_NEWPIPE
        val info = StreamCache.get(id) ?: run {
            activeRouteLabels[id] = "NewPipe (Chunked HTTP)"
            return fallback.createMediaSource(mediaItem)
        }
        when (val live = info.liveSource()) {
            is LiveSource.Dash -> {
                activeRouteLabels[id] = "Live DASH"
                return liveDash(live.url, mediaItem)
            }
            is LiveSource.Hls -> {
                activeRouteLabels[id] = "Live HLS"
                return liveHls(live.url, mediaItem)
            }
            null -> Unit
        }
        // Strictly scoped to Music Mode (`MUSIC_AUDIO_ONLY`): use the dedicated 100 MB audio cache + Wi-Fi/Mobile quality tier.
        if (PlayerAudioEngine.isMusicMode) {
            com.yuno.music.MusicAudioCache.createAudioMediaSource(appContext, info, mediaItem)?.let {
                activeRouteLabels[id] = "Music Audio"
                return it
            }
        }
        val picked = StreamSelection.pick(info)
        val hwVideo = pickHardwareSafeVideo(info, QualityPreference.height)
        // Auto: adaptive multi-representation DASH ladder (up to 2160p HW VP9 when available).
        if (QualityPreference.height == null && picked.audio != null) {
            val ladder = buildAdaptiveLadder(info)
            val adaptive = if (ladder.size >= 2) adaptiveVideo(info, ladder, mediaItem) else null
            if (adaptive != null) {
                activeRouteLabels[id] = "NewPipe (Chunked DASH)"
                PlaybackStats.engineLabel = "NewPipe (Chunked DASH)"
                Log.i("Yuno", "media source ${mediaItem.mediaId}: adaptive video ${ladder.joinToString("/") { "${it.height}" }}p + audio itag ${picked.audio.itag}")
                return MergingMediaSource(true, true, adaptive, source(picked.audio, info.duration, mediaItem, bypassDiskCache = false))
            }
        }
        val video = hwVideo ?: picked.video
        val audio = picked.audio
        val bypassCacheForVideo = (video?.height ?: 0) >= 1440
        activeRouteLabels[id] = if (video?.itagItem != null && info.duration > 0) "NewPipe (Chunked DASH)" else "NewPipe (Chunked HTTP)"
        PlaybackStats.engineLabel = activeRouteLabels[id] ?: "NewPipe (Chunked DASH)"
        Log.i(
            "Yuno",
            "media source ${mediaItem.mediaId}: " + if (video != null && audio != null) "video itag ${video.itag} (${video.height}p ${video.codec}) + audio itag ${audio.itag}"
            else "combined fallback itag ${picked.muxed?.itag} (${picked.muxed?.height}p); video=${video != null} audio=${audio != null}; " +
                "audio offered: " + info.audioStreams.joinToString { "${it.itag}/${it.format}/${it.deliveryMethod}/url=${it.isUrl}/${it.audioTrackType}" },
        )
        return when {
            video != null && audio != null -> MergingMediaSource(
                /* adjustPeriodTimeOffsets = */ true,
                /* clipDurations = */ true,
                source(video, info.duration, mediaItem, bypassDiskCache = bypassCacheForVideo),
                source(audio, info.duration, mediaItem, bypassDiskCache = false),
            )
            picked.muxed != null -> source(picked.muxed, info.duration, mediaItem, bypassDiskCache = (picked.muxed.height >= 1440))
            // Nothing playable: let the default factory fail on the watch URL so the
            // player reports an error instead of hanging.
            else -> fallback.createMediaSource(mediaItem)
        }
    }

    /** Strictly blocks software AV1 at >= 1080p/4K and prefers HW VP9 for 1440p/2160p. */
    private fun pickHardwareSafeVideo(
        info: org.schabi.newpipe.extractor.stream.StreamInfo,
        chosenHeight: Int?,
    ): org.schabi.newpipe.extractor.stream.VideoStream? {
        val candidates = info.videoOnlyStreams
            .filter {
                it.isUrl &&
                    it.deliveryMethod == org.schabi.newpipe.extractor.stream.DeliveryMethod.PROGRESSIVE_HTTP &&
                    it.height > 0
            }
        if (candidates.isEmpty()) return null
        val ceiling = chosenHeight ?: 2160
        val scoped = candidates.filter { it.height <= ceiling }.ifEmpty { candidates }
        val hwSafe = scoped.filter { vs ->
            val codec = vs.codec.orEmpty().lowercase(java.util.Locale.ROOT)
            !(codec.startsWith("av01") && !VideoCodecPreference.allowsAv1ForHeight(vs.height))
        }.ifEmpty { scoped }
        fun codecRank(vs: org.schabi.newpipe.extractor.stream.VideoStream): Int {
            val c = vs.codec.orEmpty().lowercase(java.util.Locale.ROOT)
            return when {
                vs.height >= 1440 && (c.startsWith("vp9") || c.startsWith("vp09")) -> 0
                c.startsWith("avc") -> 0
                c.startsWith("vp9") || c.startsWith("vp09") -> 1
                c.startsWith("av01") -> if (VideoCodecPreference.allowsAv1ForHeight(vs.height)) 1 else 3
                else -> 4
            }
        }
        return hwSafe
            .sortedWith(
                compareBy<org.schabi.newpipe.extractor.stream.VideoStream> {
                    if (it.height <= ceiling) ceiling - it.height else it.height
                }
                    .thenBy { codecRank(it) }
                    .thenByDescending { it.fps }
                    .thenByDescending { it.bitrate },
            )
            .firstOrNull()
    }

    /** Builds an adaptive multi-rung ladder up to 2160p HW VP9 (never software AV1 >= 1080p). */
    private fun buildAdaptiveLadder(
        info: org.schabi.newpipe.extractor.stream.StreamInfo,
    ): List<org.schabi.newpipe.extractor.stream.VideoStream> {
        val usable = info.videoOnlyStreams.filter {
            it.isUrl &&
                it.deliveryMethod == org.schabi.newpipe.extractor.stream.DeliveryMethod.PROGRESSIVE_HTTP &&
                it.height in 1..2160 &&
                it.itagItem != null
        }
        val hwSafe = usable.filter { vs ->
            val c = vs.codec.orEmpty().lowercase(java.util.Locale.ROOT)
            !(c.startsWith("av01") && !VideoCodecPreference.allowsAv1ForHeight(vs.height))
        }.ifEmpty { usable }
        val vp9 = hwSafe.filter {
            val c = it.codec.orEmpty().lowercase(java.util.Locale.ROOT)
            c.startsWith("vp9") || c.startsWith("vp09")
        }
        val avc = hwSafe.filter { it.codec.orEmpty().lowercase(java.util.Locale.ROOT).startsWith("avc") }
        val hasHighResVp9 = VideoCodecPreference.hasHardwareVp9 && vp9.any { it.height >= 1440 }
        val family = when {
            hasHighResVp9 -> vp9
            VideoCodecPreference.hasHardwareVp9 && vp9.isNotEmpty() && avc.isEmpty() -> vp9
            avc.isNotEmpty() -> avc
            vp9.isNotEmpty() -> vp9
            else -> hwSafe
        }
        return family
            .groupBy { it.height }
            .map { (_, sameHeight) -> sameHeight.maxBy { it.fps * 100_000L + it.bitrate } }
            .sortedBy { it.height }
    }

    /**
     * One DASH adaptation set holding every rung of the Auto ladder (up to 4K HW VP9).
     * Bypasses SimpleCache writes when >= 1440p rungs exist so 4K bursts never stall on flash I/O.
     */
    private fun adaptiveVideo(
        info: org.schabi.newpipe.extractor.stream.StreamInfo,
        ladder: List<org.schabi.newpipe.extractor.stream.VideoStream>,
        mediaItem: MediaItem,
    ): MediaSource? {
        val durationSec = info.duration.takeIf { it > 0 } ?: return null
        val manifests = ladder.mapNotNull { stream ->
            runCatching {
                val xml = YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(stream.content, stream.itagItem!!, durationSec)
                DashManifestParser().parse(Uri.parse(stream.content), ByteArrayInputStream(xml.toByteArray()))
            }.getOrNull()
        }
        if (manifests.size < 2) return null
        val representations = manifests.map { it.getPeriod(0).adaptationSets[0].representations[0] }
        val base = manifests.first()
        val manifest = DashManifest(
            base.availabilityStartTimeMs, base.durationMs, base.minBufferTimeMs, false,
            C.TIME_UNSET, C.TIME_UNSET, C.TIME_UNSET, C.TIME_UNSET, null, null, null, null,
            listOf(Period("0", 0, listOf(AdaptationSet(0, C.TRACK_TYPE_VIDEO, representations, emptyList(), emptyList(), emptyList())))),
        )
        val hasHighRes = ladder.any { it.height >= 1440 }
        val dsFactory = if (hasHighRes) chunkedUpstreamDataSourceFactory else dataSourceFactory
        return DashMediaSource.Factory(dsFactory).createMediaSource(manifest, mediaItem)
    }

    /** MeeTube's live route: the DASH manifest URL, refreshed by their live parser (never cached to disk). */
    private fun liveDash(url: String, mediaItem: MediaItem): MediaSource =
        DashMediaSource.Factory(DefaultDashChunkSource.Factory(upstreamDataSourceFactory), upstreamDataSourceFactory)
            .setManifestParser(LiveDashManifestParser())
            .createMediaSource(mediaItem.buildUpon().setUri(url).setMimeType(MimeTypes.APPLICATION_MPD).build())

    /** The HLS playlist, used when the live answer has no DASH url (never cached to disk). */
    private fun liveHls(url: String, mediaItem: MediaItem): MediaSource =
        HlsMediaSource.Factory(upstreamDataSourceFactory)
            .setAllowChunklessPreparation(true)
            .createMediaSource(mediaItem.buildUpon().setUri(url).setMimeType(MimeTypes.APPLICATION_M3U8).build())

    private fun source(
        stream: Stream,
        durationSec: Long,
        mediaItem: MediaItem,
        bypassDiskCache: Boolean,
    ): MediaSource {
        val url = stream.content
        val itag = stream.itagItem
        val dsFactory = if (bypassDiskCache) chunkedUpstreamDataSourceFactory else dataSourceFactory
        if (itag != null && durationSec > 0) {
            val dash = runCatching {
                val xml = YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(url, itag, durationSec)
                val manifest = DashManifestParser().parse(Uri.parse(url), ByteArrayInputStream(xml.toByteArray()))
                DashMediaSource.Factory(dsFactory).createMediaSource(manifest, mediaItem)
            }.getOrNull()
            if (dash != null) return dash
        }
        // Manifest generation failed: chunked progressive still plays without post-8s throttling.
        return ProgressiveMediaSource.Factory(dsFactory)
            .createMediaSource(mediaItem.buildUpon().setUri(url).build())
    }
}

/**
 * Attaches Android's LoudnessEnhancer safely to ExoPlayer's audio session ID when Stable Volume
 * is enabled, evening out quiet dialogue and loud peaks cleanly.
 */
@OptIn(UnstableApi::class)
private class StableVolumeController(private val getPlayer: () -> ExoPlayer) : Player.Listener {
    private val player: ExoPlayer get() = getPlayer()
    private var enhancer: android.media.audiofx.LoudnessEnhancer? = null
    private var attachedSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    override fun onAudioSessionIdChanged(audioSessionId: Int) = sync()

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying && StableVolume.on && enhancer == null) sync()
    }

    fun sync() {
        val ultraMb = PlayerAudioEngine.ultraBoostMb
        val targetGainMb = when {
            ultraMb > 0 && StableVolume.on -> minOf(1400, 400 + ultraMb)
            ultraMb > 0 -> ultraMb
            StableVolume.on -> 650
            else -> 0
        }
        val sid = player.audioSessionId
        if (targetGainMb <= 0 || sid == C.AUDIO_SESSION_ID_UNSET || sid <= 0) {
            runCatching { enhancer?.enabled = false }
            if (sid == C.AUDIO_SESSION_ID_UNSET || sid <= 0) release()
            return
        }
        if (enhancer != null && attachedSessionId == sid) {
            runCatching {
                enhancer?.setTargetGain(targetGainMb)
                enhancer?.enabled = true
            }
            return
        }
        release()
        runCatching {
            enhancer = android.media.audiofx.LoudnessEnhancer(sid).apply {
                setTargetGain(targetGainMb)
                enabled = true
            }
            attachedSessionId = sid
        }.onFailure {
            Log.w("Yuno", "LoudnessEnhancer unavailable on device", it)
            release()
        }
    }

    fun release() {
        runCatching { enhancer?.release() }
        enhancer = null
        attachedSessionId = C.AUDIO_SESSION_ID_UNSET
    }
}

/**
 * Background-safe sleep timer: counts down even while the phone is locked and fades volume out
 * over 2 seconds before pausing playback (or pauses at the end of the current video).
 */
private class SleepTimerController(private val getPlayer: () -> ExoPlayer) : Player.Listener {
    private val player: ExoPlayer get() = getPlayer()
    private val main = Handler(Looper.getMainLooper())
    private var fading = false
    private val tick = object : Runnable {
        override fun run() {
            if (SleepTimer.mode != SleepTimer.Mode.Timed) return
            val remaining = SleepTimer.updateRemaining(android.os.SystemClock.elapsedRealtime())
            if (remaining <= 0L) {
                triggerFadePause()
            } else {
                main.postDelayed(this, 1_000L)
            }
        }
    }

    fun sync() {
        main.removeCallbacks(tick)
        if (SleepTimer.mode == SleepTimer.Mode.Timed && !fading) {
            main.post(tick)
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (SleepTimer.mode == SleepTimer.Mode.EndOfVideo && reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
            AutoplayEngine.markSleepTimerEnded(mediaItem?.mediaId)
            player.pause()
            SleepTimer.cancel()
        }
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (SleepTimer.mode == SleepTimer.Mode.EndOfVideo && playbackState == Player.STATE_ENDED) {
            AutoplayEngine.markSleepTimerEnded(player.currentMediaItem?.mediaId)
            player.pause()
            SleepTimer.cancel()
        }
    }

    private fun triggerFadePause() {
        if (fading) return
        fading = true
        val startVol = player.volume.coerceIn(0f, 1f)
        if (!player.isPlaying || startVol <= 0.01f) {
            player.pause()
            player.volume = 1f
            fading = false
            SleepTimer.cancel()
            return
        }
        val steps = 20
        val stepMs = 100L
        var step = 0
        val fadeStep = object : Runnable {
            override fun run() {
                step++
                val frac = (1f - step.toFloat() / steps).coerceIn(0f, 1f)
                player.volume = startVol * frac
                if (step < steps && player.isPlaying) {
                    main.postDelayed(this, stepMs)
                } else {
                    player.pause()
                    player.volume = startVol
                    fading = false
                    SleepTimer.cancel()
                }
            }
        }
        main.post(fadeStep)
    }

    fun release() {
        main.removeCallbacksAndMessages(null)
        fading = false
    }
}

/**
 * Pre-resolves stream metadata for the next queued (or Autoplay) video ~20 seconds before the current
 * one finishes, and handles seamless Autoplay in background / locked-screen / floating mini player mode
 * plus MediaSession lock-screen Skip-to-Next actions.
 */
@OptIn(UnstableApi::class)
private class QueuePreloader(
    context: Context,
    private val getPlayer: () -> ExoPlayer,
    private val io: java.util.concurrent.Executor,
    private val cancelCrossfade: () -> Unit = {},
) : Player.Listener {
    private val appContext = context.applicationContext
    private val player: ExoPlayer get() = getPlayer()
    private val main = Handler(Looper.getMainLooper())
    private var lastPrefetchedId: String? = null
    private var lastAutoplayResolvedForId: String? = null
    private var advancingForId: String? = null
    @Volatile
    private var skipGeneration = 0L

    private fun prefetchSingleNext(videoId: String) {
        if (!PlayerAudioEngine.isMusicMode &&
            com.yuno.engine.RouteMemory.preferredRoute(appContext) == com.yuno.engine.PlaybackRoute.NEWTUBE_SABR
        ) {
            com.yuno.engine.SabrCache.prefetch(videoId)
        } else {
            StreamCache.prefetch(videoId)
            Net.prewarmMediaConnection()
        }
    }

    private val poll = object : Runnable {
        override fun run() {
            if (!player.isPlaying) return
            val dur = player.duration
            val pos = player.currentPosition
            val currentId = player.currentMediaItem?.mediaId?.ifBlank { null }
            if (dur > 0 && dur - pos in 1_000L..16_000L) {
                val nextQueuedId = QueueManager.peekNext()?.videoId?.ifBlank { null }
                if (nextQueuedId != null) {
                    if (nextQueuedId != lastPrefetchedId) {
                        lastPrefetchedId = nextQueuedId
                        prefetchSingleNext(nextQueuedId)
                    }
                } else if (player.hasNextMediaItem()) {
                    val nextIndex = player.nextMediaItemIndex
                    if (nextIndex in 0 until player.mediaItemCount) {
                        val nextId = player.getMediaItemAt(nextIndex).mediaId
                        if (nextId.isNotBlank() && nextId != lastPrefetchedId) {
                            lastPrefetchedId = nextId
                            prefetchSingleNext(nextId)
                        }
                    }
                } else if (AutoplayEnabled.on && !player.isCurrentMediaItemLive && currentId != null &&
                    player.playerError == null && BotCheck.waiting == null && StreamRecovery.recovering == null
                ) {
                    if (lastAutoplayResolvedForId != currentId) {
                        lastAutoplayResolvedForId = currentId
                        io.execute {
                            val next = AutoplayEngine.resolveNextBlocking(currentId)
                            if (next != null) {
                                lastPrefetchedId = next.id
                                prefetchSingleNext(next.id)
                            }
                        }
                    }
                }
            }
            main.postDelayed(this, 4_000L)
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        main.removeCallbacks(poll)
        if (isPlaying) main.postDelayed(poll, 4_000L)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        lastPrefetchedId = null
        lastAutoplayResolvedForId = null
        advancingForId = null
        AutoplayEngine.clearSleepTimerEnded()
        mediaItem?.mediaId?.takeIf { it.isNotBlank() }?.let(AutoplayEngine::recordPlayed)
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        if (playbackState != Player.STATE_ENDED) return
        val currentId = player.currentMediaItem?.mediaId?.ifBlank { null } ?: return
        if (AutoplayEngine.wasStoppedBySleepTimer(currentId)) return
        // Queue takes strict priority over Autoplay (Foreground, Mini Player, and Background).
        if (QueueManager.hasNext()) {
            advanceQueueItem()
            return
        }
        if (player.hasNextMediaItem()) return
        if (PlayerAudioEngine.isMusicMode) {
            if (PlayerAudioEngine.onMusicSkipNext?.invoke() == true) return
            triggerAutoplayAdvance(onlyIfEnded = true)
            return
        }
        if (!AutoplayEnabled.on || player.isCurrentMediaItemLive) return
        // Foreground Portrait/Fullscreen uses the interactive 5s "Up Next" countdown card instead.
        if (AutoplayEngine.isForegroundExpandedPlayer) return
        triggerAutoplayAdvance(onlyIfEnded = true)
    }

    private fun playResolvedItem(item: MediaItem) {
        val targetId = item.mediaId
        cancelCrossfade()
        val gen = ++skipGeneration
        if (StreamCache.get(targetId) != null || com.yuno.engine.SabrCache.get(targetId) != null) {
            player.setMediaItem(item, 0L)
            player.prepare()
            player.play()
            return
        }
        player.pause()
        io.execute {
            runCatching { BotCheck.withoutWaiting(targetId) { StreamCache.getOrLoad(targetId) } }
            main.post {
                if (gen != skipGeneration) return@post
                if (StreamCache.get(targetId) == null && com.yuno.engine.SabrCache.get(targetId) == null) return@post
                cancelCrossfade()
                player.setMediaItem(item, 0L)
                player.prepare()
                player.play()
            }
        }
    }

    fun advanceQueueItem(): Boolean {
        val currentId = player.currentMediaItem?.mediaId?.ifBlank { null }
        val next = QueueManager.advanceNext() ?: return false
        currentId?.let(AutoplayEngine::recordPlayed)
        AutoplayEngine.recordPlayed(next.videoId)
        val item = MediaItem.Builder()
            .setMediaId(next.videoId)
            .setUri(YouTube.watchUrl(next.videoId))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(next.title)
                    .setArtist(next.channelName)
                    .setArtworkUri(next.thumbnailUrl?.toUri())
                    .setDurationMs(next.durationSec.takeIf { it > 0 }?.times(1000))
                    .setMediaType(if (PlayerAudioEngine.isMusicMode) MediaMetadata.MEDIA_TYPE_MUSIC else MediaMetadata.MEDIA_TYPE_VIDEO)
                    .build(),
            )
            .build()
        playResolvedItem(item)
        return true
    }

    fun stepQueuePrevious(): Boolean {
        val prev = QueueManager.stepPrevious() ?: return false
        val item = MediaItem.Builder()
            .setMediaId(prev.videoId)
            .setUri(YouTube.watchUrl(prev.videoId))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(prev.title)
                    .setArtist(prev.channelName)
                    .setArtworkUri(prev.thumbnailUrl?.toUri())
                    .setDurationMs(prev.durationSec.takeIf { it > 0 }?.times(1000))
                    .setMediaType(if (PlayerAudioEngine.isMusicMode) MediaMetadata.MEDIA_TYPE_MUSIC else MediaMetadata.MEDIA_TYPE_VIDEO)
                    .build(),
            )
            .build()
        playResolvedItem(item)
        return true
    }

    fun triggerAutoplayAdvance(onlyIfEnded: Boolean) {
        val currentId = player.currentMediaItem?.mediaId?.ifBlank { null } ?: return
        if (advancingForId == currentId) return
        advancingForId = currentId
        val isMusic = PlayerAudioEngine.isMusicMode
        io.execute {
            val musicRadioNext = if (isMusic) {
                val radio = com.yuno.music.YouTubeMusicApi.startRadioBlocking(currentId)
                val played = AutoplayEngine.sessionPlayedSnapshot
                val fresh = radio.filter { it.videoId != currentId && it.videoId !in played }
                    .ifEmpty { radio.filter { it.videoId != currentId } }
                if (fresh.isNotEmpty()) {
                    QueueManager.appendUpcoming(fresh.map { it.toQueueItem() })
                }
                fresh.firstOrNull()?.toVideoItem()
            } else null
            val next = musicRadioNext ?: AutoplayEngine.resolveNextBlocking(currentId)
            if (next != null && StreamCache.get(next.id) == null) {
                runCatching { BotCheck.withoutWaiting(next.id) { StreamCache.getOrLoad(next.id) } }
            }
            main.post {
                if (advancingForId == currentId) advancingForId = null
                if (next == null) return@post
                if (player.currentMediaItem?.mediaId != currentId) return@post
                if (onlyIfEnded && (player.playbackState != Player.STATE_ENDED || (!isMusic && AutoplayEngine.isForegroundExpandedPlayer))) return@post
                if (AutoplayEngine.wasStoppedBySleepTimer(currentId)) return@post
                if (!isMusic && !AutoplayEnabled.on && onlyIfEnded) return@post
                if (musicRadioNext != null && QueueManager.hasNext()) {
                    advanceQueueItem()
                    return@post
                }
                AutoplayEngine.recordPlayed(currentId)
                AutoplayEngine.recordPlayed(next.id)
                val item = MediaItem.Builder()
                    .setMediaId(next.id)
                    .setUri(YouTube.watchUrl(next.id))
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(next.title)
                            .setArtist(next.channel)
                            .setArtworkUri(next.thumbnail?.toUri())
                            .setDurationMs(next.durationSec.takeIf { it > 0 }?.times(1000))
                            .setMediaType(if (isMusic) MediaMetadata.MEDIA_TYPE_MUSIC else MediaMetadata.MEDIA_TYPE_VIDEO)
                            .build(),
                    )
                    .build()
                playResolvedItem(item)
            }
        }
    }

    fun release() {
        main.removeCallbacksAndMessages(null)
    }
}

/**
 * Exposes `COMMAND_SEEK_TO_NEXT` on lock screen / media notifications whenever Autoplay is enabled
 * and no queue/playlist item follows, jumping straight to YouTube's Autoplay recommendation.
 */
@OptIn(UnstableApi::class)
private class AutoplayForwardingPlayer(
    private val delegate: ExoPlayer,
    private val preloader: QueuePreloader,
    private val crossfade: com.yuno.music.MusicCrossfadeController?,
) : ForwardingPlayer(delegate) {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = java.util.concurrent.CopyOnWriteArrayList<Player.Listener>()

    private fun canAutoplayNext(): Boolean =
        AutoplayEnabled.on && !delegate.isCurrentMediaItemLive && delegate.mediaItemCount > 0

    override fun addListener(listener: Player.Listener) {
        listeners.addIfAbsent(listener)
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        listeners.remove(listener)
        super.removeListener(listener)
    }

    fun notifyCommandsChanged() {
        main.post {
            val cmds = availableCommands
            listeners.forEach { it.onAvailableCommandsChanged(cmds) }
        }
    }

    override fun getAvailableCommands(): Player.Commands {
        val base = super.getAvailableCommands()
        val musicAlways = PlayerAudioEngine.isMusicMode && delegate.mediaItemCount > 0
        val addNext = musicAlways || QueueManager.hasNext() || (!super.hasNextMediaItem() && canAutoplayNext())
        val addPrev = musicAlways || QueueManager.hasPrevious() || (!super.hasPreviousMediaItem() && AutoplayEngine.hasPreviousItem)
        if (!addNext && !addPrev) return base
        return base.buildUpon().apply {
            if (addNext) {
                add(Player.COMMAND_SEEK_TO_NEXT)
                add(Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            }
            if (addPrev) {
                add(Player.COMMAND_SEEK_TO_PREVIOUS)
                add(Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
            }
        }.build()
    }

    override fun isCommandAvailable(command: Int): Boolean {
        val musicAlways = PlayerAudioEngine.isMusicMode && delegate.mediaItemCount > 0
        if ((musicAlways || QueueManager.hasNext() || (!super.hasNextMediaItem() && canAutoplayNext())) &&
            (command == Player.COMMAND_SEEK_TO_NEXT || command == Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
        ) {
            return true
        }
        if ((musicAlways || QueueManager.hasPrevious() || (!super.hasPreviousMediaItem() && AutoplayEngine.hasPreviousItem)) &&
            (command == Player.COMMAND_SEEK_TO_PREVIOUS || command == Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM)
        ) {
            return true
        }
        return super.isCommandAvailable(command)
    }

    override fun hasNextMediaItem(): Boolean =
        (PlayerAudioEngine.isMusicMode && delegate.mediaItemCount > 0) ||
            QueueManager.hasNext() || super.hasNextMediaItem() || canAutoplayNext()

    override fun hasPreviousMediaItem(): Boolean =
        (PlayerAudioEngine.isMusicMode && delegate.mediaItemCount > 0) ||
            QueueManager.hasPrevious() || super.hasPreviousMediaItem() || AutoplayEngine.hasPreviousItem

    override fun seekToNext() {
        if (PlayerAudioEngine.isMusicMode && PlayerAudioEngine.onMusicSkipNext?.invoke() == true) return
        if (crossfade?.tryManualSkipCrossfade() == true) return
        if (QueueManager.hasNext()) preloader.advanceQueueItem()
        else if (super.hasNextMediaItem()) super.seekToNext()
        else if (canAutoplayNext() || PlayerAudioEngine.isMusicMode) preloader.triggerAutoplayAdvance(onlyIfEnded = false)
    }

    override fun seekToNextMediaItem() {
        if (PlayerAudioEngine.isMusicMode && PlayerAudioEngine.onMusicSkipNext?.invoke() == true) return
        if (crossfade?.tryManualSkipCrossfade() == true) return
        if (QueueManager.hasNext()) preloader.advanceQueueItem()
        else if (super.hasNextMediaItem()) super.seekToNextMediaItem()
        else if (canAutoplayNext() || PlayerAudioEngine.isMusicMode) preloader.triggerAutoplayAdvance(onlyIfEnded = false)
    }

    override fun seekToPrevious() {
        if (PlayerAudioEngine.isMusicMode && PlayerAudioEngine.onMusicSkipPrevious?.invoke(false) == true) return
        if (PlayerAudioEngine.isMusicMode && delegate.currentPosition > 3_500L) {
            delegate.seekTo(0L)
            return
        }
        if (QueueManager.hasPrevious()) preloader.stepQueuePrevious()
        else if (super.hasPreviousMediaItem()) super.seekToPrevious()
        else AutoplayEngine.skipPreviousCallback?.let { cb -> main.post(cb) }
    }

    override fun seekToPreviousMediaItem() {
        if (PlayerAudioEngine.isMusicMode && PlayerAudioEngine.onMusicSkipPrevious?.invoke(false) == true) return
        if (PlayerAudioEngine.isMusicMode && delegate.currentPosition > 3_500L) {
            delegate.seekTo(0L)
            return
        }
        if (QueueManager.hasPrevious()) preloader.stepQueuePrevious()
        else if (super.hasPreviousMediaItem()) super.seekToPreviousMediaItem()
        else AutoplayEngine.skipPreviousCallback?.let { cb -> main.post(cb) }
    }
}