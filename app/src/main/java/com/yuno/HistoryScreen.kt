package com.yuno

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.PlayCircleOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val YoutubeProgressRed = Color(0xFFFF0033)
private const val LOCAL_MERGE_WINDOW_MS = 10 * 60_000L

/**
 * Manages Watch History across cloud `FEhistory`, real-time 10-minute local GYTube watch merge,
 * in-history search, Shorts/Music/Video filtering, optimistic item removal, and pagination.
 */
@Stable
class HistoryFeedState(private val scope: CoroutineScope) {
    var cloudSections by mutableStateOf<List<HistorySection>>(emptyList())
        private set
    private var continuation by mutableStateOf<String?>(null)
    val hasMore: Boolean get() = Account.signedIn && continuation != null

    var query by mutableStateOf("")
        private set
    var filter by mutableStateOf(HistoryFilter.ALL)
        private set

    var loading by mutableStateOf(false)
        private set
    var refreshing by mutableStateOf(false)
        private set
    var loadingMore by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var bannerMessage by mutableStateOf<String?>(null)
        private set

    val removedIds = mutableStateMapOf<String, Boolean>()
    val listState: LazyListState = LazyListState()

    private var loadedAtMs = 0L
    private var loadJob: Job? = null
    private var moreJob: Job? = null
    private var bannerJob: Job? = null

    fun ensureLoaded() {
        if (!Account.signedIn || loading || cloudSections.isNotEmpty() || loadedAtMs > 0L) return
        loadInternal(isRefresh = false)
    }

    fun refresh(silent: Boolean = false) {
        if (!Account.signedIn) return
        loadInternal(isRefresh = true, silent = silent)
    }

    fun refreshIfNeededOnReturn() {
        if (!Account.signedIn) return
        val stale = System.currentTimeMillis() - loadedAtMs > 4_000L
        if (cloudSections.isEmpty() && !loading) {
            loadInternal(isRefresh = false)
        } else if (stale && !loading && !refreshing) {
            loadInternal(isRefresh = true, silent = true)
        }
    }

    fun search(newQuery: String) {
        val cleaned = newQuery
        if (cleaned == query && loadedAtMs > 0L) return
        query = cleaned
        if (!Account.signedIn) return
        loadInternal(isRefresh = false)
    }

    fun updateFilter(next: HistoryFilter) {
        filter = next
    }

    fun loadMore() {
        val token = continuation ?: return
        if (!Account.signedIn || loading || loadingMore) return
        moreJob?.cancel()
        loadingMore = true
        moreJob = scope.launch {
            runCatching { InnerTube.fetchHistoryContinuation(token) }
                .onSuccess { page ->
                    continuation = page.continuation
                    cloudSections = appendSectionsMerged(cloudSections, page.sections)
                    loadingMore = false
                }
                .onFailure {
                    if (it is CancellationException) throw it
                    loadingMore = false
                }
        }
    }

    fun removeEntry(entry: HistoryEntry) {
        val id = entry.video.id
        removedIds[id] = true
        WatchHistory.remove(id)
        ResumeStore.remove(id)
        cloudSections = cloudSections.mapNotNull { sec ->
            val kept = sec.entries.filter { it.video.id != id }
            if (kept.isEmpty()) null else sec.copy(entries = kept)
        }
        showBanner("Removed from watch history")
        val token = entry.removeToken
        if (Account.signedIn && !token.isNullOrBlank()) {
            scope.launch(Dispatchers.IO) {
                runCatching { InnerTube.removeFromWatchHistory(token) }
            }
        }
    }

    fun removeByVideo(video: VideoItem) {
        val matching = cloudSections
            .asSequence()
            .flatMap { it.entries.asSequence() }
            .firstOrNull { it.video.id == video.id }
            ?: WatchHistory.entries.firstOrNull { it.video.id == video.id }
            ?: HistoryEntry(video = video)
        removeEntry(matching)
    }

