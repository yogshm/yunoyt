package com.yuno

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import java.lang.ref.WeakReference
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.height
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.yuno.icons.YunoIcons
import com.yuno.icons.SfIcons

class MainActivity : ComponentActivity() {
    private val notificationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private var pipController: PipController? = null
    private var pipPlayer: PlayerState? = null
    private var pipActionReceiver: BroadcastReceiver? = null

    internal fun attachPipSession(controller: PipController, player: PlayerState) {
        pipController = controller
        pipPlayer = player
    }

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // The system fades the splash out after the first frame, so the mark
            // stays up after the page is already drawn. Removing it is the whole
            // exit: nothing is held, and the page shows as soon as it is ready.
            splashScreen.setOnExitAnimationListener { it.remove() }
        }
        AppLanguage.refresh()
        // One window at a time (one player, one video texture): a newer one closes the one before.
        // That's a bubble opened while the app is open, or the app opened from Home while it sits
        // in a bubble (the bubble then goes away). Its task goes too, so Recents keeps no stale card;
        // PlaybackService.onTaskRemoved sees this window still open and plays on.
        current?.get()?.takeIf { it !== this && !it.isFinishing }?.finishAndRemoveTask()
        current = WeakReference(this)
        enableEdgeToEdge()
        // Request the highest supported refresh rate matching current physical resolution (e.g., 120Hz LTPO).
        runCatching {
            val activeDisplay = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
            if (activeDisplay != null) {
                val currentMode = activeDisplay.mode
                val bestMode = activeDisplay.supportedModes
                    .filter { it.physicalWidth == currentMode.physicalWidth && it.physicalHeight == currentMode.physicalHeight }
                    .maxByOrNull { it.refreshRate }
                if (bestMode != null && bestMode.refreshRate > currentMode.refreshRate) {
                    val lp = window.attributes
                    lp.preferredDisplayModeId = bestMode.modeId
                    window.attributes = lp
                }
            }
        }
        // The media notification (and its lock-screen controls) needs this on Android 13+.
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val ps = pipPlayer ?: return
                when (intent?.action) {
                    PipController.ACTION_PIP_PREV -> ps.pipPreviousOrRewind()
                    PipController.ACTION_PIP_TOGGLE -> ps.togglePlay()
                    PipController.ACTION_PIP_NEXT -> ps.playNextUp()
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(PipController.ACTION_PIP_PREV)
            addAction(PipController.ACTION_PIP_TOGGLE)
            addAction(PipController.ACTION_PIP_NEXT)
        }
        ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        pipActionReceiver = receiver

        if (!DeepLinks.takeFrom(intent)) {
            NewVideos.takeVideo(intent)?.let { NewVideos.opening = it }
        }
        setContent { YunoTheme { YunoApp() } }
    }

    /** A new-video notification or YouTube link tapped while this window is open (singleTask). */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (!DeepLinks.takeFrom(intent)) {
            NewVideos.takeVideo(intent)?.let { NewVideos.opening = it }
        }
    }

    override fun onStart() {
        super.onStart()
        com.yuno.update.AppUpdater.checkOnLaunchIfDue()
    }

    override fun onResume() {
        super.onResume()
        com.yuno.update.AppUpdater.onHostResumed(this)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            pipController?.handleUserLeaveHint()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pipController?.handleModeChanged(isInPictureInPictureMode) {
            pipPlayer?.controller?.pause()
        }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (pipController?.active != true && FullscreenVolumeKeys.dispatchKeyEvent(event)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onDestroy() {
        pipActionReceiver?.let { runCatching { unregisterReceiver(it) } }
        pipActionReceiver = null
        pipController = null
        pipPlayer = null
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    companion object {
        private var current: WeakReference<MainActivity>? = null

        /** The task of the app's open window; null when there's none (closed, or on its way out). */
        fun openTaskId(): Int? = current?.get()?.takeUnless { it.isFinishing || it.isDestroyed }?.taskId
    }
}

/**
 * The four tabs. Each glyph fills a different share of its box - [YunoIcons.Home]
 * covers about half of it, while the SF Symbols and font-drawn
 * [YunoIcons.TabLibrary] cover three quarters - so [iconScale] shrinks the
 * other three to Home's optical area instead of letting them run to the edges.
 */
enum class Tab(val label: String, val icon: ImageVector, val selectedIcon: ImageVector, val iconScale: Float = 1f) {
    Home("Home", YunoIcons.Home, YunoIcons.Home),
    Shorts("Shorts", SfIcons.Shorts, SfIcons.Shorts, 0.85f),
    Music("Music", Icons.Rounded.LibraryMusic, Icons.Rounded.LibraryMusic, 0.90f),
    Subscriptions("Subs", SfIcons.Subscriptions, SfIcons.Subscriptions, 1.08f),
    Library("You", YunoIcons.TabLibrary, YunoIcons.TabLibrary, 0.84f),
}

@Composable
fun YunoApp() {
    val c = MaterialTheme.colorScheme
    var onboardingDone by remember { mutableStateOf(Onboarding.completed) }
    var signingIn by remember { mutableStateOf(false) }
    // First launch: finish setup before the tabs / player / feeds start.
    if (!onboardingDone) {
        OnboardingScreen(
            onFinished = { onboardingDone = true },
            onSignIn = { signingIn = true },
        )
        if (signingIn) {
            SignInScreen(
                onDone = { signingIn = false },
                onCancel = { signingIn = false },
            )
        }
        return
    }
    val player = rememberPlayerState()
    val scope = rememberCoroutineScope()
    val search = remember { SearchState(scope) }
    var searchFilterAnchor by remember { mutableStateOf(Rect.Zero) }
    val searchChipScroll = rememberChipFoldScrollConnection()
    LaunchedEffect(search.showingResults) {
        if (!search.showingResults) searchChipScroll.expand()
    }
    val appContext = LocalContext.current.applicationContext
    val lib = remember { LibraryData(scope, appContext) }
    LaunchedEffect(Account.signedIn) { if (Account.signedIn) lib.warmUp() }
    // BitChord's one back stack. Pushed pages (search, settings, a playlist, a
    // channel) sit on it; a tab is what is left when the stack is empty.
    val navigator = remember { AppNavigator(detailDepth = { 0 }, popDetail = { false }, clearDetails = {}) }
    var settingsQuery by rememberSaveable { mutableStateOf("") }
    val homePull = remember { BarPullRefreshState() }
    val subscriptionsPull = remember { BarPullRefreshState() }
    val libraryPull = remember { BarPullRefreshState() }
    val channelStates = remember { mutableMapOf<String, ChannelState>() }
    val playlistFeeds = remember { mutableMapOf<String, FeedState>() }
    val playlistGrid = remember { mutableStateMapOf<String, Boolean>() }
    val pageStates = rememberSaveableStateHolder()
    val pageKeysSeen = remember { mutableSetOf<String>() }
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    // Shorts: its own feed and players; ‹ (and Back) return to the tab it was opened from.
    // One per process (YunoApplication), so its bank keeps filling with no window open.
    val shorts = (LocalContext.current.applicationContext as YunoApplication).shorts
    val host = LocalContext.current as Activity
    val windowLayout = rememberWindowLayout(host)
    val wide = windowLayout.wide
    DisposableEffect(shorts) { onDispose { if (!host.isChangingConfigurations) shorts.leave() } }
    var shortsFrom by rememberSaveable { mutableStateOf(Tab.Home) }
    var shortsBackTo by rememberSaveable { mutableStateOf<String?>(null) }
    var shortsListOnTab by rememberSaveable { mutableStateOf(false) }
    // A short opened from search, a channel, or a playlist. The stack stays, so Back
    // returns to that page; this only hides it while the short is on screen.
    var shortsCovering by rememberSaveable { mutableStateOf(false) }
    fun shownRoute(): AppRoute? = if (shortsCovering) null else navigator.visibleRoute()
    fun shownEntry(): RouteEntry? = if (shortsCovering) null else navigator.visibleEntry()
    fun dropStack() {
        navigator.clear()
        shortsCovering = false
        shortsListOnTab = false
        shortsBackTo = null
    }
    LaunchedEffect(NewVideos.opening) {
        val video = NewVideos.opening ?: return@LaunchedEffect
        NewVideos.opening = null
        dropStack()
        if (tab == Tab.Shorts) tab = shortsFrom
        player.open(video)
    }
    LaunchedEffect(AppRoute.Settings in navigator) {
        if (AppRoute.Settings !in navigator) settingsQuery = ""
    }
    val livePageKeys = navigator.entries.map { AppDestination.Route(it).key }
    LaunchedEffect(livePageKeys) {
        val gone = pageKeysSeen.filter { it !in livePageKeys }
        gone.forEach(pageStates::removeState)
        pageKeysSeen.removeAll(gone.toSet())
    }
    // Bumped when the already-selected tab is tapped; that tab's list scrolls to the top.
    val scrollToTop = remember { mutableStateMapOf<Tab, Int>() }
    val reduced = rememberReducedMotion()
    val playerDock = remember { PlayerDock() }
    var showNowPlaying by remember { mutableStateOf(false) }
    LaunchedEffect(com.yuno.music.MusicNavBridge.pendingCollection, com.yuno.music.MusicNavBridge.pendingArtist) {
        if (com.yuno.music.MusicNavBridge.pendingCollection != null ||
            com.yuno.music.MusicNavBridge.pendingArtist != null
        ) {
            showNowPlaying = false
            player.expanded = false
            dropStack()
            tab = Tab.Music
        }
    }
    val playerSheetMotion = remember {
        PlayerSheetMotion(
            scope = scope,
            dock = playerDock,
            shown = { showNowPlaying },
            setShown = { up ->
                showNowPlaying = up
                player.expanded = up
            },
            endLaunch = {
                player.openingFromPage = false
                playerDock.finishLaunch()
            },
        )
    }
    val activeDock = playerDock
    val playerPull = playerSheetMotion.takeIf { !reduced }
    // Known before the sheet exists, so a pull starts at the bottom instead of
    // flashing the page fully open and then clearing it.
    playerSheetMotion.windowInfo = androidx.compose.ui.platform.LocalWindowInfo.current
    LaunchedEffect(player.current?.id) { HeldFrame.clear() }
    LaunchedEffect(HeldFrame.token) {
        if (HeldFrame.image != null) {
            kotlinx.coroutines.delay(250L)
            HeldFrame.clear()
        }
    }

    // The screen stays on while a video plays
    val rootView = LocalView.current
    DisposableEffect(player.isPlaying, shorts.playing) {
        rootView.keepScreenOn = player.isPlaying || shorts.playing
        onDispose { rootView.keepScreenOn = false }
    }

    // Opening the player drops any text focus (the search field behind it), so the keyboard
    // can't come back over the video. The page stays put, so closing the player returns to it.
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    LaunchedEffect(player.expanded) {
        if (player.expanded) {
            focusManager.clearFocus(force = true)
            keyboard?.hide()
        }
    }

    // Off screen: after ~2 s of background playback the video track drops; quick switches keep video loaded.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> if (!host.isChangingConfigurations) {
                    AutoplayEngine.isAppInForeground = false
                    player.cancelAutoplayCountdown(rememberDismissal = false)
                    player.setBackground(true); shorts.setForeground(false)
                }
                androidx.lifecycle.Lifecycle.Event.ON_START -> {
                    AutoplayEngine.isAppInForeground = true
                    player.setBackground(false); shorts.setForeground(true)
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    player.reassertVideoSurface()
                    if (Account.signedIn) lib.watchHistory.refreshIfNeededOnReturn()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // floatingBarInsets + NAV_BAR_LIFT: the system bar, never less than a
    // gesture inset, then 6 dp more.
    val stackBottom = navBottom.coerceAtLeast(GestureBarFloor) + NavBarLift
    var optionsFor by remember { mutableStateOf<VideoItem?>(null) }
    var optionsHeld by remember { mutableStateOf<HeldItem?>(null) }
    // On Shorts the app's video waits, paused, out of sight (no mini-player).
    LaunchedEffect(ShortsSetting.isVisible, tab) {
        if (!ShortsSetting.isVisible && tab == Tab.Shorts) tab = Tab.Home
    }
    // A video opened from a page keeps the mini player off until that open settles,
    // or until a dismiss is already on its way into the slot.
    val hideMini = player.openingFromPage && !playerSheetMotion.isClosing
    val showMini = player.current != null && tab != Tab.Shorts && !hideMini
    val floatingMiniState = rememberFloatingMiniPlayerState()
    LaunchedEffect(player.current == null) {
        if (player.current == null) floatingMiniState.reset()
    }
    // A channel page reports the colour its wash settles into, for the bottom fade.
    var channelFoot by remember { mutableStateOf<Color?>(null) }
    val contentPadding = if (wide) {
        PaddingValues(bottom = stackBottom + 16.dp)
    } else {
        PaddingValues(bottom = ListBottomIdle)
    }
    val railStart = WindowInsets.safeDrawing.only(WindowInsetsSides.Start).asPaddingValues()
        .calculateStartPadding(LayoutDirection.Ltr)
    val showRail = wide && tab != Tab.Shorts
    val pagesStart = if (showRail) RailWidth + railStart else 0.dp

    // Fullscreen is whenever the open player is shown in landscape (rotation or button).
    val activity = LocalContext.current as Activity
    val orientation = rememberOrientationController(activity as ComponentActivity)
    val playerOpen = showNowPlaying && player.current != null
    LaunchedEffect(playerOpen) {
        AutoplayEngine.isPlayerExpanded = playerOpen
        if (!playerOpen) player.cancelAutoplayCountdown(rememberDismissal = false)
    }
    val config = LocalConfiguration.current
    val windowLandscape = config.orientation == Configuration.ORIENTATION_LANDSCAPE
    val landscape = remember(windowLandscape, config.screenWidthDp, config.screenHeightDp, config.densityDpi, orientation.multiWindow) {
        if (!orientation.multiWindow && activity.onSquareScreen()) activity.turnedSideways() else windowLandscape
    }
    orientation.Bind(playerOpen, landscape)
    val pip = remember(activity) { PipController(activity) }
    val isInPip by pip.isInPipMode.collectAsState()
    SideEffect { (activity as? MainActivity)?.attachPipSession(pip, player) }
    // Closing the picture-in-picture window pauses (expanding it just comes back).
    pip.Bind(onClosed = { player.controller?.pause() })
    val shouldAutoEnterPip = AutoPip.on &&
        player.playbackMode == PlaybackMode.VIDEO &&
        player.current != null &&
        player.isPlaying &&
        tab != Tab.Shorts
    pip.SyncParams(
        autoEnter = shouldAutoEnterPip,
        isPlaying = player.isPlaying,
        width = player.videoWidth,
        height = player.videoHeight,
        fallbackAspect = player.videoAspect,
    )
    // The PiP window can be any shape: hold whatever was showing when it opened.
    val fullscreenBeforePip = remember { mutableStateOf(false) }
    val tabletop = windowLayout.tabletopY != null && playerOpen && !isInPip
    val showFullscreen = !tabletop && if (isInPip) fullscreenBeforePip.value else orientation.showsFullscreen(playerOpen, landscape)
    SideEffect { if (!isInPip) fullscreenBeforePip.value = showFullscreen }
    LaunchedEffect(showFullscreen, windowLandscape) {
        player.fullscreen = showFullscreen
        player.reassertVideoSurface()
    }
    SystemBarsHidden(showFullscreen || tabletop)
    // A vertical video's fullscreen stays upright (Fullscreen.kt).
    fun toggleFullscreen() = if (showFullscreen) orientation.exitFullscreen() else orientation.enterFullscreen(vertical = player.videoAspect < 1f)

    fun showChannel(url: String) {
        player.expanded = false
        showNowPlaying = false
        navigator.push(AppRoute.Channel(url))
    }

    fun openShorts(list: ShortsList) {
        val route = navigator.visibleRoute()
        shortsBackTo = (route as? AppRoute.Channel)?.url
        shortsListOnTab = tab == Tab.Shorts && !shortsCovering
        shorts.openList(list)
        if (tab != Tab.Shorts) { shortsFrom = tab; tab = Tab.Shorts }
        // Leave search, the channel, and anything under them on the stack.
        shortsCovering = navigator.entries.isNotEmpty()
    }

    fun leaveShorts() {
        val backToChannelOnTab = shortsListOnTab
        val back = shortsBackTo
        shortsBackTo = null
        shortsListOnTab = false
        shortsCovering = false
        when {
            // A channel opened over the Shorts tab: the short was its list, and the channel is still underneath.
            backToChannelOnTab && back != null -> {
                if ((navigator.visibleRoute() as? AppRoute.Channel)?.url != back) showChannel(back)
                shorts.cover(true)
                shorts.closeList()
            }
            else -> tab = shortsFrom
        }
    }

    LaunchedEffect(DeepLinks.pending) {
        val link = DeepLinks.pending ?: return@LaunchedEffect
        DeepLinks.pending = null
        when (link) {
            is YouTubeLink.Video -> {
                dropStack()
                if (tab == Tab.Shorts) tab = shortsFrom
                player.openDeepLink(link)
            }
            is YouTubeLink.Short -> {
                dropStack()
                val item = VideoItem(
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
                openShorts(ShortsList(listOf(item), 0, null))
            }
            is YouTubeLink.Playlist -> {
                dropStack()
                if (tab == Tab.Shorts) tab = shortsFrom
                player.expanded = false
                showNowPlaying = false
                navigator.push(AppRoute.Playlist(PlaylistRef(link.playlistId, "", null, null)))
            }
            is YouTubeLink.Channel -> {
                dropStack()
                if (tab == Tab.Shorts) tab = shortsFrom
                player.expanded = false
                showNowPlaying = false
                navigator.push(AppRoute.Channel(link.url))
            }
        }
    }

    // One step back, from anywhere: the page on top of the stack, then any tab
    // but Home back to Home. Settings with a search typed in clears that first.
    // The gesture and the bar's back button both come here.
    val canGoBack = navigator.entries.isNotEmpty() || tab != Tab.Home
    val goBack: () -> Unit = {
        if (shortsCovering) leaveShorts()
        else when (val route = navigator.visibleRoute()) {
            AppRoute.Settings -> if (settingsQuery.isNotEmpty()) settingsQuery = "" else navigator.pop()
            AppRoute.Search -> if (search.swallowBack() || search.returnToResults()) Unit else navigator.pop()
            is AppRoute.Channel -> {
                val channel = channelStates[route.url]
                if (channel?.searchOpen == true) channel.closeSearch() else navigator.pop()
            }
            null -> if (tab == Tab.Shorts) leaveShorts() else tab = Tab.Home
            else -> navigator.pop()
        }
    }
    BackHandler(enabled = showNowPlaying) {
        if (reduced) showNowPlaying = false else playerSheetMotion.close()
    }
    BackHandler(enabled = !showNowPlaying && canGoBack, onBack = goBack)
    BackHandler(enabled = signingIn) { signingIn = false }
    BackHandler(enabled = tab == Tab.Shorts && shorts.commentsOpen) { shorts.commentsOpen = false }
    // Registered last so it wins: in fullscreen, Back returns to the portrait player first.
    BackHandler(enabled = showFullscreen) { orientation.exitFullscreen() }

    // The open player's controls live on the video (VideoView.kt); the nav pill stays the tabs.

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val density = LocalDensity.current

    // Shorts (Shorts.kt) play on their own players: the app's video pauses on the way in and
    // carries on, from the same spot in the mini-player, on the way out (Derek, 2026-10-28).
    // One progress turns the tab bar into the glass bar: 620 ms in, 460 ms out, both moving at once.
    val shortsMorph = remember { androidx.compose.animation.core.Animatable(if (tab == Tab.Shorts) 1f else 0f) }
    var resumeMain by remember { mutableStateOf(false) }
    LaunchedEffect(tab) {
        if (tab == Tab.Shorts) {
            resumeMain = resumeMain || player.isPlaying
            player.controller?.pause()
            shorts.enter(mainPlayerActive = player.current != null)
        } else if (shorts.active) {
            shortsBackTo = null
            shortsListOnTab = false
            shortsCovering = false
            shorts.leave()
            if (resumeMain) player.controller?.play()
            resumeMain = false
        }
    }
    // Shorts turned off (account sheet) while it was the tab: back to where it was opened from.
    LaunchedEffect(ShortsSetting.enabled) {
        if (!ShortsSetting.enabled && tab == Tab.Shorts) {
            shortsCovering = false
            tab = shortsFrom
        }
    }
    LaunchedEffect(tab == Tab.Shorts) {
        if (tab == Tab.Shorts) shortsMorph.animateTo(1f, if (reduced) snap() else tween(ShortsEnterMs, easing = androidx.compose.animation.core.LinearEasing))
        else shortsMorph.animateTo(0f, if (reduced) snap() else tween(ShortsExitMs, easing = ShortsExitEasing))
    }
    SideEffect {
        StatusBarOverVideo.shorts = tab == Tab.Shorts && shownRoute() !is AppRoute.Channel
        shorts.onMessage = { player.actionMessage = it }
        shorts.mainBusy = { player.isBuffering }
    }

    LaunchedEffect(com.yuno.music.MusicNavBridge.pendingCollection, com.yuno.music.MusicNavBridge.pendingArtist) {
        if (com.yuno.music.MusicNavBridge.pendingCollection != null ||
            com.yuno.music.MusicNavBridge.pendingArtist != null
        ) {
            dropStack()
            tab = Tab.Music
            player.expanded = false
            showNowPlaying = false
        }
    }

    LaunchedEffect(player.openRequest, player.expanded, player.current?.id) {
        if (player.current == null) {
            player.expanded = false
            showNowPlaying = false
            player.openingFromPage = false
            player.takePageOpen()
            VideoLaunch.clear()
            playerDock.finishLaunch()
            return@LaunchedEffect
        }
        val page = player.takePageOpen()
        val closing = playerSheetMotion.isClosing
        val up = showNowPlaying
        if (page && (!up || closing)) {
            // Minimised, or still on the way down: grow from the thumbnail that was tapped.
            player.openingFromPage = true
            player.usePosterCover()
            val launch = VideoLaunch.take()
            playerDock.armFromPage(launch?.first, launch?.second ?: 0f)
            if (reduced) {
                showNowPlaying = true
                player.openingFromPage = false
                playerDock.finishLaunch()
            } else {
                playerSheetMotion.open()
            }
        } else if (player.expanded && !up) {
            player.openingFromPage = false
            VideoLaunch.clear()
            playerDock.finishLaunch()
            if (reduced) showNowPlaying = true else playerSheetMotion.open()
        } else if (player.expanded && up && closing) {
            // Same video, tapped while the sheet is still closing: come back up from the bar.
            player.openingFromPage = false
            VideoLaunch.clear()
            playerDock.finishLaunch()
            if (reduced) showNowPlaying = true else playerSheetMotion.open()
        } else if (!player.expanded && up && !playerSheetMotion.holding) {
            if (reduced) showNowPlaying = false else playerSheetMotion.close()
        } else {
            VideoLaunch.clear()
        }
    }

    // A channel opened from Shorts sits over the short, which waits paused.
    SideEffect { shorts.cover(tab == Tab.Shorts && shownRoute() is AppRoute.Channel) }
    BackHandler(enabled = tab == Tab.Shorts && shorts.channelMenu) { shorts.channelMenu = false }

    val topChrome = remember { TopChromeHost() }
    val chromeScroll = rememberChromeScrollState()
    val currentRoute = shownRoute()
    LaunchedEffect(tab, currentRoute, wide) {
        val onRootTab = currentRoute == null
        chromeScroll.enabled = onRootTab && tab != Tab.Shorts
        chromeScroll.collapseTopBar = onRootTab && (tab == Tab.Home || tab == Tab.Subscriptions || tab == Tab.Music)
        chromeScroll.collapseBottomBar = !wide && onRootTab && tab != Tab.Shorts
        chromeScroll.resetExpanded()
    }
    LaunchedEffect(lib.activeHomeChipToken) {
        chromeScroll.resetExpanded()
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(c.background)) {
        val stageFloor = maxOf(StageMinAspect, constraints.maxWidth / (constraints.maxHeight * StageMaxHeightShare))
        SideEffect { player.stageFloor = stageFloor }
        val slotVideoSurface: @Composable (VideoSurfaceSlot, Modifier) -> Unit = remember(player) {
            { slot, m -> VideoSurface(player.controller, slot, m) }
        }
        CompositionLocalProvider(
            LocalVideoSurface provides if (isInPip) NoVideoSurface else slotVideoSurface,
            LocalPictureInPicture provides pip,
            LocalVideoMenu provides { video ->
                optionsHeld = LongPressOrigin.consume()
                optionsFor = video
            },
            LocalChannelOpener provides { url -> showChannel(url) },
            LocalWindowLayout provides windowLayout,
            LocalSortMenu provides remember { SortMenuHost() },
            LocalTopChrome provides topChrome,
            LocalChromeScrollState provides chromeScroll,
        ) {
        Box(Modifier.fillMaxSize().padding(start = pagesStart)) {
        // BitChord's page switcher (MainActivity, "content"). Tabs swap outright;
        // a pushed page crossfades. The top bar is not inside this switcher.
        val openSearchPage = {
            search.reset()
            navigator.push(AppRoute.Search)
        }
        val openSettingsPage = { navigator.push(AppRoute.Settings) }
        AnimatedContent(
            targetState = when (val entry = shownEntry()) {
                null -> AppDestination.Tab(tab.ordinal)
                else -> AppDestination.Route(entry)
            },
            contentKey = { it.key },
            transitionSpec = {
                val initial = initialState
                val target = targetState
                val tabSwap = initial is AppDestination.Tab && target is AppDestination.Tab
                val goingBack = initial is AppDestination.Route && target is AppDestination.Tab
                if (tabSwap) {
                    UiMotion.tabTransitionSpec()
                } else {
                    UiMotion.routeTransitionSpec(forward = !goingBack)
                }
            },
            modifier = Modifier.fillMaxSize(),
            label = "content",
        ) { destination ->
            val key = destination.key
            val pageRoute = (destination as? AppDestination.Route)?.entry?.route
            val pageContent: @Composable () -> Unit = {
                when (pageRoute) {
                    null -> when (Tab.entries[(destination as AppDestination.Tab).index]) {
                        Tab.Home -> HomeScreen(
                            lib, contentPadding, onOpen = player::open, onSearch = openSearchPage,
                            onSignIn = { signingIn = true }, onAccount = openSettingsPage,
                            scrollToTop = scrollToTop[Tab.Home] ?: 0, pullState = homePull,
                        )
                        Tab.Subscriptions -> SubscriptionsScreen(
                            lib, contentPadding, onOpen = player::open, onSearch = openSearchPage,
                            onSignIn = { signingIn = true }, onAccount = openSettingsPage,
                            scrollToTop = scrollToTop[Tab.Subscriptions] ?: 0, pullState = subscriptionsPull,
                        )
                        Tab.Shorts -> ShortsScreen(
                            shorts,
                            progress = { shortsMorph.value },
                            navClearance = stackBottom + NavHeight,
                            overlayBottom = stackBottom + NavHeight + 28.dp,
                            onChannel = ::showChannel,
                            onOpenAsVideo = { video, posMs ->
                                tab = shortsFrom
                                player.open(video, expand = true, startMs = posMs.takeIf { it > 1_000L })
                            },
                            onSaveToPlaylist = { video ->
                                player.openPlaylists(video)
                            },
                        )
                        Tab.Music -> com.yuno.music.MusicHomeScreen(
                            player = player,
                            contentPadding = contentPadding,
                            isMusicMiniVisible = player.current != null &&
                                !showNowPlaying &&
                                !showFullscreen &&
                                !isInPip &&
                                (player.playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY || player.openedFromMusicTab),
                            onAccount = openSettingsPage,
                            onOpenAsVideo = { player.open(it) },
                            scrollToTop = scrollToTop[Tab.Music] ?: 0,
                        )
                        Tab.Library -> LibraryScreen(
                            lib, contentPadding, onOpen = player::open,
                            onOpenPlaylist = { navigator.push(AppRoute.Playlist(it)) },
                            onSearch = openSearchPage,
                            onSignIn = { signingIn = true }, onAccount = openSettingsPage,
                            onOpenHistory = { navigator.push(AppRoute.History) },
                            onOpenShorts = { v -> openShorts(ShortsList(listOf(v), 0, null)) },
                            player = player,
                            scrollToTop = scrollToTop[Tab.Library] ?: 0, pullState = libraryPull,
                        )
                    }
                    AppRoute.History -> HistoryScreen(
                        historyState = lib.watchHistory,
                        player = player,
                        contentPadding = contentPadding,
                        onBack = goBack,
                        onOpenShorts = { v -> openShorts(ShortsList(listOf(v), 0, null)) },
                    )
                    AppRoute.Search -> SearchScreen(
                        search,
                        contentPadding,
                        chipScroll = searchChipScroll,
                        onOpen = player::open,
                        onOpenChannel = ::showChannel,
                        onOpenPlaylist = { navigator.push(AppRoute.Playlist(it)) },
                        onOpenShorts = ::openShorts,
                    )
                    AppRoute.Settings -> SettingsScreen(
                        player, section = null, query = settingsQuery, onQuery = { settingsQuery = it },
                        onOpenSection = { navigator.push(AppRoute.SettingsSection(it)) },
                        onSignIn = { signingIn = true },
                        onSignedOut = { lib.reset(); player.refreshAccountState() },
                        contentPadding = contentPadding,
                    )
                    is AppRoute.SettingsSection -> SettingsScreen(
                        player, section = pageRoute.page, query = settingsQuery, onQuery = { settingsQuery = it },
                        onOpenSection = { navigator.push(AppRoute.SettingsSection(it)) },
                        onSignIn = { signingIn = true },
                        onSignedOut = { lib.reset(); player.refreshAccountState() },
                        contentPadding = contentPadding,
                    )
                    is AppRoute.Playlist -> PlaylistScreen(
                        pageRoute.ref,
                        playlistFeeds.getOrPut(pageRoute.ref.id) { lib.playlistFeed(pageRoute.ref.id) },
                        contentPadding,
                        grid = playlistGrid[pageRoute.ref.id] != false,
                        onOpen = { videos, index -> player.openList(videos, index) },
                        onShuffle = { player.openList(it, shuffle = true) },
                        channelAvatarSeed = lib.channels.associate { it.id to it.avatar },
                        onFootColor = { channelFoot = it },
                    )
                    is AppRoute.Channel -> ChannelScreen(
                        channelStates.getOrPut(pageRoute.url) { ChannelState(pageRoute.url, scope) },
                        contentPadding,
                        onOpen = { v -> if (tab == Tab.Shorts) tab = shortsFrom; player.open(v) },
                        onOpenShorts = ::openShorts,
                        onOpenPlaylist = { navigator.push(AppRoute.Playlist(it)) },
                        onMessage = { player.actionMessage = it },
                        onFootColor = { channelFoot = it },
                    )
                }
            }
            if (destination is AppDestination.Tab) {
                pageContent()
            } else {
                pageKeysSeen += key
                pageStates.SaveableStateProvider(key, pageContent)
            }
        }
        val route = shownRoute()
        val channel = (route as? AppRoute.Channel)?.let { channelStates[it.url] }
        val channelLayout = channel != null && channel.current in setOf(
            ChannelTab.Videos, ChannelTab.Live, ChannelTab.Shows, ChannelTab.Podcasts, ChannelTab.Playlists,
        )
        if (!(route == null && (tab == Tab.Shorts || tab == Tab.Music)) && route !is AppRoute.History) {
            val shareContext = LocalContext.current
            PageTopBar(
                onBack = if (route != null) goBack else null,
                pull = when {
                    route != null -> null
                    tab == Tab.Home -> homePull
                    tab == Tab.Subscriptions -> subscriptionsPull
                    tab == Tab.Library -> libraryPull
                    else -> null
                },
                leading = if (route == null && (tab == Tab.Home || tab == Tab.Subscriptions)) {{ YunoLogoBadge() }} else null,
                dockedHeader = (route == null && (tab == Tab.Home || tab == Tab.Subscriptions)),
                accessory = when {
                    route is AppRoute.Search -> {{ SearchTopAccessory(search) }}
                    else -> null
                },
                beside = {
                    if (route == null && tab == Tab.Home) UpdateAction()
                },
                footer = {
                    if (route is AppRoute.Search && search.showingResults) {
                        SearchFilterBar(
                            filter = search.filter,
                            shortsEnabled = ShortsSetting.isVisible,
                            onFilterChange = search::updateFilter,
                            onExpand = { searchChipScroll.expand() },
                            modifier = Modifier,
                        )
                    } else if (route == null && (tab == Tab.Home || tab == Tab.Subscriptions)) {
                        TopFeedChipBar(
                            lib = lib,
                            selectedTab = tab,
                            onSelectTab = { next -> tab = next },
                        )
                    }
                },
                collapseFooter = route is AppRoute.Search,
                chipFooter = search.showingResults,
                footerCollapsed = searchChipScroll.isInline,
            ) {
                if (channelLayout) LayoutAction(channel!!.gridView) { channel.toggleGrid() }
                if (route is AppRoute.Search && search.showingResults) {
                    SearchFilterAction(
                        search.filter.activeCount > 0,
                        onClick = { search.filtersOpen = true },
                        modifier = Modifier.onGloballyPositioned { searchFilterAnchor = it.boundsInWindow() },
                    )
                }
                if (route is AppRoute.Playlist) {
                    val grid = playlistGrid[route.ref.id] != false
                    LayoutAction(grid) { playlistGrid[route.ref.id] = !grid }
                }
                if (route is AppRoute.Channel || route is AppRoute.Playlist) ShareAction {
                    val link = when (route) {
                        is AppRoute.Channel -> route.url
                        is AppRoute.Playlist -> "https://www.youtube.com/playlist?list=${route.ref.id}"
                        else -> ""
                    }
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, link)
                    }
                    shareContext.startActivity(Intent.createChooser(send, null))
                }
                if (route == null) HeaderActions(onSearch = openSearchPage, onAccount = openSettingsPage)
            }
        }
        } // page backdrop

        if (showRail) {
            NavRail(
                selected = tab,
                tabs = Tab.entries.filter {
                    when (it) {
                        Tab.Shorts -> ShortsSetting.isVisible
                        Tab.Subscriptions -> ThemeSettings.showSubsInBottomBar
                        else -> true
                    }
                },
                onSelect = { t ->
                    player.expanded = false
                    showNowPlaying = false
                    val covered = navigator.entries.isNotEmpty()
                    dropStack()
                    when {
                        t == tab && covered -> Unit
                        t == tab -> {
                            chromeScroll.resetExpanded()
                            scrollToTop[t] = (scrollToTop[t] ?: 0) + 1
                        }
                        else -> {
                            if (t == Tab.Shorts) shortsFrom = tab
                            tab = t
                        }
                    }
                },
            )
        }

        // Stays put while the player opens and closes. The player is its own window,
        // so it covers these the way it covers the tab bar; removing them for
        // showNowPlaying made them vanish at the start of the expand and return
        // only after the collapse.
        val routeNow = shownRoute()
        val collapseTopNow = routeNow == null && (tab == Tab.Home || tab == Tab.Subscriptions)
        if (!isInPip && routeNow == null && tab != Tab.Shorts) {
            StatusBarScrim(Modifier.align(Alignment.TopCenter))
        }
        if (!isInPip) {
            TopChromeLayer(
                host = topChrome,
                interactive = !(collapseTopNow && chromeScroll.isCollapsedForInput),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .onSizeChanged { if (collapseTopNow) chromeScroll.updateTopBarHeight(it.height.toFloat()) }
                    .graphicsLayer {
                        val p = if (collapseTopNow) chromeScroll.collapseProgress else 0f
                        translationY = -p * chromeScroll.topBarHeightPx
                        alpha = (1f - p * 1.15f).coerceIn(0f, 1f)
                    },
            )
        }

        // Ledgii's bottom vignette
        val pageColor = if (routeNow is AppRoute.Channel || routeNow is AppRoute.Playlist) {
            channelFoot ?: c.background
        } else {
            c.background
        }
        val vignette = remember(pageColor) { vignetteBrush(pageColor, opaqueAtTop = false) }
        if (!isInPip) {
            val collapseBottomNow = !wide && routeNow == null && tab != Tab.Shorts
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(navBottom + 130.dp)
                    .graphicsLayer {
                        val collapseFade = if (collapseBottomNow && chromeScroll.collapseBottomBar) {
                            1f - chromeScroll.collapseProgress
                        } else {
                            1f
                        }
                        alpha = (1f - shortsMorph.value) * collapseFade
                    }
                    .drawBehind { drawRect(vignette) },
            )
            if (navBottom > 0.dp && !(routeNow == null && tab == Tab.Shorts)) {
                val gestureScrim = remember(c.background) {
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        1f to c.background.copy(alpha = 0.72f),
                    )
                }
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(navBottom + 14.dp)
                        .drawBehind { drawRect(gestureScrim) },
                )
            }
            BottomGestureGuard(Modifier.align(Alignment.BottomCenter))
        }

        val playerSheetContext = remember {
            android.view.ContextThemeWrapper(activity, R.style.Theme_Yuno_PlayerSheet)
        }
        CompositionLocalProvider(LocalContext provides playerSheetContext) {
            NowPlayingSheet(
                visible = showNowPlaying && !isInPip,
                fullscreen = showFullscreen,
                player = player,
                motion = playerSheetMotion,
                dock = playerDock,
                reducedMotion = reduced,
                onOpen = player::open,
                onDismiss = { showNowPlaying = false },
                onFullscreen = { toggleFullscreen() },
                bottomClearance = stackBottom + NavHeight + PageGutter,
                heldVideo = optionsFor.takeIf { showNowPlaying },
                heldOrigin = optionsHeld,
                onDismissHeld = { optionsFor = null },
            )
        }

        // The nav pill steps down out of the way of the comments panel (its composer sits there).
        val navAside by animateFloatAsState(
            if ((player.sheet.isPanel && playerOpen) || shorts.commentsOpen) 1f else 0f,
            if (reduced) snap() else tween(280, easing = Motion.Emphasized), label = "navAside",
        )
        // A tab is a fresh start: everything pushed over the old one goes with it.
        val onSelectTab: (Tab) -> Unit = { selected ->
            player.expanded = false
            val covered = navigator.entries.isNotEmpty()
            dropStack()
            when {
                selected == tab && covered -> Unit
                selected == tab -> {
                    chromeScroll.resetExpanded()
                    scrollToTop[selected] = (scrollToTop[selected] ?: 0) + 1
                }
                else -> {
                    if (selected == Tab.Shorts) shortsFrom = tab
                    tab = selected
                }
            }
        }
        if (!wide && !isInPip) {
            val navAsidePx = with(density) { (NavHeight + navBottom + 24.dp).toPx() }
            NavPill(
                selected = tab,
                onSelect = onSelectTab,
                shorts = { 0f },
                tabsEnabled = !(chromeScroll.collapseBottomBar && chromeScroll.isCollapsedForInput),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { chromeScroll.updateBottomBarHeight(it.height.toFloat()) }
                    .graphicsLayer {
                        val bottomCollapse = if (chromeScroll.collapseBottomBar) chromeScroll.collapseProgress else 0f
                        val measuredH = chromeScroll.bottomBarHeightPx.takeIf { it > 0f }
                            ?: (NavHeight + navBottom).toPx()
                        val asideY = navAside * navAsidePx
                        val collapseY = bottomCollapse * (measuredH + 4.dp.toPx())
                        translationY = maxOf(asideY, collapseY)
                        alpha = (1f - navAside) * (1f - bottomCollapse * 1.15f).coerceIn(0f, 1f)
                    },
            )
        }

        if (showMini && !isInPip) {
            val isMusicMini = player.playbackMode == PlaybackMode.MUSIC_AUDIO_ONLY || player.openedFromMusicTab
            val bottomNavClearance = if (wide) stackBottom else navBottom + NavHeight
            val miniCollapseDropPx = with(density) { (NavHeight - 2.dp).toPx() }
            val floatingCollapseDropPx = with(density) { (NavHeight + 4.dp).toPx() }
            if (isMusicMini) {
                com.yuno.music.MusicMiniPlayer(
                    state = player,
                    onExpand = { player.expanded = true },
                    onDismiss = player::close,
                    pull = if (reduced) null else playerSheetMotion,
                    dockOpenFraction = { activeDock?.openFraction() ?: 0f },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .offset {
                            val p = if (!wide && chromeScroll.collapseBottomBar) chromeScroll.collapseProgress else 0f
                            IntOffset(0, (p * miniCollapseDropPx).roundToInt())
                        }
                        .padding(bottom = bottomNavClearance + 6.dp),
                )
            } else {
                val containerIntSize = IntSize(constraints.maxWidth, constraints.maxHeight)
                val marginPx = with(density) { 12.dp.toPx() }
                val leftSafePx = with(density) { pagesStart.toPx() } + marginPx
                val topSafePx = with(density) { statusTop.toPx() } + marginPx
                val bottomSafePx = with(density) { bottomNavClearance.toPx() } + marginPx
                FloatingMiniPlayer(
                    state = player,
                    miniState = floatingMiniState,
                    containerSize = containerIntSize,
                    leftSafePx = leftSafePx,
                    topSafePx = topSafePx,
                    rightMarginPx = marginPx,
                    bottomSafePx = bottomSafePx,
                    onExpand = { player.expanded = true },
                    onDismiss = player::close,
                    showVideo = !showNowPlaying && !showFullscreen && !playerDock.coversMiniArt,
                    dock = activeDock,
                    chromeBottomDrop = {
                        val p = if (!wide && chromeScroll.collapseBottomBar) chromeScroll.collapseProgress else 0f
                        p * floatingCollapseDropPx
                    },
                )
            }
        }

        if (signingIn) {
            SignInScreen(
                onDone = { signingIn = false; lib.reset(); player.refreshAccountState() },
                onCancel = { signingIn = false },
            )
        }

        when (player.sheet) {
            PlayerSheet.Quality -> QualitySheet(player, onDismiss = { player.sheet = null })
            PlayerSheet.Speed -> SpeedSheet(player, onDismiss = { player.sheet = null })
            PlayerSheet.Chapters -> if (!showFullscreen) ChaptersSheet(player, onDismiss = { player.sheet = null })
            PlayerSheet.Comments, PlayerSheet.Description, PlayerSheet.LiveChat, PlayerSheet.Transcript -> Unit // panels inside PlayerScreen / FullscreenPlayer
            PlayerSheet.Captions -> CaptionsSheet(player, onDismiss = { player.sheet = null }, onTranscript = { player.sheet = PlayerSheet.Transcript })
            PlayerSheet.Queue -> if (!showFullscreen) QueueSheet(player, onDismiss = { player.sheet = null })
            PlayerSheet.Settings -> PlayerSettingsSheet(player, onDismiss = { player.sheet = null })
            PlayerSheet.AudioTrack -> AudioTrackSheet(player, onDismiss = { player.sheet = null })
            PlayerSheet.SleepTimer -> SleepTimerSheet(onDismiss = { player.sheet = null })
            PlayerSheet.Equalizer -> com.yuno.music.EqualizerSheet(onDismiss = { player.sheet = null })
            null -> Unit
        }
        player.playlistTarget?.let { video ->
            SaveToPlaylistSheet(player, video, maxHeight = maxHeight * 0.55f)
        }
        windowLayout.tabletopY?.takeIf { tabletop && showNowPlaying }?.let { fold ->
            with(density) { TabletopPlayer(player, foldTop = fold.start.toDp(), foldBottom = fold.endInclusive.toDp()) }
        }
        // Confirmations ("Added to queue") when the full player isn't showing its own.
        if (!showNowPlaying && !isInPip) {
            QueueMessage(player, Modifier.align(Alignment.BottomCenter).padding(bottom = stackBottom + NavHeight + 12.dp))
        }
        if (isInPip) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.fillMaxSize().aspectFit(player.videoAspect)) {
                    slotVideoSurface(VideoSurfaceSlot.PIP, Modifier.fillMaxSize())
                    CaptionLayer(player, bottom = 4.dp)
                }
            }
        }
        ChannelSortMenuOverlay()
        SearchFilterMenu(
            open = shownRoute() is AppRoute.Search && search.filtersOpen,
            anchor = searchFilterAnchor,
            filter = search.filter,
            shortsEnabled = ShortsSetting.isVisible,
            onChange = search::updateFilter,
            onDismiss = { search.filtersOpen = false },
        )
        val outerMenuVideo = optionsFor.takeIf { !showNowPlaying }
        if (outerMenuVideo != null && optionsHeld == null) {
            val activeRoute = shownRoute()
            val historyRemove: ((VideoItem) -> Unit)? = if (activeRoute is AppRoute.History || (activeRoute == null && tab == Tab.Library)) {
                { v -> lib.watchHistory.removeByVideo(v) }
            } else null
            VideoOptionsSheet(
                video = outerMenuVideo,
                player = player,
                onDismiss = { optionsFor = null },
                onRemoveFromHistory = historyRemove,
            )
        }
        VideoHeldMenu(
            video = outerMenuVideo,
            held = optionsHeld,
            player = player,
            onOpen = player::open,
            onDismiss = { optionsFor = null },
        )
        val updateState by com.yuno.update.AppUpdater.uiState.collectAsState()
        val updatePopupVisible by com.yuno.update.AppUpdater.popupVisible.collectAsState()
        if (updatePopupVisible && !isInPip && !showFullscreen && !signingIn) {
            com.yuno.update.UpdateDialog(
                state = updateState,
                onDismiss = { com.yuno.update.AppUpdater.dismissDialog() },
            )
        }
        } // CompositionLocalProvider
    }
}

