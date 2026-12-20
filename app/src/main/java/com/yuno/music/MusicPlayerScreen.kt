package com.yuno.music

import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yuno.Account
import com.yuno.LikeStatus
import com.yuno.MusicAudioSettings
import com.yuno.PlaybackMode
import com.yuno.PlayerSheet
import com.yuno.PlayerState
import com.yuno.QueueManager
import com.yuno.SleepTimer
import com.yuno.YouTube
import com.yuno.formatDuration
import com.yuno.rememberArtworkPalette
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToLong

private val PlayerGutter = 24.dp

/**
 * BitChord / Apple Music-inspired Now Playing canvas for GYTube Music Mode:
 * - Vibrant living mesh gradient (`tuned()` colors from artwork) OR blurred Full-Bleed cover backdrop;
 * - Bold `fillMaxWidth()` square album cover (`24.dp` gutter, `14.dp` radius, `Size.ORIGINAL`, `FilterQuality.High`)
 *   with BitChord's `1.0f -> 0.85f` play/pause spring scale and shadow depth physics;
 * - Continuous vertical drag-to-minimize from grab handle, `Song | Video` header bar, AND album art
 *   (axis-locked against horizontal swipe-to-skip and bottom `UP NEXT | LYRICS | RELATED` drawer);
 * - Borderless Apple Music tactile transport buttons, expanding capsule scrubber, and optional 1-line lyrics preview.
 */