    fun clearLocal() {
        WatchHistory.clear()
        ResumeStore.clear()
        if (!Account.signedIn) {
            cloudSections = emptyList()
        }
        showBanner("Cleared local watch history")
    }

    fun reset() {
        loadJob?.cancel()
        moreJob?.cancel()
        cloudSections = emptyList()
        continuation = null
        query = ""
        filter = HistoryFilter.ALL
        loading = false
        refreshing = false
        loadingMore = false
        error = null
        loadedAtMs = 0L
        removedIds.clear()
    }

    /**
     * Merges signed-in cloud `FEhistory` with the last 10 minutes of local watches (under "Today")
     * and enriches every entry with the freshest local [ResumeStore] red progress bar.
     * Falls back seamlessly to date-grouped local [WatchHistory] when signed out.
     */
    fun mergedSections(
        localEntries: List<HistoryEntry>,
        resumePositions: Map<String, Pair<Long, Long>>,
        ignoreFilterAndQuery: Boolean = false,
    ): List<HistorySection> {
        val activeFilter = if (ignoreFilterAndQuery) HistoryFilter.ALL else filter
        val q = if (ignoreFilterAndQuery) "" else query.trim().lowercase()

        fun progressFor(id: String, cloudPct: Float?): Float? {
            val pair = resumePositions[id]
            val local = if (pair != null && pair.second > 0L) {
                (pair.first.toFloat() / pair.second.toFloat()).coerceIn(0f, 1f)
            } else null
            return local ?: cloudPct
        }

        fun matches(entry: HistoryEntry): Boolean {
            if (removedIds[entry.video.id] == true) return false
            val matchesFilter = when (activeFilter) {
                HistoryFilter.ALL -> true
                HistoryFilter.VIDEOS -> entry.type == HistoryEntryType.VIDEO
                HistoryFilter.SHORTS -> entry.type == HistoryEntryType.SHORT
                HistoryFilter.MUSIC -> entry.type == HistoryEntryType.MUSIC
            }
            if (!matchesFilter) return false
            if (q.isNotEmpty() && !Account.signedIn) {
                val hayTitle = entry.video.title.lowercase()
                val hayCh = entry.video.channel.lowercase()
                if (!hayTitle.contains(q) && !hayCh.contains(q)) return false
            } else if (q.isNotEmpty()) {
                // Local-recent entries merged atop a search query should also match the active search query.
                // (Cloud entries returned by FEhistory(query=...) are already server-filtered.)
            }
            return true
        }

        if (!Account.signedIn) {
            return WatchHistory.groupedSections(
                query = if (ignoreFilterAndQuery) null else query,
                filter = activeFilter,
            ).mapNotNull { sec ->
                val kept = sec.entries.filter { removedIds[it.video.id] != true }.map { e ->
                    e.copy(watchedPercent = progressFor(e.video.id, e.watchedPercent))
                }
                if (kept.isEmpty()) null else sec.copy(entries = kept)
            }
        }

        val now = System.currentTimeMillis()
        val recentLocal = localEntries.filter { e ->
            now - e.watchedAtMs <= LOCAL_MERGE_WINDOW_MS &&
                removedIds[e.video.id] != true &&
                (q.isEmpty() || e.video.title.lowercase().contains(q) || e.video.channel.lowercase().contains(q))
        }
        val tokenById = HashMap<String, String>()
        cloudSections.forEach { sec ->
            sec.entries.forEach { e ->
                if (!e.removeToken.isNullOrBlank()) tokenById[e.video.id] = e.removeToken
            }
        }

        val recentTopIds = recentLocal.mapTo(HashSet()) { it.video.id }
        val result = mutableListOf<HistorySection>()
        val seenGlobal = HashSet<String>()

        // Build "Today" header merging un-indexed recent local entries cleanly at the very top.
        val firstSection = cloudSections.firstOrNull()
        val firstIsToday = firstSection?.dateHeader.equals("Today", ignoreCase = true)

        val todayCombined = mutableListOf<HistoryEntry>()
        recentLocal.forEach { local ->
            val enriched = local.copy(
                watchedPercent = progressFor(local.video.id, local.watchedPercent),
                removeToken = local.removeToken ?: tokenById[local.video.id],
            )
            if (matches(enriched) && seenGlobal.add(enriched.video.id)) {
                todayCombined += enriched
            }
        }

        if (firstIsToday && firstSection != null) {
            firstSection.entries.forEach { e ->
                if (e.video.id !in recentTopIds && seenGlobal.add(e.video.id)) {
                    val enriched = e.copy(watchedPercent = progressFor(e.video.id, e.watchedPercent))
                    if (matches(enriched)) todayCombined += enriched
                }
            }
        }
        if (todayCombined.isNotEmpty()) {
            result += HistorySection(dateHeader = "Today", entries = todayCombined)
        }

        cloudSections.forEachIndexed { idx, sec ->
            if (idx == 0 && firstIsToday) return@forEachIndexed
            val kept = sec.entries.mapNotNull { e ->
                if (!seenGlobal.add(e.video.id)) return@mapNotNull null
                val enriched = e.copy(watchedPercent = progressFor(e.video.id, e.watchedPercent))
                if (matches(enriched)) enriched else null
            }
            if (kept.isNotEmpty()) result += sec.copy(entries = kept)
        }
        return result
    }

