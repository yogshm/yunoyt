package com.yuno.music

import android.view.HapticFeedbackConstants
import com.yuno.tactilePress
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.NorthWest
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yuno.Account
import kotlin.math.roundToInt

/**
 * Upgraded Music Search screen supporting:
 * - Scope segmented pill (`YouTube Music` vs `Your Library`);
 * - Category filter chips (`All`, `Songs`, `Videos`, `Albums`, `Artists`, `Playlists`);
 * - Horizontal song swipe gestures: swipe right = Play Next, swipe left = Add to Queue;
 * - Long-press or `⋮` menu -> full track actions including `Add to playlist`.
 */
@Composable
fun MusicSearchScreen(
    scopeMode: MusicSearchScope,
    filter: MusicSearchFilter,
    query: String,
    isShowingSuggestions: Boolean,
    suggestionsResult: MusicSearchSuggestionsResult?,
    libraryLiveResult: MusicSearchResult?,
    recentQueries: List<String>,
    loadingSuggestions: Boolean,
    result: MusicSearchResult?,
    loading: Boolean,
    error: String?,
    bottomPad: Dp,
    onSelectScope: (MusicSearchScope) -> Unit,
    onSelectFilter: (MusicSearchFilter) -> Unit,
    onSubmitQuery: (String) -> Unit,
    onFillQuery: (String) -> Unit,
    onDeleteHistorySuggestion: (MusicQuerySuggestion) -> Unit,
    onScrollHideKeyboard: () -> Unit,
    onPlayTrack: (MusicTrack) -> Unit,
    onPlayNext: (MusicTrack) -> Unit,
    onAddToQueue: (MusicTrack) -> Unit,
    onOpenItem: (MusicShelfItem) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
    onAccount: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    var pendingDeleteHistory by remember { mutableStateOf<MusicQuerySuggestion?>(null) }

    pendingDeleteHistory?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteHistory = null },
            title = { Text("Remove from search history?") },
            text = { Text("\"${target.query}\" will be removed from your recent Music searches.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteHistorySuggestion(target)
                        pendingDeleteHistory = null
                    },
                ) {
                    Text("Remove", color = Color(0xFFFF2A55), fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteHistory = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Scope Segmented Toggle: YouTube Music | Your Library
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(c.surfaceContainerHigh)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            MusicSearchScope.entries.forEach { scopeOption ->
                val selected = scopeOption == scopeMode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Color(0xFFFF0033) else Color.Transparent)
                        .clickable { onSelectScope(scopeOption) }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = scopeOption.label,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (selected) Color.White else c.onSurfaceVariant,
                    )
                }
            }
        }

        // Category Filter Chips stay hidden while actively typing/browsing suggestions
        if (!isShowingSuggestions) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(
                    MusicSearchFilter.entries,
                    key = { it.name },
                    contentType = { "search_filter_chip" },
                ) { f ->
                    val selected = f == filter
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(if (selected) c.onSurface else c.surfaceContainerHigh)
                            .tactilePress(scaleDown = 0.96f, hapticOnPress = true) { onSelectFilter(f) }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = f.label,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) c.background else c.onSurface,
                        )
                    }
                }
            }
        }

        if (isShowingSuggestions) {
            MusicSearchSuggestionsContent(
                scopeMode = scopeMode,
                query = query,
                suggestionsResult = suggestionsResult,
                libraryLiveResult = libraryLiveResult,
                recentQueries = recentQueries,
                loadingSuggestions = loadingSuggestions,
                bottomPad = bottomPad,
                onSubmitQuery = onSubmitQuery,
                onFillQuery = onFillQuery,
                onRequestDeleteHistory = { pendingDeleteHistory = it },
                onScrollHideKeyboard = onScrollHideKeyboard,
                onPlayTrack = onPlayTrack,
                onPlayNext = onPlayNext,
                onAddToQueue = onAddToQueue,
                onOpenItem = onOpenItem,
                onMenuTrack = onMenuTrack,
                onAccount = onAccount,
            )
            return@Column
        }

        when {
            loading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color(0xFFFF0033))
                }
            }
            error != null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LibraryMusic,
                        contentDescription = null,
                        tint = Color(0xFFFF0033),
                        modifier = Modifier.size(44.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = error,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.onSurface,
                    )
                    if (error.contains("Sign in", ignoreCase = true)) {
                        Spacer(Modifier.height(14.dp))
                        Button(
                            onClick = onAccount,
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF0033)),
                        ) {
                            Text("Sign in", color = Color.White)
                        }
                    }
                }
            }
            result != null && result.items.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (scopeMode == MusicSearchScope.YOUR_LIBRARY) {
                            if (query.isBlank()) "Your YouTube Music library is empty." else "No library matches for \"$query\"."
                        } else {
                            "No results found for \"$query\"."
                        },
                        fontSize = 14.sp,
                        color = c.onSurfaceVariant,
                    )
                }
            }
            else -> {
                val items = result?.items.orEmpty()
                val tracksById = remember(result) { result?.tracks?.associateBy { it.videoId }.orEmpty() }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomPad + 28.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(
                        items,
                        key = { idx, it -> "${scopeMode.name}_${idx}_${it.id}" },
                        contentType = { _, it -> if (it.isArtist) "artist_result" else if (it.isAlbum || it.isPlaylist || it.collectionType != null) "collection_result" else "track_result" },
                    ) { _, item ->
                        val isCollectionOrArtist = item.isArtist || item.isAlbum || item.isPlaylist || item.collectionType != null
                        val track = if (!isCollectionOrArtist) {
                            item.videoId?.let { tracksById[it] ?: item.toTrack() }
                        } else null
                        if (track != null) {
                            SwipeableMusicSearchTrackRow(
                                track = track,
                                onClick = { onPlayTrack(track) },
                                onPlayNext = { onPlayNext(track) },
                                onAddToQueue = { onAddToQueue(track) },
                                onMenu = { onMenuTrack(track) },
                            )
                        } else if (item.browseId != null || item.playlistId != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onOpenItem(item) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AsyncImage(
                                    model = YouTubeMusicApi.upgradeArtworkUrl(item.thumbnailUrl, 320),
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(if (item.isArtist) CircleShape else RoundedCornerShape(8.dp))
                                        .background(c.surfaceContainerHigh),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (item.subtitle.isNotBlank()) {
                                        Text(
                                            text = item.subtitle,
                                            fontSize = 12.sp,
                                            color = c.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MusicSearchSuggestionsContent(
    scopeMode: MusicSearchScope,
    query: String,
    suggestionsResult: MusicSearchSuggestionsResult?,
    libraryLiveResult: MusicSearchResult?,
    recentQueries: List<String>,
    loadingSuggestions: Boolean,
    bottomPad: Dp,
    onSubmitQuery: (String) -> Unit,
    onFillQuery: (String) -> Unit,
    onRequestDeleteHistory: (MusicQuerySuggestion) -> Unit,
    onScrollHideKeyboard: () -> Unit,
    onPlayTrack: (MusicTrack) -> Unit,
    onPlayNext: (MusicTrack) -> Unit,
    onAddToQueue: (MusicTrack) -> Unit,
    onOpenItem: (MusicShelfItem) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
    onAccount: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val listState = rememberLazyListState()
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) onScrollHideKeyboard()
    }

    if (scopeMode == MusicSearchScope.YOUR_LIBRARY && !Account.signedIn) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.LibraryMusic,
                contentDescription = null,
                tint = Color(0xFFFF0033),
                modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Sign in to search your YouTube Music Library",
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.onSurface,
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onAccount,
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFFF0033)),
            ) {
                Text("Sign in", color = Color.White)
            }
        }
        return
    }

    val cleanQuery = query.trim()
    val mergedQueries = remember(scopeMode, cleanQuery, suggestionsResult, recentQueries) {
        when (scopeMode) {
            MusicSearchScope.YOUTUBE_MUSIC -> {
                val serverQueries = suggestionsResult?.queries.orEmpty()
                if (cleanQuery.isEmpty()) {
                    val seen = serverQueries.mapTo(HashSet()) { it.query.lowercase() }
                    val localHistory = recentQueries
                        .filter { seen.add(it.lowercase()) }
                        .map { q ->
                            MusicQuerySuggestion(
                                query = q,
                                runs = listOf(TextRun(q, bold = false)),
                                isHistory = true,
                                removeFeedbackToken = null,
                            )
                        }
                    serverQueries + localHistory
                } else {
                    serverQueries
                }
            }
            MusicSearchScope.YOUR_LIBRARY -> {
                if (cleanQuery.isEmpty()) {
                    recentQueries.map { q ->
                        MusicQuerySuggestion(
                            query = q,
                            runs = listOf(TextRun(q, bold = false)),
                            isHistory = true,
                            removeFeedbackToken = null,
                        )
                    }
                } else {
                    emptyList()
                }
            }
        }
    }

    val entities = remember(scopeMode, suggestionsResult, libraryLiveResult) {
        when (scopeMode) {
            MusicSearchScope.YOUTUBE_MUSIC -> suggestionsResult?.entities.orEmpty()
            MusicSearchScope.YOUR_LIBRARY -> libraryLiveResult?.items.orEmpty()
        }
    }

    if (mergedQueries.isEmpty() && entities.isEmpty()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .padding(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                loadingSuggestions -> CircularProgressIndicator(color = Color(0xFFFF0033))
                scopeMode == MusicSearchScope.YOUR_LIBRARY && cleanQuery.isNotEmpty() -> Text(
                    text = "No library matches for \"$cleanQuery\".",
                    fontSize = 14.sp,
                    color = c.onSurfaceVariant,
                )
                else -> Text(
                    text = if (scopeMode == MusicSearchScope.YOUR_LIBRARY) {
                        "Type to filter Liked Songs, Saved Albums & Playlists"
                    } else {
                        "Search for songs, artists, albums, or playlists"
                    },
                    fontSize = 14.sp,
                    color = c.onSurfaceVariant,
                )
            }
        }
        return
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
        contentPadding = PaddingValues(top = 4.dp, bottom = bottomPad + 28.dp),
    ) {
        itemsIndexed(
            items = mergedQueries,
            key = { idx, item -> "sq_${idx}_${item.isHistory}_${item.query}" },
            contentType = { _, _ -> "query_suggestion" },
        ) { _, suggestion ->
            SuggestionQueryRow(
                suggestion = suggestion,
                onSubmit = { onSubmitQuery(suggestion.query) },
                onFill = { onFillQuery(suggestion.query) },
                onLongPressHistory = if (suggestion.isHistory) {
                    { onRequestDeleteHistory(suggestion) }
                } else null,
            )
        }

        if (mergedQueries.isNotEmpty() && entities.isNotEmpty()) {
            item(key = "suggestions_divider", contentType = "divider") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                        .height(0.6.dp)
                        .background(c.outline.copy(alpha = 0.22f)),
                )
            }
        }

        if (entities.isNotEmpty()) {
            item(key = "entities_label", contentType = "section_header") {
                Text(
                    text = if (scopeMode == MusicSearchScope.YOUR_LIBRARY) "From Your Library" else "Top Matches",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onSurfaceVariant,
                    letterSpacing = 0.5.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
            }
        }

        itemsIndexed(
            items = entities,
            key = { idx, item -> "ent_${idx}_${item.id}" },
            contentType = { _, item -> if (item.isArtist) "artist_entity" else "media_entity" },
        ) { _, item ->
            val isCollectionOrArtist = item.isArtist || item.isAlbum || item.isPlaylist || item.collectionType != null
            val track = if (!isCollectionOrArtist) item.toTrack() else null
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                if (track != null) {
                    SwipeableMusicSearchTrackRow(
                        track = track,
                        thumbSize = 48.dp,
                        onClick = { onPlayTrack(track) },
                        onPlayNext = { onPlayNext(track) },
                        onAddToQueue = { onAddToQueue(track) },
                        onMenu = { onMenuTrack(track) },
                    )
                } else if (item.browseId != null || item.playlistId != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onOpenItem(item) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AsyncImage(
                            model = YouTubeMusicApi.upgradeArtworkUrl(item.thumbnailUrl, 320).ifBlank { item.thumbnailUrl },
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(if (item.isArtist) CircleShape else RoundedCornerShape(8.dp))
                                .background(c.surfaceContainerHigh),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (item.subtitle.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = item.subtitle,
                                    fontSize = 12.sp,
                                    color = c.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SuggestionQueryRow(
    suggestion: MusicQuerySuggestion,
    onSubmit: () -> Unit,
    onFill: () -> Unit,
    onLongPressHistory: (() -> Unit)?,
) {
    val c = MaterialTheme.colorScheme
    val styled = remember(suggestion.runs, c.onSurface) {
        buildAnnotatedString {
            suggestion.runs.forEach { run ->
                if (run.bold) {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = c.onSurface)) {
                        append(run.text)
                    }
                } else {
                    withStyle(SpanStyle(fontWeight = FontWeight.Normal, color = c.onSurface.copy(alpha = 0.78f))) {
                        append(run.text)
                    }
                }
            }
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onSubmit,
                onLongClick = onLongPressHistory,
            )
            .padding(start = 16.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = if (suggestion.isHistory) Icons.Rounded.History else Icons.Rounded.Search,
            contentDescription = null,
            tint = c.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = styled,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = onFill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.NorthWest,
                contentDescription = "Insert suggestion",
                tint = c.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SwipeableMusicSearchTrackRow(
    track: MusicTrack,
    thumbSize: Dp = 56.dp,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onMenu: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val view = LocalView.current
    val actionThresholdPx = with(density) { 80.dp.toPx() }
    val maxDragPx = with(density) { 120.dp.toPx() }
    var dragX by remember(track.videoId) { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp)),
    ) {
        if (dragX != 0f) {
            val isRight = dragX > 0f
            Row(
                modifier = Modifier
                    .matchParentSize()
                    .background(if (isRight) Color(0xFF1F3B5C) else Color(0xFF1B4332))
                    .padding(horizontal = 16.dp),
                horizontalArrangement = if (isRight) Arrangement.Start else Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isRight) {
                    Icon(Icons.AutoMirrored.Rounded.QueueMusic, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Play next", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                } else {
                    Text("Add to queue", color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(8.dp))
                    Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(dragX.roundToInt(), 0) }
                .background(c.background)
                .draggable(
                    state = rememberDraggableState { d ->
                        dragX = (dragX + d).coerceIn(-maxDragPx, maxDragPx)
                    },
                    orientation = Orientation.Horizontal,
                    onDragStopped = { v ->
                        when {
                            dragX > actionThresholdPx || v > 900f -> {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onPlayNext()
                            }
                            dragX < -actionThresholdPx || v < -900f -> {
                                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                onAddToQueue()
                            }
                        }
                        dragX = 0f
                    },
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        onMenu()
                    },
                )
                .padding(vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = YouTubeMusicApi.upgradeArtworkUrl(track.thumbnailUrl, 320),
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(thumbSize)
                    .clip(RoundedCornerShape(8.dp))
                    .background(c.surfaceContainerHigh),
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append(track.artist)
                        track.durationText?.let { append(" · ").append(it) }
                    },
                    fontSize = 12.sp,
                    color = c.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onMenu) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Track options",
                    tint = c.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}