@Composable
fun MusicPlayerScreen(
    state: PlayerState,
    onCollapse: () -> Unit,
    onSwitchToVideo: () -> Unit,
    modifier: Modifier = Modifier,
    backdropAlpha: () -> Float = { 1f },
    onSheetDragDelta: (Float) -> Unit = {},
    onSheetDragEnd: (Float) -> Unit = {},
) {
    val item = state.current ?: return
    val context = LocalContext.current
    val view = LocalView.current

    var ytimgFallbackStep by remember(item.id) { mutableIntStateOf(0) }
    val rawThumb = item.thumbnail
    val highResCover = remember(rawThumb, ytimgFallbackStep) {
        YouTubeMusicApi.upgradeArtworkUrl(
            url = rawThumb,
            targetSize = 1200,
            ytimgFallbackStep = ytimgFallbackStep,
        ).ifBlank { rawThumb.orEmpty() }
    }
    val artRequest = remember(highResCover, context) {
        ImageRequest.Builder(context)
            .data(highResCover)
            .size(coil.size.Size.ORIGINAL)
            .crossfade(220)
            .build()
    }

    val palette = rememberArtworkPalette(highResCover.ifBlank { rawThumb }, rawThumb)
    val cVibrant by animateColorAsState(palette.accent, tween(700), label = "musicVibrant")
    val cDarkVibrant by animateColorAsState(palette.wash, tween(700), label = "musicDarkVibrant")
    val cDominant by animateColorAsState(palette.background, tween(700), label = "musicDominant")

    var showLyrics by remember(item.id) { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var playlistPickerIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var playlistPickerLabel by remember { mutableStateOf<String?>(null) }
    var playlistToast by remember { mutableStateOf<String?>(null) }
    var scrubFraction by remember(item.id) { mutableFloatStateOf(-1f) }
    var likeBurst by remember { mutableStateOf(false) }
    var previewLines by remember(item.id) { mutableStateOf<List<LyricLine>>(emptyList()) }

    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    var isResumed by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> isResumed = true
                Lifecycle.Event.ON_PAUSE -> isResumed = false
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val ambientAnimated = MusicAudioSettings.animatedAmbientBackground
    var breathePhase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(state.isPlaying, isResumed, ambientAnimated) {
        if (!ambientAnimated || !state.isPlaying || !isResumed) return@LaunchedEffect
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { nowNs ->
                if (lastNs != 0L) {
                    val dtMs = ((nowNs - lastNs) / 1_000_000f).coerceIn(0f, 64f)
                    breathePhase = (breathePhase + dtMs / 14_000f) % 1f
                }
                lastNs = nowNs
            }
        }
    }

    var drawerTab by remember { mutableStateOf(MusicDrawerTab.UP_NEXT) }
    val drawerFraction = remember { Animatable(0f) }
    var containerHeightPx by remember { mutableFloatStateOf(1600f) }
    val drawerExpanded = drawerFraction.value > 0.02f
    BackHandler(enabled = drawerFraction.value > 0.1f) {
        scope.launch { drawerFraction.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 460f)) }
    }

    val needsLyrics = MusicAudioSettings.showLyricsPreview ||
        showLyrics ||
        (drawerExpanded && drawerTab == MusicDrawerTab.LYRICS)
    LaunchedEffect(item.id, needsLyrics) {
        val cached = LyricsRepository.cached(item.id)
        if (cached != null) {
            previewLines = cached.lines
        } else if (needsLyrics) {
            val loaded = LyricsRepository.getLyrics(
                videoId = item.id,
                title = item.title,
                artist = item.channel,
                durationSec = item.durationSec,
            )
            if (state.current?.id == item.id && loaded != null) {
                previewLines = loaded.lines
            }
        }
    }

    val likeScale by animateFloatAsState(
        targetValue = if (likeBurst) 1.32f else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = 500f),
        finishedListener = { likeBurst = false },
        label = "musicLikeScale",
    )

    // BitChord's signature play/pause artwork spring (`Spring.DampingRatioLowBouncy`, `Spring.StiffnessLow`).
    val coverScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1.0f else 0.85f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "musicCoverScale",
    )
    val coverShadowElevation by animateDpAsState(
        targetValue = if (state.isPlaying) 26.dp else 10.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "musicCoverShadow",
    )

    // Tactile play/pause glyph bounce dip on play/pause state flip.
    val playPulse = remember { Animatable(1f) }
    var lastPlayState by remember { mutableStateOf(state.isPlaying) }
    LaunchedEffect(state.isPlaying) {
        if (state.isPlaying != lastPlayState) {
            lastPlayState = state.isPlaying
            playPulse.animateTo(0.80f, spring(dampingRatio = 1f, stiffness = 2200f))
            playPulse.animateTo(1.0f, spring(dampingRatio = 0.56f, stiffness = 340f))
        }
    }

    val liked = state.accountState?.like == LikeStatus.Like ||
        (!Account.signedIn && MusicHistoryStore.isLocalLiked(item.id))
    val durationMs = state.durationMs.coerceAtLeast(1L)
    val liveFraction = (state.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    val displayedFraction = if (scrubFraction >= 0f) scrubFraction else liveFraction
    val effectivePosMs = if (scrubFraction >= 0f) {
        (scrubFraction * durationMs).roundToLong()
    } else {
        state.positionMs
    }

    val activePreviewText = remember(previewLines, state.positionMs) {
        if (previewLines.none { it.isSynced }) null
        else previewLines.lastOrNull { it.timeMs in 0L..state.positionMs + 150L }?.text
    }

    val qualityBadgeText = remember(state.audioCodecBadge, context) {
        val codec = state.audioCodecBadge ?: "HQ"
        val tier = when (MusicAudioSettings.activeTier(context)) {
            com.yuno.MusicQualityTier.HIGH -> "HIGH"
            com.yuno.MusicQualityTier.MEDIUM -> "MED"
            com.yuno.MusicQualityTier.DATA_SAVER -> "SAVER"
        }
        "$codec · $tier"
    }

    val latestSheetDragDelta by rememberUpdatedState(onSheetDragDelta)
    val latestSheetDragEnd by rememberUpdatedState(onSheetDragEnd)

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerHeightPx = it.height.toFloat().coerceAtLeast(1f) }
            .background(Color(0xFF0A0A0D)),
    ) {
        MusicPlayerBackdrop(
            artworkUrl = highResCover,
            fallbackThumbUrl = rawThumb,
            artworkStyle = MusicAudioSettings.artworkStyle,
            breathePhase = { breathePhase },
            backdropAlpha = backdropAlpha,
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            // ── Top Drag Handle + Header (`v  [ Song | Video ]  ...`) — vertical drag down minimizes ──
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .pointerInput(drawerExpanded) {
                        if (drawerExpanded) return@pointerInput
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val tracker = VelocityTracker()
                            tracker.addPointerInputChange(down)
                            val startDrag = awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                                if (over > 0f) {
                                    change.consume()
                                    tracker.addPointerInputChange(change)
                                    latestSheetDragDelta(over)
                                }
                            }
                            if (startDrag != null) {
                                verticalDrag(startDrag.id) { change ->
                                    tracker.addPointerInputChange(change)
                                    val dy = change.positionChange().y
                                    change.consume()
                                    latestSheetDragDelta(dy)
                                }
                                latestSheetDragEnd(tracker.calculateVelocity().y)
                            }
                        }
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.34f)),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    IconButton(onClick = onCollapse, modifier = Modifier.size(40.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Minimize",
                            tint = Color.White.copy(alpha = 0.90f),
                            modifier = Modifier.size(26.dp),
                        )
                    }

                    SongVideoSegmentedPill(
                        isSong = state.playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY,
                        onSelectSong = { state.switchPlaybackMode(PlaybackMode.MUSIC_AUDIO_ONLY) },
                        onSelectVideo = onSwitchToVideo,
                    )

                    Box {
                        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(40.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.MoreHoriz,
                                contentDescription = "Options",
                                tint = Color.White.copy(alpha = 0.90f),
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = menuOpen,
                            onDismissRequest = { menuOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Share") },
                                leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                onClick = {
                                    menuOpen = false
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "text/plain"
                                        putExtra(Intent.EXTRA_TEXT, YouTube.watchUrl(item.id))
                                    }
                                    context.startActivity(Intent.createChooser(send, item.title))
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Add to playlist") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) },
                                onClick = {
                                    menuOpen = false
                                    playlistPickerIds = listOf(item.id)
                                    playlistPickerLabel = item.title
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Go to album") },
                                leadingIcon = { Icon(Icons.Rounded.Album, null) },
                                onClick = {
                                    menuOpen = false
                                    val queueMatch = state.queueItems.getOrNull(state.queueIndex)
                                        ?.takeIf { it.videoId == item.id }
                                        ?: state.queueItems.firstOrNull { it.videoId == item.id }
                                    val musicTrack = item.toMusicTrack(queueMatch)
                                    launchOpenSongAlbum(
                                        scope = scope,
                                        track = musicTrack,
                                        onStatusToast = { msg -> playlistToast = msg },
                                        onReady = { col ->
                                            MusicNavBridge.pendingCollection = col
                                            onCollapse()
                                        },
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Go to artist") },
                                leadingIcon = { Icon(Icons.Rounded.Person, null) },
                                onClick = {
                                    menuOpen = false
                                    val queueMatch = state.queueItems.getOrNull(state.queueIndex)
                                        ?.takeIf { it.videoId == item.id }
                                        ?: state.queueItems.firstOrNull { it.videoId == item.id }
                                    val musicTrack = item.toMusicTrack(queueMatch)
                                    launchOpenSongArtist(
                                        scope = scope,
                                        track = musicTrack,
                                        onStatusToast = { msg -> playlistToast = msg },
                                        onReady = { artist ->
                                            MusicNavBridge.pendingArtist = artist
                                            onCollapse()
                                        },
                                    )
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Start Radio") },
                                leadingIcon = { Icon(Icons.Rounded.Radio, null) },
                                onClick = {
                                    menuOpen = false
                                    state.startRadioForCurrent()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Equalizer") },
                                leadingIcon = { Icon(Icons.Rounded.Equalizer, null) },
                                onClick = {
                                    menuOpen = false
                                    state.sheet = PlayerSheet.Equalizer
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(if (SleepTimer.active) "Sleep Timer (${SleepTimer.statusLabel()})" else "Sleep Timer") },
                                leadingIcon = { Icon(Icons.Rounded.Bedtime, null) },
                                onClick = {
                                    menuOpen = false
                                    state.sheet = PlayerSheet.SleepTimer
                                },
                            )
                            DropdownMenuItem(
                                text = {
                                    val cf = MusicAudioSettings.crossfadeSeconds
                                    Text(if (cf == 0) "Crossfade (Off · Gapless)" else "Crossfade (${cf}s)")
                                },
                                leadingIcon = { Icon(Icons.Rounded.Equalizer, null) },
                                onClick = {
                                    menuOpen = false
                                    val presets = MusicAudioSettings.CROSSFADE_PRESETS
                                    val curIdx = presets.indexOf(MusicAudioSettings.crossfadeSeconds)
                                    val next = presets.getOrElse((curIdx + 1) % presets.size) { 4 }
                                    MusicAudioSettings.setCrossfade(next)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text(if (MusicAudioSettings.skipSilence) "Skip silence (On)" else "Skip silence (Off)") },
                                leadingIcon = { Icon(Icons.Rounded.SkipNext, null) },
                                onClick = {
                                    menuOpen = false
                                    MusicAudioSettings.setSkipSilence(!MusicAudioSettings.skipSilence)
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Playback Speed (${state.speed}x)") },
                                leadingIcon = { Icon(Icons.Rounded.Speed, null) },
                                onClick = {
                                    menuOpen = false
                                    state.sheet = PlayerSheet.Speed
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Open Video Page") },
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) },
                                onClick = {
                                    menuOpen = false
                                    onSwitchToVideo()
                                },
                            )
                        }
                    }
                }
            }

            // ── Center Canvas: Bold BitChord Album Art Mode or Full Synced Lyrics Mode ──
            AnimatedContent(
                targetState = showLyrics,
                transitionSpec = { fadeIn(tween(240)) togetherWith fadeOut(tween(180)) },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                label = "musicCenterMode",
            ) { lyricsMode ->
                if (lyricsMode) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 22.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AsyncImage(
                                model = artRequest,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                filterQuality = FilterQuality.High,
                                onError = {
                                    if (ytimgFallbackStep < 2 && highResCover.contains("i.ytimg.com", ignoreCase = true)) {
                                        ytimgFallbackStep++
                                    }
                                },
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .clickable { showLyrics = false },
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.channel,
                                    fontSize = 13.sp,
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                if (!liked) likeBurst = true
                                state.setLike(LikeStatus.Like)
                            }) {
                                Icon(
                                    imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Like",
                                    tint = if (liked) Color(0xFFFF375F) else Color.White.copy(alpha = 0.85f),
                                    modifier = Modifier.graphicsLayer { scaleX = likeScale; scaleY = likeScale },
                                )
                            }
                        }
                        AppleLyricsView(
                            videoId = item.id,
                            title = item.title,
                            artist = item.channel,
                            durationSec = item.durationSec,
                            positionMs = state.positionMs,
                            isPlaying = state.isPlaying,
                            accentColor = cVibrant,
                            onSeek = { state.seekTo(it) },
                            artworkUrl = highResCover,
                            dominantColor = cDominant,
                            darkVibrantColor = cDarkVibrant,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = PlayerGutter),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        val artDragX = remember { Animatable(0f) }
                        LaunchedEffect(item.id) { artDragX.snapTo(0f) }
                        var artWidthPx by remember { mutableFloatStateOf(1f) }
                        val nextPeekItem = remember(state.queueItems, state.queueIndex, item.id) { QueueManager.peekNext() }
                        val prevPeekItem = remember(state.queueItems, state.queueIndex, state.hasPrevious, item.id) { QueueManager.peekPrevious() }
                        val dragPx = artDragX.value
                        val peekItem = when {
                            dragPx < -4f -> nextPeekItem
                            dragPx > 4f -> prevPeekItem
                            else -> null
                        }
                        val peekArtUrl = remember(peekItem?.thumbnailUrl) {
                            peekItem?.thumbnailUrl?.let { YouTubeMusicApi.upgradeArtworkUrl(it, 1200).ifBlank { it } }
                        }
                        val dragFrac = (abs(dragPx) / artWidthPx).coerceIn(0f, 1f)

                        // Flexible centered artwork box with BitChord's bold `24.dp` horizontal gutter.
                        BoxWithConstraints(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            val artSide = minOf(maxWidth, maxHeight).coerceAtLeast(160.dp)
                            Box(
                                modifier = Modifier
                                    .size(artSide)
                                    .onSizeChanged { artWidthPx = it.width.toFloat().coerceAtLeast(1f) }
                                    .pointerInput(item.id, drawerExpanded) {
                                        if (drawerExpanded) return@pointerInput
                                        val touchSlop = viewConfiguration.touchSlop
                                        awaitEachGesture {
                                            val down = awaitFirstDown(requireUnconsumed = false)
                                            var axis = 0 // 0=none, 1=horizontal(skip), 2=vertical(down->minimize)
                                            var totalX = 0f
                                            var totalY = 0f
                                            val tracker = VelocityTracker()
                                            tracker.addPointerInputChange(down)

                                            val finished = drag(down.id) { change ->
                                                tracker.addPointerInputChange(change)
                                                val d = change.positionChange()
                                                totalX += d.x
                                                totalY += d.y
                                                if (axis == 0) {
                                                    if (abs(totalX) > touchSlop || abs(totalY) > touchSlop) {
                                                        axis = when {
                                                            abs(totalX) >= abs(totalY) -> 1
                                                            totalY > 0f -> 2
                                                            else -> -1
                                                        }
                                                    }
                                                }
                                                when (axis) {
                                                    1 -> {
                                                        change.consume()
                                                        scope.launch {
                                                            artDragX.snapTo(totalX.coerceIn(-artWidthPx * 1.1f, artWidthPx * 1.1f))
                                                        }
                                                    }
                                                    2 -> {
                                                        change.consume()
                                                        latestSheetDragDelta(d.y)
                                                    }
                                                }
                                            }
                                            val vel = tracker.calculateVelocity()
                                            when (axis) {
                                                2 -> latestSheetDragEnd(vel.y)
                                                1 -> {
                                                    val threshold = artWidthPx * 0.28f
                                                    val cur = artDragX.value
                                                    when {
                                                        finished && (cur < -threshold || vel.x < -950f) -> {
                                                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                            scope.launch {
                                                                artDragX.animateTo(-artWidthPx * 1.12f, tween(130))
                                                                state.skipToNextSong()
                                                                artDragX.snapTo(0f)
                                                            }
                                                        }
                                                        finished && (cur > threshold || vel.x > 950f) -> {
                                                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                                            scope.launch {
                                                                artDragX.animateTo(artWidthPx * 1.12f, tween(130))
                                                                state.skipToPreviousSong(fromSwipeGesture = true)
                                                                artDragX.snapTo(0f)
                                                            }
                                                        }
                                                        else -> {
                                                            scope.launch {
                                                                artDragX.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 480f))
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (peekArtUrl != null && abs(dragPx) > 4f) {
                                    val peekScale = 0.88f + 0.12f * dragFrac
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                scaleX = peekScale
                                                scaleY = peekScale
                                                alpha = (dragFrac * 1.4f).coerceIn(0f, 1f)
                                            }
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(Color(0xFF1A1A1F)),
                                    ) {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context)
                                                .data(peekArtUrl)
                                                .size(coil.size.Size.ORIGINAL)
                                                .build(),
                                            contentDescription = peekItem?.title,
                                            contentScale = ContentScale.Crop,
                                            filterQuality = FilterQuality.High,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val s = coverScale * (1f - 0.06f * dragFrac)
                                            scaleX = s
                                            scaleY = s
                                            translationX = dragPx
                                            rotationZ = (dragPx / artWidthPx) * 4.5f
                                        }
                                        .shadow(
                                            elevation = coverShadowElevation,
                                            shape = RoundedCornerShape(14.dp),
                                            spotColor = Color.Black.copy(alpha = 0.58f),
                                            ambientColor = Color.Black.copy(alpha = 0.45f),
                                        )
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color(0xFF1A1A1F)),
                                ) {
                                    AsyncImage(
                                        model = artRequest,
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        filterQuality = FilterQuality.High,
                                        onError = {
                                            if (ytimgFallbackStep < 2 && highResCover.contains("i.ytimg.com", ignoreCase = true)) {
                                                ytimgFallbackStep++
                                            }
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        // Title (soft edge fade + calm marquee), Artist, & Like Button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                        .drawWithContent {
                                            drawContent()
                                            drawRect(
                                                brush = Brush.horizontalGradient(
                                                    0f to Color.White,
                                                    0.90f to Color.White,
                                                    1f to Color.Transparent,
                                                ),
                                                blendMode = BlendMode.DstIn,
                                            )
                                        },
                                ) {
                                    Text(
                                        text = item.title.ifBlank { "Loading..." },
                                        fontSize = 22.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .basicMarquee(
                                                iterations = Int.MAX_VALUE,
                                                initialDelayMillis = 2_500,
                                                spacing = MarqueeSpacing(48.dp),
                                            ),
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = item.channel.ifBlank { "YouTube Music" },
                                    fontSize = 15.5.sp,
                                    color = Color.White.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable {
                                            val queueMatch = state.queueItems.getOrNull(state.queueIndex)
                                                ?.takeIf { it.videoId == item.id }
                                                ?: state.queueItems.firstOrNull { it.videoId == item.id }
                                            val musicTrack = item.toMusicTrack(queueMatch)
                                            launchOpenSongArtist(
                                                scope = scope,
                                                track = musicTrack,
                                                onStatusToast = { msg -> playlistToast = msg },
                                                onReady = { artist ->
                                                    MusicNavBridge.pendingArtist = artist
                                                    onCollapse()
                                                },
                                            )
                                        }
                                        .padding(vertical = 2.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .pressScale(0.84f) {
                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        if (!liked) likeBurst = true
                                        state.setLike(LikeStatus.Like)
                                    }
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Like",
                                    tint = if (liked) Color(0xFFFF375F) else Color.White.copy(alpha = 0.90f),
                                    modifier = Modifier
                                        .size(19.dp)
                                        .graphicsLayer { scaleX = likeScale; scaleY = likeScale },
                                )
                            }
                        }

                        // Subtle BitChord 1-line live synced lyric preview above the scrubber (when enabled).
                        if (MusicAudioSettings.showLyricsPreview && !activePreviewText.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            AnimatedContent(
                                targetState = activePreviewText,
                                transitionSpec = {
                                    (fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 3 }) togetherWith
                                        (fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 3 })
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { showLyrics = true }
                                    .padding(vertical = 4.dp),
                                label = "liveLyricPreview",
                            ) { line ->
                                Text(
                                    text = line,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White.copy(alpha = 0.88f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }

            // ── Bottom Controls: Capsule Scrubber, Timestamps + Quality Badge, Borderless Transport, 4-Icon Row ──
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = PlayerGutter, vertical = 4.dp),
            ) {
                CapsuleAudioScrubber(
                    progress = displayedFraction,
                    onScrubStart = { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) },
                    onScrubChange = { scrubFraction = it },
                    onScrubFinish = { finalFrac ->
                        state.seekTo((finalFrac * durationMs).roundToLong())
                        scrubFraction = -1f
                    },
                )

                Spacer(Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatDuration(effectivePosMs),
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            fontFeatureSettings = "tnum",
                            color = Color.White.copy(alpha = 0.68f),
                        ),
                    )
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color.White.copy(alpha = 0.13f))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text(
                            text = qualityBadgeText,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp,
                            color = Color.White.copy(alpha = 0.82f),
                        )
                    }
                    val remMs = (durationMs - effectivePosMs).coerceAtLeast(0L)
                    val rightLabel = if (MusicAudioSettings.showTotalDuration) {
                        formatDuration(durationMs)
                    } else {
                        "-${formatDuration(remMs)}"
                    }
                    Text(
                        text = rightLabel,
                        style = TextStyle(
                            fontSize = 11.5.sp,
                            fontFeatureSettings = "tnum",
                            color = Color.White.copy(alpha = 0.68f),
                        ),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                MusicAudioSettings.toggleShowTotalDuration()
                            }
                            .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }

                Spacer(Modifier.height(14.dp))

                // BitChord / Apple Music Borderless Tactile Transport Controls
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .pressScale(0.84f) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                state.toggleShuffle()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = "Shuffle",
                                tint = if (state.shuffleEnabled) Color.White else Color.White.copy(alpha = 0.52f),
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.height(3.dp))
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(if (state.shuffleEnabled) Color.White else Color.Transparent),
                            )
                        }
                    }

                    TactileTransportButton(
                        size = 56.dp,
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            state.skipToPreviousSong(fromSwipeGesture = false)
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp),
                        )
                    }

                    TactileTransportButton(
                        size = 72.dp,
                        pulseScale = playPulse.value,
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                            state.togglePlay()
                        },
                    ) {
                        if (state.isBuffering || state.loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(30.dp),
                                color = Color.White,
                                strokeWidth = 2.8.dp,
                            )
                        } else {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Play",
                                tint = Color.White,
                                modifier = Modifier.size(54.dp),
                            )
                        }
                    }

                    TactileTransportButton(
                        size = 56.dp,
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            state.skipToNextSong()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp),
                        )
                    }

                    val repeatActive = state.repeatMode != QueueManager.RepeatMode.OFF
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .pressScale(0.84f) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                state.cycleRepeatMode()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = if (state.repeatMode == QueueManager.RepeatMode.ONE) {
                                    Icons.Rounded.RepeatOne
                                } else {
                                    Icons.Rounded.Repeat
                                },
                                contentDescription = "Repeat",
                                tint = if (repeatActive) Color.White else Color.White.copy(alpha = 0.52f),
                                modifier = Modifier.size(22.dp),
                            )
                            Spacer(Modifier.height(3.dp))
                            Box(
                                modifier = Modifier
                                    .size(4.dp)
                                    .clip(CircleShape)
                                    .background(if (repeatActive) Color.White else Color.Transparent),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))

                // De-cluttered 4-Icon Utility Row: Lyrics | Output Switcher | Queue | Equalizer
                val upcomingCount = (state.queueItems.size - (state.queueIndex + 1)).coerceAtLeast(0)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 2.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (showLyrics) Color.White.copy(alpha = 0.22f) else Color.Transparent)
                            .pressScale(0.86f) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                showLyrics = !showLyrics
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FormatQuote,
                            contentDescription = "Lyrics",
                            tint = if (showLyrics) Color.White else Color.White.copy(alpha = 0.78f),
                            modifier = Modifier.size(22.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .pressScale(0.86f) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                openAudioOutputSwitcher(context)
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Headphones,
                            contentDescription = "Audio output",
                            tint = Color.White.copy(alpha = 0.80f),
                            modifier = Modifier.size(21.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (upcomingCount > 0) Color.White.copy(alpha = 0.14f) else Color.Transparent)
                            .pressScale(0.86f) {
                                drawerTab = MusicDrawerTab.UP_NEXT
                                scope.launch { drawerFraction.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 460f)) }
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                contentDescription = "Queue",
                                tint = Color.White.copy(alpha = 0.86f),
                                modifier = Modifier.size(22.dp),
                            )
                            if (upcomingCount > 0) {
                                Spacer(Modifier.width(5.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.22f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        text = upcomingCount.toString(),
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (AudioEffectsManager.enabled) Color.White.copy(alpha = 0.20f) else Color.Transparent)
                            .pressScale(0.86f) { state.sheet = PlayerSheet.Equalizer }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = "Equalizer",
                            tint = if (AudioEffectsManager.enabled) Color.White else Color.White.copy(alpha = 0.78f),
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }

                // Bottom 3-Tab Handle: UP NEXT | LYRICS | RELATED
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .draggable(
                            state = rememberDraggableState { dy ->
                                val next = (drawerFraction.value - dy / containerHeightPx).coerceIn(0f, 1f)
                                scope.launch { drawerFraction.snapTo(next) }
                            },
                            orientation = Orientation.Vertical,
                            onDragStopped = { v ->
                                val expand = drawerFraction.value > 0.22f || v < -650f
                                scope.launch {
                                    drawerFraction.animateTo(
                                        if (expand) 1f else 0f,
                                        spring(dampingRatio = 0.85f, stiffness = 460f),
                                    )
                                }
                            },
                        )
                        .padding(top = 4.dp, bottom = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 36.dp, height = 3.5.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.30f)),
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth()) {
                        MusicDrawerTab.entries.forEach { tab ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable {
                                        drawerTab = tab
                                        scope.launch {
                                            drawerFraction.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 460f))
                                        }
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = tab.title,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.7.sp,
                                    color = Color.White.copy(alpha = 0.78f),
                                )
                            }
                        }
                    }
                }
            }
        }

        if (drawerExpanded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val f = drawerFraction.value.coerceIn(0f, 1f)
                        translationY = (1f - f) * containerHeightPx
                        alpha = (f * 1.4f).coerceIn(0f, 1f)
                    }
                    .clipToBounds(),
            ) {
                MusicPlayerExpandedDrawer(
                    state = state,
                    activeTab = drawerTab,
                    onSelectTab = { drawerTab = it },
                    onCollapseDrawer = {
                        scope.launch {
                            drawerFraction.animateTo(0f, spring(dampingRatio = 0.85f, stiffness = 460f))
                        }
                    },
                    onCollapsePlayerAndNavigate = onCollapse,
                    artworkUrl = highResCover,
                    dominantColor = cDominant,
                    darkVibrantColor = cDarkVibrant,
                    accentColor = cVibrant,
                    onOpenAddToPlaylist = { ids, label ->
                        playlistPickerIds = ids
                        playlistPickerLabel = label
                    },
                )
            }
        }

        if (playlistToast != null) {
            LaunchedEffect(playlistToast) {
                kotlinx.coroutines.delay(2400L)
                playlistToast = null
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 22.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xEE18181D))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    text = playlistToast.orEmpty(),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        if (playlistPickerIds.isNotEmpty()) {
            AddToPlaylistSheet(
                videoIds = playlistPickerIds,
                subtitleHint = playlistPickerLabel,
                onDismiss = {
                    playlistPickerIds = emptyList()
                    playlistPickerLabel = null
                },
                onMessage = { playlistToast = it },
            )
        }
    }
}

