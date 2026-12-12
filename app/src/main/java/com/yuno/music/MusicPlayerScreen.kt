package com.yuno.music

import android.content.Intent
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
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
import kotlin.math.roundToLong

/**
 * Apple Music-inspired Now Playing canvas for Yuno Music Mode:
 * - Zero Haze / RenderEffect blur (pure Compose multi-stop gradient from ArtworkPalette for locked 120Hz);
 * - Centered 1:1 square artwork with play/pause spring scale (`1.0f` / `0.88f`);
 * - Instant `Song | Video` toggle preserving exact playback position;
 * - Synced Apple Music-style lyrics toggle + inline 1-line live lyric preview pill;
 * - Shuffle, Previous, Play/Pause, Next, Repeat (`Off` / `All` / `One`), EQ, Queue + badge, Share.
 */
@Composable
fun MusicPlayerScreen(
    state: PlayerState,
    onCollapse: () -> Unit,
    onSwitchToVideo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val item = state.current ?: return
    val context = LocalContext.current
    val view = LocalView.current

    val highResSquare = remember(item.thumbnail) {
        YouTubeMusicApi.squareArtworkUrl(item.thumbnail, 1080) ?: item.thumbnail
    }
    val palette = rememberArtworkPalette(highResSquare, item.thumbnail)
    val bgTop by animateColorAsState(palette.background, tween(700), label = "musicBgTop")
    val bgWash by animateColorAsState(palette.wash, tween(700), label = "musicBgWash")
    val bgBottom by animateColorAsState(palette.elevated, tween(700), label = "musicBgBottom")
    val accent by animateColorAsState(palette.accent, tween(500), label = "musicAccent")

    var showLyrics by remember(item.id) { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var scrubFraction by remember(item.id) { mutableFloatStateOf(-1f) }
    var likeBurst by remember { mutableStateOf(false) }
    var previewLines by remember(item.id) { mutableStateOf<List<LyricLine>>(emptyList()) }

    LaunchedEffect(item.id) {
        val cached = LyricsRepository.cached(item.id)
        if (cached != null) {
            previewLines = cached.lines
        } else {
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

    val coverScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1.0f else 0.88f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 360f),
        label = "musicCoverScale",
    )

    val liked = state.accountState?.like == LikeStatus.Like
    val durationMs = state.durationMs.coerceAtLeast(1L)
    val effectivePosMs = if (scrubFraction >= 0f) {
        (scrubFraction * durationMs).roundToLong()
    } else {
        state.positionMs
    }

    val activePreviewText = remember(previewLines, state.positionMs) {
        if (previewLines.none { it.isSynced }) null
        else previewLines.lastOrNull { it.timeMs in 0L..state.positionMs + 150L }?.text
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF0E0E10))
            .drawBehind {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to bgTop,
                        0.45f to bgWash,
                        1f to Color(0xFF0A0A0C),
                    ),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(bgBottom.copy(alpha = 0.45f), Color.Transparent),
                        center = Offset(size.width * 0.25f, size.height * 0.22f),
                        radius = size.width * 0.85f,
                    ),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.82f, size.height * 0.65f),
                        radius = size.width * 0.75f,
                    ),
                )
            }
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Top bar: Collapse chevron, Song | Video segmented toggle, Overflow Menu
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                IconButton(onClick = onCollapse) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Minimize",
                        tint = Color.White,
                        modifier = Modifier.size(30.dp),
                    )
                }

                SongVideoSegmentedPill(
                    isSong = state.playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY,
                    onSelectSong = { state.switchPlaybackMode(PlaybackMode.MUSIC_AUDIO_ONLY) },
                    onSelectVideo = onSwitchToVideo,
                )

                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Options",
                            tint = Color.White,
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                    ) {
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
                            leadingIcon = { Icon(Icons.Rounded.OpenInNew, null) },
                            onClick = {
                                menuOpen = false
                                onSwitchToVideo()
                            },
                        )
                    }
                }
            }

            // Middle content: either Square Cover View or Apple Music Synced Lyrics View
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
                        // Compact mini-header inside Lyrics mode
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AsyncImage(
                                model = highResSquare,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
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
                                    color = Color.White.copy(alpha = 0.70f),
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
                                    tint = if (liked) Color(0xFFFF2D55) else Color.White.copy(alpha = 0.85f),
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
                            accentColor = accent,
                            onSeek = { state.seekTo(it) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 26.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Spacer(Modifier.weight(0.4f))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(0.90f)
                                .aspectRatio(1f)
                                .graphicsLayer {
                                    scaleX = coverScale
                                    scaleY = coverScale
                                }
                                .shadow(24.dp, RoundedCornerShape(16.dp), ambientColor = Color.Black, spotColor = Color.Black)
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color(0xFF1A1A1D)),
                        ) {
                            AsyncImage(
                                model = highResSquare,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                        Spacer(Modifier.weight(0.55f))

                        // Song Title + Artist + Like Button
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title.ifBlank { "Loading..." },
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White,
                                    maxLines = 1,
                                    modifier = Modifier.basicMarquee(),
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = item.channel.ifBlank { "YouTube Music" },
                                    fontSize = 15.sp,
                                    color = Color.White.copy(alpha = 0.70f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            IconButton(
                                onClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                    if (!liked) likeBurst = true
                                    state.setLike(LikeStatus.Like)
                                },
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.12f)),
                            ) {
                                Icon(
                                    imageVector = if (liked) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Like",
                                    tint = if (liked) Color(0xFFFF2D55) else Color.White,
                                    modifier = Modifier
                                        .size(20.dp)
                                        .graphicsLayer { scaleX = likeScale; scaleY = likeScale },
                                )
                            }
                        }

                        if (!activePreviewText.isNullOrBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Color.White.copy(alpha = 0.10f))
                                    .clickable { showLyrics = true }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    text = activePreviewText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color.White.copy(alpha = 0.90f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }

            // Bottom Scrub Bar, Transport Row, and Utility Row
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                Slider(
                    value = if (scrubFraction >= 0f) scrubFraction else (state.positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { scrubFraction = it },
                    onValueChangeFinished = {
                        if (scrubFraction >= 0f) {
                            state.seekTo((scrubFraction * durationMs).roundToLong())
                            scrubFraction = -1f
                        }
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = Color.White.copy(alpha = 0.25f),
                    ),
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = formatDuration(effectivePosMs),
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.65f),
                    )
                    state.audioCodecBadge?.let { badge ->
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(Color.White.copy(alpha = 0.14f))
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = badge,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }
                    val remMs = (durationMs - effectivePosMs).coerceAtLeast(0L)
                    Text(
                        text = "-${formatDuration(remMs)}",
                        fontSize = 11.sp,
                        color = Color.White.copy(alpha = 0.65f),
                    )
                }

                Spacer(Modifier.height(10.dp))

                // Transport Row: Shuffle | Prev | Play/Pause | Next | Repeat
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        state.toggleShuffle()
                    }) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = "Shuffle",
                                tint = if (state.shuffleEnabled) accent else Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(24.dp),
                            )
                            if (state.shuffleEnabled) {
                                Spacer(Modifier.height(2.dp))
                                Box(Modifier.size(4.dp).clip(CircleShape).background(accent))
                            }
                        }
                    }

                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            state.playPrevious()
                        },
                        modifier = Modifier.size(50.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Previous",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(70.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                            ) {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                state.togglePlay()
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (state.isBuffering || state.loading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = Color.Black,
                                strokeWidth = 2.8.dp,
                            )
                        } else {
                            Icon(
                                imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pause" else "Play",
                                tint = Color.Black,
                                modifier = Modifier.size(38.dp),
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                            state.playNextUp()
                        },
                        modifier = Modifier.size(50.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Next",
                            tint = Color.White,
                            modifier = Modifier.size(36.dp),
                        )
                    }

                    IconButton(onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        state.cycleRepeatMode()
                    }) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = if (state.repeatMode == QueueManager.RepeatMode.ONE) {
                                    Icons.Rounded.RepeatOne
                                } else {
                                    Icons.Rounded.Repeat
                                },
                                contentDescription = "Repeat",
                                tint = if (state.repeatMode != QueueManager.RepeatMode.OFF) accent else Color.White.copy(alpha = 0.72f),
                                modifier = Modifier.size(24.dp),
                            )
                            if (state.repeatMode != QueueManager.RepeatMode.OFF) {
                                Spacer(Modifier.height(2.dp))
                                Box(Modifier.size(4.dp).clip(CircleShape).background(accent))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                // Bottom Utility Row: Lyrics | Equalizer | Queue (+ count) | Share
                val upcomingCount = (state.queueItems.size - (state.queueIndex + 1)).coerceAtLeast(0)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (showLyrics) Color.White.copy(alpha = 0.24f) else Color.Transparent)
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                                showLyrics = !showLyrics
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FormatQuote,
                            contentDescription = "Lyrics",
                            tint = if (showLyrics) Color.White else Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(22.dp),
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { state.sheet = PlayerSheet.Equalizer }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Equalizer,
                                contentDescription = "Equalizer",
                                tint = if (AudioEffectsManager.enabled) accent else Color.White.copy(alpha = 0.75f),
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { state.sheet = PlayerSheet.Queue }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.PlaylistPlay,
                                contentDescription = "Queue",
                                tint = Color.White.copy(alpha = 0.85f),
                                modifier = Modifier.size(24.dp),
                            )
                            if (upcomingCount > 0) {
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = upcomingCount.toString(),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.White.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .clickable {
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, YouTube.watchUrl(item.id))
                                }
                                context.startActivity(Intent.createChooser(send, item.title))
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share",
                            tint = Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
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
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(24.dp))
            .background(Color.Black.copy(alpha = 0.34f))
            .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(24.dp))
            .padding(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(if (isSong) Color.White.copy(alpha = 0.24f) else Color.Transparent)
                .clickable(onClick = onSelectSong)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Text(
                text = "Song",
                fontSize = 13.sp,
                fontWeight = if (isSong) FontWeight.Bold else FontWeight.Medium,
                color = if (isSong) Color.White else Color.White.copy(alpha = 0.68f),
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(20.dp))
                .background(if (!isSong) Color.White.copy(alpha = 0.24f) else Color.Transparent)
                .clickable(onClick = onSelectVideo)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        ) {
            Text(
                text = "Video",
                fontSize = 13.sp,
                fontWeight = if (!isSong) FontWeight.Bold else FontWeight.Medium,
                color = if (!isSong) Color.White else Color.White.copy(alpha = 0.68f),
            )
        }
    }
}
