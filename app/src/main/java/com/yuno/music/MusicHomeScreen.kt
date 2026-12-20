package com.yuno.music

import androidx.activity.compose.BackHandler
import com.yuno.tactilePress
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.rememberPagerState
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
import androidx.compose.material.icons.rounded.Explore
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yuno.Account
import com.yuno.LocalChromeScrollState
import com.yuno.MusicAudioSettings
import com.yuno.PlaybackMode
import com.yuno.PlayerState
import com.yuno.VideoItem
import com.yuno.pressable
import com.yuno.rememberArtworkPalette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield

private sealed interface MusicNavRoute {
    data class Collection(val item: MusicCollectionItem) : MusicNavRoute
    data class Artist(val item: MusicArtistItem) : MusicNavRoute
    data object Library : MusicNavRoute
}

private val ExploreMoodChip = MusicMoodChip(
    title = "Explore",
    browseId = "FEmusic_explore",
    params = null,
)

/**
 * YouTube Music home, Explore discovery, mood/genre browse, search, collection/mix, and artist screens.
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
    val appContext = LocalContext.current.applicationContext

    var homePage by remember {
        mutableStateOf(com.yuno.engine.FeedDiskCache.loadMusicSnapshot(appContext))
    }
    var baseChips by remember { mutableStateOf(homePage?.chips.orEmpty()) }
    var loadingHome by remember { mutableStateOf(homePage == null) }
    var loadingMore by remember { mutableStateOf(false) }
    var homeError by remember { mutableStateOf<String?>(null) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }
    var selectedChip by remember { mutableStateOf<MusicMoodChip?>(null) }
    var subBrowseChip by remember { mutableStateOf<MusicMoodChip?>(null) }
    var feedTicket by remember { mutableIntStateOf(0) }

    var searchMode by remember { mutableStateOf(false) }
    var searchScope by remember { mutableStateOf(MusicSearchScope.YOUTUBE_MUSIC) }
    var searchQuery by remember { mutableStateOf("") }
    var searchFilter by remember { mutableStateOf(MusicSearchFilter.ALL) }
    var isShowingSuggestions by remember { mutableStateOf(true) }
    var suggestionsResult by remember { mutableStateOf<MusicSearchSuggestionsResult?>(null) }
    var libraryLiveResult by remember { mutableStateOf<MusicSearchResult?>(null) }
    var loadingSuggestions by remember { mutableStateOf(false) }
    var searchResult by remember { mutableStateOf<MusicSearchResult?>(null) }
    var loadingSearch by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var searchTicket by remember { mutableIntStateOf(0) }
    var fillRequestCounter by remember { mutableIntStateOf(0) }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current

    var navStack by remember { mutableStateOf<List<MusicNavRoute>>(emptyList()) }
    var menuTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var playlistPickerIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var playlistPickerLabel by remember { mutableStateOf<String?>(null) }
    var actionToast by remember { mutableStateOf<String?>(null) }
    val homeListState = rememberLazyListState()

    val extraMiniBottom = if (isMusicMiniVisible) 76.dp else 0.dp
    val listBottomPad = contentPadding.calculateBottomPadding() + extraMiniBottom

    fun shelfIdentityKey(shelf: MusicShelf): String =
        "${shelf.title.trim().lowercase()}|${shelf.browseId.orEmpty()}|${shelf.items.firstOrNull()?.id.orEmpty()}"

    fun loadHome(
        chip: MusicMoodChip? = subBrowseChip ?: selectedChip,
        recordBaseChips: Boolean = chip == null,
        scrollToTopAfterLoad: Boolean = true,
    ) {
        val ticket = ++feedTicket
        val hadPage = homePage != null
        scope.launch {
            loadingHome = !hadPage || scrollToTopAfterLoad
            loadingMore = false
            homeError = null
            loadMoreError = null
            runCatching {
                if (chip?.browseId == "FEmusic_explore" && chip.params == null) {
                    YouTubeMusicApi.fetchMusicExplore()
                } else {
                    YouTubeMusicApi.fetchMusicHome(
                        browseId = chip?.browseId ?: "FEmusic_home",
                        params = chip?.params,
                    )
                }
            }.onSuccess { page ->
                if (ticket != feedTicket) return@onSuccess
                homePage = page
                if (recordBaseChips && page.chips.isNotEmpty()) {
                    baseChips = page.chips
                }
                if (chip == null) {
                    com.yuno.engine.FeedDiskCache.saveMusicSnapshot(appContext, page)
                }
                loadingHome = false
                if (scrollToTopAfterLoad) {
                    homeListState.scrollToItem(0)
                }
            }.onFailure { err ->
                if (ticket != feedTicket) return@onFailure
                if (homePage == null) {
                    homeError = err.message ?: "Couldn't load YouTube Music"
                }
                loadingHome = false
            }
        }
    }

    fun loadMoreHome() {
        val current = homePage ?: return
        val token = current.continuationToken?.takeIf { it.isNotBlank() } ?: return
        if (loadingHome || loadingMore) return
        val ticket = feedTicket
        scope.launch {
            loadingMore = true
            loadMoreError = null
            runCatching {
                YouTubeMusicApi.fetchMusicHomeContinuation(token)
            }.onSuccess { nextPage ->
                if (ticket != feedTicket) return@onSuccess
                val seen = current.shelves.mapTo(HashSet()) { shelfIdentityKey(it) }
                val fresh = nextPage.shelves.filter { seen.add(shelfIdentityKey(it)) }
                val nextToken = nextPage.continuationToken?.takeIf { it.isNotBlank() && it != token }
                homePage = current.copy(
                    shelves = current.shelves + fresh,
                    continuation = nextToken,
                )
                loadingMore = false
            }.onFailure { err ->
                if (ticket != feedTicket) return@onFailure
                loadMoreError = err.message ?: "Couldn't load more shelves"
                loadingMore = false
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
        if (clean.isNotEmpty()) {
            MusicAudioSettings.addRecentQuery(clean)
        }
        searchQuery = clean
        isShowingSuggestions = false
        focusManager.clearFocus()
        keyboardController?.hide()
        val ticket = ++searchTicket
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
                    if (ticket != searchTicket) return@onSuccess
                    searchResult = res
                    loadingSearch = false
                }
                .onFailure { err ->
                    if (ticket != searchTicket) return@onFailure
                    searchError = err.message ?: "Search failed"
                    loadingSearch = false
                }
        }
    }

    fun deleteHistorySuggestion(suggestion: MusicQuerySuggestion) {
        MusicAudioSettings.removeRecentQuery(suggestion.query)
        suggestionsResult?.let { cur ->
            suggestionsResult = cur.copy(
                queries = cur.queries.filterNot { it.query.equals(suggestion.query, ignoreCase = true) },
            )
        }
        val token = suggestion.removeFeedbackToken
        if (!token.isNullOrBlank()) {
            scope.launch {
                YouTubeMusicApi.removeMusicSearchHistorySuggestion(token)
            }
        }
    }

    LaunchedEffect(searchMode, isShowingSuggestions, searchQuery, searchScope) {
        if (!searchMode || !isShowingSuggestions) return@LaunchedEffect
        val trimmed = searchQuery.trim()
        if (searchScope == MusicSearchScope.YOUTUBE_MUSIC) {
            if (trimmed.isNotEmpty()) {
                delay(180L)
            }
            loadingSuggestions = true
            runCatching { YouTubeMusicApi.fetchMusicSearchSuggestions(trimmed) }
                .onSuccess { res ->
                    suggestionsResult = res
                    loadingSuggestions = false
                }
                .onFailure {
                    loadingSuggestions = false
                }
        } else {
            if (!Account.signedIn) {
                libraryLiveResult = null
                loadingSuggestions = false
                return@LaunchedEffect
            }
            if (trimmed.isNotEmpty()) {
                delay(80L)
            }
            loadingSuggestions = true
            runCatching { YouTubeMusicApi.searchLibrary(trimmed, MusicSearchFilter.ALL) }
                .onSuccess { res ->
                    libraryLiveResult = res
                    loadingSuggestions = false
                }
                .onFailure {
                    loadingSuggestions = false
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
        val bid = item.browseId
        if (bid != null && bid.startsWith("FEmusic_")) {
            val nextSub = MusicMoodChip(item.title, bid, item.params)
            subBrowseChip = nextSub
            loadHome(nextSub, recordBaseChips = false)
            return
        }
        item.toCollectionItem()?.let { openCollection(it); return }
        item.toTrack()?.let { track ->
            if (track.isVideo) {
                player.playMusicTrack(track, startRadio = true)
            } else {
                player.playMusicTrack(track, startRadio = true)
            }
        }
    }

    fun openShelfMore(shelf: MusicShelf) {
        val bid = shelf.browseId
        if (bid != null && bid.startsWith("FEmusic_")) {
            val nextSub = MusicMoodChip(shelf.title, bid, shelf.params)
            subBrowseChip = nextSub
            loadHome(nextSub, recordBaseChips = false)
            return
        }
        if (bid != null) {
            openCollection(
                MusicCollectionItem(
                    id = bid,
                    title = shelf.title,
                    subtitle = shelf.subtitle,
                    thumbnailUrl = shelf.items.firstOrNull()?.thumbnailUrl,
                    browseId = bid,
                    params = shelf.params,
                    type = MusicCollectionType.PLAYLIST,
                ),
            )
            return
        }
        if (shelf.style == MusicShelfStyle.SPEED_DIAL) {
            navStack = navStack + MusicNavRoute.Library
        }
    }

    val currentNav = navStack.lastOrNull()
    val chromeScroll = LocalChromeScrollState.current
    val onMusicRoot = currentNav == null && !searchMode
    LaunchedEffect(onMusicRoot, selectedChip, subBrowseChip) {
        chromeScroll?.enabled = onMusicRoot
        chromeScroll?.resetExpanded()
    }
    chromeScroll?.BindListState(homeListState, active = onMusicRoot)

    LaunchedEffect(Unit) {
        loadHome(null, recordBaseChips = true, scrollToTopAfterLoad = homePage == null)
    }
    val initialScrollSignal = remember { scrollToTop }
    LaunchedEffect(scrollToTop) {
        if (scrollToTop != initialScrollSignal) {
            when {
                navStack.isNotEmpty() -> navStack = emptyList()
                searchMode -> searchMode = false
                subBrowseChip != null -> {
                    subBrowseChip = null
                    loadHome(selectedChip, recordBaseChips = selectedChip == null)
                }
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

    BackHandler(enabled = currentNav != null || searchMode || subBrowseChip != null || selectedChip != null) {
        when {
            currentNav != null -> navStack = navStack.dropLast(1)
            searchMode -> searchMode = false
            subBrowseChip != null -> {
                subBrowseChip = null
                loadHome(selectedChip, recordBaseChips = selectedChip == null)
            }
            selectedChip != null -> {
                selectedChip = null
                loadHome(null, recordBaseChips = true)
            }
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        androidx.compose.animation.AnimatedContent(
            targetState = currentNav,
            transitionSpec = {
                val goingBack = initialState != null && targetState == null
                com.yuno.UiMotion.routeTransitionSpec(forward = !goingBack)
            },
            contentKey = { it?.let { r -> "${r::class.simpleName}_${r.hashCode()}" } ?: "music_root" },
            label = "musicNav",
            modifier = Modifier.fillMaxSize(),
        ) { navRoute ->
        when (navRoute) {
            is MusicNavRoute.Collection -> {
                MusicCollectionScreen(
                    request = navRoute.item,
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
                    artist = navRoute.item,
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
                if (searchMode) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(c.background),
                    ) {
                        MusicTopHeader(
                            searchMode = true,
                            searchQuery = searchQuery,
                            fillRequestCounter = fillRequestCounter,
                            onQueryChange = { q ->
                                searchQuery = q
                                isShowingSuggestions = true
                            },
                            onFocusSearchField = { isShowingSuggestions = true },
                            onSearchSubmit = { runSearch(searchQuery, searchFilter, searchScope) },
                            onBack = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                searchMode = false
                            },
                            onOpenLibrary = { navStack = navStack + MusicNavRoute.Library },
                            onOpenSearch = {},
                            onAccount = onAccount,
                        )
                        MusicSearchScreen(
                            scopeMode = searchScope,
                            filter = searchFilter,
                            query = searchQuery,
                            isShowingSuggestions = isShowingSuggestions,
                            suggestionsResult = suggestionsResult,
                            libraryLiveResult = libraryLiveResult,
                            recentQueries = MusicAudioSettings.recentQueries,
                            loadingSuggestions = loadingSuggestions,
                            result = searchResult,
                            loading = loadingSearch,
                            error = searchError,
                            bottomPad = listBottomPad,
                            onSelectScope = { nextScope ->
                                searchScope = nextScope
                                searchError = null
                                if (!isShowingSuggestions) {
                                    if (nextScope == MusicSearchScope.YOUR_LIBRARY || searchQuery.isNotBlank()) {
                                        runSearch(searchQuery, searchFilter, nextScope)
                                    } else {
                                        searchResult = null
                                        isShowingSuggestions = true
                                    }
                                }
                            },
                            onSelectFilter = { f ->
                                searchFilter = f
                                if (searchScope == MusicSearchScope.YOUR_LIBRARY || searchQuery.isNotBlank()) {
                                    runSearch(searchQuery, f, searchScope)
                                }
                            },
                            onSubmitQuery = { q ->
                                runSearch(q, searchFilter, searchScope)
                            },
                            onFillQuery = { q ->
                                searchQuery = q
                                isShowingSuggestions = true
                                fillRequestCounter++
                            },
                            onDeleteHistorySuggestion = ::deleteHistorySuggestion,
                            onScrollHideKeyboard = {
                                focusManager.clearFocus()
                                keyboardController?.hide()
                            },
                            onPlayTrack = { track ->
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                if (searchQuery.isNotBlank()) MusicAudioSettings.addRecentQuery(searchQuery)
                                player.playMusicTrack(track)
                            },
                            onPlayNext = {
                                player.playNext(it.toVideoItem())
                                actionToast = "Playing next: ${it.title}"
                            },
                            onAddToQueue = {
                                player.addToQueue(it.toVideoItem())
                                actionToast = "Added to queue: ${it.title}"
                            },
                            onOpenItem = { item ->
                                focusManager.clearFocus()
                                keyboardController?.hide()
                                if (searchQuery.isNotBlank()) MusicAudioSettings.addRecentQuery(searchQuery)
                                openShelfItem(item)
                            },
                            onMenuTrack = { menuTrack = it },
                            onAccount = onAccount,
                        )
                    }
                } else {
                    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                    val headerTopPad = statusTop + 54.dp + 44.dp + 8.dp
                    val interactive = chromeScroll?.isCollapsedForInput != true
                    val rawMoodChips = baseChips.ifEmpty { homePage?.chips.orEmpty() }.ifEmpty { MusicFallbackMoods }
                    val chips = remember(rawMoodChips) {
                        listOf(ExploreMoodChip) + rawMoodChips.filterNot {
                            it.browseId == ExploreMoodChip.browseId && it.params == null
                        }
                    }
                    val firstArt = homePage?.shelves?.firstOrNull()?.items?.firstOrNull()?.thumbnailUrl
                    val ambientPalette = rememberArtworkPalette(firstArt, firstArt)
                    val targetGlow = when {
                        subBrowseChip != null -> Color(0xFF311B47)
                        selectedChip?.browseId == ExploreMoodChip.browseId -> Color(0xFF3B1328)
                        selectedChip != null -> Color(0xFF1F2B44)
                        else -> ambientPalette.wash
                    }
                    val animatedGlow by animateColorAsState(
                        targetValue = targetGlow,
                        animationSpec = tween(650),
                        label = "musicAmbientGlow",
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(c.background),
                    ) {
                        // Subtle atmospheric top radial gradient fading cleanly into AMOLED black
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .height(260.dp)
                                .graphicsLayer {
                                    val idx = homeListState.firstVisibleItemIndex
                                    val offset = homeListState.firstVisibleItemScrollOffset
                                    alpha = if (idx > 0) 0f else (1f - offset / 420f).coerceIn(0f, 1f)
                                }
                                .drawBehind {
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0f to animatedGlow.copy(alpha = 0.24f),
                                            0.55f to animatedGlow.copy(alpha = 0.08f),
                                            1f to Color.Transparent,
                                        ),
                                    )
                                },
                        )

                        MusicHomeFeedContent(
                            homePage = homePage,
                            loading = loadingHome,
                            loadingMore = loadingMore,
                            error = homeError,
                            loadMoreError = loadMoreError,
                            listState = homeListState,
                            topPad = headerTopPad,
                            bottomPad = listBottomPad,
                            scrollModifier = if (chromeScroll != null) {
                                Modifier.nestedScroll(chromeScroll.nestedScrollConnection)
                            } else {
                                Modifier
                            },
                            onRetry = { loadHome(subBrowseChip ?: selectedChip, recordBaseChips = subBrowseChip == null && selectedChip == null) },
                            onLoadMore = ::loadMoreHome,
                            onPlayTrack = { track, _, _ ->
                                player.playMusicTrack(track, startRadio = true)
                            },
                            onPlayAllShelf = { shelf ->
                                when {
                                    shelf.tracks.isNotEmpty() -> player.playMusicQueue(shelf.tracks, 0)
                                    shelf.actionWatchPlaylistId != null -> openCollection(
                                        MusicCollectionItem(
                                            id = shelf.actionWatchPlaylistId,
                                            title = shelf.title,
                                            subtitle = shelf.subtitle,
                                            thumbnailUrl = shelf.items.firstOrNull()?.thumbnailUrl,
                                            playlistId = shelf.actionWatchPlaylistId,
                                            videoId = shelf.actionWatchVideoId,
                                            type = MusicCollectionType.MIX,
                                        ),
                                    )
                                }
                            },
                            onOpenMoreShelf = ::openShelfMore,
                            onOpenArtist = ::openArtist,
                            onOpenItem = ::openShelfItem,
                            onMenuTrack = { menuTrack = it },
                        )

                        Column(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .onSizeChanged { chromeScroll?.updateTopBarHeight(it.height.toFloat()) }
                                .graphicsLayer {
                                    val p = chromeScroll?.collapseProgress ?: 0f
                                    val h = chromeScroll?.topBarHeightPx ?: 0f
                                    translationY = -p * h
                                    alpha = (1f - p * 1.15f).coerceIn(0f, 1f)
                                }
                                .background(c.background.copy(alpha = 0.78f)),
                        ) {
                            val activeSub = subBrowseChip
                            MusicTopHeader(
                                searchMode = false,
                                searchQuery = searchQuery,
                                onQueryChange = {},
                                onSearchSubmit = {},
                                onBack = if (activeSub != null) {
                                    {
                                        subBrowseChip = null
                                        loadHome(selectedChip, recordBaseChips = selectedChip == null)
                                    }
                                } else null,
                                titleOverride = activeSub?.title,
                                onOpenLibrary = { navStack = navStack + MusicNavRoute.Library },
                                onOpenSearch = {
                                    searchMode = true
                                    isShowingSuggestions = true
                                    searchError = null
                                },
                                onAccount = onAccount,
                                interactive = interactive,
                                transparentBackground = true,
                            )
                            LazyRow(
                                modifier = Modifier.fillMaxWidth().height(44.dp),
                                contentPadding = PaddingValues(horizontal = 14.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                items(
                                    chips,
                                    key = { "${it.title}_${it.browseId}_${it.params}" },
                                    contentType = { "music_mood_chip" },
                                ) { chip ->
                                    val activeChip = subBrowseChip ?: selectedChip
                                    val isExplore = chip.browseId == ExploreMoodChip.browseId && chip.params == null
                                    val selected = activeChip != null &&
                                        activeChip.title == chip.title &&
                                        activeChip.browseId == chip.browseId &&
                                        activeChip.params == chip.params
                                    Row(
                                        modifier = Modifier
                                            .height(32.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) Color.White else c.surfaceContainerHigh.copy(alpha = 0.88f))
                                            .border(
                                                0.6.dp,
                                                if (selected) Color.White else Color.White.copy(alpha = 0.08f),
                                                RoundedCornerShape(8.dp),
                                            )
                                            .tactilePress(enabled = interactive, scaleDown = 0.96f, hapticOnPress = true) {
                                                subBrowseChip = null
                                                val next = if (selected) null else chip
                                                selectedChip = next
                                                loadHome(next, recordBaseChips = next == null)
                                            }
                                            .padding(horizontal = 13.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        if (isExplore) {
                                            Icon(
                                                imageVector = Icons.Rounded.Explore,
                                                contentDescription = null,
                                                tint = if (selected) Color.Black else c.onSurface,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                        Text(
                                            text = chip.title,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (selected) Color.Black else c.onSurface,
                                        )
                                    }
                                }
                            }
                            if (loadingHome && homePage != null) {
                                LinearProgressIndicator(
                                    color = Color(0xFFFF0033),
                                    trackColor = Color.Transparent,
                                    modifier = Modifier.fillMaxWidth().height(2.dp),
                                )
                            } else {
                                Box(Modifier.fillMaxWidth().height(0.5.dp).background(c.outline.copy(alpha = 0.25f)))
                            }
                        }
                    }
                }
            }
        }
        } // AnimatedContent(musicNav)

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
    fillRequestCounter: Int = 0,
    onQueryChange: (String) -> Unit,
    onFocusSearchField: () -> Unit = {},
    onSearchSubmit: () -> Unit,
    onBack: (() -> Unit)?,
    onOpenLibrary: () -> Unit,
    onOpenSearch: () -> Unit,
    onAccount: () -> Unit,
    titleOverride: String? = null,
    interactive: Boolean = true,
    transparentBackground: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (transparentBackground) Modifier else Modifier.background(c.background.copy(alpha = 0.94f)))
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
            val focusRequester = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current
            var fieldValue by remember {
                mutableStateOf(TextFieldValue(text = searchQuery, selection = TextRange(searchQuery.length)))
            }
            LaunchedEffect(searchQuery, fillRequestCounter) {
                if (fieldValue.text != searchQuery) {
                    fieldValue = TextFieldValue(text = searchQuery, selection = TextRange(searchQuery.length))
                }
            }
            LaunchedEffect(searchMode, fillRequestCounter) {
                if (searchMode) {
                    yield()
                    runCatching { focusRequester.requestFocus() }
                    keyboard?.show()
                }
            }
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
                    value = fieldValue,
                    onValueChange = { next ->
                        fieldValue = next
                        if (next.text != searchQuery) {
                            onQueryChange(next.text)
                        }
                    },
                    singleLine = true,
                    textStyle = TextStyle(color = c.onSurface, fontSize = 14.sp),
                    cursorBrush = SolidColor(c.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        keyboard?.hide()
                        onSearchSubmit()
                    }),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(focusRequester)
                        .onFocusChanged { if (it.isFocused) onFocusSearchField() },
                )
            }
            if (searchQuery.isNotEmpty()) {
                IconButton(onClick = {
                    fieldValue = TextFieldValue("", TextRange(0))
                    onQueryChange("")
                    runCatching { focusRequester.requestFocus() }
                    keyboard?.show()
                }) {
                    Icon(Icons.Rounded.Close, "Clear", tint = c.onSurfaceVariant)
                }
            } else {
                IconButton(onClick = {
                    keyboard?.hide()
                    onSearchSubmit()
                }) {
                    Icon(Icons.Rounded.Search, "Search", tint = c.onSurface)
                }
            }
        } else {
            if (titleOverride != null) {
                Text(
                    text = titleOverride,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = c.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                )
            } else if (onBack == null) {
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
                    .pressable(enabled = interactive, onClick = onOpenLibrary)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Icon(Icons.Rounded.LibraryMusic, "Music Library", tint = c.onSurface, modifier = Modifier.size(16.dp))
                    Text("Library", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = c.onSurface)
                }
            }
            Box(
                modifier = Modifier.size(44.dp).pressable(enabled = interactive, onClick = onOpenSearch),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Search, "Search Music", tint = c.onSurface)
            }
            Box(
                modifier = Modifier.size(44.dp).pressable(enabled = interactive, onClick = onAccount),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Person, "Profile & Settings", tint = c.onSurface)
            }
        }
    }
}

private val MusicFallbackMoods = listOf(
    MusicMoodChip("Energize", "FEmusic_moods_and_genres_category", "ggMPOg1uX1lMbVZmb3R5S0E9PQ=="),
    MusicMoodChip("Relax", "FEmusic_moods_and_genres_category", "ggMPOg1uX1k4a1J4bFJ6dkp0PQ=="),
    MusicMoodChip("Workout", "FEmusic_moods_and_genres_category", "ggMPOg1uX1lMbVZmb3R5S0E9PQ=="),
    MusicMoodChip("Focus", "FEmusic_moods_and_genres_category", "ggMPOg1uX0V6cFJ1V1p5b21vPQ=="),
)

@Composable
private fun MusicHomeFeedContent(
    homePage: MusicHomePage?,
    loading: Boolean,
    loadingMore: Boolean,
    error: String?,
    loadMoreError: String?,
    listState: LazyListState,
    topPad: Dp,
    bottomPad: Dp,
    scrollModifier: Modifier,
    onRetry: () -> Unit,
    onLoadMore: () -> Unit,
    onPlayTrack: (MusicTrack, List<MusicTrack>, Int) -> Unit,
    onPlayAllShelf: (MusicShelf) -> Unit,
    onOpenMoreShelf: (MusicShelf) -> Unit,
    onOpenArtist: (MusicArtistItem) -> Unit,
    onOpenItem: (MusicShelfItem) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
) {
    val c = MaterialTheme.colorScheme

    when {
        loading && homePage == null -> {
            MusicHomeSkeletonFeed(topPad = topPad, bottomPad = bottomPad)
        }
        error != null && homePage == null -> {
            Column(
                modifier = Modifier.fillMaxSize().padding(top = topPad, start = 32.dp, end = 32.dp, bottom = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(error, color = c.onSurfaceVariant, fontSize = 14.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Button(onClick = onRetry) { Text("Retry") }
            }
        }
        else -> {
            val shelves = homePage?.shelves.orEmpty()
            val contToken = homePage?.continuationToken
            val shouldLoadMore by remember(shelves.size, contToken, loading, loadingMore, loadMoreError) {
                derivedStateOf {
                    val info = listState.layoutInfo
                    val total = info.totalItemsCount
                    val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                    !contToken.isNullOrBlank() &&
                        !loading &&
                        !loadingMore &&
                        loadMoreError == null &&
                        total > 0 &&
                        last >= total - 3
                }
            }
            LaunchedEffect(shouldLoadMore) {
                if (shouldLoadMore) onLoadMore()
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .then(scrollModifier)
                    .alpha(if (loading) 0.65f else 1f),
                contentPadding = PaddingValues(top = topPad, bottom = bottomPad + 28.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                itemsIndexed(
                    items = shelves,
                    key = { idx, shelf -> "${idx}_${shelf.style.name}_${shelf.title}" },
                    contentType = { _, shelf -> shelf.style.name },
                ) { _, shelf ->
                    when (shelf.style) {
                        MusicShelfStyle.SPEED_DIAL -> SpeedDialShelf(
                            shelf = shelf,
                            onOpenMore = { onOpenMoreShelf(shelf) },
                            onOpenArtist = onOpenArtist,
                            onOpenItem = onOpenItem,
                            onMenuTrack = onMenuTrack,
                        )
                        MusicShelfStyle.QUICK_PICKS_LIST -> QuickPicksPagedShelf(
                            shelf = shelf,
                            onPlayAll = { onPlayAllShelf(shelf) },
                            onOpenMore = { onOpenMoreShelf(shelf) },
                            onOpenArtist = onOpenArtist,
                            onPlayTrack = { t, idx -> onPlayTrack(t, shelf.tracks, idx) },
                            onMenuTrack = onMenuTrack,
                        )
                        MusicShelfStyle.ARTIST_CIRCLES -> ArtistCirclesShelf(
                            shelf = shelf,
                            onOpenMore = { onOpenMoreShelf(shelf) },
                            onOpenArtist = onOpenArtist,
                            onOpenItem = onOpenItem,
                        )
                        MusicShelfStyle.VIDEO_CAROUSEL -> VideoCarouselShelf(
                            shelf = shelf,
                            onPlayAll = { onPlayAllShelf(shelf) },
                            onOpenMore = { onOpenMoreShelf(shelf) },
                            onOpenArtist = onOpenArtist,
                            onOpenItem = onOpenItem,
                            onMenuTrack = onMenuTrack,
                        )
                        MusicShelfStyle.MOODS_AND_GENRES_GRID -> MoodsAndGenresShelf(
                            shelf = shelf,
                            onOpenMore = { onOpenMoreShelf(shelf) },
                            onOpenItem = onOpenItem,
                        )
                        MusicShelfStyle.SQUARE_CAROUSEL -> SquareCarouselShelf(
                            shelf = shelf,
                            onPlayAll = { onPlayAllShelf(shelf) },
                            onOpenMore = { onOpenMoreShelf(shelf) },
                            onOpenArtist = onOpenArtist,
                            onOpenItem = onOpenItem,
                            onMenuTrack = onMenuTrack,
                        )
                    }
                }

                item(key = "music_home_footer", contentType = "music_home_footer") {
                    when {
                        loadingMore -> MusicContinuationSkeletons()
                        loadMoreError != null -> {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(c.surfaceContainerHigh)
                                        .border(0.8.dp, Color.White.copy(alpha = 0.14f), CircleShape)
                                        .clickable(onClick = onLoadMore)
                                        .padding(horizontal = 16.dp, vertical = 8.dp),
                                ) {
                                    Text("Couldn't load more · Retry", fontSize = 12.5.sp, color = c.onSurface, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        contToken == null && shelves.isNotEmpty() && !loading -> {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "You're all caught up",
                                    fontSize = 12.sp,
                                    color = c.onSurfaceVariant,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ShelfHeaderRow(
    shelf: MusicShelf,
    showPlayAll: Boolean = false,
    showMore: Boolean = false,
    moreLabel: String = "More",
    onPlayAll: (() -> Unit)? = null,
    onOpenMore: (() -> Unit)? = null,
    onOpenArtist: ((MusicArtistItem) -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!shelf.headerThumbUrl.isNullOrBlank()) {
            AsyncImage(
                model = shelf.headerThumbUrl,
                contentDescription = shelf.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(c.surfaceContainerHigh)
                    .then(
                        if (shelf.headerArtistBrowseId != null && onOpenArtist != null) {
                            Modifier.clickable {
                                onOpenArtist(
                                    MusicArtistItem(
                                        browseId = shelf.headerArtistBrowseId,
                                        name = shelf.title,
                                        thumbnailUrl = shelf.headerThumbUrl,
                                    ),
                                )
                            }
                        } else {
                            Modifier
                        },
                    ),
            )
            Spacer(Modifier.width(12.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            if (shelf.subtitle.isNotBlank()) {
                Text(
                    text = shelf.subtitle.uppercase(),
                    fontSize = 11.sp,
                    color = c.onSurfaceVariant,
                    letterSpacing = 0.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = shelf.title,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = c.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val actionText = when {
            showPlayAll && onPlayAll != null -> shelf.actionLabel?.takeIf { it.isNotBlank() } ?: "Play all"
            showMore && onOpenMore != null -> shelf.actionLabel?.takeIf { it.isNotBlank() } ?: moreLabel
            else -> null
        }
        val actionClick = when {
            showPlayAll && onPlayAll != null -> onPlayAll
            showMore && onOpenMore != null -> onOpenMore
            else -> null
        }
        if (actionText != null && actionClick != null) {
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .border(0.8.dp, c.outline.copy(alpha = 0.45f), CircleShape)
                    .clickable(onClick = actionClick)
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = actionText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onSurface,
                    maxLines = 1,
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SpeedDialShelf(
    shelf: MusicShelf,
    onOpenMore: () -> Unit,
    onOpenArtist: (MusicArtistItem) -> Unit,
    onOpenItem: (MusicShelfItem) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val pages = remember(shelf.items) { shelf.items.chunked(9) }
    if (pages.isEmpty()) return
    val pagerState = rememberPagerState(pageCount = { pages.size })

    Column(modifier = Modifier.fillMaxWidth()) {
        ShelfHeaderRow(
            shelf = shelf,
            showMore = true,
            moreLabel = if (shelf.browseId != null) "More" else "History",
            onOpenMore = onOpenMore,
            onOpenArtist = onOpenArtist,
        )
        Spacer(Modifier.height(10.dp))
        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth(),
        ) { pageIdx ->
            val tiles = pages[pageIdx]
            val rows = remember(tiles) { tiles.chunked(3) }
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rows.forEach { rowItems ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { item ->
                            val track = if (!item.isArtist && item.toCollectionItem() == null) item.toTrack() else null
                            val artUrl = remember(item.thumbnailUrl) {
                                YouTubeMusicApi.upgradeArtworkUrl(item.thumbnailUrl, 400).ifBlank { item.thumbnailUrl.orEmpty() }
                            }
                            val req = remember(artUrl, context) {
                                ImageRequest.Builder(context).data(artUrl).size(400).crossfade(120).build()
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.surfaceContainerHigh)
                                    .combinedClickable(
                                        onClick = { onOpenItem(item) },
                                        onLongClick = track?.let { tr -> { onMenuTrack(tr) } },
                                    ),
                            ) {
                                AsyncImage(
                                    model = req,
                                    contentDescription = item.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .fillMaxWidth()
                                        .height(40.dp)
                                        .background(
                                            Brush.verticalGradient(
                                                0f to Color.Transparent,
                                                1f to Color.Black.copy(alpha = 0.80f),
                                            ),
                                        ),
                                )
                                Text(
                                    text = item.title,
                                    color = Color.White,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(horizontal = 7.dp, vertical = 6.dp),
                                )
                            }
                        }
                        repeat(3 - rowItems.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
        if (pages.size > 1) {
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                repeat(pages.size) { idx ->
                    val active = pagerState.currentPage == idx
                    Box(
                        modifier = Modifier
                            .size(if (active) 7.dp else 5.dp)
                            .clip(CircleShape)
                            .background(if (active) Color.White else Color.White.copy(alpha = 0.28f)),
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickPicksPagedShelf(
    shelf: MusicShelf,
    onPlayAll: () -> Unit,
    onOpenMore: () -> Unit,
    onOpenArtist: (MusicArtistItem) -> Unit,
    onPlayTrack: (MusicTrack, Int) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
) {
    val columns = remember(shelf.tracks) {
        shelf.tracks.chunked(4)
    }
    if (columns.isEmpty()) return

    Column(modifier = Modifier.fillMaxWidth()) {
        ShelfHeaderRow(
            shelf = shelf,
            showPlayAll = shelf.tracks.size > 1,
            showMore = shelf.browseId != null,
            onPlayAll = onPlayAll,
            onOpenMore = onOpenMore,
            onOpenArtist = onOpenArtist,
        )
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val pageWidth = (maxWidth - 48.dp).coerceIn(260.dp, 360.dp)
            val pagerState = rememberPagerState(pageCount = { columns.size })
            HorizontalPager(
                state = pagerState,
                pageSize = PageSize.Fixed(pageWidth),
                contentPadding = PaddingValues(horizontal = 16.dp),
                pageSpacing = 14.dp,
                modifier = Modifier.fillMaxWidth(),
            ) { colIdx ->
                val group = columns[colIdx]
                Column(
                    modifier = Modifier.fillMaxWidth(),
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
private fun ArtistCirclesShelf(
    shelf: MusicShelf,
    onOpenMore: () -> Unit,
    onOpenArtist: (MusicArtistItem) -> Unit,
    onOpenItem: (MusicShelfItem) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        ShelfHeaderRow(
            shelf = shelf,
            showMore = shelf.browseId != null,
            onOpenMore = onOpenMore,
            onOpenArtist = onOpenArtist,
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(
                items = shelf.items,
                key = { idx, item -> "art_${idx}_${item.id}" },
                contentType = { _, _ -> "artist_circle" },
            ) { _, item ->
                Column(
                    modifier = Modifier
                        .width(132.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onOpenItem(item) }
                        .padding(vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    AsyncImage(
                        model = YouTubeMusicApi.upgradeArtworkUrl(item.thumbnailUrl, 480).ifBlank { item.thumbnailUrl },
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(132.dp)
                            .clip(CircleShape)
                            .background(c.surfaceContainerHigh)
                            .border(0.8.dp, Color.White.copy(alpha = 0.10f), CircleShape),
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = item.title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = c.onSurface,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.subtitle.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.subtitle,
                            fontSize = 12.sp,
                            color = c.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoCarouselShelf(
    shelf: MusicShelf,
    onPlayAll: () -> Unit,
    onOpenMore: () -> Unit,
    onOpenArtist: (MusicArtistItem) -> Unit,
    onOpenItem: (MusicShelfItem) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        ShelfHeaderRow(
            shelf = shelf,
            showPlayAll = shelf.actionWatchPlaylistId != null || shelf.tracks.size > 1,
            showMore = shelf.browseId != null,
            onPlayAll = onPlayAll,
            onOpenMore = onOpenMore,
            onOpenArtist = onOpenArtist,
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(
                items = shelf.items,
                key = { idx, item -> "vid_${idx}_${item.id}" },
                contentType = { _, _ -> "video_card" },
            ) { _, item ->
                val track = item.toTrack()
                Column(
                    modifier = Modifier
                        .width(216.dp)
                        .combinedClickable(
                            onClick = { onOpenItem(item) },
                            onLongClick = track?.let { tr -> { onMenuTrack(tr) } },
                        ),
                ) {
                    Box(
                        modifier = Modifier
                            .width(216.dp)
                            .height(122.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(c.surfaceContainerHigh),
                    ) {
                        AsyncImage(
                            model = item.thumbnailUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.56f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                        if (track != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.52f))
                                    .clickable { onMenuTrack(track) },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "Song options",
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp),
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
private fun MoodsAndGenresShelf(
    shelf: MusicShelf,
    onOpenMore: () -> Unit,
    onOpenItem: (MusicShelfItem) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val columns = remember(shelf.items) { shelf.items.chunked(2) }
    Column(modifier = Modifier.fillMaxWidth()) {
        ShelfHeaderRow(
            shelf = shelf,
            showMore = shelf.browseId != null,
            onOpenMore = onOpenMore,
        )
        Spacer(Modifier.height(10.dp))
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            itemsIndexed(
                items = columns,
                key = { colIdx, col -> "mood_${colIdx}_${col.firstOrNull()?.id.orEmpty()}" },
                contentType = { _, _ -> "mood_pair" },
            ) { _, colItems ->
                Column(
                    modifier = Modifier.width(156.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    colItems.forEach { item ->
                        val stripeColor = item.colorStripe?.let { Color(it.toInt()) } ?: Color(0xFFFF2A55)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(c.surfaceContainerHigh)
                                .clickable { onOpenItem(item) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(4.dp)
                                    .fillMaxHeight()
                                    .background(stripeColor),
                            )
                            Text(
                                text = item.title,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SquareCarouselShelf(
    shelf: MusicShelf,
    onPlayAll: () -> Unit,
    onOpenMore: () -> Unit,
    onOpenArtist: (MusicArtistItem) -> Unit,
    onOpenItem: (MusicShelfItem) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        ShelfHeaderRow(
            shelf = shelf,
            showPlayAll = shelf.actionWatchPlaylistId != null,
            showMore = shelf.browseId != null,
            onPlayAll = onPlayAll,
            onOpenMore = onOpenMore,
            onOpenArtist = onOpenArtist,
        )
        Spacer(Modifier.height(10.dp))

        // Compact featured banner when shelf holds only 1 item (e.g., spotlight mix/radio)
        if (shelf.items.size == 1) {
            val item = shelf.items.first()
            val track = if (!item.isArtist && item.toCollectionItem() == null) item.toTrack() else null
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(c.surfaceContainerHigh)
                    .border(0.6.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                    .combinedClickable(
                        onClick = { onOpenItem(item) },
                        onLongClick = track?.let { tr -> { onMenuTrack(tr) } },
                    )
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AsyncImage(
                    model = YouTubeMusicApi.upgradeArtworkUrl(item.thumbnailUrl, 480).ifBlank { item.thumbnailUrl },
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(88.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surfaceVariant),
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.subtitle.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = item.subtitle,
                            fontSize = 12.5.sp,
                            color = c.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play",
                        tint = Color.Black,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
            return
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            itemsIndexed(
                items = shelf.items,
                key = { idx, item -> "sq_${idx}_${item.id}" },
                contentType = { _, item -> if (item.isArtist) "artist_circle" else "square_card" },
            ) { _, item ->
                val shelfTrack = if (!item.isArtist && item.toCollectionItem() == null) item.toTrack() else null
                Column(
                    modifier = Modifier
                        .width(148.dp)
                        .combinedClickable(
                            onClick = { onOpenItem(item) },
                            onLongClick = shelfTrack?.let { tr -> { onMenuTrack(tr) } },
                        ),
                ) {
                    Box(modifier = Modifier.size(148.dp)) {
                        AsyncImage(
                            model = YouTubeMusicApi.upgradeArtworkUrl(item.thumbnailUrl, 480).ifBlank { item.thumbnailUrl },
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(if (item.isArtist) CircleShape else RoundedCornerShape(10.dp))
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
private fun MusicHomeSkeletonFeed(topPad: Dp, bottomPad: Dp) {
    val c = MaterialTheme.colorScheme
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        userScrollEnabled = false,
        contentPadding = PaddingValues(top = topPad, bottom = bottomPad + 24.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Box(Modifier.width(120.dp).height(18.dp).clip(RoundedCornerShape(6.dp)).background(c.surfaceContainerHigh))
                Spacer(Modifier.height(12.dp))
                repeat(3) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        repeat(3) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(c.surfaceContainerHigh),
                            )
                        }
                    }
                    if (row < 2) Spacer(Modifier.height(8.dp))
                }
            }
        }
        items(2) { MusicContinuationSkeletons() }
    }
}

@Composable
private fun MusicContinuationSkeletons() {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Box(Modifier.width(140.dp).height(18.dp).clip(RoundedCornerShape(6.dp)).background(c.surfaceContainerHigh))
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            repeat(3) {
                Column(Modifier.width(148.dp)) {
                    Box(Modifier.size(148.dp).clip(RoundedCornerShape(10.dp)).background(c.surfaceContainerHigh))
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.width(110.dp).height(12.dp).clip(RoundedCornerShape(4.dp)).background(c.surfaceContainerHigh))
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