@Composable
private fun TopFeedChipBar(
    lib: LibraryData,
    selectedTab: Tab,
    onSelectTab: (Tab) -> Unit,
) {
    val chips = lib.home.chips
    androidx.compose.foundation.lazy.LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp),
        contentPadding = PaddingValues(horizontal = PageGutter),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        item(key = "chip_home_all") {
            TopChip(
                label = "All",
                selected = selectedTab == Tab.Home && lib.activeHomeChipToken == null,
            ) {
                onSelectTab(Tab.Home)
                lib.selectHomeChip(null)
            }
        }
        item(key = "chip_subs_quick") {
            TopChip(
                label = "Subs",
                selected = selectedTab == Tab.Subscriptions,
            ) {
                onSelectTab(Tab.Subscriptions)
            }
        }
        items(
            items = chips.filter { chip ->
                val token = chip.token
                val lower = chip.title.trim().lowercase()
                token != null && lower != "all" && lower != "home" && lower != "custom feed" && lower != "your custom feed"
            },
            key = { "${it.title}_${it.token}" },
        ) { chip ->
            val token = chip.token ?: return@items
            TopChip(
                label = chip.title,
                selected = selectedTab == Tab.Home && lib.activeHomeChipToken == token,
            ) {
                onSelectTab(Tab.Home)
                lib.selectHomeChip(chip)
            }
        }
    }
}

