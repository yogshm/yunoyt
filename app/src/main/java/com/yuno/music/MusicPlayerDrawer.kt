package com.yuno.music

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CheckBoxOutlineBlank
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yuno.PlaybackMode
import com.yuno.PlayerState
import com.yuno.QueueItem
import com.yuno.QueueManager
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

enum class MusicDrawerTab(val title: String) {
    UP_NEXT("UP NEXT"),
    LYRICS("LYRICS"),
    RELATED("RELATED"),
}

/**
 * Full-height expandable 3-tab drawer (`UP NEXT` | `LYRICS` | `RELATED`) inside [MusicPlayerScreen]:
 * - Morphs top into a compact mini-header (`44.dp` art + title + artist + Play/Pause) that collapses on tap/swipe;
 * - `UP NEXT`: live `QueueManager` queue with Shuffle/Repeat/Radio controls, reorder arrows, swipe-to-remove, tap-to-jump;
 * - `LYRICS`: embeds [AppleLyricsView] cleanly (including long-press Share Card);
 * - `RELATED`: lazily fetches `YouTubeMusicApi.fetchRelatedTab` for similar songs, playlists/albums, and About Artist.
 */
@Composable
internal fun MusicPlayerExpandedDrawer(
    state: PlayerState,
    activeTab: MusicDrawerTab,
    onSelectTab: (MusicDrawerTab) -> Unit,
    onCollapseDrawer: () -> Unit,
    onCollapsePlayerAndNavigate: () -> Unit,
    artworkUrl: String?,
    dominantColor: Color,
    darkVibrantColor: Color,
    accentColor: Color,
    onOpenAddToPlaylist: (List<String>, String?) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
) {
    val item = state.current ?: return
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var headerDragY by remember { mutableFloatStateOf(0f) }
    var menuTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var actionToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(actionToast) {
        if (actionToast != null) {
            delay(2300L)
            actionToast = null
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to dominantColor.copy(alpha = 0.96f),
                    0.5f to darkVibrantColor.copy(alpha = 0.97f),
                    1f to Color(0xFA0C0C10),
                ),
            )
            .background(Color.Black.copy(alpha = 0.36f))
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        // Compact Morphing Mini-Header (tap or swipe down to collapse drawer)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .draggable(
                    state = rememberDraggableState { d -> headerDragY = (headerDragY + d).coerceAtLeast(0f) },
                    orientation = Orientation.Vertical,
                    onDragStopped = { v ->
                        if (headerDragY > with(density) { 48.dp.toPx() } || v > 700f) {
                            onCollapseDrawer()
                        }
                        headerDragY = 0f
                    },
                )
                .clickable { onCollapseDrawer() }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = YouTubeMusicApi.upgradeArtworkUrl(artworkUrl, 240).ifBlank { artworkUrl },
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.1f)),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title.ifBlank { "Loading..." },
                    color = Color.White,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.channel.ifBlank { "YouTube Music" },
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(
                onClick = {
                    view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    state.togglePlay()
                },
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp),
                )
            }
            IconButton(onClick = onCollapseDrawer) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Collapse",
                    tint = Color.White.copy(alpha = 0.85f),
                    modifier = Modifier.size(24.dp),
                )
            }
        }

        // 3-Tab Strip: UP NEXT | LYRICS | RELATED
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        ) {
            MusicDrawerTab.entries.forEach { tab ->
                val selected = tab == activeTab
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelectTab(tab) }
                        .padding(top = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = tab.title,
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.56f),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.75f)
                            .height(2.5.dp)
                            .background(
                                if (selected) Color.White else Color.Transparent,
                                RoundedCornerShape(2.dp),
                            ),
                    )
                }
            }
        }
        HorizontalDivider(thickness = 0.8.dp, color = Color.White.copy(alpha = 0.12f))

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when (activeTab) {
                MusicDrawerTab.UP_NEXT -> UpNextDrawerTab(
                    state = state,
                    onOpenAddToPlaylist = onOpenAddToPlaylist,
                    onMenuTrack = { menuTrack = it },
                )
                MusicDrawerTab.LYRICS -> AppleLyricsView(
                    videoId = item.id,
                    title = item.title,
                    artist = item.channel,
                    durationSec = item.durationSec,
                    positionMs = state.positionMs,
                    isPlaying = state.isPlaying,
                    accentColor = accentColor,
                    onSeek = { state.seekTo(it) },
                    artworkUrl = artworkUrl,
                    dominantColor = dominantColor,
                    darkVibrantColor = darkVibrantColor,
                    modifier = Modifier.fillMaxSize(),
                )
                MusicDrawerTab.RELATED -> RelatedDrawerTab(
                    videoId = item.id,
                    state = state,
                    onOpenCollection = { col ->
                        MusicNavBridge.pendingCollection = col
                        onCollapseDrawer()
                        onCollapsePlayerAndNavigate()
                    },
                    onOpenArtist = { artist ->
                        MusicNavBridge.pendingArtist = artist
                        onCollapseDrawer()
                        onCollapsePlayerAndNavigate()
                    },
                    onMenuTrack = { menuTrack = it },
                )
            }
        }
    }

        if (actionToast != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 22.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xEE18181D))
                    .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    text = actionToast.orEmpty(),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        menuTrack?.let { selectedTrack ->
            MusicTrackOptionsSheet(
                track = selectedTrack,
                containerColor = Color(0xFF1A1A22),
                contentColor = Color.White,
                onDismiss = { menuTrack = null },
                onPlayNext = {
                    state.playNext(selectedTrack.toVideoItem())
                    actionToast = "Playing next: ${selectedTrack.title}"
                    menuTrack = null
                },
                onAddToQueue = {
                    state.addToQueue(selectedTrack.toVideoItem())
                    actionToast = "Added to queue: ${selectedTrack.title}"
                    menuTrack = null
                },
                onAddToPlaylist = {
                    menuTrack = null
                    onOpenAddToPlaylist(listOf(selectedTrack.videoId), selectedTrack.title)
                },
                onGoToAlbum = {
                    menuTrack = null
                    launchOpenSongAlbum(
                        scope = scope,
                        track = selectedTrack,
                        onStatusToast = { msg -> actionToast = msg },
                        onReady = { col ->
                            MusicNavBridge.pendingCollection = col
                            onCollapseDrawer()
                            onCollapsePlayerAndNavigate()
                        },
                    )
                },
                onGoToArtist = {
                    menuTrack = null
                    launchOpenSongArtist(
                        scope = scope,
                        track = selectedTrack,
                        onStatusToast = { msg -> actionToast = msg },
                        onReady = { artist ->
                            MusicNavBridge.pendingArtist = artist
                            onCollapseDrawer()
                            onCollapsePlayerAndNavigate()
                        },
                    )
                },
                onStartRadio = {
                    state.playMusicTrack(selectedTrack, startRadio = true)
                    menuTrack = null
                },
                onOpenAsVideo = {
                    menuTrack = null
                    state.switchPlaybackMode(PlaybackMode.VIDEO)
                    state.open(selectedTrack.toVideoItem())
                    onCollapseDrawer()
                },
            )
        }
    }
}