@Composable
private fun TactileTransportButton(
    size: androidx.compose.ui.unit.Dp,
    pulseScale: Float = 1f,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.82f else 1f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 480f),
        label = "transportPressScale",
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (pressed) 0.14f else 0f,
        animationSpec = tween(if (pressed) 55 else 150),
        label = "transportGlow",
    )

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = glowAlpha))
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            )
            .graphicsLayer {
                val combined = pressScale * pulseScale
                scaleX = combined
                scaleY = combined
            },
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
}

private fun openAudioOutputSwitcher(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        val outputIntent = Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG")
            .putExtra("package_name", context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(outputIntent) }.isSuccess) return
    }
    runCatching {
        context.startActivity(
            Intent(Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

@Composable
private fun CapsuleAudioScrubber(
    progress: Float,
    onScrubStart: () -> Unit,
    onScrubChange: (Float) -> Unit,
    onScrubFinish: (Float) -> Unit,
) {
    var widthPx by remember { mutableFloatStateOf(1f) }
    var dragging by remember { mutableStateOf(false) }
    var latestFrac by remember { mutableFloatStateOf(progress) }
    val barHeight by animateDpAsState(
        targetValue = if (dragging) 8.dp else 4.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "scrubberHeight",
    )
    val glowAlpha by animateFloatAsState(
        targetValue = if (dragging) 0.24f else 0f,
        animationSpec = tween(140),
        label = "scrubberGlow",
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                    onScrubStart()
                    onScrubFinish(frac)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        onScrubStart()
                        val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                        latestFrac = frac
                        onScrubChange(frac)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        val frac = (change.position.x / widthPx).coerceIn(0f, 1f)
                        latestFrac = frac
                        onScrubChange(frac)
                    },
                    onDragEnd = {
                        dragging = false
                        onScrubFinish(latestFrac)
                    },
                    onDragCancel = {
                        dragging = false
                        onScrubFinish(latestFrac)
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(barHeight),
        ) {
            val h = size.height
            val radius = CornerRadius(h / 2f, h / 2f)
            drawRoundRect(
                color = Color.White.copy(alpha = 0.26f),
                topLeft = Offset.Zero,
                size = size,
                cornerRadius = radius,
            )
            val fillWidth = (size.width * progress.coerceIn(0f, 1f))
            if (fillWidth > 0f) {
                if (glowAlpha > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = glowAlpha),
                        topLeft = Offset(-2f, -3f),
                        size = Size(fillWidth + 4f, h + 6f),
                        cornerRadius = CornerRadius(h, h),
                    )
                }
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.94f),
                    topLeft = Offset.Zero,
                    size = Size(fillWidth, h),
                    cornerRadius = radius,
                )
            }
        }
    }
}

