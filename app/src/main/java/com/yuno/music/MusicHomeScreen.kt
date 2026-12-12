package com.yuno.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yuno.PlaybackMode
import com.yuno.PlayerState
import com.yuno.VideoItem
import kotlinx.coroutines.launch

private data class MusicDetailRequest(val browseId: String, val params: String? = null)

/**
 * YouTube Music home, mood/genre browse, search, and album/artist detail screen inside Yuno's Music tab.
 */
@Composable
fun MusicHomeScreen(
    player: PlayerState,
    contentPadding: PaddingValues,
    onAccount: () -> Unit,
    onOpenAsVideo: (VideoItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var homePage by remember { mutableStateOf<MusicHomePage?>(null) }
    var loadingHome by remember { mutableStateOf(true) }
    var homeError by remember { mutableStateOf<String?>(null) }
    var selectedChip by remember { mutableStateOf<MusicMoodChip?>(null) }

    var searchMode by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchFilter by remember { mutableStateOf(MusicSearchFilter.ALL) }
    var searchResult by remember { mutableStateOf<MusicSearchResult?>(null) }
    var loadingSearch by remember { mutableStateOf(false) }

    var detailStack by remember { mutableStateOf<List<MusicDetailRequest>>(emptyList()) }
    var detailPage by remember { mutableStateOf<MusicDetailPage?>(null) }
    var loadingDetail by remember { mutableStateOf(false) }

    var menuTrack by remember { mutableStateOf<MusicTrack?>(null) }

    fun loadHome(chip: MusicMoodChip? = selectedChip) {
        scope.launch {
            loadingHome = true
            homeError = null
            runCatching {
                YouTubeMusicApi.fetchHome(
                    browseId = chip?.browseId ?: "FEmusic_home",
                    params = chip?.params,
                )
            }.onSuccess { page ->
                homePage = page
                loadingHome = false
            }.onFailure { err ->
                homeError = err.message ?: "Couldn't load YouTube Music"
                loadingHome = false
            }
        }
    }

    fun runSearch(q: String = searchQuery, filter: MusicSearchFilter = searchFilter) {
        val clean = q.trim()
        if (clean.isEmpty()) return
        scope.launch {
            loadingSearch = true
            runCatching { YouTubeMusicApi.searchMusic(clean, filter) }
                .onSuccess { res ->
                    searchResult = res
                    loadingSearch = false
                }
                .onFailure {
                    loadingSearch = false
                }
        }
    }

    fun openDetail(browseId: String, params: String? = null) {
        detailStack = detailStack + MusicDetailRequest(browseId, params)
    }

    val currentDetailReq = detailStack.lastOrNull()
    LaunchedEffect(currentDetailReq) {
        if (currentDetailReq == null) {
            detailPage = null
            return@LaunchedEffect
        }
        loadingDetail = true
        runCatching { YouTubeMusicApi.browseDetail(currentDetailReq.browseId, currentDetailReq.params) }
            .onSuccess { detailPage = it; loadingDetail = false }
            .onFailure { loadingDetail = false }
    }

    LaunchedEffect(Unit) {
        if (homePage == null) loadHome(null)
    }

    BackHandler(enabled = currentDetailReq != null || searchMode || selectedChip != null) {
        when {
            currentDetailReq != null -> detailStack = detailStack.dropLast(1)
            searchMode -> searchMode = false
            selectedChip != null -> {
                selectedChip = null
                loadHome(null)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        // Music Top Bar (never overlapped)
        MusicTopHeader(
            searchMode = searchMode,
            searchQuery = searchQuery,
            onQueryChange = { searchQuery = it },
            onSearchSubmit = { runSearch(searchQuery, searchFilter) },
            onBack = when {
                currentDetailReq != null -> { { detailStack = detailStack.dropLast(1) } }
                searchMode -> { { searchMode = false } }
                else -> null
            },
            onOpenSearch = { searchMode = true },
            onAccount = onAccount,
        )

        when {
            currentDetailReq != null -> {
                MusicDetailContent(
                    page = detailPage,
                    loading = loadingDetail,
                    bottomPad = contentPadding.calculateBottomPadding(),
                    onPlayTrack = { track, allTracks, idx ->
                        if (allTracks.size > 1) player.playMusicQueue(allTracks, startIndex = idx)
                        else player.playMusicTrack(track)
                    },
                    onPlayAll = { tracks -> player.playMusicQueue(tracks, startIndex = 0, shuffle = false) },
                    onShuffleAll = { tracks -> player.playMusicQueue(tracks, startIndex = 0, shuffle = true) },
                    onStartRadio = { vid, pid ->
                        scope.launch {
                            val radio = YouTubeMusicApi.startRadio(vid ?: "", playlistId = pid)
                            if (radio.isNotEmpty()) player.playMusicQueue(radio, startIndex = 0)
                        }
                    },
                    onOpenDetail = ::openDetail,
                    onMenuTrack = { menuTrack = it },
                )
            }

            searchMode -> {
                MusicSearchContent(
                    filter = searchFilter,
                    result = searchResult,
                    loading = loadingSearch,
                    bottomPad = contentPadding.calculateBottomPadding(),
                    onSelectFilter = { f ->
                        searchFilter = f
                        if (searchQuery.isNotBlank()) runSearch(searchQuery, f)
                    },
                    onPlayTrack = { player.playMusicTrack(it) },
                    onOpenDetail = ::openDetail,
                    onMenuTrack = { menuTrack = it },
                )
            }

            else -> {
                MusicHomeFeedContent(
                    homePage = homePage,
                    loading = loadingHome,
                    error = homeError,
                    selectedChip = selectedChip,
                    bottomPad = contentPadding.calculateBottomPadding(),
                    onRetry = { loadHome(selectedChip) },
                    onSelectChip = { chip ->
                        val next = if (selectedChip == chip) null else chip
                        selectedChip = next
                        loadHome(next)
                    },
                    onPlayTrack = { track, shelfTracks, idx ->
                        if (shelfTracks.size > 1) player.playMusicQueue(shelfTracks, startIndex = idx)
                        else player.playMusicTrack(track)
                    },
                    onOpenItem = { item ->
                        when {
                            item.browseId != null -> openDetail(item.browseId, item.params)
                            item.playlistId != null -> openDetail("VL${item.playlistId}")
                            item.videoId != null -> item.toTrack()?.let { player.playMusicTrack(it) }
                        }
                    },
                    onMenuTrack = { menuTrack = it },
                )
            }
        }
    }

    menuTrack?.let { track ->
        MusicTrackOptionsSheet(
            track = track,
            onDismiss = { menuTrack = null },
            onPlayNext = {
                player.playNext(track.toVideoItem())
                menuTrack = null
            },
            onAddToQueue = {
                player.addToQueue(track.toVideoItem())
                menuTrack = null
            },
            onStartRadio = {
                player.playMusicTrack(track, startRadio = true)
                menuTrack = null
            },
            onOpenAsVideo = {
                menuTrack = null
                player.switchPlaybackMode(PlaybackMode.VIDEO)
                onOpenAsVideo(track.toVideoItem())
            },
        )
    }
}

@Composable
private fun MusicTopHeader(
    searchMode: Boolean,
    searchQuery: String,
    onQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onBack: (() -> Unit)?,
    onOpenSearch: () -> Unit,
    onAccount: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(c.background.copy(alpha = 0.94f))
            .statusBarsPadding()
            .height(54.dp)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = c.onSurface)
            }
        }
        if (searchMode) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(38.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(c.surfaceContainerHigh)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (searchQuery.isEmpty()) {
                    Text("Search songs, albums, artists", fontSize = 14.sp, color = c.onSurfaceVariant)
                }
                BasicTextField(
                    value = searchQuery,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = TextStyle(color = c.onSurface, fontSize = 14.sp),
                    cursorBrush = SolidColor(c.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (searchQuery.isNotEmpty()) {
                IconButton(onClick = { onQueryChange("") }) {
                    Icon(Icons.Rounded.Close, "Clear", tint = c.onSurfaceVariant)
                }
            } else {
                IconButton(onClick = onSearchSubmit) {
                    Icon(Icons.Rounded.Search, "Search", tint = c.onSurface)
                }
            }
        } else {
            if (onBack == null) {
                Row(
                    modifier = Modifier.weight(1f).padding(start = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFF0033)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Yuno Music",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.onSurface,
                    )
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
            IconButton(onClick = onOpenSearch) {
                Icon(Icons.Rounded.Search, "Search Music", tint = c.onSurface)
            }
            IconButton(onClick = onAccount) {
                Icon(Icons.Rounded.Person, "Profile & Settings", tint = c.onSurface)
            }
        }
    }
}

@Composable
private fun MusicHomeFeedContent(
    homePage: MusicHomePage?,
    loading: Boolean,
    error: String?,
    selectedChip: MusicMoodChip?,
    bottomPad: androidx.compose.ui.unit.Dp,
    onRetry: () -> Unit,
    onSelectChip: (MusicMoodChip) -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>, Int) -> Unit,
    onOpenItem: (MusicShelfItem) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val fallbackMoods = remember {
        listOf(
            MusicMoodChip("Energize", "FEmusic_moods_and_genres_category", "ggMPOg1uX1lMbVZmb3R5S0E9PQ=="),
            MusicMoodChip("Relax", "FEmusic_moods_and_genres_category", "ggMPOg1uX1k4a1J4bFJ6dkp0PQ=="),
            MusicMoodChip("Workout", "FEmusic_moods_and_genres_category", "ggMPOg1uX1lMbVZmb3R5S0E9PQ=="),
            MusicMoodChip("Focus", "FEmusic_moods_and_genres_category", "ggMPOg1uX0V6cFJ1V1p5b21vPQ=="),
        )
    }

    when {
        loading && homePage == null -> {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFFFF0033))
            }
        }
        error != null && homePage == null -> {
            Column(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(error, color = c.onSurfaceVariant, fontSize = 14.sp)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRetry) { Text("Retry") }
            }
        }
        else -> {
            val chips = homePage?.chips?.takeIf { it.isNotEmpty() } ?: fallbackMoods
            val shelves = homePage?.shelves.orEmpty()
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 6.dp, bottom = bottomPad + 96.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(key = "music_mood_chips") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(chips, key = { "${it.title}_${it.browseId}_${it.params}" }) { chip ->
                            val selected = selectedChip == chip
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) c.onSurface else c.surfaceContainerHigh)
                                    .clickable { onSelectChip(chip) }
                                    .padding(horizontal = 13.dp, vertical = 7.dp),
                            ) {
                                Text(
                                    text = chip.title,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) c.background else c.onSurface,
                                )
                            }
                        }
                    }
                }

                itemsIndexed(
                    items = shelves,
                    key = { idx, shelf -> "${idx}_${shelf.title}" },
                ) { _, shelf ->
                    if (shelf.isQuickPicks && shelf.tracks.isNotEmpty()) {
                        QuickPicksGridShelf(
                            shelf = shelf,
                            onPlayTrack = { t, idx -> onPlayTrack(t, shelf.tracks, idx) },
                            onMenuTrack = onMenuTrack,
                        )
                    } else if (shelf.items.isNotEmpty()) {
                        AlbumCarouselShelf(
                            shelf = shelf,
                            onOpenItem = onOpenItem,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickPicksGridShelf(
    shelf: MusicShelf,
    onPlayTrack: (MusicTrack, Int) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val columns = remember(shelf.tracks) {
        shelf.tracks.chunked(4).mapIndexed { colIdx, chunk -> colIdx to chunk }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            if (shelf.subtitle.isNotBlank()) {
                Text(shelf.subtitle.uppercase(), fontSize = 11.sp, color = c.onSurfaceVariant, letterSpacing = 0.6.sp)
            }
            Text(shelf.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.onSurface)
        }
        Spacer(Modifier.height(6.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(columns, key = { it.first }) { (colIdx, group) ->
                Column(
                    modifier = Modifier.width(292.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    group.forEachIndexed { rowIdx, track ->
                        val flatIdx = colIdx * 4 + rowIdx
                        MusicTrackRow(
                            track = track,
                            onClick = { onPlayTrack(track, flatIdx) },
                            onMenu = { onMenuTrack(track) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AlbumCarouselShelf(
    shelf: MusicShelf,
    onOpenItem: (MusicShelfItem) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            if (shelf.subtitle.isNotBlank()) {
                Text(shelf.subtitle.uppercase(), fontSize = 11.sp, color = c.onSurfaceVariant, letterSpacing = 0.6.sp)
            }
            Text(shelf.title, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = c.onSurface)
        }
        Spacer(Modifier.height(8.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(
                items = shelf.items,
                key = { idx, item -> "${idx}_${item.id}" },
            ) { _, item ->
                Column(
                    modifier = Modifier
                        .width(150.dp)
                        .clickable { onOpenItem(item) },
                ) {
                    AsyncImage(
                        model = item.thumbnailUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(150.dp)
                            .clip(if (item.isArtist) CircleShape else RoundedCornerShape(12.dp))
                            .background(c.surfaceContainerHigh),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = item.title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 18.sp,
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

@Composable
private fun MusicTrackRow(
    track: MusicTrack,
    onClick: () -> Unit,
    onMenu: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = track.thumbnailUrl,
            contentDescription = track.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(56.dp)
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

@Composable
private fun MusicSearchContent(
    filter: MusicSearchFilter,
    result: MusicSearchResult?,
    loading: Boolean,
    bottomPad: androidx.compose.ui.unit.Dp,
    onSelectFilter: (MusicSearchFilter) -> Unit,
    onPlayTrack: (MusicTrack) -> Unit,
    onOpenDetail: (String, String?) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxSize()) {
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(MusicSearchFilter.entries, key = { it.name }) { f ->
                val selected = f == filter
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (selected) c.onSurface else c.surfaceContainerHigh)
                        .clickable { onSelectFilter(f) }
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

        if (loading) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Color(0xFFFF0033))
            }
        } else {
            val items = result?.items.orEmpty()
            val tracksById = remember(result) { result?.tracks?.associateBy { it.videoId }.orEmpty() }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = bottomPad + 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(items, key = { idx, it -> "${idx}_${it.id}" }) { _, item ->
                    val track = item.videoId?.let { tracksById[it] ?: item.toTrack() }
                    if (track != null) {
                        MusicTrackRow(
                            track = track,
                            onClick = { onPlayTrack(track) },
                            onMenu = { onMenuTrack(track) },
                        )
                    } else if (item.browseId != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onOpenDetail(item.browseId, item.params) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AsyncImage(
                                model = item.thumbnailUrl,
                                contentDescription = item.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(if (item.isArtist) CircleShape else RoundedCornerShape(8.dp))
                                    .background(c.surfaceContainerHigh),
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (item.subtitle.isNotBlank()) {
                                    Text(item.subtitle, fontSize = 12.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicDetailContent(
    page: MusicDetailPage?,
    loading: Boolean,
    bottomPad: androidx.compose.ui.unit.Dp,
    onPlayTrack: (MusicTrack, List<MusicTrack>, Int) -> Unit,
    onPlayAll: (List<MusicTrack>) -> Unit,
    onShuffleAll: (List<MusicTrack>) -> Unit,
    onStartRadio: (String?, String?) -> Unit,
    onOpenDetail: (String, String?) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    if (loading && page == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color(0xFFFF0033))
        }
        return
    }
    val data = page ?: return
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 12.dp, bottom = bottomPad + 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "detail_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                AsyncImage(
                    model = data.thumbnailUrl,
                    contentDescription = data.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(196.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.surfaceContainerHigh),
                )
                Spacer(Modifier.height(14.dp))
                Text(
                    text = data.title,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.onSurface,
                )
                if (data.subtitle.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = data.subtitle,
                        fontSize = 13.sp,
                        color = c.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (data.tracks.isNotEmpty()) {
                        Button(
                            onClick = { onPlayAll(data.tracks) },
                            colors = ButtonDefaults.buttonColors(containerColor = c.onSurface, contentColor = c.background),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Play", fontWeight = FontWeight.SemiBold)
                        }
                        OutlinedButton(
                            onClick = { onShuffleAll(data.tracks) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Shuffle, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Shuffle", fontWeight = FontWeight.SemiBold)
                        }
                    } else if (data.radioPlaylistId != null || data.radioVideoId != null) {
                        Button(
                            onClick = { onStartRadio(data.radioVideoId, data.radioPlaylistId) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Radio, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Start Radio")
                        }
                    }
                }
            }
        }

        itemsIndexed(data.tracks, key = { idx, t -> "${idx}_${t.videoId}" }) { idx, track ->
            Box(Modifier.padding(horizontal = 16.dp)) {
                MusicTrackRow(
                    track = track,
                    onClick = { onPlayTrack(track, data.tracks, idx) },
                    onMenu = { onMenuTrack(track) },
                )
            }
        }

        itemsIndexed(data.shelves, key = { idx, s -> "sub_${idx}_${s.title}" }) { _, shelf ->
            if (shelf.items.isNotEmpty()) {
                AlbumCarouselShelf(
                    shelf = shelf,
                    onOpenItem = { item ->
                        if (item.browseId != null) onOpenDetail(item.browseId, item.params)
                        else item.toTrack()?.let { onPlayTrack(it, listOf(it), 0) }
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MusicTrackOptionsSheet(
    track: MusicTrack,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onStartRadio: () -> Unit,
    onOpenAsVideo: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = c.surfaceContainerHigh,
        contentColor = c.onSurface,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                AsyncImage(
                    model = track.thumbnailUrl,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(track.title, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(track.artist, fontSize = 12.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            TrackMenuActionRow(Icons.AutoMirrored.Rounded.QueueMusic, "Play next in queue", onPlayNext)
            TrackMenuActionRow(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to queue", onAddToQueue)
            TrackMenuActionRow(Icons.Rounded.Radio, "Start radio", onStartRadio)
            TrackMenuActionRow(Icons.Rounded.OndemandVideo, "Open as Video", onOpenAsVideo)
        }
    }
}

@Composable
private fun TrackMenuActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.onSurface, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = c.onSurface)
    }
}