@Composable
private fun TopChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val container = if (selected) c.onSurface else c.surfaceContainerHigh
    val textColor = if (selected) c.surface else c.onSurface
    Box(
        Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(container, RoundedCornerShape(8.dp))
            .tactilePress(scaleDown = 0.96f, hapticOnPress = true, onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = textColor,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun QueueMessage(player: PlayerState, modifier: Modifier) {
    val undo = player.pendingFeedbackUndo
    val c = MaterialTheme.colorScheme
    if (undo != null) {
        Row(
            modifier = modifier
                .clip(RoundedCornerShape(50))
                .background(c.inverseSurface)
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = undo.label,
                color = c.inverseOnSurface,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
            )
            Text(
                text = "UNDO",
                color = Color(0xFFFF4E78),
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { player.undoPendingFeedback() }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
            )
        }
        return
    }
    val message = player.actionMessage ?: return
    LaunchedEffect(message) {
        kotlinx.coroutines.delay(2_000)
        player.actionMessage = null
    }
    Box(modifier.clip(RoundedCornerShape(50)).background(c.inverseSurface).padding(horizontal = 18.dp, vertical = 11.dp)) {
        Text(message, color = c.inverseOnSurface, fontWeight = FontWeight.Bold, fontSize = 13.sp)
    }
}