@Composable
private fun SongVideoSegmentedPill(
    isSong: Boolean,
    onSelectSong: () -> Unit,
    onSelectVideo: () -> Unit,
) {
    val songBg by animateColorAsState(
        if (isSong) Color.White.copy(alpha = 0.24f) else Color.Transparent,
        tween(200),
        label = "pillSong",
    )
    val videoBg by animateColorAsState(
        if (!isSong) Color.White.copy(alpha = 0.24f) else Color.Transparent,
        tween(200),
        label = "pillVideo",
    )

    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .clip(RoundedCornerShape(14.dp))
                .background(songBg)
                .clickable(onClick = onSelectSong)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Song",
                fontSize = 13.sp,
                fontWeight = if (isSong) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isSong) Color.White else Color.White.copy(alpha = 0.70f),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .clip(RoundedCornerShape(14.dp))
                .background(videoBg)
                .clickable(onClick = onSelectVideo)
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "Video",
                fontSize = 13.sp,
                fontWeight = if (!isSong) FontWeight.SemiBold else FontWeight.Medium,
                color = if (!isSong) Color.White else Color.White.copy(alpha = 0.70f),
            )
        }
    }
}

private fun Modifier.pressScale(
    pressedScale: Float = 0.86f,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 500f),
        label = "pressScale",
    )
    this
        .graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
        .clickable(
            interactionSource = interaction,
            indication = null,
            onClick = onClick,
        )
}