    fun shelfEntries(
        localEntries: List<HistoryEntry>,
        resumePositions: Map<String, Pair<Long, Long>>,
    ): List<HistoryEntry> =
        mergedSections(localEntries, resumePositions, ignoreFilterAndQuery = true)
            .asSequence()
            .flatMap { it.entries.asSequence() }
            .distinctBy { it.video.id }
            .take(20)
            .toList()

    private fun loadInternal(isRefresh: Boolean, silent: Boolean = false) {
        loadJob?.cancel()
        moreJob?.cancel()
        loadingMore = false
        if (isRefresh && !silent) refreshing = true else if (!silent) loading = true
        error = null
        val q = query.trim().ifBlank { null }
        loadJob = scope.launch {
            runCatching { InnerTube.fetchHistory(query = q) }
                .onSuccess { page ->
                    cloudSections = page.sections.mapNotNull { sec ->
                        val kept = sec.entries.filter { removedIds[it.video.id] != true }
                        if (kept.isEmpty()) null else sec.copy(entries = kept)
                    }
                    continuation = page.continuation
                    loadedAtMs = System.currentTimeMillis()
                    loading = false
                    refreshing = false
                    error = null
                }
                .onFailure { t ->
                    if (t is CancellationException) throw t
                    loading = false
                    refreshing = false
                    if (cloudSections.isEmpty()) {
                        error = YouTube.friendlyError(t)
                    }
                }
        }
    }

    private fun appendSectionsMerged(
        existing: List<HistorySection>,
        incoming: List<HistorySection>,
    ): List<HistorySection> {
        if (incoming.isEmpty()) return existing
        val out = existing.toMutableList()
        val seen = existing.flatMap { it.entries }.mapTo(HashSet()) { it.video.id }
        incoming.forEach { sec ->
            val uniqueEntries = sec.entries.filter {
                removedIds[it.video.id] != true && seen.add(it.video.id)
            }
            if (uniqueEntries.isEmpty()) return@forEach
            val last = out.lastOrNull()
            if (last != null && (sec.dateHeader.isBlank() || sec.dateHeader.equals(last.dateHeader, ignoreCase = true))) {
                out[out.lastIndex] = last.copy(entries = last.entries + uniqueEntries)
            } else {
                out += sec.copy(entries = uniqueEntries)
            }
        }
        return out
    }

