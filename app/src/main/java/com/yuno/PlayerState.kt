package com.yuno

import android.content.ComponentName
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.session.MediaController
import kotlin.math.roundToInt
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The UI's view of playback. Holds the MediaController plus everything the player
 * screens render, as snapshot state so only readers recompose.
 */
@Stable
class PlayerState(
    private val scope: CoroutineScope,
    private val appContext: android.content.Context? = null,
) {
    var controller by mutableStateOf<MediaController?>(null)
        internal set

    /** What's loaded (or loading). Null means nothing — no mini-player. */
    var current by mutableStateOf<VideoItem?>(null)
        private set
    var details by mutableStateOf<VideoDetails?>(null)
        private set
    var relatedVideos by mutableStateOf<List<VideoItem>>(emptyList())
        private set
    var relatedChips by mutableStateOf<List<InnerTube.RelatedChip>>(emptyList())
        private set
    var selectedRelatedChip by mutableStateOf("All")
        private set
    var relatedLoading by mutableStateOf(false)
        private set
    private var unfilteredRelatedVideos: List<VideoItem> = emptyList()
    private var relatedFilterJob: Job? = null
    var screenLocked by mutableStateOf(false)
    var moreVideosOpen by mutableStateOf(false)
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
    var errorDetail by mutableStateOf<String?>(null)
        private set
    /** YouTube asked the player to confirm it isn't a bot ([SignInConfirmNotBotException]). */
    var botCheck by mutableStateOf(false)
        private set

    var isPlaying by mutableStateOf(false)
        private set
    var isBuffering by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
        private set
    var sessionPlayedVideoIds by mutableStateOf<Set<String>>(emptySet())
        private set
    var upNextVideo by mutableStateOf<VideoItem?>(null)
        private set
    var autoplayCountdown by mutableIntStateOf(0)
        private set
    var autoplayStatusBanner by mutableStateOf<String?>(null)
    private var autoplayCancelledForId: String? = null
    private var autoplayCountdownJob: Job? = null
    private var autoplayBannerJob: Job? = null
    var positionMs by mutableLongStateOf(0L)
        private set
    var bufferedMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    /** On air now. [liveDvr] is a window you can rewind; otherwise the bar stays full and locked. */
    var live by mutableStateOf(false)
        private set
    var liveDvr by mutableStateOf(false)
        private set
    /** The player's playback speed (see [PlaybackSpeed]). */
    var videoWidth by mutableIntStateOf(0)
        private set
    var videoHeight by mutableIntStateOf(0)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var muted by mutableStateOf(false)
        private set
    private var captionsBeforeMute: Boolean? = null
    var speedPanelOpen by mutableStateOf(false)
    var playbackMode by mutableStateOf(PlaybackMode.VIDEO)
        private set
    var openedFromMusicTab by mutableStateOf(false)
        internal set
    var shuffleEnabled by mutableStateOf(QueueManager.shuffleEnabled.value)
        private set
    var repeatMode by mutableStateOf(QueueManager.repeatMode.value)
        private set

    val audioCodecBadge: String?
        get() {
            val groups = controller?.currentTracks?.groups.orEmpty()
            val selected = groups
                .filter { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }
                .flatMap { g -> (0 until g.length).filter { g.isTrackSelected(it) }.map { g.getTrackFormat(it) } }
                .firstOrNull()
                ?: groups.filter { it.type == C.TRACK_TYPE_AUDIO }.firstNotNullOfOrNull { g ->
                    if (g.length > 0) g.getTrackFormat(0) else null
                }
                ?: return null
            val mime = selected.sampleMimeType.orEmpty().lowercase()
            val codec = selected.codecs.orEmpty().lowercase()
            return when {
                "opus" in codec || "opus" in mime -> "OPUS"
                "mp4a" in codec || "aac" in mime || "mp4" in mime -> "AAC"
                "vorbis" in codec || "vorbis" in mime -> "VORBIS"
                "flac" in codec || "flac" in mime -> "FLAC"
                else -> "HQ"
            }
        }
    /** Finger is held for temporary 2× playback. */
    var holdSpeedActive by mutableStateOf(false)
        internal set
    /** While dragging the portrait edge scrubber; also mirrors overlay controls visibility. */
    var scrubPreviewMs by mutableStateOf<Long?>(null)
        internal set
    var scrubDragging by mutableStateOf(false)
        internal set
    var scrubFilmstripOpen by mutableStateOf(false)
        internal set
    var scrubFraction by mutableFloatStateOf(0f)
        internal set
    var heatmapMarkers by mutableStateOf<List<InnerTube.HeatmapMarker>>(emptyList())
        private set
    var chapterInfos by mutableStateOf<List<InnerTube.ChapterInfo>>(emptyList())
        private set
    var baseDislikes by mutableStateOf<Long?>(null)
        private set
    var abLoopStartMs by mutableStateOf<Long?>(null)
        private set
    var abLoopEndMs by mutableStateOf<Long?>(null)
        private set
    val abLoopActive: Boolean
        get() = abLoopStartMs != null && abLoopEndMs != null && abLoopEndMs!! > abLoopStartMs!! + 300L
    val loopVideo: Boolean
        get() = repeatMode == QueueManager.RepeatMode.ONE
    private var resumePlayAfterScrub = false
    private var speedBeforeHold: Float? = null


    init {
        scope.launch {
            QueueManager.queueItems.collect { items ->
                queueItems = items
                syncQueueUiState()
            }
        }
        scope.launch {
            QueueManager.currentIndex.collect { idx ->
                queueIndex = idx
                syncQueueUiState()
            }
        }
        scope.launch {
            QueueManager.shuffleEnabled.collect { on -> shuffleEnabled = on }
        }
        scope.launch {
            QueueManager.repeatMode.collect { mode -> repeatMode = mode }
        }
        // The service's stream recovery has no player event for its outcome: follow its state.
        scope.launch {
            snapshotFlow { StreamRecovery.recovering to StreamRecovery.failed }.collect { (_, failed) ->
                syncFromPlayer()
                if (failed != null && failed.first == current?.id) {
                    botCheck = failed.second is org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
                    error = if (failed.second.message == "YouTube refused the stream") "YouTube refused the stream. Try again."
                    else YouTube.friendlyError(failed.second)
                    isBuffering = false
                }
            }
        }
    }
    var videoAspect by mutableFloatStateOf(16f / 9f)
        private set
    /** Set once real frames have reported their size; the stream's own numbers no longer apply. */
    private var aspectFromFrames = false

    /**
     * The portrait player's shape: the video's own, within [StageMinAspect]..[StageMaxAspect].
     * Wider than 16:9 keeps the 16:9 frame and letterboxes.
     */
    val stageAspect: Float get() = videoAspect.coerceIn(StageMinAspect, StageMaxAspect).coerceAtLeast(stageFloor)
    /**
     * The flattest the stage may be for the window, so it stays within [StageMaxHeightShare]
     * of its height (a short split-screen pane); set by the shell from the window's size.
     */
    var stageFloor by mutableFloatStateOf(StageMinAspect)

    var firstFrameRendered by mutableStateOf(false)
        private set
    /**
     * A different video was just opened. The player is paused and the old picture stays
     * hidden until that video's own first frame, so the last one doesn't keep playing
     * under the spinner while its details load.
     */
    var blankUntilFrame by mutableStateOf(false)
        private set
    /**
     * This open grew out of a thumbnail. Keep that picture up until the new
     * video's own frame, including after the open animation has finished.
     */
    var coverWithPoster by mutableStateOf(false)
        private set
    /**
     * The shared surface still holds an old frame. The picture stays hidden (thumbnail + spinner)
     * until the renderer draws a fresh one.
     */
    var videoStale by mutableStateOf(false)
        private set
    val hidesStaleVideo: Boolean get() = videoStale
    /** What the decoder is really producing, e.g. "1920×1080 · H.264 · itag 299". */
    var playingFormat by mutableStateOf<String?>(null)
        private set
    /** Quality tier label (1080p, not ultrawide pixel height) from decoded frames when known. */
    var decodedHeight by mutableStateOf<Int?>(null)
        private set

    var expanded by mutableStateOf(false)

    /**
     * A video was just opened from a page (a card, a row, Play). The full player
     * comes up on its own; the mini player stays hidden until this open settles.
     * Expanding the mini player leaves it false.
     */
    var openingFromPage by mutableStateOf(false)

    /** A different video was chosen. The shell plays the thumbnail open if the full player isn't already up. */
    var pendingPageOpen by mutableStateOf(false)

    /** Bumped on every expand request, so a tap still registers while the sheet is already open or closing. */
    var openRequest by mutableIntStateOf(0)
        private set
    /** Fullscreen: requested (button, swipe up; upright for a vertical video) or entered (rotation). */
    var fullscreen by mutableStateOf(false)
    /** Which bottom sheet is open over the player, if any. */
    var sheet by mutableStateOf<PlayerSheet?>(null)

    val liveChat = LiveChat(scope)
    private var lastLiveEdgeMs = 0L
    val comments = CommentsState(scope).apply {
        // NewPipe only knows chapters typed into the description; YouTube's auto chapters come
        // from the watch page the comments load from.
        onChapters = { id, chapters ->
            val d = details
            if (d != null && d.item.id == id && d.chapters.isEmpty()) details = d.copy(chapters = chapters)
            if (current?.id == id && chapterInfos.isEmpty() && chapters.isNotEmpty()) {
                chapterInfos = chapters.map { InnerTube.ChapterInfo(it.startMs, it.title, null) }
            }
        }
    }

    /** The open video's captions (Captions.kt). */
    val captions = CaptionsState(scope) { controller?.currentPosition ?: positionMs }

    // ── Signed-in account state for the open video (full sync) ──
    /** Like/subscribe state from the account; null while loading or signed out. */
    var accountState by mutableStateOf<VideoAccountState?>(null)
        private set
    private var originalLike = LikeStatus.None
    var inWatchLater by mutableStateOf(false)
        private set
    /** A short message after an account action fails (shown briefly over the player). */
    var actionMessage by mutableStateOf<String?>(null)

    private var loadJob: Job? = null
    /** A video picked before the service connection finished; started on connect. */
    private var pendingStart: VideoItem? = null
    /** Optional explicit start offset (e.g. from a YouTube `?t=` deep link). */
    private var pendingStartMs: Pair<String, Long>? = null
    private var explicitTimestampRequestedForId: String? = null
    private var cloudResumeAppliedForId: String? = null
    /** A playlist picked before the connection finished, with the row it should start on. */
    private var pendingList: List<VideoItem>? = null
    private var pendingIndex = 0
    private var playlistQueueJob: Job? = null
    private var musicRadioJob: Job? = null
    private var lastPrevTapElapsedMs = 0L

    // ── Queue ──
    // The player's playlist is always [current, ...queue]: opening a video swaps the
    // current item, auto-advancing drops the finished one. Items carry only an id across
    // the controller boundary, so the full VideoItems are remembered here.
    private val known = HashMap<String, VideoItem>()
    private val previousItems = ArrayDeque<VideoItem>()
    /** Videos after the current one, in play order. */
    var queue by mutableStateOf<List<VideoItem>>(emptyList())
        private set
    var queueItems by mutableStateOf<List<QueueItem>>(QueueManager.queueItems.value)
        private set
    var queueIndex by mutableIntStateOf(QueueManager.currentIndex.value)
        private set
    var hasPrevious by mutableStateOf(false)
        private set
    val hasNext: Boolean get() = QueueManager.hasNext() || queue.isNotEmpty()

    fun open(item: VideoItem, expand: Boolean = true, startMs: Long? = null) =
        openInternal(item, expand = expand, startMs = startMs, preserveQueue = false, musicMode = false)

    /** Opens an entry from Watch History and resumes accurately (>95% restarts at 0:00). */
    fun openWithHistoryResume(
        item: VideoItem,
        watchedPercent: Float?,
        isMusic: Boolean = false,
    ) {
        if (watchedPercent != null) {
            CloudResumeStore.put(item.id, startTimeSec = null, percentWatched = watchedPercent, durationSec = item.durationSec)
        }
        val reconciled = CloudResumeStore.resolveAuthoritativeStartMs(
            videoId = item.id,
            durationMs = if (item.durationSec > 0L) item.durationSec * 1000L else 0L,
        )
        val cloudPos = reconciled.takeIf { it >= 5_000L }
        if (isMusic) {
            playMusicTrack(
                com.yuno.music.MusicTrack(
                    videoId = item.id,
                    title = item.title,
                    artist = item.channel,
                    artistId = null,
                    album = null,
                    albumId = null,
                    thumbnailUrl = item.thumbnail.orEmpty(),
                    durationSec = item.durationSec,
                ),
                startRadio = true,
                expand = true,
            )
            if (cloudPos != null) pendingStartMs = item.id to cloudPos
        } else {
            openInternal(item, expand = true, startMs = cloudPos, preserveQueue = false, musicMode = false)
        }
    }

    /** Opens a track from YouTube Music in Audio-Only mode and immediately seeds RDAMVM Radio into QueueManager. */
    fun playMusicTrack(
        track: com.yuno.music.MusicTrack,
        startRadio: Boolean = true,
        expand: Boolean = true,
    ) {
        musicRadioJob?.cancel()
        val item = track.toVideoItem()
        known[track.videoId] = item
        QueueManager.seedList(listOf(track.toQueueItem()), 0)
        openInternal(item, expand = expand, startMs = 0L, preserveQueue = true, musicMode = true)
        rebuildQueue()
        if (startRadio) {
            musicRadioJob = scope.launch {
                val radioTracks = withContext(Dispatchers.IO) {
                    runCatching { com.yuno.music.YouTubeMusicApi.startRadio(track.videoId) }
                        .getOrDefault(emptyList())
                }
                if (current?.id != track.videoId) return@launch
                val filtered = radioTracks
                    .filter { it.videoId.isNotBlank() && it.videoId != track.videoId }
                    .take(20)
                if (filtered.isNotEmpty()) {
                    QueueManager.appendUpcoming(
                        items = filtered.map { it.toQueueItem() },
                        currentVideo = track.toQueueItem(),
                    )
                    filtered.forEach { known[it.videoId] = it.toVideoItem() }
                    rebuildQueue()
                    appContext?.let { ctx -> com.yuno.music.MusicSeamlessEngine.scheduleLookahead(ctx, track.videoId) }
                }
            }
        }
    }

    /** Opens an album/playlist/shelf of tracks in Music Audio-Only mode with optional shuffle. */
    fun playMusicQueue(
        tracks: List<com.yuno.music.MusicTrack>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        expand: Boolean = true,
    ) {
        musicRadioJob?.cancel()
        val clean = tracks.filter { it.videoId.isNotBlank() }
        if (clean.isEmpty()) return
        val order = if (shuffle) clean.shuffled() else clean
        val idx = if (shuffle) 0 else startIndex.coerceIn(0, order.lastIndex)
        playbackMode = PlaybackMode.MUSIC_AUDIO_ONLY
        openedFromMusicTab = true
        PlayerAudioEngine.setMusicMode(true)
        applyVideoTrack()
        val videoItems = order.map { it.toVideoItem() }
        videoItems.forEach { known[it.id] = it }
        openList(videoItems, start = idx, shuffle = false, musicMode = true)
        if (!expand) expanded = false
    }

    /** Replaces upcoming queue items with fresh YouTube Music Radio (`RDAMVM`) for the active track. */
    fun startRadioForCurrent() {
        val cur = current ?: return
        scope.launch {
            val tracks = com.yuno.music.YouTubeMusicApi.startRadio(cur.id)
            if (current?.id != cur.id || tracks.isEmpty()) return@launch
            val upcoming = tracks.filter { it.videoId != cur.id }
            QueueManager.seedList(listOf(cur.toQueueItem()) + upcoming.map { it.toQueueItem() }, 0)
            upcoming.forEach { known[it.videoId] = it.toVideoItem() }
            rebuildQueue()
            actionMessage = "Radio started"
        }
    }

    /** Switches smoothly between Music Audio-Only and Video at the exact current millisecond. */
    fun switchPlaybackMode(target: PlaybackMode) {
        if (playbackMode == target) {
            if (target == PlaybackMode.VIDEO) openedFromMusicTab = false
            return
        }
        playbackMode = target
        PlayerAudioEngine.setMusicMode(target == PlaybackMode.MUSIC_AUDIO_ONLY)
        if (target == PlaybackMode.VIDEO) {
            openedFromMusicTab = false
        }
        applyVideoTrack()
        current?.let { WatchHistory.record(it, isShort = false, isMusic = target == PlaybackMode.MUSIC_AUDIO_ONLY) }
        if (target == PlaybackMode.VIDEO) {
            VideoSurfaceCoordinator.reassert(controller)
        }
    }

    fun toggleShuffle(): Boolean {
        val next = QueueManager.toggleShuffle()
        rebuildQueue()
        return next
    }

    fun cycleRepeatMode(): QueueManager.RepeatMode = QueueManager.cycleRepeatMode()

    private fun openInternal(
        item: VideoItem,
        expand: Boolean = true,
        startMs: Long? = null,
        preserveQueue: Boolean = false,
        musicMode: Boolean = playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY && preserveQueue,
    ) {
        val targetMode = if (musicMode) PlaybackMode.MUSIC_AUDIO_ONLY else PlaybackMode.VIDEO
        val modeChanged = playbackMode != targetMode
        playbackMode = targetMode
        openedFromMusicTab = musicMode
        PlayerAudioEngine.setMusicMode(musicMode)
        if (modeChanged) applyVideoTrack()
        val same = current?.id == item.id && error == null
        if (expand) {
            // The video already in the bar just expands. A different one may grow from its thumbnail.
            if (!same) pendingPageOpen = true
            expanded = true
            openRequest++
        }
        if (same) {
            if (startMs != null) seekTo(startMs)
            if (targetMode == PlaybackMode.VIDEO) VideoSurfaceCoordinator.reassert(controller)
            return
        }
        if (!preserveQueue) QueueManager.clearQueue()
        known[item.id] = item
        pendingStartMs = startMs?.let { item.id to it }
        explicitTimestampRequestedForId = if (startMs != null) item.id else null
        cloudResumeAppliedForId = null
        show(item, startPlayback = true)
    }

    /** Opens a video from an external YouTube URL, seeking to `t=` and queueing `list=` if present. */
    fun openDeepLink(link: YouTubeLink.Video) {
        val placeholder = VideoItem(
            id = link.videoId,
            title = "",
            channel = "",
            channelUrl = null,
            thumbnail = sharpenFeedThumbnail(null, link.videoId),
            avatar = null,
            durationSec = 0,
            views = -1,
            uploaded = null,
        )
        open(placeholder, expand = true, startMs = link.startMs)
        val listId = link.playlistId ?: return
        playlistQueueJob?.cancel()
        playlistQueueJob = scope.launch {
            val page = runCatching { InnerTube.playlist(listId) }.getOrNull() ?: return@launch
            if (current?.id != link.videoId) return@launch
            val videos = page.videos
            if (videos.isEmpty()) return@launch
            val idx = videos.indexOfFirst { it.id == link.videoId }
            val upcoming = if (idx >= 0) videos.drop(idx + 1) else videos.filter { it.id != link.videoId }
            if (upcoming.isEmpty()) return@launch
            upcoming.forEach { known[it.id] = it }
            val player = controller ?: return@launch
            val existingIds = buildSet {
                current?.id?.let(::add)
                queue.forEach { add(it.id) }
            }
            val toAdd = upcoming.filter { it.id !in existingIds }
            if (toAdd.isNotEmpty()) {
                val curQueue = current?.toQueueItem()
                toAdd.forEach { QueueManager.addToQueue(it.toQueueItem(), curQueue) }
                rebuildQueue()
            }
        }
    }

    /** The shell is actually running the thumbnail open, so the picture stays the poster until the frame. */
    fun usePosterCover() {
        if (!firstFrameRendered) coverWithPoster = true
    }

    fun takePageOpen(): Boolean {
        val pending = pendingPageOpen
        pendingPageOpen = false
        return pending
    }

    /**
     * Plays [items] as one queue, starting at [start]. [shuffle] reorders a copy first and
     * starts at the new front. The list on screen is left as it is.
     */
    fun openList(items: List<VideoItem>, start: Int = 0, shuffle: Boolean = false, musicMode: Boolean = false) {
        val order = items.filter { it.id.isNotBlank() }.let { if (shuffle) it.shuffled() else it }
        if (order.isEmpty()) return
        val index = if (shuffle) 0 else start.coerceIn(0, order.lastIndex)
        playbackMode = if (musicMode) PlaybackMode.MUSIC_AUDIO_ONLY else PlaybackMode.VIDEO
        openedFromMusicTab = musicMode
        PlayerAudioEngine.setMusicMode(musicMode)
        applyVideoTrack()
        if (!shuffle && current?.id == order[index].id && error == null) {
            expanded = true
            openRequest++
            return
        }
        order.forEach { known[it.id] = it }
        pendingPageOpen = true
        expanded = true
        openRequest++
        val player = controller
        if (player == null) {
            QueueManager.seedList(order.map { it.toQueueItem() }, index)
            pendingList = order
            pendingIndex = index
            pendingStart = null
            show(order[index], startPlayback = false)
            return
        }
        startList(player, order, index)
    }

    private fun startList(player: MediaController, order: List<VideoItem>, index: Int) {
        SavedSession.resumeSaving()
        Net.prewarmMediaConnection()
        val item = order[index]
        QueueManager.seedList(order.map { it.toQueueItem() }, index)
        if (current != null && current?.id != item.id) {
            blankUntilFrame = true
            player.pause()
        }
        val position = ResumeStore.startPosition(item.id)
        swapping = true
        try {
            player.setMediaItem(mediaItemFor(item), position)
        } finally {
            swapping = false
        }
        player.prepare()
        player.play()
        show(item, startPlayback = false)
        rebuildQueue()
    }

    /**
     * Shows [item] as the current video: details, comments and account state load; with
     * [startPlayback] it also becomes the playing item (otherwise the player already moved
     * to it, e.g. the queue advanced).
     */
    private var openedAt = 0L

    private fun show(item: VideoItem, startPlayback: Boolean, recordPrevious: Boolean = true) {
        if (recordPrevious) {
            current?.takeIf { it.id != item.id }?.let { prev ->
                if (previousItems.lastOrNull()?.id != prev.id) {
                    if (previousItems.size >= 50) previousItems.removeFirst()
                    previousItems.addLast(prev)
                    hasPrevious = true
                }
            }
        }
        if (current?.id != item.id) VideoTopSampler.holdForPoster()
        // Drop the video already on screen before its replacement has anything to show.
        if (startPlayback && current != null && current?.id != item.id) {
            blankUntilFrame = true
            controller?.pause()
        }
        endHoldSpeed()
        cancelAutoplayCountdown(rememberDismissal = false)
        autoplayCancelledForId = null
        upNextVideo = null
        ended = false
        AutoplayEngine.clearSleepTimerEnded()
        AutoplayEngine.onVideoStarted(item.id)
        AutoplayEngine.hasPreviousItem = hasPrevious
        AutoplayEngine.skipPreviousCallback = { playPrevious() }
        sessionPlayedVideoIds = AutoplayEngine.sessionPlayedSnapshot
        openedAt = android.os.SystemClock.elapsedRealtime()
        Log.i("YunoTime", "open ${item.id}")
        if (startPlayback) Net.prewarmMediaConnection()
        current = item
        details = null
        relatedFilterJob?.cancel()
        unfilteredRelatedVideos = emptyList()
        relatedVideos = emptyList()
        relatedChips = emptyList()
        selectedRelatedChip = "All"
        moreVideosOpen = false
        relatedLoading = true
        error = null
        errorDetail = null
        botCheck = false
        firstFrameRendered = false
        videoAspect = 16f / 9f
        aspectFromFrames = false
        decodedHeight = null
        playingFormat = null
        loading = true
        sheet = null
        heatmapMarkers = emptyList()
        chapterInfos = emptyList()
        baseDislikes = null
        clearAbLoop()
        comments.clearFor(item.id)
        liveChat.stop()
        captions.clear()
        accountState = null
        inWatchLater = false
        // Local Library history (guest + signed-in backup); YouTube's own history still needs sign-in.
        WatchHistory.record(item, isShort = false, isMusic = playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY)
        if (playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY) {
            com.yuno.music.MusicHistoryStore.recordPlayed(item)
        }
        // Decouple Comments, RYD, and Up Next recommendations from StreamInfo so they load immediately in parallel.
        comments.load(item.id)
        if (ShowDislikeCounts.on) {
            ReturnDislikeApi.cached(item.id)?.let { baseDislikes = it }
            scope.launch {
                val count = ReturnDislikeApi.fetch(item.id)
                if (current?.id == item.id && count != null) baseDislikes = count
            }
        }
        scope.launch {
            runCatching { InnerTube.watchNextData(item.id) }
                .onSuccess { data ->
                    if (current?.id == item.id) {
                        if (data.videos.isNotEmpty()) {
                            unfilteredRelatedVideos = data.videos
                            if (selectedRelatedChip == "All") relatedVideos = data.videos
                        }
                        if (data.chips.isNotEmpty()) {
                            val hasAll = data.chips.any { it.label.equals("All", ignoreCase = true) }
                            relatedChips = if (hasAll) data.chips else {
                                listOf(InnerTube.RelatedChip("All", selected = true, continuationToken = null)) + data.chips
                            }
                        }
                        if (data.heatmap.isNotEmpty()) heatmapMarkers = data.heatmap
                        if (data.chapters.isNotEmpty()) chapterInfos = data.chapters
                        upNextVideo = nextAutoplayTarget(item.id)
                        relatedLoading = false
                    }
                }
                .onFailure {
                    if (current?.id == item.id) relatedLoading = false
                }
        }
        if (Account.signedIn) {
            scope.launch {
                runCatching { InnerTube.videoState(item.id) }
                    .onSuccess {
                        if (current?.id == item.id) {
                            accountState = it
                            originalLike = it.like
                            upNextVideo = nextAutoplayTarget(item.id)
                        }
                    }
                    .onFailure { Log.w(TAG, "account state for ${item.id}", it) }
            }
        }
        loadJob?.cancel()
        loadJob = scope.launch {
            val trySabr = playbackMode == PlaybackMode.VIDEO &&
                com.yuno.engine.RouteMemory.preferredRoute(appContext) == com.yuno.engine.PlaybackRoute.NEWTUBE_SABR &&
                !com.yuno.engine.SabrCache.isBypassed(item.id)
            var sabrDetails: VideoDetails? = null
            if (trySabr) {
                sabrDetails = try {
                    val resolved = withContext(Dispatchers.IO) {
                        com.yuno.engine.NewTubeSabrResolver.resolve(item.id)
                    }
                    if (!resolved.isLive) {
                        val candidate = resolved.toVideoDetails(fallback = item)
                        if (candidate.playable) {
                            com.yuno.engine.RouteMemory.recordSuccess(
                                com.yuno.engine.PlaybackRoute.NEWTUBE_SABR,
                                appContext,
                            )
                            candidate
                        } else {
                            com.yuno.engine.RouteMemory.recordSabrFailure("no_playable_tracks", appContext)
                            com.yuno.engine.SabrCache.markBypassed(item.id)
                            null
                        }
                    } else {
                        null
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: com.yuno.engine.NewTubeSabrResolver.SabrResolveException) {
                    if (!e.isLiveStream) {
                        com.yuno.engine.RouteMemory.recordSabrFailure("${e.code}: ${e.message}", appContext)
                        com.yuno.engine.SabrCache.markBypassed(item.id)
                    }
                    null
                } catch (e: Throwable) {
                    com.yuno.engine.RouteMemory.recordSabrFailure(e.message ?: "sabr_error", appContext)
                    com.yuno.engine.SabrCache.markBypassed(item.id)
                    null
                }
            }
            if (sabrDetails != null) {
                val d = sabrDetails
                Log.i("YunoTime", "sabr details +${android.os.SystemClock.elapsedRealtime() - openedAt}ms")
                details = d
                captions.useTracks(d.captions)
                if (!aspectFromFrames) d.aspect?.let { videoAspect = it }
                known[item.id] = d.item
                QueueManager.updateCurrentMetadata(d.item)
                WatchHistory.record(d.item, isShort = false, isMusic = playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY)
                upNextVideo = nextAutoplayTarget(item.id)
                if (startPlayback) startPlayback(d.item)
                loading = false
                return@launch
            }
            runCatching { YouTube.details(item.id) }
                .onSuccess { d ->
                    com.yuno.engine.RouteMemory.recordSuccess(
                        com.yuno.engine.PlaybackRoute.OFFICIAL_YUNO_NEWPIPE,
                        appContext,
                    )
                    Log.i("YunoTime", "details +${android.os.SystemClock.elapsedRealtime() - openedAt}ms")
                    details = d
                    captions.useTracks(d.captions)
                    // The player takes the video's shape before its first frame arrives.
                    if (!aspectFromFrames) d.aspect?.let { videoAspect = it }
                    if (d.live) liveChat.start(item.id)
                    known[item.id] = d.item
                    QueueManager.updateCurrentMetadata(d.item)
                    // Refresh the history row with title/thumb/duration from details.
                    WatchHistory.record(d.item, isShort = false, isMusic = playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY)
                    if (playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY) {
                        com.yuno.music.MusicHistoryStore.updateMetadata(d.item)
                    }
                    if (!d.live) {
                        if (d.related.isNotEmpty()) {
                            if (unfilteredRelatedVideos.isEmpty()) unfilteredRelatedVideos = d.related
                            if (relatedVideos.isEmpty() && selectedRelatedChip == "All") relatedVideos = d.related
                            if (AutoplayEngine.upNextFor(item.id) == null) {
                                AutoplayEngine.putRecommendations(item.id, unfilteredRelatedVideos.ifEmpty { d.related })
                            }
                        }
                        upNextVideo = nextAutoplayTarget(item.id)
                    }
                    relatedLoading = false
                    if (!d.playable) {
                        error = "No playable stream was found for this video."
                        errorDetail = "No playable progressive/DASH stream"
                    } else if (startPlayback) startPlayback(d.item)
                }
                .onFailure {
                    // Cancelled by the next open (a bot-check wait can last ~40 s): this
                    // video's outcome no longer matters, and the new load owns the state.
                    if (it is CancellationException) throw it
                    Log.w(TAG, "details failed for ${item.id}", it)
                    botCheck = it is org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
                    error = YouTube.friendlyError(it)
                    errorDetail = sanitizeErrorDetail(it)
                    relatedLoading = false
                }
            loading = false
        }
    }

    private fun mediaItemFor(item: VideoItem) = MediaItem.Builder()
        .setMediaId(item.id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(item.title)
                .setArtist(item.channel)
                .setArtworkUri(item.thumbnail?.toUri())
                .setDurationMs(item.durationSec.takeIf { it > 0 }?.times(1000))
                .setMediaType(MediaMetadata.MEDIA_TYPE_VIDEO)
                .build(),
        )
        .build()

    private fun startPlayback(item: VideoItem) {
        // A Recents swipe discards the saved playlist. Opening a video starts keeping it again.
        SavedSession.resumeSaving()
        val player = controller ?: run { pendingStart = item; return }
        // Pick up where this video was left off (reconciling fresher Cloud vs Local progress),
        // unless an explicit `?t=` timestamp came from a deep link or chapter tap.
        val explicit = pendingStartMs?.takeIf { it.first == item.id }?.second
        if (explicit != null) pendingStartMs = null
        val durMs = details?.item?.durationSec?.takeIf { it > 0L }?.times(1000L)
            ?: item.durationSec.takeIf { it > 0L }?.times(1000L)
            ?: 0L
        val start = when {
            explicit != null -> {
                cloudResumeAppliedForId = item.id
                explicit
            }
            details?.live == true -> {
                cloudResumeAppliedForId = item.id
                C.TIME_UNSET
            }
            else -> {
                val resolved = CloudResumeStore.resolveAuthoritativeStartMs(item.id, durMs)
                if (resolved >= 5_000L) cloudResumeAppliedForId = item.id
                resolved
            }
        }
        replaceCurrent(player, item, positionMs = start)
        player.play()
    }

    /**
     * Puts [item] in the current slot, keeping the queue behind it: insert after, jump to
     * it, drop the old one. (setMediaItem would wipe the queue; replaceMediaItem with the
     * same id would keep the old media source, so a quality change wouldn't apply.)
     */
    private fun replaceCurrent(player: MediaController, item: VideoItem, positionMs: Long) {
        if (player.mediaItemCount == 0) {
            player.setMediaItem(mediaItemFor(item), positionMs)
        } else {
            // The controller reports the transition synchronously inside seekTo; the flag
            // stops onPlayerMovedTo from trimming while this swap is half done.
            swapping = true
            try {
                val index = player.currentMediaItemIndex
                player.addMediaItem(index + 1, mediaItemFor(item))
                player.seekTo(index + 1, positionMs)
                player.removeMediaItem(index)
            } finally {
                swapping = false
            }
        }
        player.prepare()
    }

    /** Plays right after the current video in the queue. Nothing playing: starts it in the mini-player. */
    fun playNext(item: VideoItem) {
        known[item.id] = item
        val outcome = QueueManager.playNext(item.toQueueItem(), current?.toQueueItem())
        if (outcome == QueueManager.InsertOutcome.StartNow || current == null) {
            openInternal(item, expand = false, preserveQueue = true)
            return
        }
        actionMessage = "Playing next in queue"
        if (controller?.playbackState == Player.STATE_ENDED) {
            playNextUp()
        }
    }

    fun addToQueue(item: VideoItem) {
        known[item.id] = item
        val outcome = QueueManager.addToQueue(item.toQueueItem(), current?.toQueueItem())
        if (outcome == QueueManager.InsertOutcome.StartNow || current == null) {
            openInternal(item, expand = false, preserveQueue = true)
            return
        }
        actionMessage = "Added to queue"
        if (controller?.playbackState == Player.STATE_ENDED) {
            playNextUp()
        }
    }

    /** Single source of truth for jumping directly to [index] in QueueManager during Music Mode. */
    fun jumpToQueueIndex(index: Int) {
        val list = QueueManager.queueItems.value
        if (index !in list.indices) return
        loadJob?.cancel()
        musicRadioJob?.cancel()
        cancelAutoplayCountdown(rememberDismissal = false)
        com.yuno.music.MusicSeamlessEngine.cancel()
        playbackMode = PlaybackMode.MUSIC_AUDIO_ONLY
        openedFromMusicTab = true
        PlayerAudioEngine.setMusicMode(true)
        applyVideoTrack()

        val qItem = QueueManager.playAt(index) ?: return
        val target = qItem.toVideoItem()
        known[target.id] = target
        rebuildQueue()

        val cached = StreamCache.get(target.id) != null
        val player = controller
        val canCrossfade = cached &&
            MusicAudioSettings.crossfadeSeconds > 0 &&
            player != null &&
            player.isPlaying
        if (canCrossfade && PlayerAudioEngine.onMusicCrossfadeTo?.invoke(qItem) == true) {
            pendingStartMs = target.id to 0L
            show(target, startPlayback = false)
            loading = false
            return
        }

        PlayerAudioEngine.onMusicCancelCrossfade?.invoke()
        pendingStartMs = target.id to 0L
        if (cached && player != null) {
            show(target, startPlayback = false)
            startPlayback(target)
            loading = false
        } else {
            player?.pause()
            show(target, startPlayback = true)
        }
    }

    /** Single source of truth for advancing to the next song in Music Mode. */
    fun skipToNextSong() {
        if (playbackMode != PlaybackMode.MUSIC_AUDIO_ONLY) {
            playNextUp()
            return
        }
        val list = QueueManager.queueItems.value
        val curIdx = QueueManager.currentIndex.value
        if (curIdx >= 0 && curIdx + 1 < list.size) {
            jumpToQueueIndex(curIdx + 1)
            return
        }
        if (list.size > 1 && repeatMode == QueueManager.RepeatMode.ALL) {
            jumpToQueueIndex(0)
            return
        }
        val anchor = current ?: list.getOrNull(curIdx)?.toVideoItem() ?: return
        loadJob?.cancel()
        musicRadioJob?.cancel()
        cancelAutoplayCountdown(rememberDismissal = false)
        PlayerAudioEngine.onMusicCancelCrossfade?.invoke()
        com.yuno.music.MusicSeamlessEngine.cancel()
        loading = true
        loadJob = scope.launch {
            try {
                val radioTracks = withContext(Dispatchers.IO) {
                    runCatching { com.yuno.music.YouTubeMusicApi.startRadio(anchor.id) }
                        .getOrDefault(emptyList())
                }.filter { it.videoId.isNotBlank() && it.videoId != anchor.id }
                    .take(20)
                if (radioTracks.isNotEmpty()) {
                    QueueManager.appendUpcoming(
                        items = radioTracks.map { it.toQueueItem() },
                        currentVideo = anchor.toQueueItem(),
                    )
                    radioTracks.forEach { known[it.videoId] = it.toVideoItem() }
                    rebuildQueue()
                    val nextIdx = QueueManager.currentIndex.value + 1
                    if (nextIdx in QueueManager.queueItems.value.indices) {
                        jumpToQueueIndex(nextIdx)
                        return@launch
                    }
                }
                val fallback = withContext(Dispatchers.IO) {
                    AutoplayEngine.resolveNextBlocking(anchor.id)
                }
                if (fallback != null && fallback.id != anchor.id) {
                    QueueManager.appendUpcoming(
                        items = listOf(fallback.toQueueItem()),
                        currentVideo = anchor.toQueueItem(),
                    )
                    known[fallback.id] = fallback
                    rebuildQueue()
                    val nextIdx = QueueManager.currentIndex.value + 1
                    if (nextIdx in QueueManager.queueItems.value.indices) {
                        jumpToQueueIndex(nextIdx)
                        return@launch
                    }
                }
                actionMessage = "No more related songs found"
                loading = false
            } catch (c: CancellationException) {
                throw c
            } catch (_: Throwable) {
                loading = false
            }
        }
    }

    /** Single source of truth for going back / restarting in Music Mode. */
    fun skipToPreviousSong(fromSwipeGesture: Boolean = false) {
        if (playbackMode != PlaybackMode.MUSIC_AUDIO_ONLY) {
            playPrevious()
            return
        }
        val list = QueueManager.queueItems.value
        val curIdx = QueueManager.currentIndex.value
        val pos = controller?.currentPosition ?: positionMs
        val now = android.os.SystemClock.elapsedRealtime()
        val isDoubleTap = (now - lastPrevTapElapsedMs) <= 2_000L
        lastPrevTapElapsedMs = now

        if (!fromSwipeGesture && !isDoubleTap && pos > 3_500L) {
            seekTo(0L)
            controller?.play()
            return
        }
        if (curIdx > 0 && curIdx in list.indices) {
            jumpToQueueIndex(curIdx - 1)
            return
        }
        if (curIdx == 0 && list.size > 1 && repeatMode == QueueManager.RepeatMode.ALL) {
            jumpToQueueIndex(list.lastIndex)
            return
        }
        val prev = previousItems.removeLastOrNull()
        if (prev != null) {
            val prevItem = prev.toQueueItem()
            QueueManager.seedList(listOf(prevItem) + list.filter { it.videoId != prev.id }, 0)
            known[prev.id] = prev
            jumpToQueueIndex(0)
            return
        }
        seekTo(0L)
        controller?.play()
    }

    /** PiP Previous / Rewind-10s action: jumps back if history/queue has a previous item, else rewinds 10s. */
    fun pipPreviousOrRewind() {
        if (hasPrevious || QueueManager.hasPrevious()) {
            playPrevious()
        } else {
            seekBy(-10_000L)
        }
    }

    /** The bar's Next: advances QueueManager first, then falls back to Autoplay recommendation. */
    fun playNextUp() {
        if (playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY) {
            skipToNextSong()
            return
        }
        val nextQueued = QueueManager.advanceNext()?.toVideoItem()
        if (nextQueued != null) {
            known[nextQueued.id] = nextQueued
            cancelAutoplayCountdown(rememberDismissal = false)
            openInternal(nextQueued, expand = false, startMs = 0L, preserveQueue = true)
            return
        }
        playAutoplayNow()
    }

    /** Steps back in QueueManager first, then falls back to previously played items. */
    fun playPrevious() {
        if (playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY) {
            skipToPreviousSong(fromSwipeGesture = false)
            return
        }
        val prevQueued = QueueManager.stepPrevious()?.toVideoItem()
        if (prevQueued != null) {
            known[prevQueued.id] = prevQueued
            cancelAutoplayCountdown(rememberDismissal = false)
            openInternal(prevQueued, expand = false, startMs = 0L, preserveQueue = true)
            return
        }
        val prev = previousItems.removeLastOrNull() ?: return
        syncQueueUiState()
        show(prev, startPlayback = true, recordPrevious = false)
    }

    /** Switch filter chip inside Fullscreen "More videos" drawer. */
    fun selectRelatedChip(chip: InnerTube.RelatedChip) {
        val id = current?.id ?: return
        selectedRelatedChip = chip.label
        relatedFilterJob?.cancel()
        if (chip.label.equals("All", ignoreCase = true) || chip.continuationToken.isNullOrBlank()) {
            relatedVideos = unfilteredRelatedVideos
            relatedLoading = false
            return
        }
        relatedLoading = true
        relatedFilterJob = scope.launch {
            runCatching { InnerTube.watchNextFilter(id, chip.continuationToken) }
                .onSuccess { filtered ->
                    if (current?.id == id && selectedRelatedChip == chip.label) {
                        if (filtered.isNotEmpty()) relatedVideos = filtered
                        relatedLoading = false
                    }
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    if (current?.id == id && selectedRelatedChip == chip.label) {
                        relatedVideos = unfilteredRelatedVideos
                        relatedLoading = false
                    }
                }
        }
    }

    /** 3-tier Autoplay resolver: active Queue -> InnerTube Autoplay -> relatedVideos / StreamInfo.relatedItems. */
    private fun nextAutoplayTarget(videoId: String): VideoItem? {
        QueueManager.peekNext()?.toVideoItem()?.let { return it }
        AutoplayEngine.upNextFor(videoId)?.let { return it }
        val pool = unfilteredRelatedVideos.ifEmpty { relatedVideos.ifEmpty { details?.related.orEmpty() } }
        if (pool.isNotEmpty()) {
            AutoplayEngine.putRecommendations(videoId, pool)
            AutoplayEngine.upNextFor(videoId)?.let { return it }
            AutoplayEngine.pickBestNext(videoId, pool)?.let { return it }
        }
        return null
    }

    /** The chapter playing at [ms], or null when the video has none. */
    fun resolvedChapters(): List<InnerTube.ChapterInfo> = when {
        chapterInfos.isNotEmpty() -> chapterInfos
        else -> details?.chapters.orEmpty().map { InnerTube.ChapterInfo(it.startMs, it.title, null) }
    }

    fun chapterAt(ms: Long): String? =
        resolvedChapters().lastOrNull { it.startMs <= ms }?.title?.takeIf { it.isNotBlank() }

    /** Dislike count from RYD adjusted for the user's own toggle since opening. */
    val displayDislikes: Long?
        get() {
            if (!ShowDislikeCounts.on) return null
            val base = baseDislikes ?: return null
            val now = accountState?.like ?: return base
            val delta = when {
                now == LikeStatus.Dislike && originalLike != LikeStatus.Dislike -> 1L
                now != LikeStatus.Dislike && originalLike == LikeStatus.Dislike -> -1L
                else -> 0L
            }
            return (base + delta).coerceAtLeast(0L)
        }

    fun toggleLoopVideo(): Boolean {
        val next = if (repeatMode == QueueManager.RepeatMode.ONE) {
            QueueManager.RepeatMode.OFF
        } else {
            QueueManager.RepeatMode.ONE
        }
        QueueManager.setRepeatMode(next)
        val enabled = next == QueueManager.RepeatMode.ONE
        actionMessage = if (enabled) "Loop video is on" else "Loop video is off"
        return enabled
    }

    fun setLoopPointA() {
        val pos = (controller?.currentPosition ?: positionMs).coerceAtLeast(0L)
        abLoopStartMs = pos
        val end = abLoopEndMs
        if (end != null && end <= pos + 300L) {
            abLoopEndMs = null
        }
        actionMessage = "Loop A set at ${formatDuration(pos)}"
    }

    fun setLoopPointB() {
        val pos = (controller?.currentPosition ?: positionMs).coerceAtLeast(0L)
        val start = abLoopStartMs ?: 0L
        if (pos <= start + 300L) {
            actionMessage = "Point B must be after A (${formatDuration(start)})"
            return
        }
        if (abLoopStartMs == null) abLoopStartMs = 0L
        abLoopEndMs = pos
        actionMessage = "A–B Loop active (${formatDuration(start)}–${formatDuration(pos)})"
    }

    fun clearAbLoop() {
        abLoopStartMs = null
        abLoopEndMs = null
    }

    internal fun tickAbLoop() {
        val start = abLoopStartMs ?: return
        val end = abLoopEndMs ?: return
        if (end <= start + 300L) return
        val player = controller ?: return
        val pos = player.currentPosition
        if (pos >= end) {
            player.seekTo(start)
            positionMs = start
        }
    }

    /** Jumps directly to any item index in [queueItems]. */
    fun playQueueAt(index: Int) {
        if (playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY) {
            jumpToQueueIndex(index)
            return
        }
        val target = QueueManager.playAt(index)?.toVideoItem() ?: return
        known[target.id] = target
        cancelAutoplayCountdown(rememberDismissal = false)
        openInternal(target, expand = false, startMs = 0L, preserveQueue = true)
    }

    /** [index] into upcoming [queue]. */
    fun playFromQueue(index: Int) {
        val cur = QueueManager.currentIndex.value
        if (cur >= 0) playQueueAt(cur + 1 + index)
    }

    fun removeFromQueue(index: Int) {
        val cur = QueueManager.currentIndex.value
        if (cur >= 0) QueueManager.removeAt(cur + 1 + index)
    }

    fun removeQueueAt(index: Int) = QueueManager.removeAt(index)

    fun insertQueueItemAt(index: Int, item: QueueItem) = QueueManager.insertAt(index, item)

    fun moveQueueItemToNext(index: Int): Boolean = QueueManager.moveToPlayNext(index)

    fun removeQueueIndices(indices: Set<Int>): List<Pair<Int, QueueItem>> = QueueManager.removeIndices(indices)

    fun moveQueueItem(fromIndex: Int, toIndex: Int) = QueueManager.moveItem(fromIndex, toIndex)

    fun clearQueue() = QueueManager.clearQueue()

    private fun syncQueueUiState() {
        val upcoming = QueueManager.upcomingItems().map { q ->
            known[q.videoId] ?: q.toVideoItem().also { known[q.videoId] = it }
        }
        queue = upcoming
        hasPrevious = QueueManager.hasPrevious() || previousItems.isNotEmpty()
        AutoplayEngine.hasPreviousItem = hasPrevious
    }

    private fun rebuildQueue() {
        syncQueueUiState()
    }

    private fun itemFor(media: MediaItem): VideoItem = known[media.mediaId] ?: VideoItem(
        id = media.mediaId,
        title = media.mediaMetadata.title?.toString().orEmpty(),
        channel = media.mediaMetadata.artist?.toString().orEmpty(),
        channelUrl = null,
        thumbnail = media.mediaMetadata.artworkUri?.toString(),
        avatar = null,
        durationSec = 0,
        views = -1,
        uploaded = null,
    ).also { known[media.mediaId] = it }

    /** The player moved on by itself (queue advanced, notification "next"): follow it. */
    private var swapping = false

    private fun onPlayerMovedTo(media: MediaItem) {
        val player = controller ?: return
        if (swapping || media.mediaId.isBlank()) return
        // Keep the playlist as [current, ...queue]: finished items fall off the front.
        if (player.currentMediaItemIndex > 0) player.removeMediaItems(0, player.currentMediaItemIndex)
        if (media.mediaId != current?.id) show(itemFor(media), startPlayback = false)
    }

    // ── SponsorBlock (segments fetched by the service; read here for the UI) ──
    val segments: List<SponsorBlock.Segment>
        get() = current?.id?.let { SponsorBlock.forUi[it] }.orEmpty()

    /** The "Ask" segment playback is inside right now, if any — drives the Skip pill. */
    val askSegment: SponsorBlock.Segment?
        get() = if (!SponsorBlock.enabled) null else segments.firstOrNull {
            it.action == SponsorBlock.Action.Button && positionMs in it.startMs until it.endMs - 500
        }

    fun skipSegment(segment: SponsorBlock.Segment) = seekTo(segment.endMs)

    fun undoSkip(skip: SponsorBlock.Skip) {
        if (skip.videoId == current?.id) seekTo(skip.segment.startMs)
        SponsorBlock.lastSkip = null
    }

    /** After sign-in or sign-out: reload (or drop) the open video's account state. */
    fun refreshAccountState() {
        val item = current ?: return
        accountState = null
        inWatchLater = false
        if (!Account.signedIn) return
        scope.launch {
            runCatching { InnerTube.videoState(item.id) }
                .onSuccess { if (current?.id == item.id) { accountState = it; originalLike = it.like } }
                .onFailure { Log.w(TAG, "account state for ${item.id}", it) }
        }
    }

    /** Like count adjusted for the user's own change since the video opened. */
    val displayLikes: Long
        get() {
            val base = details?.likes ?: return -1
            val now = accountState?.like ?: return base
            return base + when {
                now == LikeStatus.Like && originalLike != LikeStatus.Like -> 1
                now != LikeStatus.Like && originalLike == LikeStatus.Like -> -1
                else -> 0
            }
        }

    fun setLike(target: LikeStatus) {
        val cur = current ?: return
        val isMusic = playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY
        if (isMusic && target == LikeStatus.Like) {
            val musicTrack = com.yuno.music.MusicTrack(
                videoId = cur.id,
                title = cur.title,
                artist = cur.channel.ifBlank { "YouTube Music" },
                thumbnailUrl = cur.thumbnail,
                durationSec = cur.durationSec,
            )
            if (!Account.signedIn) {
                val nowLiked = !com.yuno.music.MusicHistoryStore.isLocalLiked(cur.id)
                com.yuno.music.MusicHistoryStore.setLocalLiked(musicTrack, nowLiked)
                actionMessage = if (nowLiked) "Saved to Liked Songs" else "Removed from Liked Songs"
                return
            } else {
                val willLike = (accountState?.like ?: LikeStatus.None) != LikeStatus.Like
                com.yuno.music.MusicHistoryStore.setLocalLiked(musicTrack, willLike)
            }
        }
        if (!Account.signedIn) { actionMessage = "Sign in to like videos."; return }
        val id = cur.id
        val before = accountState ?: VideoAccountState(LikeStatus.None, null, null)
        val next = if (before.like == target) LikeStatus.None else target
        accountState = before.copy(like = next)
        scope.launch {
            runCatching {
                if (isMusic) {
                    com.yuno.music.YouTubeMusicApi.setSongLike(id, next)
                    com.yuno.music.MusicLibrarySync.bump()
                } else {
                    InnerTube.setLike(id, next)
                }
            }.onFailure {
                accountState = before
                actionMessage = "Couldn't update your like."
            }
        }
    }

    fun toggleSubscribe() {
        if (!Account.signedIn) { actionMessage = "Sign in to subscribe."; return }
        val before = accountState ?: return
        val channelId = before.channelId
            ?: details?.item?.channelUrl?.substringAfter("/channel/", "")?.takeIf { it.startsWith("UC") }
            ?: return
        val subscribe = before.subscribed != true
        accountState = before.copy(subscribed = subscribe, channelId = channelId)
        scope.launch {
            runCatching { InnerTube.setSubscribed(channelId, subscribe) }
                .onFailure { accountState = before; actionMessage = "Couldn't update your subscription." }
        }
    }

    fun toggleWatchLater() {
        if (!Account.signedIn) { actionMessage = "Sign in to save videos."; return }
        val id = current?.id ?: return
        val add = !inWatchLater
        inWatchLater = add
        scope.launch {
            runCatching { InnerTube.setInWatchLater(id, add) }
                .onSuccess { actionMessage = if (add) "Saved to Watch later" else "Removed from Watch later" }
                .onFailure { inWatchLater = !add; actionMessage = "Couldn't update Watch later."; Log.w(TAG, "watch later $id", it) }
        }
    }

    /** Long-press Save. Runs here, not in the sheet: closing the sheet would cancel its scope mid-request. */
    fun saveToWatchLater(video: VideoItem) {
        if (!Account.signedIn) { actionMessage = "Sign in to save videos."; return }
        scope.launch {
            runCatching { InnerTube.setInWatchLater(video.id, true) }
                .onSuccess {
                    if (current?.id == video.id) inWatchLater = true
                    actionMessage = "Saved to Watch later"
                }
                .onFailure { actionMessage = "Couldn't save to Watch later."; Log.w(TAG, "watch later ${video.id}", it) }
        }
    }

    data class PendingFeedbackUndo(
        val video: VideoItem,
        val token: String,
        val channel: Boolean,
        val label: String,
        val commitJob: Job,
    )

    var pendingFeedbackUndo by mutableStateOf<PendingFeedbackUndo?>(null)

    fun notInterested(video: VideoItem) = sendFeedback(video, video.feedback?.notInterested, channel = false)

    fun dontRecommendChannel(video: VideoItem) = sendFeedback(video, video.feedback?.dontRecommend, channel = true)

    fun undoPendingFeedback() {
        val pending = pendingFeedbackUndo ?: return
        pendingFeedbackUndo = null
        val wasPending = pending.commitJob.isActive
        pending.commitJob.cancel()
        Dismissed.restore(pending.video, pending.channel)
        if (!wasPending) {
            InnerTube.undoTokenFor(pending.token)?.let { undoTok ->
                scope.launch { runCatching { InnerTube.sendFeedback(undoTok) } }
            }
        }
        actionMessage = "Restored"
    }

    private fun sendFeedback(video: VideoItem, token: String?, channel: Boolean) {
        token ?: return
        pendingFeedbackUndo?.let { prev ->
            if (prev.commitJob.isActive) {
                prev.commitJob.cancel()
                scope.launch { runCatching { InnerTube.sendFeedback(prev.token) } }
            }
        }
        Dismissed.hide(video, channel)
        val label = if (channel) "Channel hidden from recommendations" else "Not interested — we'll show fewer like this"
        val job = scope.launch {
            delay(3_500L)
            runCatching { InnerTube.sendFeedback(token) }
                .onFailure {
                    Dismissed.restore(video, channel)
                    actionMessage = "Couldn't send feedback."
                    Log.w(TAG, "feedback for ${video.id} (channel: $channel)", it)
                }
            if (pendingFeedbackUndo?.token == token) {
                pendingFeedbackUndo = null
            }
        }
        pendingFeedbackUndo = PendingFeedbackUndo(video, token, channel, label, job)
    }

    /** The setting changed: stored in [FullscreenZoom]; active fullscreen sessions react via [FullscreenZoom.fill]. */
    fun setZoomFillSetting(on: Boolean) {
        FullscreenZoom.set(on)
    }

    // ── Save to playlist (GitHub issue #12) ──
    /** The video the "Save to playlist" sheet is open for; null = closed. */
    var playlistTarget by mutableStateOf<VideoItem?>(null)
        private set
    /** Its playlists (Watch later first); null while loading. */
    var playlistChoices by mutableStateOf<List<PlaylistChoice>?>(null)
        private set
    var playlistError by mutableStateOf<String?>(null)
        private set
    private var choicesJob: Job? = null

    fun openPlaylists(video: VideoItem) {
        if (!Account.signedIn) { actionMessage = "Sign in to save to a playlist."; return }
        playlistTarget = video
        playlistChoices = null
        playlistError = null
        choicesJob?.cancel()
        choicesJob = scope.launch {
            runCatching { InnerTube.saveChoices(video.id) }
                .onSuccess { choices ->
                    if (playlistTarget?.id != video.id) return@onSuccess
                    playlistChoices = choices
                    // The dialog's answer is the only place Watch later's state comes from.
                    choices.firstOrNull { it.id == "WL" }?.contains?.let { if (current?.id == video.id) inWatchLater = it }
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    Log.w(TAG, "playlists for ${video.id}", it)
                    if (playlistTarget?.id == video.id) playlistError = YouTube.friendlyError(it)
                }
        }
    }

    fun closePlaylists() {
        choicesJob?.cancel()
        playlistTarget = null
    }

    /** Runs here, not in the sheet: closing the sheet mid-request would cancel it. */
    fun setInPlaylist(video: VideoItem, choice: PlaylistChoice, add: Boolean) {
        fun mark(value: Boolean?) {
            playlistChoices = playlistChoices?.map { if (it.id == choice.id) it.copy(contains = value) else it }
            if (choice.id == "WL" && current?.id == video.id && value != null) inWatchLater = value
        }
        mark(add)
        scope.launch {
            runCatching { InnerTube.setInPlaylist(choice.id, video.id, add) }
                .onSuccess { actionMessage = if (add) "Saved to ${choice.title}" else "Removed from ${choice.title}" }
                .onFailure {
                    mark(choice.contains)
                    actionMessage = "Couldn't update ${choice.title}."
                    Log.w(TAG, "playlist ${choice.id} ${video.id}", it)
                }
        }
    }

    fun createPlaylist(video: VideoItem, title: String, privacy: String) {
        scope.launch {
            runCatching { InnerTube.createPlaylist(title, privacy, video.id) }
                .onSuccess { id ->
                    val made = PlaylistChoice(id, title, contains = true, privacy = privacy)
                    playlistChoices = playlistChoices?.let { list ->
                        val wl = list.takeWhile { it.id == "WL" }
                        wl + made + list.drop(wl.size)
                    }
                    actionMessage = "Saved to $title"
                }
                .onFailure { actionMessage = "Couldn't create the playlist."; Log.w(TAG, "create playlist", it) }
        }
    }

    /**
     * Switches quality (null = Auto). The media source is rebuilt from the cached stream
     * info at the same position, keeping play/pause as it was.
     */
    fun setQuality(height: Int?) {
        QualityPreference.set(height)
        com.yuno.engine.RouteMemory.clearCooldowns()
        val player = controller ?: return
        val item = details?.item ?: current ?: return
        val position = player.currentPosition
        val playWhenReady = player.playWhenReady
        replaceCurrent(player, item, position)
        player.playWhenReady = playWhenReady
        val info = StreamCache.get(item.id)
        if (info != null) {
            details = details?.copy(quality = StreamSelection.pick(info).playedHeight?.let { "${it}p" })
        } else {
            val sabr = com.yuno.engine.SabrCache.get(item.id)
            if (sabr != null) {
                val updated = sabr.toVideoDetails(fallback = item)
                details = details?.copy(quality = updated.quality)
            }
        }
    }

    val audioTracks: List<AudioTrackOption> get() = details?.audioTracks.orEmpty()
    val selectedAudioTrackKey: String? get() = details?.selectedAudioTrackKey

    fun setAudioTrack(trackKey: String?) {
        AudioTrackPreference.select(trackKey)
        val player = controller ?: return
        val item = details?.item ?: current ?: return
        val position = player.currentPosition
        val playWhenReady = player.playWhenReady
        replaceCurrent(player, item, position)
        player.playWhenReady = playWhenReady
        val info = StreamCache.get(item.id)
        if (info != null) {
            val picked = StreamSelection.pick(info, trackKey)
            details = details?.copy(selectedAudioTrackKey = picked.audio?.let { StreamSelection.trackKey(it) })
        } else {
            val sabr = com.yuno.engine.SabrCache.get(item.id)
            if (sabr != null) {
                val updated = sabr.toVideoDetails(fallback = item, preferredAudioKey = trackKey)
                details = details?.copy(selectedAudioTrackKey = updated.selectedAudioTrackKey)
            }
        }
    }

    fun setHighQualityAudio(on: Boolean) {
        HighQualityAudio.set(on)
        val player = controller ?: return
        val item = details?.item ?: current ?: return
        val position = player.currentPosition
        val playWhenReady = player.playWhenReady
        replaceCurrent(player, item, position)
        player.playWhenReady = playWhenReady
    }

    fun setOriginalAudioLock(on: Boolean) {
        OriginalAudioLock.set(on)
        if (on && AudioTrackPreference.selectedTrackKey != null) {
            setAudioTrack(null)
        }
    }

    fun setStableVolume(on: Boolean) {
        StableVolume.set(on)
    }

    fun toggleMute() {
        val player = controller ?: return
        val nextMuted = !muted
        muted = nextMuted
        player.volume = if (nextMuted) 0f else 1f
        if (nextMuted) {
            if (AutoCaptionsOnMute.on && captions.tracks.isNotEmpty()) {
                captionsBeforeMute = captions.on
                if (!captions.on) captions.turn(true)
            } else {
                captionsBeforeMute = null
            }
        } else {
            val prev = captionsBeforeMute
            captionsBeforeMute = null
            if (prev != null && captions.on != prev) {
                captions.turn(prev)
            }
        }
    }

    fun jumpAheadTarget(): SponsorBlock.JumpTarget? =
        SponsorBlock.findJumpAheadTarget(
            positionMs = positionMs,
            durationMs = durationMs,
            segments = segments,
            chapters = details?.chapters.orEmpty(),
        )

    fun jumpAhead(target: SponsorBlock.JumpTarget) {
        seekTo(target.targetMs)
    }

    /** Fresh links too: the cached ones may be exactly what YouTube refused. */
    fun retry() = current?.let { item ->
        com.yuno.engine.SabrCache.invalidate(item.id)
        StreamCache.invalidate(item.id)
        current = null
        open(item)
    }

    /** The video in YouTube's own app, from where it stopped. */
    fun openInYouTube(context: android.content.Context) {
        val item = current ?: return
        val seconds = positionMs / 1000
        val url = YouTube.watchUrl(item.id) + if (seconds > 0) "&t=${seconds}s" else ""
        try {
            context.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (_: android.content.ActivityNotFoundException) {
            actionMessage = str(R.string.settings_no_app)
        }
    }

    fun togglePlay() {
        val player = controller ?: return
        cancelAutoplayCountdown(rememberDismissal = false)
        if (player.isPlaying) player.pause() else {
            if (player.playbackState == Player.STATE_ENDED) {
                autoplayCancelledForId = null
                player.seekTo(0)
            }
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
    }

    /** Seeks by [deltaMs], clamped to the video; returns how far it actually moved. */
    fun seekBy(deltaMs: Long): Long {
        if (live && !liveDvr) return 0L
        val player = controller ?: return 0L
        val from = player.currentPosition
        seekTo(from + deltaMs)
        return positionMs - from
    }

    /** MeeTube's live chip: park about 15s behind the edge of a rewindable stream. */
    fun jumpToLiveEdge() {
        val player = controller ?: return
        if (!liveDvr) return
        val duration = player.duration
        val to = if (duration > 15_000) duration - 15_000 else C.TIME_UNSET
        if (to == C.TIME_UNSET) player.seekToDefaultPosition() else player.seekTo(to)
        player.play()
    }

    fun seekTo(ms: Long) {
        if (live && !liveDvr) return
        val player = controller ?: return
        cancelAutoplayCountdown(rememberDismissal = true)
        val max = player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val to = ms.coerceIn(0L, max)
        // A restored, not-yet-prepared item isn't known to be seekable, so Media3 drops a plain
        // seek (scrubs and chapter taps did nothing until play); seeking to the item itself is allowed.
        if (player.isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM)) player.seekTo(to)
        else player.seekTo(player.currentMediaItemIndex, to)
        positionMs = player.currentPosition
    }

    fun beginScrubDragging() {
        if (scrubDragging) return
        cancelAutoplayCountdown(rememberDismissal = true)
        val player = controller
        resumePlayAfterScrub = player?.isPlaying == true
        if (resumePlayAfterScrub) player?.pause()
        scrubDragging = true
    }

    /** Ends a scrub gesture; [seekMs] is set on release after a drag. */
    fun endScrubDragging(seekMs: Long? = null) {
        if (!scrubDragging) return
        val player = controller
        val resume = resumePlayAfterScrub
        resumePlayAfterScrub = false
        scrubDragging = false
        scrubPreviewMs = null
        scrubFilmstripOpen = false
        if (seekMs != null) seekTo(seekMs)
        if (resume) player?.play()
    }

    /** Hold anywhere on the video while playing → 2× until release (does not change remembered speed). */
    fun beginHoldSpeed(): Boolean {
        val player = controller ?: return false
        if (scrubDragging || speedBeforeHold != null) return false
        if (!player.isPlaying) return false
        speedBeforeHold = player.playbackParameters.speed
        holdSpeedActive = true
        previewSpeed(2f)
        return true
    }

    fun endHoldSpeed() {
        val restore = speedBeforeHold ?: return
        speedBeforeHold = null
        holdSpeedActive = false
        previewSpeed(restore)
    }

    /** The ruler is moving: play at [value] now (remembering waits for [commitSpeed]). */
    fun previewSpeed(value: Float) {
        val player = controller ?: return
        val s = PlaybackSpeed.snap(value)
        if (player.playbackParameters.speed != s) player.setPlaybackSpeed(s)
        speed = s
    }

    /**
     * The ruler has landed on [value]. While remembering, it becomes the remembered speed —
     * unless it is 1× coming from another speed, which ends remembering (Derek: "until the
     * user resets it back to 1×").
     */
    fun commitSpeed(value: Float) {
        previewSpeed(value)
        val s = PlaybackSpeed.snap(value)
        if (!PlaybackSpeed.remember) return
        if (PlaybackSpeed.isNormal(s) && !PlaybackSpeed.isNormal(PlaybackSpeed.saved)) PlaybackSpeed.setRemember(false, 1f)
        else PlaybackSpeed.save(s)
    }

    fun toggleRememberSpeed() = PlaybackSpeed.setRemember(!PlaybackSpeed.remember, speed)

    /**
     * App left the screen. While playback continues in the background, drop the video track.
     * If the user already paused, keep video loaded so reopening the app does
     * not re-buffer or spin up the decoder again.
     */
    fun setBackground(background: Boolean) {
        wantBackground = background
        if (background) {
            backgroundVideoOffJob?.cancel()
            backgroundVideoOff = false
            backgroundVideoOffJob = scope.launch {
                delay(BACKGROUND_VIDEO_OFF_DELAY_MS)
                if (!wantBackground || !isPlaying) return@launch
                backgroundVideoOff = true
                VideoSurfaceCoordinator.captureFrame()
                applyVideoTrack()
            }
        } else {
            backgroundVideoOffJob?.cancel()
            backgroundVideoOffJob = null
            val resumeVideo = backgroundVideoOff
            backgroundVideoOff = false
            if (resumeVideo && isPlaying) suppressBufferingForVideoResume = true
            applyVideoTrack()
            VideoSurfaceCoordinator.reassert(controller)
        }
    }

    /** Re-asserts the active TextureView surface after lifecycle, orientation, or dialog transitions. */
    fun reassertVideoSurface() {
        applyVideoTrack()
        VideoSurfaceCoordinator.reassert(controller)
    }

    /**
     * What the screen wants, remembered even before the player connection exists. The
     * service keeps its track settings across screens, so a rebuilt screen (dark-mode switch,
     * process trim) that came back while disconnected left video off for good; the state is
     * now applied on every connect too.
     */
    private var wantBackground = false
    /** True only after the app has been in the background long enough while playing. */
    private var backgroundVideoOff = false
    private var backgroundVideoOffJob: Job? = null
    /** Hides the spinner while video turns back on after background playback. */
    private var suppressBufferingForVideoResume = false

    /**
     * Drops the main video track so another player can use the decoder. Shorts no longer
     * calls this — it only pauses the main player so resume after the tab is instant.
     */
    fun setVideoAside(aside: Boolean) {
        wantAside = aside
        applyVideoTrack()
    }

    private var wantAside = false

    /** Video off in Music Audio-Only mode, after sustained background playback, or while Shorts has the decoder. */
    private fun applyVideoTrack() {
        val off = backgroundVideoOff || wantAside || playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY
        val player = controller ?: return
        if (player.trackSelectionParameters.disabledTrackTypes.contains(androidx.media3.common.C.TRACK_TYPE_VIDEO) == off) return
        Log.i(TAG, if (off) "video off (${if (playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY) "Music Audio-Only" else if (wantAside) "Shorts" else "background playback"})" else "video on")
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, off)
            .build()
    }

    fun close() {
        loadJob?.cancel()
        relatedFilterJob?.cancel()
        playlistQueueJob?.cancel()
        musicRadioJob?.cancel()
        com.yuno.music.MusicSeamlessEngine.cancel()
        PlayerAudioEngine.onMusicCancelCrossfade?.invoke()
        cancelAutoplayCountdown(rememberDismissal = false)
        autoplayBannerJob?.cancel()
        autoplayStatusBanner = null
        upNextVideo = null
        ended = false
        pendingStartMs = null
        explicitTimestampRequestedForId = null
        cloudResumeAppliedForId = null
        previousItems.clear()
        QueueManager.clearQueue()
        hasPrevious = false
        AutoplayEngine.hasPreviousItem = false
        AutoplayEngine.onVideoStarted(null)
        controller?.run {
            volume = 1f
            stop()
            clearMediaItems()
        }
        playbackMode = PlaybackMode.VIDEO
        openedFromMusicTab = false
        PlayerAudioEngine.setMusicMode(false)
        muted = false
        captionsBeforeMute = null
        queue = emptyList()
        expanded = false
        openingFromPage = false
        pendingPageOpen = false
        fullscreen = false
        screenLocked = false
        moreVideosOpen = false
        sheet = null
        current = null
        details = null
        videoWidth = 0
        videoHeight = 0
        heatmapMarkers = emptyList()
        chapterInfos = emptyList()
        baseDislikes = null
        clearAbLoop()
        unfilteredRelatedVideos = emptyList()
        relatedVideos = emptyList()
        relatedChips = emptyList()
        selectedRelatedChip = "All"
        relatedLoading = false
        error = null
        errorDetail = null
        botCheck = false
        loading = false
        blankUntilFrame = false
        coverWithPoster = false
        captions.clear()
    }

    /**
     * Called once the MediaController connects. Starts anything picked while connecting,
     * and if the service was already playing (app reopened mid-video), rebuilds the
     * mini-player from the session's current item.
     */
    internal fun onConnected() {
        syncFromPlayer()
        applyVideoTrack()
        controller?.videoSize?.let(::takeVideoSize)
        pendingList?.let { list ->
            val index = pendingIndex
            pendingList = null
            val player = controller ?: return
            startList(player, list, index)
            return
        }
        pendingStart?.let { pendingStart = null; startPlayback(it); return }
        val player = controller ?: return
        if (player.mediaItemCount == 0 && current == null) { restoreSession(player); return }
        rebuildQueue()
        val playing = player.currentMediaItem ?: return
        if (current != null || playing.mediaId.isBlank()) return
        val meta = playing.mediaMetadata
        val item = VideoItem(
            id = playing.mediaId,
            title = meta.title?.toString().orEmpty(),
            channel = meta.artist?.toString().orEmpty(),
            channelUrl = null,
            thumbnail = meta.artworkUri?.toString(),
            avatar = null,
            durationSec = player.duration.takeIf { it > 0 }?.div(1000) ?: 0L,
            views = -1,
            uploaded = null,
        )
        current = item
        loadJob = scope.launch {
            runCatching { YouTube.details(item.id) }.onSuccess { details = it; current = it.item; captions.useTracks(it.captions) }
        }
    }

    /**
     * Fresh service after a crash or force stop: put back what was open
     * ([SavedSession]) as the mini-player, paused where it was left. Not prepared, so nothing
     * downloads until play (togglePlay / playFromQueue prepare an idle player).
     */
    private fun restoreSession(player: MediaController) {
        val saved = SavedSession.load().takeIf { it.isNotEmpty() } ?: return
        val items = saved.map {
            VideoItem(
                id = it.id, title = it.title, channel = it.channel, channelUrl = null, thumbnail = it.thumbnail,
                avatar = null, durationSec = it.durationSec, views = -1, uploaded = null,
            ).also { item -> known[item.id] = item }
        }
        Log.i(TAG, "restoring ${items.first().id} + ${items.size - 1} queued")
        if (items.size > 1) {
            QueueManager.seedList(items.map { it.toQueueItem() }, 0)
        }
        player.setMediaItem(mediaItemFor(items.first()), ResumeStore.startPosition(items.first().id))
        show(items.first(), startPlayback = false)
    }

    internal fun syncFromPlayer() {
        val player = controller ?: return
        isPlaying = player.isPlaying
        ended = player.playbackState == Player.STATE_ENDED && !player.isPlaying
        if (!ended && autoplayCountdown > 0) {
            cancelAutoplayCountdown(rememberDismissal = false)
        }
        // While the service refetches refused links the player sits idle; show the spinner.
        isBuffering = !suppressBufferingForVideoResume &&
            (player.playbackState == Player.STATE_BUFFERING || StreamRecovery.recovering == current?.id)
        positionMs = player.currentPosition.coerceAtLeast(0L)
        bufferedMs = player.bufferedPosition.coerceAtLeast(0L)
        durationMs = player.duration.takeIf { it > 0 } ?: ((current?.durationSec ?: 0L) * 1000L)
        val onAir = player.isCurrentMediaItemLive || details?.live == true
        live = onAir
        // A real rewind window is seekable and longer than the few seconds a locked live keeps buffered.
        liveDvr = onAir && player.isCurrentMediaItemSeekable && player.duration > 30_000
        speed = player.playbackParameters.speed
        val id = current?.id
        if (id != null && queue.isEmpty() && upNextVideo == null) {
            nextAutoplayTarget(id)?.let { upNextVideo = it }
        }
        applyVideoTrack()
    }

    /** Toggles Autoplay on/off immediately with sleek status pill feedback. */
    fun toggleAutoplay(): Boolean {
        val next = AutoplayEnabled.toggle()
        if (!next) {
            cancelAutoplayCountdown(rememberDismissal = true)
        } else if (ended && queue.isEmpty() && !live && AutoplayEngine.isForegroundExpandedPlayer) {
            autoplayCancelledForId = null
            maybeStartAutoplayCountdown()
        }
        val msg = if (next) "Autoplay is on" else "Autoplay is off"
        autoplayBannerJob?.cancel()
        autoplayStatusBanner = msg
        autoplayBannerJob = scope.launch {
            delay(1_800L)
            if (autoplayStatusBanner == msg) autoplayStatusBanner = null
        }
        actionMessage = msg
        return next
    }

    fun cancelAutoplayCountdown(rememberDismissal: Boolean = true) {
        autoplayCountdownJob?.cancel()
        autoplayCountdownJob = null
        autoplayCountdown = 0
        if (rememberDismissal) {
            autoplayCancelledForId = current?.id
        }
    }

    fun playAutoplayNow() {
        val id = current?.id ?: return
        val next = upNextVideo ?: nextAutoplayTarget(id) ?: return
        cancelAutoplayCountdown(rememberDismissal = false)
        AutoplayEngine.recordPlayed(id)
        AutoplayEngine.recordPlayed(next.id)
        sessionPlayedVideoIds = AutoplayEngine.sessionPlayedSnapshot
        openInternal(next, expand = false, preserveQueue = true)
    }

    fun maybeStartAutoplayCountdown() {
        val id = current?.id ?: return
        if (!AutoplayEnabled.on || QueueManager.hasNext() || queue.isNotEmpty() || live) return
        if (!AutoplayEngine.isForegroundExpandedPlayer) return
        if (autoplayCancelledForId == id || AutoplayEngine.wasStoppedBySleepTimer(id)) return
        if (autoplayCountdownJob?.isActive == true) return
        autoplayCountdownJob = scope.launch {
            var next = upNextVideo ?: nextAutoplayTarget(id)
            if (next == null) {
                next = withContext(Dispatchers.IO) { AutoplayEngine.resolveNextBlocking(id) }
            }
            if (next == null) {
                next = nextAutoplayTarget(id)
            }
            if (next == null || current?.id != id || !ended || !AutoplayEnabled.on || queue.isNotEmpty()) {
                autoplayCountdown = 0
                return@launch
            }
            upNextVideo = next
            StreamCache.prefetch(next.id)
            for (sec in 5 downTo 1) {
                if (!isActive || current?.id != id || !ended || !AutoplayEnabled.on ||
                    !AutoplayEngine.isForegroundExpandedPlayer || AutoplayEngine.wasStoppedBySleepTimer(id) ||
                    queue.isNotEmpty()
                ) {
                    autoplayCountdown = 0
                    return@launch
                }
                autoplayCountdown = sec
                delay(1_000L)
            }
            autoplayCountdown = 0
            playAutoplayNow()
        }
    }

    internal val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            syncFromPlayer()
            if (events.contains(Player.EVENT_TIMELINE_CHANGED) || events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) rebuildQueue()
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            if (mediaItem != null) onPlayerMovedTo(mediaItem)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) = takeVideoSize(videoSize)

        override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
            val vs = controller?.videoSize ?: return
            if (vs.width <= 0 || vs.height <= 0) return
            val w = (vs.width * vs.pixelWidthHeightRatio).roundToInt()
            describeFormat(w, vs.height)
        }

        override fun onRenderedFirstFrame() {
            // A frame of the video we just left can still land while the next one's details
            // load. Only the new video's own frame may bring the picture back.
            if (controller?.currentMediaItem?.mediaId != current?.id) return
            Log.i("YunoTime", "first frame +${android.os.SystemClock.elapsedRealtime() - openedAt}ms")
            firstFrameRendered = true
            videoStale = false
            blankUntilFrame = false
            coverWithPoster = false
            HeldFrame.clear()
            VideoTopSampler.releaseLive()
            suppressBufferingForVideoResume = false
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            ended = playbackState == Player.STATE_ENDED && controller?.isPlaying != true
            if (playbackState == Player.STATE_READY) {
                suppressBufferingForVideoResume = false
                if (error != null) { error = null; errorDetail = null }
                cancelAutoplayCountdown(rememberDismissal = false)
                val readyId = current?.id
                val player = controller
                if (readyId != null &&
                    player != null &&
                    !live &&
                    details?.live != true &&
                    explicitTimestampRequestedForId != readyId &&
                    cloudResumeAppliedForId != readyId
                ) {
                    val realDurMs = player.duration.takeIf { it > 0L && it != C.TIME_UNSET }
                        ?: details?.item?.durationSec?.takeIf { it > 0L }?.times(1000L)
                        ?: 0L
                    if (realDurMs > 10_000L) {
                        cloudResumeAppliedForId = readyId
                        val resolvedMs = CloudResumeStore.resolveAuthoritativeStartMs(readyId, realDurMs)
                        if (resolvedMs >= 5_000L &&
                            resolvedMs < (realDurMs * 0.95f).toLong() &&
                            player.currentPosition < 3_500L
                        ) {
                            player.seekTo(resolvedMs)
                        }
                    }
                }
            } else if (playbackState == Player.STATE_ENDED) {
                if (abLoopActive) {
                    val start = abLoopStartMs ?: 0L
                    controller?.seekTo(start)
                    controller?.play()
                } else {
                    maybeStartAutoplayCountdown()
                }
            }
        }

        override fun onPlayerError(e: PlaybackException) {
            val status = (e.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
            Log.w(TAG, "playback error ${e.errorCodeName}${status?.let { " (HTTP $it)" } ?: ""} for ${current?.id}", e)
            // A refused or expired stream URL: the service is fetching fresh links (StreamRecoverer).
            // A live refusal is reloaded at the edge; the message waits until that reload gives up.
            val onAir = live || details?.live == true || controller?.isCurrentMediaItemLive == true
            if ((StreamRecovery.recovering == current?.id) ||
                (e.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && onAir)
            ) return
            // Fell out of the live window (a pause, or the phone slept). Jump back to the edge.
            if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                val now = System.currentTimeMillis()
                val player = controller
                if (player != null && now - lastLiveEdgeMs > 15_000) {
                    lastLiveEdgeMs = now
                    player.seekToDefaultPosition()
                    player.prepare()
                    player.play()
                    return
                }
            }
            error = when (e.errorCode) {
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Lost the connection. Check your network and try again."
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "YouTube refused the stream. Try again."
                else -> "This video couldn't be played."
            }
            errorDetail = (e.errorCodeName + (status?.let { " (HTTP $it)" } ?: "")).take(120)
        }
    }

    private fun takeVideoSize(videoSize: VideoSize) {
        if (videoSize.width <= 0 || videoSize.height <= 0) return
        val w = (videoSize.width * videoSize.pixelWidthHeightRatio).roundToInt().coerceAtLeast(1)
        videoWidth = w
        videoHeight = videoSize.height
        videoAspect = w.toFloat() / videoSize.height.toFloat()
        aspectFromFrames = true
        // Auto switches resolution mid-play; the label follows the real frames.
        describeFormat(w, videoSize.height)
    }

    /** Fills the quality label and the "Playing …" line from the frames actually decoded. */
    private fun describeFormat(width: Int, height: Int) {
        val tier = qualityTier(width, height)
        if (decodedHeight != tier) {
            Log.i("YunoTime", "now ${tier}p (${width}×${height}) at +${android.os.SystemClock.elapsedRealtime() - openedAt}ms")
        }
        decodedHeight = tier
        val formats = controller?.currentTracks?.groups.orEmpty()
            .filter { it.type == androidx.media3.common.C.TRACK_TYPE_VIDEO }
            .flatMap { g -> (0 until g.length).map { g.getTrackFormat(it) } }
        val format = formats.firstOrNull { it.height == height }
        if (format == null) {
            playingFormat = "${tier}p"
            return
        }
        run {
            val codec = when {
                format.codecs?.startsWith("avc") == true -> "H.264"
                format.codecs?.startsWith("vp9") == true || format.codecs?.startsWith("vp09") == true -> "VP9"
                format.codecs?.startsWith("av01") == true -> "AV1"
                else -> format.codecs ?: format.sampleMimeType ?: "?"
            }
            val auto = if (formats.size > 1) "Auto" else null
            val labelTier = qualityTier(format.width, format.height)
            playingFormat = listOfNotNull(auto, "${labelTier}p", codec, format.id?.substringAfterLast(":")?.let { "itag $it" }).joinToString(" · ")
        }
    }
}

