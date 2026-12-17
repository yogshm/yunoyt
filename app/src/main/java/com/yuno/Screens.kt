package com.yuno

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.IconButton
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import androidx.compose.runtime.snapshotFlow
import com.yuno.icons.SfIcons

// ── Home / Subscriptions / Library ─────────────────────────────────────────────
// Signed in, these show the account's feeds. Signed out, Home still shows recommendations;
// Subscriptions and Library explain what signing in brings.

@Composable
fun HomeScreen(
    lib: LibraryData,
    contentPadding: PaddingValues,
    onOpen: (VideoItem) -> Unit,
    onSearch: () -> Unit,
    onSignIn: () -> Unit,
    onAccount: () -> Unit,
    scrollToTop: Int = 0,
    pullState: BarPullRefreshState? = null,
) {
    // Guest or signed in: same Home feed. Active recommendation chip token loads via InnerTube.
    val signedIn = Account.signedIn
    val activeToken = lib.activeHomeChipToken
    val activeChip = lib.home.chips.firstOrNull { it.token == activeToken }
    val feed = if (activeChip != null) lib.category(activeChip) else lib.home
    LaunchedEffect(signedIn, activeToken) {
        if (activeChip != null) {
            feed.ensureLoaded()
        } else {
            lib.home.ensureLoaded()
        }
    }
    val listState = feed.scroll
    val chromeScroll = LocalChromeScrollState.current
    chromeScroll?.BindListState(listState)
    val pullEnabled by remember(chromeScroll) {
        derivedStateOf { (chromeScroll?.collapseProgress ?: 0f) <= 0.001f }
    }
    BarPullRefresh(
        refreshing = feed.refreshing,
        onRefresh = feed::refresh,
        enabled = pullEnabled,
        state = pullState,
    ) {
        Box(Modifier.fillMaxSize()) {
            FeedList(
                feed,
                contentPadding.withTop(topChipsHeaderHeight() + 6.dp),
                onOpen,
                scrollToTop = scrollToTop,
                pullToRefresh = false,
                listState = listState,
                modifier = if (chromeScroll != null) {
                    Modifier.fillMaxSize().nestedScroll(chromeScroll.nestedScrollConnection)
                } else {
                    Modifier.fillMaxSize()
                },
            )
        }
    }
}

@Composable
fun SubscriptionsScreen(
    lib: LibraryData,
    contentPadding: PaddingValues,
    onOpen: (VideoItem) -> Unit,
    onSearch: () -> Unit,
    onSignIn: () -> Unit,
    onAccount: () -> Unit,
    scrollToTop: Int = 0,
    pullState: BarPullRefreshState? = null,
) {
    val signedIn = Account.signedIn
    val openChannel = LocalChannelOpener.current
    LaunchedEffect(signedIn) {
        if (signedIn) {
            lib.subscriptions.ensureLoaded()
            if (lib.channels.isEmpty()) lib.loadChannels()
        }
    }
    val listState = lib.subscriptions.scroll
    val chromeScroll = LocalChromeScrollState.current
    chromeScroll?.BindListState(listState)
    val pullEnabled by remember(chromeScroll) {
        derivedStateOf { (chromeScroll?.collapseProgress ?: 0f) <= 0.001f }
    }
    val scrollModifier = if (chromeScroll != null) {
        Modifier.fillMaxSize().nestedScroll(chromeScroll.nestedScrollConnection)
    } else {
        Modifier.fillMaxSize()
    }
    val top = topChipsHeaderHeight() + 6.dp + 46.dp
    val showStrip = signedIn && lib.channels.isNotEmpty()
    if (!signedIn) {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                state = listState,
                contentPadding = contentPadding.withTop(top),
                modifier = scrollModifier,
            ) {
                item { LargePageTitle("Subscriptions", fontSize = LargePageTitleCompactFontSize) }
                item {
                    EmptyState(
                        icon = SfIcons.Subscriptions,
                        title = "Your subscriptions",
                        body = "Sign in with Google to see new videos from the channels you follow.",
                        action = { PillButton("Sign in with Google", onSignIn) },
                    )
                }
            }
        }
        return
    }
    BarPullRefresh(
        refreshing = lib.subscriptions.refreshing,
        onRefresh = lib.subscriptions::refresh,
        enabled = pullEnabled,
        state = pullState,
    ) {
        Box(Modifier.fillMaxSize()) {
            FeedList(
                lib.subscriptions,
                contentPadding.withTop(top),
                onOpen,
                header = {
                    item(key = "page-title") { LargePageTitle("Subscriptions", fontSize = LargePageTitleCompactFontSize) }
                    if (showStrip) {
                        item(key = "channels") {
                            SubscriptionsChannelStrip(channels = lib.channels) { ch ->
                                openChannel("https://www.youtube.com/channel/${ch.id}")
                            }
                        }
                    }
                },
                scrollToTop = scrollToTop,
                pullToRefresh = false,
                listState = listState,
                modifier = scrollModifier,
            )
        }
    }
}