private data class QueueUndoState(
    val removed: List<Pair<Int, QueueItem>>,
    val label: String,
    val token: Long = System.nanoTime(),
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UpNextDrawerTab(
    state: PlayerState,
    onOpenAddToPlaylist: (List<String>, String?) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
) {
    val items = state.queueItems
    val curIdx = state.queueIndex
    val density = LocalDensity.current
    val view = LocalView.current

    var multiSelectMode by remember { mutableStateOf(false) }
    val selectedUids = remember { mutableStateMapOf<Long, Boolean>() }
    var undoState by remember { mutableStateOf<QueueUndoState?>(null) }
    var infoPill by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(items) {
        val liveUids = items.map { it.uid }.toHashSet()
        val stale = selectedUids.keys.filter { it !in liveUids }
        stale.forEach { selectedUids.remove(it) }
        if (multiSelectMode && items.none { it != items.getOrNull(curIdx) }) {
            multiSelectMode = false
        }
    }

    LaunchedEffect(undoState?.token) {
        if (undoState != null) {
            kotlinx.coroutines.delay(4000L)
            undoState = null
        }
    }

    LaunchedEffect(infoPill) {
        if (infoPill != null) {
            kotlinx.coroutines.delay(2200L)
            infoPill = null
        }
    }

    BackHandler(enabled = multiSelectMode) {
        multiSelectMode = false
        selectedUids.clear()
    }

    val upcomingItems = remember(items, curIdx) {
        items.filterIndexed { idx, _ -> idx != curIdx }
    }
    val selectedList = remember(items, selectedUids.size, selectedUids.values.toList()) {
        items.mapIndexedNotNull { idx, entry ->
            if (idx != curIdx && selectedUids[entry.uid] == true) idx to entry else null
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            if (multiSelectMode) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White.copy(alpha = 0.08f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = "${selectedList.size} selected",
                        color = Color.White,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = if (selectedList.size == upcomingItems.size && upcomingItems.isNotEmpty()) "None" else "Select all",
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                if (selectedList.size == upcomingItems.size) {
                                    selectedUids.clear()
                                } else {
                                    upcomingItems.forEach { selectedUids[it.uid] = true }
                                }
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    )
                    IconButton(
                        onClick = {
                            if (selectedList.isNotEmpty()) {
                                val ids = selectedList.map { it.second.videoId }
                                val label = "${ids.size} songs"
                                onOpenAddToPlaylist(ids, label)
                                multiSelectMode = false
                                selectedUids.clear()
                            }
                        },
                        enabled = selectedList.isNotEmpty(),
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.PlaylistAdd,
                            contentDescription = "Add selected to playlist",
                            tint = if (selectedList.isNotEmpty()) Color.White else Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(
                        onClick = {
                            if (selectedList.isNotEmpty()) {
                                val removed = state.removeQueueIndices(selectedList.map { it.first }.toSet())
                                if (removed.isNotEmpty()) {
                                    undoState = QueueUndoState(
                                        removed = removed,
                                        label = "Removed ${removed.size} from queue",
                                    )
                                }
                                multiSelectMode = false
                                selectedUids.clear()
                            }
                        },
                        enabled = selectedList.isNotEmpty(),
                        modifier = Modifier.size(34.dp),
                    ) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove selected",
                            tint = if (selectedList.isNotEmpty()) Color(0xFFFF6B86) else Color.White.copy(alpha = 0.35f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Text(
                        text = "Done",
                        color = Color(0xFFFF6B86),
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                multiSelectMode = false
                                selectedUids.clear()
                            }
                            .padding(horizontal = 8.dp, vertical = 5.dp),
                    )
                }
            } else {
                // Control pills row: Shuffle | Repeat | Autoplay Radio | Clear
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DrawerActionChip(
                        icon = Icons.Rounded.Shuffle,
                        label = "Shuffle",
                        active = state.shuffleEnabled,
                        onClick = { state.toggleShuffle() },
                    )
                    DrawerActionChip(
                        icon = if (state.repeatMode == QueueManager.RepeatMode.ONE) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        label = when (state.repeatMode) {
                            QueueManager.RepeatMode.OFF -> "Repeat"
                            QueueManager.RepeatMode.ALL -> "All"
                            QueueManager.RepeatMode.ONE -> "One"
                        },
                        active = state.repeatMode != QueueManager.RepeatMode.OFF,
                        onClick = { state.cycleRepeatMode() },
                    )
                    DrawerActionChip(
                        icon = Icons.Rounded.Radio,
                        label = "Radio",
                        active = false,
                        onClick = { state.startRadioForCurrent() },
                    )
                    Spacer(Modifier.weight(1f))
                    if (items.size > 1) {
                        Text(
                            text = "Clear",
                            color = Color(0xFFFF6B86),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable { state.clearQueue() }
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                        )
                    }
                }
            }

            if (items.isEmpty()) {
                Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Queue is empty — tap Radio or add songs to play next.",
                        color = Color.White.copy(alpha = 0.65f),
                        fontSize = 13.5.sp,
                    )
                }
            } else {
                val actionThresholdPx = with(density) { 84.dp.toPx() }
                val maxDragPx = with(density) { 124.dp.toPx() }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 72.dp),
                ) {
                    itemsIndexed(
                        items,
                        key = { _, q -> q.uid },
                        contentType = { _, _ -> "queue_item" },
                    ) { idx, entry ->
                        val isCurrent = idx == curIdx
                        val isSelected = selectedUids[entry.uid] == true
                        var rowSwipeX by remember(entry.uid) { mutableFloatStateOf(0f) }

                        Box(
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (!isCurrent && !multiSelectMode && rowSwipeX != 0f) {
                                val swipingRight = rowSwipeX > 0f
                                Row(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .background(
                                            if (swipingRight) Color(0xFF1F3B5C).copy(alpha = 0.85f)
                                            else Color(0xFF6B1D2C).copy(alpha = 0.88f),
                                        )
                                        .padding(horizontal = 20.dp),
                                    horizontalArrangement = if (swipingRight) Arrangement.Start else Arrangement.End,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (swipingRight) {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.PlaylistPlay,
                                            contentDescription = "Play next",
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text("Play next", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                    } else {
                                        Text("Remove", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                                        Spacer(Modifier.width(8.dp))
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = "Remove",
                                            tint = Color.White,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .offset { IntOffset(if (multiSelectMode) 0 else rowSwipeX.roundToInt(), 0) }
                                    .then(
                                        if (!isCurrent && !multiSelectMode) {
                                            Modifier.draggable(
                                                state = rememberDraggableState { d ->
                                                    rowSwipeX = (rowSwipeX + d).coerceIn(-maxDragPx, maxDragPx)
                                                },
                                                orientation = Orientation.Horizontal,
                                                onDragStopped = { v ->
                                                    when {
                                                        rowSwipeX < -actionThresholdPx || v < -900f -> {
                                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                            state.removeQueueAt(idx)
                                                            undoState = QueueUndoState(
                                                                removed = listOf(idx to entry),
                                                                label = "Removed from queue",
                                                            )
                                                        }
                                                        rowSwipeX > actionThresholdPx || v > 900f -> {
                                                            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                                            if (state.moveQueueItemToNext(idx)) {
                                                                infoPill = "Moved to Play next"
                                                            }
                                                        }
                                                    }
                                                    rowSwipeX = 0f
                                                },
                                            )
                                        } else Modifier,
                                    )
                                    .combinedClickable(
                                        onClick = {
                                            if (multiSelectMode) {
                                                if (!isCurrent) {
                                                    selectedUids[entry.uid] = !isSelected
                                                }
                                            } else {
                                                state.jumpToQueueIndex(idx)
                                            }
                                        },
                                        onLongClick = {
                                            if (!isCurrent) {
                                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                                multiSelectMode = true
                                                selectedUids[entry.uid] = !isSelected
                                            }
                                        },
                                    )
                                    .background(
                                        when {
                                            isSelected -> Color.White.copy(alpha = 0.16f)
                                            isCurrent -> Color.White.copy(alpha = 0.14f)
                                            else -> Color.Transparent
                                        },
                                    )
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (multiSelectMode) {
                                    Icon(
                                        imageVector = if (isSelected) Icons.Rounded.CheckBox else Icons.Rounded.CheckBoxOutlineBlank,
                                        contentDescription = null,
                                        tint = if (isCurrent) Color.White.copy(alpha = 0.25f) else if (isSelected) Color(0xFFFF6B86) else Color.White.copy(alpha = 0.65f),
                                        modifier = Modifier
                                            .padding(end = 10.dp)
                                            .size(20.dp),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.08f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AsyncImage(
                                        model = YouTubeMusicApi.upgradeArtworkUrl(entry.thumbnailUrl, 240),
                                        contentDescription = entry.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                    if (isCurrent) {
                                        Box(
                                            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(Icons.Rounded.Equalizer, null, tint = Color.White, modifier = Modifier.size(18.dp))
                                        }
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = entry.title.ifBlank { entry.videoId },
                                        color = Color.White,
                                        fontSize = 14.sp,
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = buildString {
                                            append(entry.channelName)
                                            entry.durationText?.let { append(" · ").append(it) }
                                        },
                                        color = Color.White.copy(alpha = 0.65f),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (!multiSelectMode) {
                                    if (idx > 0 && idx != curIdx && idx - 1 != curIdx) {
                                        IconButton(
                                            onClick = { state.moveQueueItem(idx, idx - 1) },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(Icons.Rounded.KeyboardArrowUp, "Move up", tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    if (idx < items.lastIndex && idx != curIdx && idx + 1 != curIdx) {
                                        IconButton(
                                            onClick = { state.moveQueueItem(idx, idx + 1) },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(Icons.Rounded.KeyboardArrowDown, "Move down", tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(18.dp))
                                        }
                                    }
                                    if (!isCurrent) {
                                        IconButton(
                                            onClick = {
                                                state.removeQueueAt(idx)
                                                undoState = QueueUndoState(
                                                    removed = listOf(idx to entry),
                                                    label = "Removed from queue",
                                                )
                                            },
                                            modifier = Modifier.size(30.dp),
                                        ) {
                                            Icon(Icons.Rounded.Close, "Remove", tint = Color.White.copy(alpha = 0.65f), modifier = Modifier.size(16.dp))
                                        }
                                    }
                                    IconButton(
                                        onClick = { onMenuTrack(entry.toMusicTrack()) },
                                        modifier = Modifier.size(30.dp),
                                    ) {
                                        Icon(Icons.Rounded.MoreVert, "Song options", tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val currentUndo = undoState
        if (currentUndo != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xEE18181D))
                    .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = currentUndo.label,
                    color = Color.White,
                    fontSize = 13.sp,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    text = "UNDO",
                    color = Color(0xFFFF6B86),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val toRestore = currentUndo.removed.sortedBy { it.first }
                            toRestore.forEach { (origIdx, item) ->
                                state.insertQueueItemAt(origIdx, item)
                            }
                            undoState = null
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        } else if (infoPill != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xEE18181D))
                    .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    text = infoPill.orEmpty(),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

@Composable
private fun DrawerActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (active) Color.White else Color.White.copy(alpha = 0.14f))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, tint = if (active) Color.Black else Color.White, modifier = Modifier.size(15.dp))
        Text(label, color = if (active) Color.Black else Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RelatedDrawerTab(
    videoId: String,
    state: PlayerState,
    onOpenCollection: (MusicCollectionItem) -> Unit,
    onOpenArtist: (MusicArtistItem) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
) {
    var data by remember(videoId) { mutableStateOf<MusicRelatedData?>(null) }
    var loading by remember(videoId) { mutableStateOf(true) }

    LaunchedEffect(videoId) {
        loading = true
        data = runCatching { YouTubeMusicApi.fetchRelatedTab(videoId) }.getOrNull()
        loading = false
    }

    when {
        loading && data == null -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color.White)
            }
        }
        data == null || (data!!.songs.isEmpty() && data!!.collections.isEmpty() && data!!.aboutArtist == null) -> {
            Box(Modifier.fillMaxSize().padding(28.dp), contentAlignment = Alignment.Center) {
                Text("No related tracks available right now.", color = Color.White.copy(alpha = 0.65f), fontSize = 13.5.sp)
            }
        }
        else -> {
            val related = data!!
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 14.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (related.songs.isNotEmpty()) {
                    item(key = "rel_songs_hdr") {
                        Text(
                            text = "You might also like",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    }
                    itemsIndexed(related.songs.take(15), key = { idx, s -> "rel_s_${idx}_${s.videoId}" }) { idx, track ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { state.playMusicTrack(track, startRadio = true) }
                                .padding(horizontal = 16.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AsyncImage(
                                model = YouTubeMusicApi.upgradeArtworkUrl(track.thumbnailUrl, 240),
                                contentDescription = track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.08f)),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(track.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artist, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { onMenuTrack(track) }) {
                                Icon(Icons.Rounded.MoreVert, "Song options", tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }

                if (related.collections.isNotEmpty()) {
                    item(key = "rel_cols_hdr") {
                        Text(
                            text = "Recommended playlists & albums",
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                    item(key = "rel_cols_row") {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            itemsIndexed(related.collections, key = { idx, c -> "rel_c_${idx}_${c.id}" }) { _, shelfItem ->
                                Column(
                                    modifier = Modifier
                                        .width(136.dp)
                                        .clickable {
                                            shelfItem.toArtistItem()?.let(onOpenArtist)
                                                ?: shelfItem.toCollectionItem()?.let(onOpenCollection)
                                                ?: shelfItem.toTrack()?.let { state.playMusicTrack(it) }
                                        },
                                ) {
                                    AsyncImage(
                                        model = YouTubeMusicApi.upgradeArtworkUrl(shelfItem.thumbnailUrl, 480),
                                        contentDescription = shelfItem.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(136.dp)
                                            .clip(if (shelfItem.isArtist) CircleShape else RoundedCornerShape(10.dp))
                                            .background(Color.White.copy(alpha = 0.1f)),
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(shelfItem.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    if (shelfItem.subtitle.isNotBlank()) {
                                        Text(shelfItem.subtitle, color = Color.White.copy(alpha = 0.65f), fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }
                }

                related.aboutArtist?.let { about ->
                    item(key = "rel_about_artist") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.10f))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (!about.thumbnailUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = about.thumbnailUrl,
                                        contentDescription = about.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(40.dp).clip(CircleShape),
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text("About ${about.name}", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                            Text(
                                text = about.bio,
                                color = Color.White.copy(alpha = 0.82f),
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (!about.browseId.isNullOrBlank()) {
                                Button(
                                    onClick = {
                                        onOpenArtist(
                                            MusicArtistItem(
                                                browseId = about.browseId,
                                                name = about.name,
                                                thumbnailUrl = about.thumbnailUrl,
                                            ),
                                        )
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                                    shape = RoundedCornerShape(20.dp),
                                    modifier = Modifier.height(36.dp),
                                ) {
                                    Text("Open Artist", fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