    private fun showBanner(message: String) {
        bannerJob?.cancel()
        bannerMessage = message
        bannerJob = scope.launch {
            delay(2_400L)
            if (bannerMessage == message) bannerMessage = null
        }
    }
}

/** Crisp YouTube red watched progress bar rendered along the bottom edge of History thumbnails. */
@Composable
fun HistoryProgressBar(progress: Float?, modifier: Modifier = Modifier) {
    val pct = progress?.takeIf { it > 0.01f }?.coerceIn(0.02f, 1f) ?: return
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(3.dp)
            .background(Color.White.copy(alpha = 0.34f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(pct)
                .fillMaxHeight()
                .background(YoutubeProgressRed),
        )
    }
}

@Composable
fun HistoryScreen(
    historyState: HistoryFeedState,
    player: PlayerState,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenShorts: (VideoItem) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val view = LocalView.current
    val focusManager = LocalFocusManager.current
    val listState = rememberLazyListState()
    val localEntries = WatchHistory.entries
    val resumePositions = ResumeStore.positions
    val paused = WatchHistorySettings.paused
    val signedIn = Account.signedIn

    var searchInput by remember { mutableStateOf(historyState.query) }
    var menuExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(signedIn) {
        if (signedIn) historyState.ensureLoaded()
    }

    // Debounce search query cleanly without spamming InnerTube on every keystroke.
    LaunchedEffect(searchInput) {
        if (searchInput == historyState.query) return@LaunchedEffect
        delay(360)
        historyState.search(searchInput)
    }

    val sections = remember(
        historyState.cloudSections,
        historyState.filter,
        historyState.query,
        localEntries,
        resumePositions.toMap(),
        signedIn,
        historyState.removedIds.size,
    ) {
        historyState.mergedSections(localEntries, resumePositions)
    }

    // Infinite scroll near bottom of the list.
    val nearEnd by remember {
        derivedStateOf {
            val info = listState.layoutInfo
            val lastVisible = info.visibleItemsInfo.lastOrNull()?.index ?: 0
            info.totalItemsCount > 0 && lastVisible >= info.totalItemsCount - 4
        }
    }
    LaunchedEffect(nearEnd, historyState.hasMore, historyState.loadingMore) {
        if (nearEnd && historyState.hasMore && !historyState.loadingMore) {
            historyState.loadMore()
        }
    }

    val openEntry: (HistoryEntry) -> Unit = { entry ->
        if (entry.type == HistoryEntryType.SHORT) {
            onOpenShorts(entry.video)
        } else {
            player.openWithHistoryResume(
                item = entry.video,
                watchedPercent = entry.watchedPercent,
                isMusic = entry.type == HistoryEntryType.MUSIC,
            )
        }
    }

    val menu = LocalVideoMenu.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        // ── Official YouTube History Top Bar + Search + Filter Chips ──
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(c.background.copy(alpha = 0.96f))
                .statusBarsPadding()
                .padding(bottom = 8.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = c.onBackground)
                }
                Text(
                    text = "History",
                    color = c.onBackground,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = "History options", tint = c.onBackground)
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                    ) {
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (paused) "Resume watch history" else "Pause watch history",
                                    fontWeight = FontWeight.Medium,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    if (paused) Icons.Rounded.PlayCircleOutline else Icons.Rounded.PauseCircleOutline,
                                    null,
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                WatchHistorySettings.togglePaused()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("Clear local history", fontWeight = FontWeight.Medium) },
                            leadingIcon = { Icon(Icons.Rounded.History, null) },
                            onClick = {
                                menuExpanded = false
                                historyState.clearLocal()
                            },
                        )
                    }
                }
            }

            // Rounded search bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(42.dp)
                    .clip(RoundedCornerShape(21.dp))
                    .background(c.surfaceContainerHigh)
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Rounded.Search,
                    contentDescription = null,
                    tint = c.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (searchInput.isEmpty()) {
                        Text(
                            text = "Search watch history",
                            color = c.onSurfaceVariant,
                            fontSize = 14.sp,
                        )
                    }
                    BasicTextField(
                        value = searchInput,
                        onValueChange = { searchInput = it },
                        singleLine = true,
                        textStyle = TextStyle(color = c.onBackground, fontSize = 14.sp),
                        cursorBrush = SolidColor(c.primary),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                historyState.search(searchInput)
                            },
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (searchInput.isNotEmpty()) {
                    IconButton(
                        onClick = {
                            searchInput = ""
                            historyState.search("")
                        },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Clear search", tint = c.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Filter chips row: All | Videos | Shorts | Music
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HistoryFilter.entries.forEach { chip ->
                    val selected = historyState.filter == chip
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) c.onBackground else c.surfaceContainerHigh)
                            .clickable {
                                view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                historyState.updateFilter(chip)
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = chip.label,
                            color = if (selected) c.background else c.onBackground,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            if (paused) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surfaceContainer)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Watch history is paused",
                        color = c.onSurfaceVariant,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "Turn on",
                        color = c.primary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { WatchHistorySettings.setPaused(false) }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
        }

        // ── Body: Date-grouped Watch History + Pull-to-Refresh + Infinite Scroll ──
        Box(Modifier.weight(1f).fillMaxWidth()) {
            BarPullRefresh(
                refreshing = historyState.refreshing,
                onRefresh = { historyState.refresh() },
                enabled = signedIn,
            ) {
                when {
                    signedIn && historyState.loading && sections.isEmpty() -> {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(strokeWidth = 2.5.dp)
                        }
                    }
                    sections.isEmpty() -> {
                        val emptyText = when {
                            historyState.error != null && signedIn -> historyState.error!!
                            searchInput.isNotBlank() -> "No history videos matching \"$searchInput\"."
                            historyState.filter != HistoryFilter.ALL -> "No ${historyState.filter.label.lowercase()} in your history yet."
                            signedIn -> "Your watch history is empty."
                            else -> "Videos you watch on GYTube appear here."
                        }
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(horizontal = 32.dp),
                            ) {
                                Text(
                                    text = emptyText,
                                    color = c.onSurfaceVariant,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                                if (signedIn && historyState.error != null) {
                                    Spacer(Modifier.height(12.dp))
                                    PillButton("Try again", { historyState.refresh() })
                                }
                            }
                        }
                    }
                    else -> {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(
                                top = 4.dp,
                                bottom = contentPadding.calculateBottomPadding() + 24.dp,
                            ),
                            modifier = Modifier.fillMaxSize(),
                        ) {
                            sections.forEachIndexed { sIdx, sec ->
                                item(
                                    key = "hsec_${sIdx}_${sec.dateHeader}",
                                    contentType = "historyDateHeader",
                                ) {
                                    Text(
                                        text = sec.dateHeader.ifBlank { "Recent" },
                                        color = c.onBackground,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                                    )
                                }

                                val shorts = if (historyState.filter == HistoryFilter.ALL || historyState.filter == HistoryFilter.SHORTS) {
                                    sec.entries.filter { it.type == HistoryEntryType.SHORT }
                                } else emptyList()

                                val regularVideos = if (historyState.filter == HistoryFilter.SHORTS) {
                                    emptyList()
                                } else {
                                    sec.entries.filter { it.type != HistoryEntryType.SHORT }
                                }

                                if (shorts.isNotEmpty()) {
                                    item(
                                        key = "hshorts_${sIdx}_${sec.dateHeader}",
                                        contentType = "historyShortsShelf",
                                    ) {
                                        HistoryShortsRow(
                                            shorts = shorts,
                                            onOpenShort = { openEntry(it) },
                                        )
                                    }
                                }

                                items(
                                    items = regularVideos,
                                    key = { "hrow_${sIdx}_${it.video.id}" },
                                    contentType = { "historyVideoRow" },
                                ) { entry ->
                                    HistoryVideoRow(
                                        entry = entry,
                                        onClick = { openEntry(entry) },
                                        onMenu = { menu(entry.video) },
                                    )
                                }
                            }

                            if (historyState.loadingMore) {
                                item(key = "historyLoadingMore", contentType = "spinner") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 18.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(24.dp),
                                            strokeWidth = 2.4.dp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = historyState.bannerMessage != null,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = contentPadding.calculateBottomPadding() + 18.dp),
            ) {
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
}

@Composable
private fun HistoryVideoRow(
    entry: HistoryEntry,
    onClick: () -> Unit,
    onMenu: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val video = entry.video
    val anchor = rememberVideoAnchor(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(pressedScale = 0.99f, onLongClick = onMenu, onClick = { anchor.play(onClick) })
            .padding(start = 16.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            modifier = Modifier
                .width(144.dp)
                .aspectRatio(16f / 9f)
                .videoAnchor(anchor)
                .clip(RoundedCornerShape(10.dp)),
        ) {
            Thumbnail(
                url = video.thumbnail,
                modifier = Modifier.fillMaxSize(),
                radius = 10,
                videoId = video.id,
            )
            DurationPill(
                seconds = video.durationSec,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 5.dp, bottom = 6.dp),
                small = true,
                live = video.live,
            )
            HistoryProgressBar(
                progress = entry.watchedPercent,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = video.title,
                color = c.onBackground,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                lineHeight = 18.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            val metaParts = buildList {
                if (video.channel.isNotBlank()) add(video.channel)
                if (video.views >= 0) add(historyViewsText(video.views))
            }
            if (metaParts.isNotEmpty()) {
                Text(
                    text = metaParts.joinToString(" • "),
                    color = c.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(
            onClick = onMenu,
            modifier = Modifier.size(34.dp),
        ) {
            Icon(
                Icons.Rounded.MoreVert,
                contentDescription = "More options",
                tint = c.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun HistoryShortsRow(
    shorts: List<HistoryEntry>,
    onOpenShort: (HistoryEntry) -> Unit,
    onMenuEntry: ((HistoryEntry) -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
        Text(
            text = "Shorts",
            color = c.onSurfaceVariant,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(shorts, key = { "hs_${it.video.id}" }, contentType = { "historyShortCard" }) { entry ->
                val v = entry.video
                val itemMenu = LocalVideoMenu.current
                Box(
                    modifier = Modifier
                        .width(114.dp)
                        .height(198.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(c.surfaceContainerHigh)
                        .pressable(
                            pressedScale = 0.97f,
                            onLongClick = { onMenuEntry?.invoke(entry) ?: itemMenu(v) },
                            onClick = { onOpenShort(entry) },
                        ),
                ) {
                    ResolvedThumbnail(
                        url = v.thumbnail,
                        videoId = v.id,
                        portrait = true,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.55f to Color.Transparent,
                                    1f to Color.Black.copy(alpha = 0.78f),
                                ),
                            ),
                    )
                    IconButton(
                        onClick = { onMenuEntry?.invoke(entry) ?: itemMenu(v) },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(2.dp)
                            .size(28.dp),
                    ) {
                        Icon(Icons.Rounded.MoreVert, "More", tint = Color.White, modifier = Modifier.size(16.dp))
                    }
                    Text(
                        text = v.title,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = 15.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(8.dp),
                    )
                }
            }
        }
    }
}

private fun historyViewsText(views: Long): String = when {
    views >= 1_000_000_000L -> String.format(java.util.Locale.US, "%.1fB views", views / 1_000_000_000.0).replace(".0B", "B")
    views >= 1_000_000L -> String.format(java.util.Locale.US, "%.1fM views", views / 1_000_000.0).replace(".0M", "M")
    views >= 1_000L -> String.format(java.util.Locale.US, "%.1fK views", views / 1_000.0).replace(".0K", "K")
    else -> "$views views"
}
