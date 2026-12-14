package com.yuno.music

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
import androidx.compose.material.icons.rounded.LibraryMusic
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.Dp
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

private sealed interface MusicNavRoute {
    data class Collection(val item: MusicCollectionItem) : MusicNavRoute
    data class Artist(val item: MusicArtistItem) : MusicNavRoute
    data object Library : MusicNavRoute
}

/**
 * YouTube Music home, mood/genre browse, search, collection/mix, and artist screens inside Yuno's Music tab.
 */
@Composable
fun MusicHomeScreen(
    player: PlayerState,
    contentPadding: PaddingValues,
    isMusicMiniVisible: Boolean,
    onAccount: () -> Unit,
    onOpenAsVideo: (VideoItem) -> Unit,
    scrollToTop: Int = 0,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    var homePage by remember { mutableStateOf<MusicHomePage?>(null) }
    var baseChips by remember { mutableStateOf<List<MusicMoodChip>>(emptyList()) }
    var loadingHome by remember { mutableStateOf(true) }
    var homeError by remember { mutableStateOf<String?>(null) }
    var selectedChip by remember { mutableStateOf<MusicMoodChip?>(null) }

    var searchMode by remember { mutableStateOf(false) }
    var searchScope by remember { mutableStateOf(MusicSearchScope.YOUTUBE_MUSIC) }
    var searchQuery by remember { mutableStateOf("") }
    var searchFilter by remember { mutableStateOf(MusicSearchFilter.ALL) }
    var searchResult by remember { mutableStateOf<MusicSearchResult?>(null) }
    var loadingSearch by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }

    var navStack by remember { mutableStateOf<List<MusicNavRoute>>(emptyList()) }
    var menuTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var playlistPickerIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var playlistPickerLabel by remember { mutableStateOf<String?>(null) }
    var actionToast by remember { mutableStateOf<String?>(null) }
    val homeListState = rememberLazyListState()

    val extraMiniBottom = if (isMusicMiniVisible) 76.dp else 0.dp
    val listBottomPad = contentPadding.calculateBottomPadding() + extraMiniBottom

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
                if (chip == null && page.chips.isNotEmpty()) {
                    baseChips = page.chips
                }
                loadingHome = false
            }.onFailure { err ->
                homeError = err.message ?: "Couldn't load YouTube Music"
                loadingHome = false
            }
        }
    }

    fun runSearch(
        q: String = searchQuery,
        filter: MusicSearchFilter = searchFilter,
        scopeMode: MusicSearchScope = searchScope,
    ) {
        val clean = q.trim()
        if (scopeMode == MusicSearchScope.YOUTUBE_MUSIC && clean.isEmpty()) return
        scope.launch {
            loadingSearch = true
            searchError = null
            runCatching {
                if (scopeMode == MusicSearchScope.YOUR_LIBRARY) {
                    YouTubeMusicApi.searchLibrary(clean, filter)
                } else {
                    YouTubeMusicApi.searchMusic(clean, filter)
                }
            }
                .onSuccess { res ->
                    searchResult = res
                    loadingSearch = false
                }
                .onFailure { err ->
                    searchError = err.message ?: "Search failed"
                    loadingSearch = false
                }
        }
    }

    fun openCollection(item: MusicCollectionItem) {
        val top = navStack.lastOrNull() as? MusicNavRoute.Collection
        if (top != null && top.item.browseId != null && top.item.browseId == item.browseId) return
        searchMode = false
        navStack = navStack + MusicNavRoute.Collection(item)
    }

    fun openArtist(item: MusicArtistItem) {
        val top = navStack.lastOrNull() as? MusicNavRoute.Artist
        if (top != null && top.item.browseId == item.browseId) return
        searchMode = false
        navStack = navStack + MusicNavRoute.Artist(item)
    }

    fun openShelfItem(item: MusicShelfItem) {
        item.toArtistItem()?.let { openArtist(it); return }
        item.toCollectionItem()?.let { openCollection(it); return }
        item.toTrack()?.let { player.playMusicTrack(it) }
    }

    val currentNav = navStack.lastOrNull()

    LaunchedEffect(Unit) {
        if (homePage == null) loadHome(null)
    }
    val initialScrollSignal = remember { scrollToTop }
    LaunchedEffect(scrollToTop) {
        if (scrollToTop != initialScrollSignal) {
            when {
                navStack.isNotEmpty() -> navStack = emptyList()
                searchMode -> searchMode = false
                else -> homeListState.animateScrollToItem(0)
            }
        }
    }
    LaunchedEffect(MusicNavBridge.pendingCollection, MusicNavBridge.pendingArtist) {
        MusicNavBridge.pendingCollection?.let { item ->
            MusicNavBridge.pendingCollection = null
            openCollection(item)
        }
        MusicNavBridge.pendingArtist?.let { artist ->
            MusicNavBridge.pendingArtist = null
            openArtist(artist)
        }
    }

    BackHandler(enabled = currentNav != null || searchMode || selectedChip != null) {
        when {
            currentNav != null -> navStack = navStack.dropLast(1)
            searchMode -> searchMode = false
            selectedChip != null -> {
                selectedChip = null
                loadHome(null)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        when (currentNav) {
            is MusicNavRoute.Collection -> {
                MusicCollectionScreen(
                    request = currentNav.item,
                    player = player,
                    bottomPadding = listBottomPad,
                    onBack = { navStack = navStack.dropLast(1) },
                    onOpenCollection = ::openCollection,
                    onOpenArtist = ::openArtist,
                    onMenuTrack = { menuTrack = it },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            is MusicNavRoute.Artist -> {
                MusicArtistScreen(
                    artist = currentNav.item,
                    player = player,
                    bottomPadding = listBottomPad,
                    onBack = { navStack = navStack.dropLast(1) },
                    onOpenCollection = ::openCollection,
                    onOpenArtist = ::openArtist,
                    onMenuTrack = { menuTrack = it },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            MusicNavRoute.Library -> {
                MusicLibraryScreen(
                    player = player,
                    bottomPadding = listBottomPad,
                    onBack = { navStack = navStack.dropLast(1) },
                    onOpenCollection = ::openCollection,
                    onMenuTrack = { menuTrack = it },
                    modifier = Modifier.fillMaxSize(),
                )
            }
            null -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(c.background),
                ) {
                    MusicTopHeader(
                        searchMode = searchMode,
                        searchQuery = searchQuery,
                        onQueryChange = { q ->
                            searchQuery = q
                            if (searchScope == MusicSearchScope.YOUR_LIBRARY) {
                                runSearch(q, searchFilter, MusicSearchScope.YOUR_LIBRARY)
                            }
                        },
                        onSearchSubmit = { runSearch(searchQuery, searchFilter, searchScope) },
                        onBack = if (searchMode) { { searchMode = false } } else null,
                        onOpenLibrary = { navStack = navStack + MusicNavRoute.Library },
                        onOpenSearch = {
                            searchMode = true
                            if (searchScope == MusicSearchScope.YOUR_LIBRARY) {
                                runSearch(searchQuery, searchFilter, MusicSearchScope.YOUR_LIBRARY)
                            }
                        },
                        onAccount = onAccount,
                    )

                    if (searchMode) {
                        MusicSearchScreen(
                            scopeMode = searchScope,
                            filter = searchFilter,
                            query = searchQuery,
                            result = searchResult,
                            loading = loadingSearch,
                            error = searchError,
                            bottomPad = listBottomPad,
                            onSelectScope = { nextScope ->
                                searchScope = nextScope
                                searchError = null
                                if (nextScope == MusicSearchScope.YOUR_LIBRARY || searchQuery.isNotBlank()) {
                                    runSearch(searchQuery, searchFilter, nextScope)
                                } else {
                                    searchResult = null
                                }
                            },
                            onSelectFilter = { f ->
                                searchFilter = f
                                if (searchScope == MusicSearchScope.YOUR_LIBRARY || searchQuery.isNotBlank()) {
                                    runSearch(searchQuery, f, searchScope)
                                }
                            },
                            onPlayTrack = { player.playMusicTrack(it) },
                            onPlayNext = {
                                player.playNext(it.toVideoItem())
                                actionToast = "Playing next: ${it.title}"
                            },
                            onAddToQueue = {
                                player.addToQueue(it.toVideoItem())
                                actionToast = "Added to queue: ${it.title}"
                            },
                            onOpenItem = ::openShelfItem,
                            onMenuTrack = { menuTrack = it },
                            onAccount = onAccount,
                        )
                    } else {
                        MusicHomeFeedContent(
                            homePage = homePage,
                            baseChips = baseChips,
                            loading = loadingHome,
                            error = homeError,
                            selectedChip = selectedChip,
                            listState = homeListState,
                            bottomPad = listBottomPad,
                            onRetry = { loadHome(selectedChip) },
                            onSelectChip = { chip ->
                                val isSame = selectedChip?.title == chip.title &&
                                    selectedChip?.browseId == chip.browseId &&
                                    selectedChip?.params == chip.params
                                val next = if (isSame) null else chip
                                selectedChip = next
                                loadHome(next)
                            },
                            onPlayTrack = { track, _, _ ->
                                player.playMusicTrack(track, startRadio = true)
                            },
                            onOpenItem = ::openShelfItem,
                            onMenuTrack = { menuTrack = it },
                        )
                    }
                }
            }
        }

        if (actionToast != null) {
            LaunchedEffect(actionToast) {
                kotlinx.coroutines.delay(2200L)
                actionToast = null
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(start = 18.dp, end = 18.dp, bottom = listBottomPad + 16.dp)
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
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    val currentOpenAlbumId = (currentNav as? MusicNavRoute.Collection)
        ?.item
        ?.let { col ->
            val bid = col.browseId?.takeIf { it.isNotBlank() }
            if (bid != null && (bid.startsWith("MPRE") || col.type == MusicCollectionType.ALBUM)) bid else null
        }

    menuTrack?.let { track ->
        MusicTrackOptionsSheet(
            track = track,
            currentOpenAlbumId = currentOpenAlbumId,
            onDismiss = { menuTrack = null },
            onPlayNext = {
                player.playNext(track.toVideoItem())
                actionToast = "Playing next: ${track.title}"
                menuTrack = null
            },
            onAddToQueue = {
                player.addToQueue(track.toVideoItem())
                actionToast = "Added to queue: ${track.title}"
                menuTrack = null
            },
            onAddToPlaylist = {
                playlistPickerIds = listOf(track.videoId)
                playlistPickerLabel = track.title
                menuTrack = null
            },
            onGoToAlbum = {
                menuTrack = null
                launchOpenSongAlbum(
                    scope = scope,
                    track = track,
                    onStatusToast = { msg -> actionToast = msg },
                    onReady = ::openCollection,
                )
            },
            onGoToArtist = {
                menuTrack = null
                launchOpenSongArtist(
                    scope = scope,
                    track = track,
                    onStatusToast = { msg -> actionToast = msg },
                    onReady = ::openArtist,
                )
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

    if (playlistPickerIds.isNotEmpty()) {
        AddToPlaylistSheet(
            videoIds = playlistPickerIds,
            subtitleHint = playlistPickerLabel,
            onDismiss = {
                playlistPickerIds = emptyList()
                playlistPickerLabel = null
            },
            onMessage = { actionToast = it },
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
    onOpenLibrary: () -> Unit,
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
                    com.yuno.BrandMark(size = 21.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "GYTube Music",
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.onSurface,
                    )
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .background(c.surfaceContainerHigh)
                    .clickable(onClick = onOpenLibrary)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.LibraryMusic, "Music Library", tint = c.onSurface, modifier = Modifier.size(16.dp))
                    Text("Library", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.onSurface)
                }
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
    baseChips: List<MusicMoodChip>,
    loading: Boolean,
    error: String?,
    selectedChip: MusicMoodChip?,
    listState: LazyListState,
    bottomPad: Dp,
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
            val chips = baseChips.ifEmpty { homePage?.chips.orEmpty() }.ifEmpty { fallbackMoods }
            val shelves = homePage?.shelves.orEmpty()
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .alpha(if (loading) 0.65f else 1f),
                contentPadding = PaddingValues(top = 6.dp, bottom = bottomPad + 28.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                item(key = "music_mood_chips") {
                    Column(Modifier.fillMaxWidth()) {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(chips, key = { "${it.title}_${it.browseId}_${it.params}" }) { chip ->
                                val selected = selectedChip?.title == chip.title &&
                                    selectedChip.browseId == chip.browseId &&
                                    selectedChip.params == chip.params
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(if (selected) Color.White else c.surfaceContainerHigh)
                                        .clickable { onSelectChip(chip) }
                                        .padding(horizontal = 13.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = chip.title,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (selected) Color.Black else c.onSurface,
                                    )
                                }
                            }
                        }
                        if (loading) {
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                color = Color(0xFFFF0033),
                                trackColor = Color.Transparent,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(2.dp),
                            )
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
                            onMenuTrack = onMenuTrack,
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AlbumCarouselShelf(
    shelf: MusicShelf,
    onOpenItem: (MusicShelfItem) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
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
                val shelfTrack = if (!item.isArtist && item.toCollectionItem() == null) item.toTrack() else null
                Column(
                    modifier = Modifier
                        .width(150.dp)
                        .combinedClickable(
                            onClick = { onOpenItem(item) },
                            onLongClick = shelfTrack?.let { tr -> { onMenuTrack(tr) } },
                        ),
                ) {
                    Box(modifier = Modifier.size(150.dp)) {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(if (item.isArtist) CircleShape else RoundedCornerShape(12.dp))
                                .background(c.surfaceContainerHigh),
                        )
                        if (shelfTrack != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.52f))
                                    .clickable { onMenuTrack(shelfTrack) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Song options",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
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