@Composable
fun rememberPlayerState(): PlayerState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = remember { PlayerState(scope, context.applicationContext) }
    DisposableEffect(context) {
        PlayerAudioEngine.onMusicJumpToIndex = { idx ->
            state.jumpToQueueIndex(idx)
            true
        }
        PlayerAudioEngine.onMusicSkipNext = {
            state.skipToNextSong()
            true
        }
        PlayerAudioEngine.onMusicSkipPrevious = { fromSwipe ->
            state.skipToPreviousSong(fromSwipeGesture = fromSwipe)
            true
        }
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            runCatching { future.get() }.getOrNull()?.let { controller ->
                state.controller = controller
                controller.addListener(state.listener)
                state.onConnected()
            }
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            PlayerAudioEngine.onMusicJumpToIndex = null
            PlayerAudioEngine.onMusicSkipNext = null
            PlayerAudioEngine.onMusicSkipPrevious = null
            state.controller?.removeListener(state.listener)
            MediaController.releaseFuture(future)
            state.controller = null
        }
    }
    // Position isn't evented; poll it only while something is actually playing.
    LaunchedEffect(state.isPlaying) {
        while (isActive && state.isPlaying) {
            state.syncFromPlayer()
            delay(250)
        }
    }
    LaunchedEffect(state.isPlaying, state.abLoopActive) {
        while (isActive && state.isPlaying && state.abLoopActive) {
            state.tickAbLoop()
            delay(80)
        }
    }
    return state
}

enum class PlaybackMode { VIDEO, MUSIC_AUDIO_ONLY }

enum class PlayerSheet { Quality, Speed, Chapters, Comments, Description, LiveChat, Queue, Captions, Transcript, Settings, AudioTrack, SleepTimer, Equalizer }

val PlayerSheet?.isPanel: Boolean get() = this == PlayerSheet.Comments || this == PlayerSheet.LiveChat || this == PlayerSheet.Transcript

private const val TAG = "Yuno"
/** The video track drops in the background only after this long; quick app switches keep video loaded. */
private const val BACKGROUND_VIDEO_OFF_DELAY_MS = 2_000L

private fun sanitizeErrorDetail(t: Throwable): String {
    val msg = t.message?.replace(Regex("https?://\\S+"), "[url]")?.replace(Regex("\\s+"), " ")?.trim().orEmpty()
    val name = t.javaClass.simpleName.ifBlank { "Error" }
    return (if (msg.isNotEmpty()) "$name: $msg" else name).take(120)
}