@Composable
private fun SubscriptionsChannelStrip(
    channels: List<ChannelRef>,
    onOpen: (ChannelRef) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    LazyRow(
        contentPadding = PaddingValues(horizontal = PageGutter),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.padding(top = 2.dp, bottom = 10.dp),
    ) {
        items(channels, key = { it.id }, contentType = { "channelAvatar" }) { ch ->
            Column(
                Modifier
                    .width(68.dp)
                    .pressable { onOpen(ch) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                ChannelAvatar(ch.avatar, ch.name, size = 56, selected = false, ringSlot = true)
                Spacer(Modifier.height(6.dp))
                FadingLine(
                    text = ch.name,
                    style = TextStyle(fontSize = 12.sp, textAlign = TextAlign.Center),
                    color = c.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
fun LibraryScreen(
    lib: LibraryData,
    contentPadding: PaddingValues,
    onOpen: (VideoItem) -> Unit,
    onOpenPlaylist: (PlaylistRef) -> Unit,
    onSearch: () -> Unit,
    onSignIn: () -> Unit,
    onAccount: () -> Unit,
    onOpenHistory: () -> Unit = {},
    onOpenShorts: ((VideoItem) -> Unit)? = null,
    player: PlayerState? = null,
    scrollToTop: Int = 0,
    pullState: BarPullRefreshState? = null,
) {
    val signedIn = Account.signedIn
    val localEntries = WatchHistory.entries
    val resumePositions = ResumeStore.positions
    val historyState = lib.watchHistory

    LaunchedEffect(signedIn) {
        if (signedIn) {
            historyState.ensureLoaded()
            if (lib.playlists.isEmpty()) lib.loadPlaylists()
            if (lib.channels.isEmpty()) lib.loadChannels()
        }
    }
    LaunchedEffect(signedIn, player?.current?.id, player?.expanded) {
        if (signedIn && player?.expanded != true) {
            historyState.refreshIfNeededOnReturn()
        }
    }

    val shelfEntries = remember(
        historyState.cloudSections,
        localEntries,
        resumePositions.toMap(),
        signedIn,
        historyState.removedIds.size,
    ) {
        historyState.shelfEntries(localEntries, resumePositions)
    }

    val openHistoryEntry: (HistoryEntry) -> Unit = { entry ->
        if (entry.type == HistoryEntryType.SHORT && onOpenShorts != null) {
            onOpenShorts(entry.video)
        } else if (player != null) {
            player.openWithHistoryResume(
                item = entry.video,
                watchedPercent = entry.watchedPercent,
                isMusic = entry.type == HistoryEntryType.MUSIC,
            )
        } else {
            onOpen(entry.video)
        }
    }

    val listState = lib.libraryScroll
    val chromeScroll = LocalChromeScrollState.current
    chromeScroll?.BindListState(listState)
    val pullEnabled by remember(chromeScroll) {
        derivedStateOf { (chromeScroll?.collapseProgress ?: 0f) <= 0.001f }
    }
    val libraryList: @Composable () -> Unit = {
        LazyColumn(
            state = rememberScrollToTop(scrollToTop, listState),
            contentPadding = contentPadding.withTop(pageContentTop()),
            modifier = if (chromeScroll != null) {
                Modifier.fillMaxSize().nestedScroll(chromeScroll.nestedScrollConnection)
            } else {
                Modifier.fillMaxSize()
            },
        ) {
            item(key = "page-title") { LargePageTitle("You", fontSize = LargePageTitleCompactFontSize) }
            item(key = "historyTitle") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = PageGutter, end = PageGutter, top = 14.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "History",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 19.sp,
                    )
                    val c = MaterialTheme.colorScheme
                    Text(
                        text = "View all",
                        color = c.onBackground,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(c.surfaceContainerHigh)
                            .border(0.6.dp, c.outlineVariant.copy(alpha = 0.5f), RoundedCornerShape(50))
                            .clickable(onClick = onOpenHistory)
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                    )
                }
            }
            item(key = "history") {
                when {
                    shelfEntries.isNotEmpty() -> LazyRow(
                        contentPadding = PaddingValues(horizontal = PageGutter),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(
                            shelfEntries,
                            key = { "h-" + it.video.id },
                            contentType = { "historyCard" },
                        ) { entry ->
                            HistoryCard(entry) { openHistoryEntry(entry) }
                        }
                    }
                    signedIn && historyState.loading -> HistorySkeletons()
                    else -> Text(
                        if (signedIn) historyState.error ?: "Nothing watched yet."
                        else "Videos you watch on this phone show up here.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
                        modifier = Modifier.padding(horizontal = PageGutter),
                    )
                }
            }
            if (signedIn) {
                item(key = "playlistsTitle") { SectionTitle("Playlists") }
                val pinned = listOf(
                    PlaylistRef("WL", "Watch later", null, null),
                    PlaylistRef("LL", "Liked videos", null, null),
                )
                items((pinned + lib.playlists).chunked(2), key = { row -> row.joinToString { it.id } }, contentType = { "playlistPair" }) { row ->
                    Row(Modifier.padding(horizontal = PageGutter, vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { pl -> PlaylistTile(pl, Modifier.weight(1f)) { onOpenPlaylist(pl) } }
                        if (row.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            } else {
                item(key = "signInNudge") {
                    Column(Modifier.padding(horizontal = PageGutter, vertical = 16.dp)) {
                        Text(
                            "Sign in for Watch later, liked videos and playlists.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(12.dp))
                        PillButton("Sign in with Google", onSignIn)
                    }
                }
            }
        }
    }
    val bannerOverlay: @Composable () -> Unit = {
        AnimatedVisibility(
            visible = historyState.bannerMessage != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = contentPadding.calculateBottomPadding() + 18.dp),
        ) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(Color(0xE6222226))
                        .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = historyState.bannerMessage.orEmpty(),
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
            }
        }
    }
    if (!signedIn) {
        Box(Modifier.fillMaxSize()) {
            libraryList()
            PageTopFade(listState)
            bannerOverlay()
        }
        return
    }
    BarPullRefresh(
        refreshing = historyState.refreshing,
        onRefresh = { historyState.refresh(); lib.loadPlaylists() },
        enabled = pullEnabled,
        state = pullState,
    ) {
        Box(Modifier.fillMaxSize()) {
            libraryList()
            PageTopFade(listState)
            bannerOverlay()
        }
    }
}

@Composable
private fun HistoryCard(entry: HistoryEntry, onClick: () -> Unit) {
    val video = entry.video
    val c = MaterialTheme.colorScheme
    val menu = LocalVideoMenu.current
    val anchor = rememberVideoAnchor(10.dp)
    Column(
        Modifier
            .width(156.dp)
            .prefetchOnPress(video.id)
            .pressable(
                pressedScale = 0.97f,
                lift = true,
                onLongClick = { menu(video) },
                onClick = { anchor.play(onClick) },
            ),
    ) {
        Box(
            Modifier
                .videoAnchor(anchor)
                .clip(RoundedCornerShape(10.dp)),
        ) {
            Thumbnail(
                video.thumbnail,
                Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                radius = 10,
                videoId = video.id,
            )
            DurationPill(
                video.durationSec,
                Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 7.dp),
                small = true,
                live = video.live,
            )
            HistoryProgressBar(
                progress = entry.watchedPercent,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                FadingTitle(
                    text = video.title,
                    style = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Bold, lineHeight = 16.sp),
                )
                if (video.channel.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = video.channel,
                        color = c.onSurfaceVariant,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = { menu(video) },
                modifier = Modifier.size(26.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "More options",
                    tint = c.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun PlaylistTile(playlist: PlaylistRef, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    val (icon, tone) = when (playlist.id) {
        "WL" -> SfIcons.Clock to c.primaryContainer
        "LL" -> SfIcons.ThumbUpFill to c.tertiaryContainer
        else -> SfIcons.PlaylistPlay to c.secondaryContainer
    }
    Column(
        modifier = modifier
            .height(132.dp)
            .pressable(pressedScale = 0.97f, onClick = onClick)
            .clip(shape)
            .background(c.surfaceContainerLow)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        if (playlist.thumbnail != null) {
            Thumbnail(playlist.thumbnail, Modifier.size(width = 72.dp, height = 44.dp), radius = 12)
        } else {
            Box(Modifier.size(52.dp).clip(CookieShape).background(tone), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = contentColorFor(tone))
            }
        }
        Column {
            Text(playlist.title, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            playlist.subtitle?.let { Text(it, color = c.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
        }
    }
}

@Composable
private fun TextLink(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = MaterialTheme.colorScheme.primary,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 14.sp,
        modifier = Modifier.pressable(onClick = onClick).padding(8.dp),
    )
}

// ── Search ─────────────────────────────────────────────────────────────────────

/** Lives above the tab switcher so results survive switching tabs. */
@Stable
class SearchState(private val scope: CoroutineScope) {
    var query by mutableStateOf("")
        private set
    var submitted by mutableStateOf("")
        private set
    var hits by mutableStateOf<List<SearchHit>>(emptyList())
        private set
    var suggestions by mutableStateOf<List<String>>(emptyList())
        private set
    var suggestionsLoading by mutableStateOf(false)
        private set
    var loading by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var generation by mutableStateOf(0)
        private set
    var filter by mutableStateOf(SearchFilter())
        private set
    /** Typing over a finished search. Back returns to those results before leaving the page. */
    var typing by mutableStateOf(true)
        private set
    /** Hiding the keyboard on submit delivers a back, and a rebuilt field refocuses. Both would leave the page. */
    private var submittedAt = 0L
    var filtersOpen by mutableStateOf(false)
    /** The field in the top bar has focus. The page reads it; the bar writes it. */
    var fieldFocused by mutableStateOf(false)
    val showingResults get() = submitted.isNotBlank() && !typing
    val hasMore get() = next != null
    private var next: String? = null
    private var job: Job? = null
    /** Bumped on each new search, so a cancelled page cannot write the error or the hits. */
    private var request = 0
    private var suggestJob: Job? = null
    /** A pasted YouTube link, opened by the screen instead of searched. */
    var onLink: ((YoutubeTarget) -> Unit)? = null

    /** The results list. Kept here so a video, short, channel, or playlist comes back to the same row. */
    val resultsList = LazyListState()

    /** The Shorts-chip grid. Same idea as [resultsList]. */
    val shortsGrid = LazyGridState()

    fun reset() {
        request++
        job?.cancel()
        suggestJob?.cancel()
        query = ""
        submitted = ""
        hits = emptyList()
        next = null
        suggestions = emptyList()
        suggestionsLoading = false
        loading = false
        error = null
        filter = SearchFilter()
        typing = true
        filtersOpen = false
        resultsList.requestScrollToItem(0)
        shortsGrid.requestScrollToItem(0)
    }

    fun startTyping() {
        if (android.os.SystemClock.elapsedRealtime() - submittedAt < 500) return
        typing = true
    }

    /** True for the moment after submit, while the keyboard's back is still arriving. */
    fun swallowBack(): Boolean = android.os.SystemClock.elapsedRealtime() - submittedAt < 500

    /** Back to the search already on screen. The field returns to what was submitted. */
    fun stopTyping() {
        typing = false
        suggestJob?.cancel()
        suggestions = emptyList()
        suggestionsLoading = false
        if (submitted.isNotEmpty()) query = submitted
    }

    /** True when Back should return to the results instead of leaving. */
    fun returnToResults(): Boolean {
        if (!typing || submitted.isEmpty()) return false
        stopTyping()
        return true
    }

    fun updateQuery(text: String) {
        query = text
        typing = true
        suggestJob?.cancel()
        if (text.isBlank()) {
            suggestions = emptyList()
            suggestionsLoading = false
            if (submitted.isNotEmpty() || hits.isNotEmpty() || error != null || loading) {
                submitted = ""
                hits = emptyList()
                next = null
                error = null
                loading = false
                job?.cancel()
            }
            return
        }
        suggestJob = scope.launch {
            suggestionsLoading = true
            runCatching { YouTube.searchSuggestions(text) }
                .onSuccess { suggestions = it }
                .onFailure { suggestions = emptyList() }
            suggestionsLoading = false
        }
    }

    fun updateFilter(nextFilter: SearchFilter) {
        val refetch = nextFilter.toSearchParams() != filter.toSearchParams()
        filter = nextFilter
        if (refetch && submitted.isNotEmpty()) load(record = false)
    }

    fun submit() {
        val q = query.trim()
        if (q.isEmpty()) return
        parseYoutubeTarget(q)?.let { target ->
            typing = false
            suggestJob?.cancel()
            suggestions = emptyList()
            onLink?.invoke(target)
            return
        }
        load(record = true)
    }

    fun loadMore() {
        val token = next ?: return
        if (loading || submitted.isEmpty()) return
        loading = true
        val ticket = request
        job?.cancel()
        val q = submitted
        val params = filter.toSearchParams()
        job = scope.launch {
            val result = runCatching { InnerTube.search(q, params, token) }
            if (!applySearch(ticket, result) { page ->
                    val more = page.hits.presentedFor(filter.contentType)
                    val seen = hits.mapTo(HashSet()) { it.identityKey() }
                    hits = hits + more.filter { seen.add(it.identityKey()) }
                    next = page.next
                }
            ) return@launch
        }
    }

    private fun load(record: Boolean) {
        val q = query.trim()
        if (q.isEmpty()) return
        suggestJob?.cancel()
        suggestions = emptyList()
        suggestionsLoading = false
        if (record) SearchHistory.add(q)
        submitted = q
        submittedAt = android.os.SystemClock.elapsedRealtime()
        typing = false
        val ticket = ++request
        loading = true
        error = null
        if (hits.isNotEmpty()) generation++
        hits = emptyList()
        next = null
        job?.cancel()
        val params = filter.toSearchParams()
        job = scope.launch {
            val result = runCatching { InnerTube.search(q, params, null) }
            if (!applySearch(ticket, result) { page ->
                    hits = page.hits.presentedFor(filter.contentType)
                    next = page.next
                    error = null
                }
            ) return@launch
        }
    }

    /**
     * Writes a finished page only when it still belongs to the search on screen.
     * A cancelled call used to be caught and shown as "Search didn't load", then the newer page replaced it.
     * Returns false when this coroutine should stop without touching [loading].
     */
    private suspend fun CoroutineScope.applySearch(
        ticket: Int,
        result: Result<SearchPage>,
        onPage: (SearchPage) -> Unit,
    ): Boolean {
        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        if (ticket != request) return false
        ensureActive()
        result.onSuccess(onPage).onFailure { error = YouTube.friendlyError(it) }
        loading = false
        return true
    }
}

/** The Shorts chip lays out single shorts. Every other chip keeps Flow's shelves and channel block. */
private fun List<SearchHit>.presentedFor(type: ContentType): List<SearchHit> =
    if (type == ContentType.SHORTS) asShortsResults() else this

/** The search field, in the shared top bar. Focus and the keyboard live with the field. */
@Composable
fun SearchTopAccessory(state: SearchState) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val view = LocalView.current
    val searchFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    fun showSearchKeyboard() {
        scope.launch {
            delay(80)
            runCatching { searchFocus.requestFocus() }
            keyboard?.show()
        }
    }
    LaunchedEffect(Unit) { if (!state.showingResults) showSearchKeyboard() }
    DisposableEffect(state) { onDispose { state.fieldFocused = false } }
    SearchBarField(
        query = state.query,
        onQueryChange = state::updateQuery,
        onSubmit = { dismissAndSearch(state, focus, keyboard, view) },
        onClear = {
            state.updateQuery("")
            showSearchKeyboard()
        },
        focusRequester = searchFocus,
        onFocusChanged = {
            state.fieldFocused = it
            if (it) state.startTyping()
        },
    )
}

private fun dismissAndSearch(
    state: SearchState,
    focus: androidx.compose.ui.focus.FocusManager,
    keyboard: androidx.compose.ui.platform.SoftwareKeyboardController?,
    view: android.view.View,
) {
    // A hide issued while the key event is still being dispatched can be undone by the IME,
    // so the window-level hide is posted to run after it.
    focus.clearFocus(force = true)
    keyboard?.hide()
    view.postDelayed({
        view.context.getSystemService(InputMethodManager::class.java)
            ?.hideSoftInputFromWindow(view.windowToken, 0)
    }, 120)
    state.submit()
}

/** The search field, drawn inside the top bar's pill on a surface tone. */
@Composable
internal fun SearchBarField(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    focusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    placeholder: String = "Search YouTube",
) {
    val c = MaterialTheme.colorScheme
    val hint = c.onSurfaceVariant
    val typed = c.onBackground
    val style = OwnDirectionText.merge(
        TextStyle(
            fontFamily = SfProDisplay,
            fontWeight = FontWeight.W400,
            fontSize = 16.sp,
            letterSpacing = 0.2.sp,
        ),
    )
    Row(
        Modifier.fillMaxSize().padding(start = 8.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            SfIcons.Search,
            contentDescription = "Search",
            tint = hint,
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .pressable(enabled = query.isNotBlank(), onClick = onSubmit)
                .padding(6.dp),
        )
        Spacer(Modifier.width(4.dp))
        Box(Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(placeholder, style = style, color = hint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = style.merge(TextStyle(color = typed)),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }, onDone = { onSubmit() }),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .onFocusChanged { onFocusChanged(it.isFocused) }
                    .onPreviewKeyEvent { e ->
                        if (e.key == Key.Enter || e.key == Key.NumPadEnter) {
                            if (e.type == KeyEventType.KeyDown) onSubmit()
                            true
                        } else false
                    },
            )
        }
        if (query.isNotEmpty()) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).pressable(onClick = onClear),
                contentAlignment = Alignment.Center,
            ) {
                Icon(SfIcons.Close, "Clear", tint = hint, modifier = Modifier.size(18.dp))
            }
        }
    }
}
