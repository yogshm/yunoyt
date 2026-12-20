package com.yuno

import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdateAlt
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.yuno.icons.SfIcons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings, in BitChord's chrome: a floating back button, a large title, the pill
 * search field, and inset cards of rows. The switch is theirs (the thumb stretches
 * while it is held) and a short list of choices is their sliding pill.
 *
 * What the rows set is Yuno's: playback, captions, SponsorBlock, Shorts, appearance
 * (System, Light, Dark, and liquid glass), language, notifications, about, account.
 */
enum class SettingsPage(@StringRes val titleRes: Int, val icon: ImageVector) {
    Playback(R.string.settings_playback, SfIcons.PlayCircle),
    Storage(R.string.settings_storage, Icons.Rounded.Storage),
    Captions(R.string.captions_title, Icons.Rounded.ClosedCaption),
    SponsorBlock(R.string.settings_sponsorblock, SfIcons.FastForward),
    Shorts(R.string.ui_shorts, SfIcons.Shorts),
    Appearance(R.string.ui_appearance, SfIcons.Palette),
    Language(R.string.language_title, SfIcons.Language),
    Notifications(R.string.settings_notifications, SfIcons.Notifications),
    About(R.string.settings_about, Icons.Rounded.Info),
    Account(R.string.settings_account, SfIcons.Person),
}

private const val SourceUrl = com.yuno.update.UpdateConfig.REPO_HTML_URL


@Composable
fun SettingsScreen(
    player: PlayerState,
    section: SettingsPage?,
    query: String,
    onQuery: (String) -> Unit,
    onOpenSection: (SettingsPage) -> Unit,
    onSignIn: () -> Unit,
    onSignedOut: () -> Unit,
    contentPadding: PaddingValues,
) {
    val c = MaterialTheme.colorScheme
    val scroll = rememberSaveable(saver = ScrollState.Saver) { ScrollState(0) }
    var firstSearch by remember { mutableStateOf(true) }
    LaunchedEffect(query) {
        if (section != null) return@LaunchedEffect
        if (firstSearch) firstSearch = false else scroll.scrollTo(0)
    }
    val ime = WindowInsets.ime.asPaddingValues().calculateBottomPadding()

    MaterialTheme(colorScheme = c, typography = BitChordTypography, shapes = MaterialTheme.shapes) {
        CompositionLocalProvider(LocalTextStyle provides MaterialTheme.typography.bodyLarge.merge(OwnDirectionText)) {
            Column(
                Modifier
                    .fillMaxSize()
                    .background(c.background)
                    .overlayTouchBlock()
                    .verticalScroll(scroll)
                    .padding(contentPadding)
                    .padding(top = topBarHeight() + TopBarContentGap, bottom = ime + 24.dp),
            ) {
                SettingsPageTitle(stringResource(section?.titleRes ?: R.string.settings_title))
                if (section == null) {
                    MainPage(player, query, onQuery, onOpenSection)
                } else {
                    PageBody(section, player, onSignIn, onSignedOut)
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

@Composable
private fun MainPage(
    player: PlayerState,
    query: String,
    onQuery: (String) -> Unit,
    onOpen: (SettingsPage) -> Unit,
) {
    val search = SettingsSearch(query)
    val searching = query.isNotBlank()
    SearchField(
        query = query,
        onQueryChange = onQuery,
        onSubmit = {},
        placeholder = stringResource(R.string.settings_search),
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 4.dp),
    )
    AccountRow(search, onOpen)
    if (!searching) {
        SettingsGroup {
            SettingsPage.entries.filter { it != SettingsPage.Account }.forEachIndexed { index, category ->
                if (index > 0) RowDivider()
                SettingsRow(
                    icon = category.icon,
                    title = stringResource(category.titleRes),
                    onClick = { onOpen(category) },
                )
            }
        }
        DefaultLinksRow(player, search)
    }
    // A query lays the matching rows out here, on the main page.
    if (searching) {
        PlaybackBody(player, search)
        StorageBody(player, search)
        CaptionsBody(search)
        SponsorBlockBody(search)
        ShortsBody(search)
        AppearanceBody(search)
        LanguageBody(search)
        NotificationsBody(player, search)
        AboutBody(player, search)
    }
    if (searching && !search.anyMatch) {
        Text(
            stringResource(R.string.settings_no_results, query.trim()),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 24.dp),
        )
    }
}

@Composable
private fun PageBody(
    page: SettingsPage,
    player: PlayerState,
    onSignIn: () -> Unit,
    onSignedOut: () -> Unit,
) {
    val search = SettingsSearch("", inPage = true)
    when (page) {
        SettingsPage.Playback -> PlaybackBody(player, search)
        SettingsPage.Storage -> StorageBody(player, search)
        SettingsPage.Captions -> CaptionsBody(search)
        SettingsPage.SponsorBlock -> SponsorBlockBody(search)
        SettingsPage.Shorts -> ShortsBody(search)
        SettingsPage.Appearance -> AppearanceBody(search)
        SettingsPage.Language -> LanguageBody(search)
        SettingsPage.Notifications -> NotificationsBody(player, search)
        SettingsPage.About -> AboutBody(player, search)
        SettingsPage.Account -> AccountBody(onSignIn, onSignedOut)
    }
}

@Composable
private fun AccountRow(search: SettingsSearch, onOpen: (SettingsPage) -> Unit) {
    val profile = Account.profile
    SearchableSettingsGroup(search) {
        val title = profile?.name ?: stringResource(R.string.ui_sign_in)
        val syncStatus = if (profile != null) {
            if (Account.hasBrandAccount) "Algorithm sync: Active (Brand Account)" else "Algorithm sync: Active (Signed-in)"
        } else {
            "Guest mode — Sign in for personalized YouTube feeds"
        }
        val subtitle = if (profile?.handle != null) "${profile.handle} · $syncStatus" else syncStatus
        row(title, subtitle, stringResource(R.string.settings_account), "google", "sign", "sync", "algorithm") {
            SettingsRow(
                icon = if (profile == null) SfIcons.Person else null,
                iconContent = profile?.let { p ->
                    { ChannelAvatar(p.avatar, p.name, size = 22) }
                },
                title = title,
                subtitle = subtitle,
                onClick = { onOpen(SettingsPage.Account) },
            )
        }
    }
}

@Composable
private fun PlaybackBody(player: PlayerState, search: SettingsSearch) {
    val pipSupported = LocalPictureInPicture.current?.supported != false
    SearchableSettingsGroup(search, header = stringResource(R.string.settings_playback)) {
        val seekTitle = stringResource(R.string.settings_seek_step_title)
        val seekLine = stringResource(R.string.settings_seek_step_line)
        row(seekTitle, seekLine, "seconds", "double tap") {
            ChoiceRow(
                seekIcon(forward = true),
                seekTitle,
                seekLine,
                SeekStep.choices.map { stringResource(R.string.settings_seconds_short, it.toString()) },
                SeekStep.choices.indexOf(SeekStep.seconds).coerceAtLeast(0),
            ) { SeekStep.set(SeekStep.choices[it]) }
        }
        val chaptersTitle = stringResource(R.string.settings_chapters_open_title)
        val chaptersLine = stringResource(R.string.settings_chapters_open_line)
        row(chaptersTitle, chaptersLine) {
            ToggleRow(Icons.AutoMirrored.Rounded.FormatListBulleted, chaptersTitle, chaptersLine, ChaptersStayOpen.on) {
                ChaptersStayOpen.set(it)
            }
        }
        if (pipSupported) {
            val pipTitle = "Picture-in-Picture"
            val pipLine = "Continue watching in a floating window when you leave GYTube"
            row(pipTitle, pipLine, "picture", "pip", "floating") {
                ToggleRow(Icons.Rounded.PictureInPictureAlt, pipTitle, pipLine, AutoPip.on) { AutoPip.set(it) }
            }
        }
        val speedTitle = stringResource(R.string.settings_speed_remember_title)
        val speedLine = if (PlaybackSpeed.remember) {
            stringResource(R.string.settings_speed_remember_on, PlaybackSpeed.label(PlaybackSpeed.saved))
        } else {
            stringResource(R.string.settings_speed_remember_off)
        }
        row(speedTitle, speedLine, stringResource(R.string.settings_speed_keep)) {
            ToggleRow(Icons.Rounded.Speed, speedTitle, speedLine, PlaybackSpeed.remember) {
                if (it != PlaybackSpeed.remember) player.toggleRememberSpeed()
            }
        }
        val musicTitle = stringResource(R.string.settings_music_normal_title)
        val musicLine = stringResource(R.string.settings_music_normal_line)
        row(musicTitle, musicLine) {
            ToggleRow(Icons.Rounded.MusicNote, musicTitle, musicLine, PlaybackSpeed.musicAtNormal) {
                PlaybackSpeed.chooseMusicAtNormal(it)
            }
        }
        val zoomTitle = stringResource(R.string.settings_zoom_fill_title)
        val zoomLine = stringResource(if (FullscreenZoom.fill) R.string.settings_zoom_fill_on else R.string.settings_zoom_fill_off)
        row(zoomTitle, zoomLine, "pinch", "fullscreen") {
            ToggleRow(Icons.Rounded.ZoomOutMap, zoomTitle, zoomLine, FullscreenZoom.fill) { player.setZoomFillSetting(it) }
        }
        val origAudioTitle = "Original audio lock"
        val origAudioLine = "Prefer the creator's original track over AI auto-dubbed audio"
        row(origAudioTitle, origAudioLine, "audio", "dub", "language") {
            ToggleRow(Icons.Rounded.Translate, origAudioTitle, origAudioLine, OriginalAudioLock.on) {
                player.setOriginalAudioLock(it)
            }
        }
        val hqAudioTitle = "High-quality audio"
        val hqAudioLine = "Prefer highest-bitrate adaptive Opus/AAC audio stream"
        row(hqAudioTitle, hqAudioLine, "audio", "opus", "bitrate") {
            ToggleRow(Icons.Rounded.GraphicEq, hqAudioTitle, hqAudioLine, HighQualityAudio.on) {
                player.setHighQualityAudio(it)
            }
        }
        val stableVolTitle = "Stable Volume"
        val stableVolLine = "Balance loud and quiet parts smoothly using LoudnessEnhancer"
        row(stableVolTitle, stableVolLine, "volume", "loudness", "audio") {
            ToggleRow(Icons.Rounded.GraphicEq, stableVolTitle, stableVolLine, StableVolume.on) {
                player.setStableVolume(it)
            }
        }
        val muteCaptionsTitle = "Show captions when muted"
        val muteCaptionsLine = "Automatically turn on captions when muting playback"
        row(muteCaptionsTitle, muteCaptionsLine, "mute", "captions", "subtitles") {
            ToggleRow(Icons.Rounded.ClosedCaption, muteCaptionsTitle, muteCaptionsLine, AutoCaptionsOnMute.on) {
                AutoCaptionsOnMute.set(it)
            }
        }
        val autoplayTitle = "Autoplay next video"
        val autoplayLine = "Automatically play the next recommended video when a video finishes"
        row(autoplayTitle, autoplayLine, "autoplay", "up next", "next", "recommend") {
            ToggleRow(Icons.Rounded.SkipNext, autoplayTitle, autoplayLine, AutoplayEnabled.on) {
                AutoplayEnabled.set(it)
            }
        }
        val ambientTitle = "Ambient mode"
        val ambientLine = "Subtle color glow behind the portrait player sampled from the video"
        row(ambientTitle, ambientLine, "ambient", "glow", "color", "player") {
            ToggleRow(SfIcons.Palette, ambientTitle, ambientLine, AmbientMode.on) {
                AmbientMode.set(it)
            }
        }
        val rydTitle = "Show dislike counts"
        val rydLine = "Display community dislike estimates via Return YouTube Dislike"
        row(rydTitle, rydLine, "dislike", "votes", "count", "ryd") {
            ToggleRow(SfIcons.ThumbDown, rydTitle, rydLine, ShowDislikeCounts.on) {
                ShowDislikeCounts.set(it)
            }
        }
        val engineModes = com.yuno.engine.VideoEngineMode.entries
        val currentEngine = com.yuno.engine.PlaybackEnginePreference.mode
        val engineTitle = "Video Playback Engine"
        val engineLine = "${currentEngine.label} · ${currentEngine.subtitle}"
        row(engineTitle, engineLine, "sabr", "newtube", "newpipe", "engine", "fallback", "route") {
            ChoiceRow(
                icon = Icons.Rounded.Speed,
                title = engineTitle,
                subtitle = currentEngine.label,
                options = engineModes.map { it.label },
                selectedIndex = engineModes.indexOf(currentEngine).coerceAtLeast(0),
            ) {
                com.yuno.engine.PlaybackEnginePreference.set(engineModes[it])
                com.yuno.engine.SabrCache.invalidateAll()
            }
        }
        val codecModes = PreferredVideoCodec.entries
        val currentCodec = VideoCodecPreference.mode
        val codecTitle = "Preferred video codec"
        val codecLine = "${currentCodec.label} · ${VideoCodecPreference.hardwareSummary()}"
        row(codecTitle, codecLine, "codec", "av1", "vp9", "h264", "hardware", "video") {
            ChoiceRow(
                icon = Icons.Rounded.HighQuality,
                title = codecTitle,
                subtitle = codecLine,
                options = codecModes.map { it.label },
                selectedIndex = codecModes.indexOf(currentCodec).coerceAtLeast(0),
            ) {
                VideoCodecPreference.set(codecModes[it])
            }
        }
        val dnsModes = com.yuno.engine.DnsResolverMode.entries
        val currentDns = com.yuno.engine.FastDns.mode
        val dnsTitle = "DNS resolver"
        val dnsLine = "${currentDns.label} · Faster CDN lookup with automatic System fallback"
        row(dnsTitle, dnsLine, "dns", "doh", "cloudflare", "quad9", "network", "1.1.1.1") {
            ChoiceRow(
                icon = Icons.Rounded.Dns,
                title = dnsTitle,
                subtitle = currentDns.label,
                options = dnsModes.map { it.label },
                selectedIndex = dnsModes.indexOf(currentDns).coerceAtLeast(0),
            ) {
                com.yuno.engine.FastDns.setMode(dnsModes[it])
            }
        }
        DefaultLinksRow(player, search)
        MusicAudioSettingsGroup(search)
    }
}

@Composable
private fun StorageBody(player: PlayerState, search: SettingsSearch) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var stats by remember { mutableStateOf(com.yuno.engine.CacheUsageStats()) }
    var lowStorage by remember { mutableStateOf(false) }
    var clearingBucket by remember { mutableStateOf<String?>(null) }
    var confirmClearAll by remember { mutableStateOf(false) }

    val crimson = Color(0xFFFF1F42)
    val blue = Color(0xFF3B82F6)
    val emerald = Color(0xFF10B981)

    fun refreshUsage() {
        scope.launch {
            val (nextStats, isLow) = withContext(Dispatchers.IO) {
                com.yuno.engine.CacheCleaner.measureCacheUsage(context) to
                    com.yuno.engine.MediaCacheManager.isLowStorage(context)
            }
            stats = nextStats
            lowStorage = isLow
        }
    }

    LaunchedEffect(Unit) { refreshUsage() }

    val showSection = search.inPage || search.matches(
        stringResource(R.string.settings_storage),
        "storage", "cache", "clear", "media", "video", "audio", "thumbnail",
        "thumbnails", "feed", "network", "dns", "route", "limit", "free", "mb",
    )
    if (!showSection) return

    val totalBytes = stats.totalBytes
    val totalFormatted = com.yuno.engine.CacheCleaner.formatBytes(totalBytes)
    val limitOptions = com.yuno.engine.MediaCacheManager.LIMIT_OPTIONS_MB
    val currentLimit = com.yuno.engine.MediaCacheManager.limitMb
    val limitHelper = if (lowStorage) {
        "Automatically shrinks on low-storage devices (clamped to 50 MB)"
    } else {
        "Automatically shrinks on low-storage devices"
    }
    val anyClearing = clearingBucket != null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GROUP_INSET),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (!search.inPage) {
            Text(
                text = stringResource(R.string.settings_storage).uppercase(java.util.Locale.ROOT),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 12.dp),
            )
        }

        // Live Storage Summary Header Card (AMOLED dark surface + segmented split bar).
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0E0E13),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Cache usage",
                            color = Color.White.copy(alpha = 0.65f),
                            style = MaterialTheme.typography.labelMedium,
                        )
                        Text(
                            text = "$totalFormatted used",
                            color = Color.White,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        text = "Temporary only",
                        color = Color.White.copy(alpha = 0.48f),
                        style = MaterialTheme.typography.labelSmall,
                    )
                }

                // Segmented horizontal usage bar.
                val barDenominator = totalBytes.coerceAtLeast(1L).toFloat()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.10f)),
                ) {
                    if (totalBytes > 0L) {
                        val mFrac = (stats.mediaBytes / barDenominator).coerceIn(0f, 1f)
                        val tFrac = (stats.thumbnailBytes / barDenominator).coerceIn(0f, 1f)
                        val fFrac = (stats.feedAndTempBytes / barDenominator).coerceIn(0f, 1f)
                        if (mFrac > 0f) Box(Modifier.weight(mFrac).height(8.dp).background(crimson))
                        if (tFrac > 0f) Box(Modifier.weight(tFrac).height(8.dp).background(blue))
                        if (fFrac > 0f) Box(Modifier.weight(fFrac).height(8.dp).background(emerald))
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    CacheLegendChip(crimson, "Media", com.yuno.engine.CacheCleaner.formatBytes(stats.mediaBytes))
                    CacheLegendChip(blue, "Thumbnails", com.yuno.engine.CacheCleaner.formatBytes(stats.thumbnailBytes))
                    CacheLegendChip(emerald, "Feeds/Other", com.yuno.engine.CacheCleaner.formatBytes(stats.feedAndTempBytes))
                }
            }
        }

        // Auto Cache Limit Selector ("playback" SharedPreferences).
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0E0E13),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Storage,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "Video & audio cache limit",
                            color = Color.White,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = limitHelper,
                            color = Color.White.copy(alpha = 0.62f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                SegmentedControl(
                    options = limitOptions.map { "$it MB" },
                    selectedIndex = limitOptions.indexOf(currentLimit).coerceAtLeast(0),
                    onSelect = { idx ->
                        com.yuno.engine.MediaCacheManager.setLimitMb(context, limitOptions[idx])
                        refreshUsage()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // Granular Clear Rows.
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xFF0E0E13),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
        ) {
            Column(Modifier.fillMaxWidth()) {
                CacheClearRow(
                    icon = Icons.Rounded.VideoLibrary,
                    dotColor = crimson,
                    title = "Video & audio cache",
                    sizeLabel = com.yuno.engine.CacheCleaner.formatBytes(stats.mediaBytes),
                    subtitle = "Cached YouTube video, Shorts & song segments",
                    clearing = clearingBucket == "media",
                    enabled = !anyClearing,
                ) {
                    clearingBucket = "media"
                    scope.launch {
                        com.yuno.engine.CacheCleaner.clearMediaCache(context)
                        clearingBucket = null
                        refreshUsage()
                        Toast.makeText(context, "Video & audio cache cleared", Toast.LENGTH_SHORT).show()
                    }
                }
                RowDivider()
                CacheClearRow(
                    icon = Icons.Rounded.Image,
                    dotColor = blue,
                    title = "Thumbnails & cover art",
                    sizeLabel = com.yuno.engine.CacheCleaner.formatBytes(stats.thumbnailBytes),
                    subtitle = "Cached video thumbnails & album covers (100 MB max)",
                    clearing = clearingBucket == "thumbs",
                    enabled = !anyClearing,
                ) {
                    clearingBucket = "thumbs"
                    scope.launch {
                        com.yuno.engine.CacheCleaner.clearThumbnailCache(context)
                        clearingBucket = null
                        refreshUsage()
                        Toast.makeText(context, "Thumbnail cache cleared", Toast.LENGTH_SHORT).show()
                    }
                }
                RowDivider()
                CacheClearRow(
                    icon = Icons.Rounded.Dns,
                    dotColor = emerald,
                    title = "Feed & network cache",
                    sizeLabel = com.yuno.engine.CacheCleaner.formatBytes(stats.feedAndTempBytes),
                    subtitle = "Home/Music snapshots, DNS & playback route cache",
                    clearing = clearingBucket == "feed",
                    enabled = !anyClearing,
                ) {
                    clearingBucket = "feed"
                    scope.launch {
                        com.yuno.engine.CacheCleaner.clearFeedAndNetworkCache(context)
                        clearingBucket = null
                        refreshUsage()
                        Toast.makeText(context, "Feed & network cache cleared", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }

        // Primary 1-tap "Clear all cache" Button.
        Button(
            onClick = { if (!anyClearing) confirmClearAll = true },
            enabled = !anyClearing,
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = crimson,
                contentColor = Color.White,
                disabledContainerColor = crimson.copy(alpha = 0.45f),
                disabledContentColor = Color.White.copy(alpha = 0.8f),
            ),
        ) {
            if (clearingBucket == "all") {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = Color.White,
                    strokeWidth = 2.dp,
                )
                Spacer(Modifier.width(10.dp))
                Text("Clearing cache…", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            } else {
                Icon(
                    imageVector = Icons.Rounded.DeleteSweep,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text("Clear all cache", fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
        }

        Text(
            text = "Never clears your signed-in Google account, watch history, playlists, equalizer presets, or settings.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }

    if (confirmClearAll) {
        Dialog(onDismissRequest = { confirmClearAll = false }) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color(0xFF0E0E13),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
            ) {
                Column(
                    modifier = Modifier.padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "Clear GYTube cache?",
                        color = Color.White,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Frees up to $totalFormatted of temporary video, thumbnail, and feed cache. Your YouTube account, watch history, playlists, and settings will NOT be affected.",
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = { confirmClearAll = false }) {
                            Text("Cancel", color = Color.White.copy(alpha = 0.78f))
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = {
                                confirmClearAll = false
                                clearingBucket = "all"
                                scope.launch {
                                    val freedBytes = com.yuno.engine.CacheCleaner.clearAllCaches(context)
                                    val freedLabel = com.yuno.engine.CacheCleaner.formatBytes(freedBytes)
                                    clearingBucket = null
                                    refreshUsage()
                                    val msg = "Cleared $freedLabel of cache"
                                    player.actionMessage = msg
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = crimson,
                                contentColor = Color.White,
                            ),
                        ) {
                            Text("Clear cache", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CacheLegendChip(color: Color, label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(color),
            )
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.65f),
                style = MaterialTheme.typography.labelSmall,
            )
        }
        Text(
            text = value,
            color = Color.White,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun CacheClearRow(
    icon: ImageVector,
    dotColor: Color,
    title: String,
    sizeLabel: String,
    subtitle: String,
    clearing: Boolean,
    enabled: Boolean,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(dotColor.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = dotColor,
                modifier = Modifier.size(18.dp),
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    text = sizeLabel,
                    color = dotColor,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            Text(
                text = subtitle,
                color = Color.White.copy(alpha = 0.62f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(Color.White.copy(alpha = if (enabled) 0.11f else 0.05f))
                .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                .clickable(enabled = enabled, onClick = onClear)
                .padding(horizontal = 14.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (clearing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    color = Color.White,
                    strokeWidth = 1.8.dp,
                )
            } else {
                Text(
                    text = "Clear",
                    color = Color.White.copy(alpha = if (enabled) 0.94f else 0.45f),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun MusicAudioSettingsGroup(search: SettingsSearch) {
    val c = MaterialTheme.colorScheme
    SearchableSettingsGroup(search, header = "Music Player") {
        val artStyles = MusicArtworkStyle.entries
        val artStyleTitle = "Artwork style"
        val artStyleLine = MusicAudioSettings.artworkStyle.label
        row(artStyleTitle, artStyleLine, "artwork", "square", "full bleed", "backdrop", "music", "theme") {
            ChoiceRow(
                icon = Icons.Rounded.MusicNote,
                title = artStyleTitle,
                subtitle = artStyleLine,
                options = artStyles.map { it.label },
                selectedIndex = artStyles.indexOf(MusicAudioSettings.artworkStyle).coerceAtLeast(0),
            ) { MusicAudioSettings.setArtworkStyle(artStyles[it]) }
        }
        val ambientTitle = "Animated ambient background"
        val ambientLine = "Softly drift multi-color gradients extracted from album art while playing"
        row(ambientTitle, ambientLine, "ambient", "gradient", "mesh", "animation", "music") {
            ToggleRow(Icons.Rounded.MusicNote, ambientTitle, ambientLine, MusicAudioSettings.animatedAmbientBackground) {
                MusicAudioSettings.setAnimatedAmbientBackground(it)
            }
        }
        val previewTitle = "Show 1-line lyrics preview"
        val previewLine = "Display live synced lyric line above the scrubber when available"
        row(previewTitle, previewLine, "lyrics", "preview", "music") {
            ToggleRow(Icons.Rounded.MusicNote, previewTitle, previewLine, MusicAudioSettings.showLyricsPreview) {
                MusicAudioSettings.setShowLyricsPreview(it)
            }
        }
        val durTitle = "Show total duration instead of time remaining"
        val durLine = "Show total track length on the right of the scrubber instead of remaining countdown"
        row(durTitle, durLine, "duration", "remaining", "time", "music") {
            ToggleRow(Icons.Rounded.MusicNote, durTitle, durLine, MusicAudioSettings.showTotalDuration) {
                MusicAudioSettings.setShowTotalDuration(it)
            }
        }
        val cfSec = MusicAudioSettings.crossfadeSeconds
        val cfTitle = "Crossfade"
        val cfLine = if (cfSec == 0) {
            "Off · Uses native 0ms gapless playback"
        } else {
            "${cfSec}s equal-power crossfade between tracks (Music mode)"
        }
        row(cfTitle, cfLine, "crossfade", "gapless", "music", "fade") {
            SettingsRow(
                icon = Icons.Rounded.MusicNote,
                title = cfTitle,
                subtitle = cfLine,
            )
            Column(Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp)) {
                Slider(
                    value = cfSec.toFloat(),
                    onValueChange = { MusicAudioSettings.setCrossfade(it.roundToInt()) },
                    valueRange = 0f..12f,
                    steps = 11,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MusicAudioSettings.CROSSFADE_PRESETS.forEach { preset ->
                        val selected = cfSec == preset
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) c.primary.copy(alpha = 0.22f) else c.surfaceContainerHighest)
                                .clickable { MusicAudioSettings.setCrossfade(preset) }
                                .padding(vertical = 6.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (preset == 0) "Off" else "${preset}s",
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) c.primary else c.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
        val skipTitle = "Skip silence"
        val skipLine = "Automatically trim quiet intros and outros in Music mode"
        row(skipTitle, skipLine, "silence", "trim", "music") {
            ToggleRow(Icons.Rounded.SkipNext, skipTitle, skipLine, MusicAudioSettings.skipSilence) {
                MusicAudioSettings.setSkipSilence(it)
            }
        }
        val normTitle = "Normalize song volume"
        val normLine = "Balance loudness across quiet acoustic and loud mastered tracks in Music mode"
        row(normTitle, normLine, "loudness", "normalize", "volume", "replaygain", "music") {
            ToggleRow(Icons.Rounded.GraphicEq, normTitle, normLine, MusicAudioSettings.normalizeVolume) {
                MusicAudioSettings.setNormalizeVolume(it)
            }
        }
        val tiers = MusicQualityTier.entries
        val tierLabels = tiers.map { it.label }
        val wifiTitle = "Audio quality (Wi-Fi)"
        val wifiLine = "Stream bitrate preference on Wi-Fi (${MusicAudioSettings.wifiQuality.label})"
        row(wifiTitle, wifiLine, "wifi", "quality", "opus", "music") {
            ChoiceRow(
                icon = Icons.Rounded.GraphicEq,
                title = wifiTitle,
                subtitle = wifiLine,
                options = tierLabels,
                selectedIndex = tiers.indexOf(MusicAudioSettings.wifiQuality).coerceAtLeast(0),
            ) { MusicAudioSettings.setWifiQuality(tiers[it]) }
        }
        val mobileTitle = "Audio quality (Mobile data)"
        val mobileLine = "Fast-start bitrate preference on 4G/5G (${MusicAudioSettings.mobileQuality.label})"
        row(mobileTitle, mobileLine, "mobile", "cellular", "4g", "5g", "data saver", "music") {
            ChoiceRow(
                icon = Icons.Rounded.GraphicEq,
                title = mobileTitle,
                subtitle = mobileLine,
                options = tierLabels,
                selectedIndex = tiers.indexOf(MusicAudioSettings.mobileQuality).coerceAtLeast(0),
            ) { MusicAudioSettings.setMobileQuality(tiers[it]) }
        }
    }
}

@Composable
private fun DefaultLinksRow(player: PlayerState, search: SettingsSearch) {
    SearchableSettingsGroup(search) {
        DefaultLinksRowContent(player)
    }
}

@Composable
private fun SettingsGroupScope.DefaultLinksRowContent(player: PlayerState) {
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    var linkStatus by remember { mutableStateOf(readDefaultLinkStatus(context)) }
    DisposableEffect(lifecycle, context) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                linkStatus = readDefaultLinkStatus(context)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val title = "Open YouTube links by default"
    val subtitle = when (linkStatus) {
        true -> "Enabled — YouTube & youtu.be links open in GYTube"
        false -> "Needs setup — tap to enable in Open by default"
        null -> "Tap to configure supported web links in App info"
    }
    row(title, subtitle, "links", "default", "youtube", "browser", "url") {
        SettingsRow(
            icon = Icons.Rounded.Link,
            title = title,
            subtitle = subtitle,
            onClick = { openDefaultLinksSettings(context) { player.actionMessage = it } },
        )
    }
}

private fun readDefaultLinkStatus(context: Context): Boolean? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val mgr = context.getSystemService(DomainVerificationManager::class.java) ?: return null
    val state = runCatching { mgr.getDomainVerificationUserState(context.packageName) }.getOrNull() ?: return null
    if (!state.isLinkHandlingAllowed) return false
    val hosts = listOf("youtube.com", "www.youtube.com", "m.youtube.com", "music.youtube.com", "youtu.be")
    return hosts.any { host ->
        val code = state.hostToStateMap[host]
        code == DomainVerificationUserState.DOMAIN_STATE_VERIFIED ||
            code == DomainVerificationUserState.DOMAIN_STATE_SELECTED
    }
}

private fun openDefaultLinksSettings(context: Context, onMessage: (String) -> Unit) {
    val packageUri = Uri.fromParts("package", context.packageName, null)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val openByDefault = Intent(android.provider.Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, packageUri)
        try {
            context.startActivity(openByDefault.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (_: android.content.ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
    context.openOrSay(
        Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri),
        onMessage,
    )
}

@Composable
private fun CaptionsBody(search: SettingsSearch) {
    val kept = CaptionTranslator.downloaded.filter { it != "en" }.sortedBy { CaptionNames.language(it) }
    SearchableSettingsGroup(search, header = stringResource(R.string.captions_title)) {
        row(stringResource(R.string.captions_title), "preview") {
            Box(Modifier.padding(8.dp)) { CaptionPreview() }
        }
        val showTitle = stringResource(R.string.captions_show)
        row(showTitle, captionShowLabel(CaptionSettings.show)) {
            ChoiceRow(
                Icons.Rounded.ClosedCaption,
                showTitle,
                null,
                CaptionSettings.Show.entries.map { captionShowLabel(it) },
                CaptionSettings.Show.entries.indexOf(CaptionSettings.show),
            ) { CaptionSettings.chooseShow(CaptionSettings.Show.entries[it]) }
        }
        val lookTitle = stringResource(R.string.captions_look)
        row(lookTitle) {
            ChoiceRow(
                Icons.Rounded.ClosedCaption,
                lookTitle,
                null,
                CaptionSettings.Look.entries.map { stringResource(it.labelRes) },
                CaptionSettings.Look.entries.indexOf(CaptionSettings.look),
            ) { CaptionSettings.chooseLook(CaptionSettings.Look.entries[it]) }
        }
        val sizeTitle = stringResource(R.string.captions_size)
        row(sizeTitle) {
            ChoiceRow(
                Icons.Rounded.ClosedCaption,
                sizeTitle,
                null,
                CaptionSettings.sizes.map { stringResource(it.second) },
                CaptionSettings.sizes.indexOfFirst { it.first == CaptionSettings.size }.coerceAtLeast(0),
            ) { CaptionSettings.chooseSize(CaptionSettings.sizes[it].first) }
        }
        if (kept.isNotEmpty()) {
            val keptTitle = stringResource(R.string.captions_kept_languages)
            row(keptTitle, *kept.map { CaptionNames.language(it) }.toTypedArray()) {
                Column(Modifier.padding(horizontal = ROW_INSET, vertical = 12.dp)) {
                    Text(keptTitle, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onBackground)
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.horizontalScroll(rememberScrollState())) {
                        kept.forEach { lang ->
                            val name = CaptionNames.language(lang)
                            Row(
                                Modifier
                                    .padding(end = 8.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.outline)
                                    .padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                Box(
                                    Modifier
                                        .size(28.dp)
                                        .pressable { CaptionTranslator.delete(lang) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(SfIcons.Close, stringResource(R.string.captions_remove_language, name), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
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
private fun SponsorBlockBody(search: SettingsSearch) {
    SearchableSettingsGroup(
        search,
        header = stringResource(R.string.settings_sponsorblock),
        footer = stringResource(R.string.ui_sponsorblock_credit),
    ) {
        val title = stringResource(R.string.settings_sponsorblock)
        val line = stringResource(R.string.ui_sponsorblock_line)
        row(title, line) {
            ToggleRow(SfIcons.FastForward, title, line, SponsorBlock.enabled) { SponsorBlock.updateEnabled(it) }
        }
        SponsorBlock.Category.entries.forEach { category ->
            row(category.label, category.short, "sponsorblock") {
                ChoiceRow(
                    icon = SfIcons.FastForward,
                    title = category.label,
                    subtitle = null,
                    options = SponsorBlock.Action.entries.map { it.label },
                    selectedIndex = SponsorBlock.Action.entries.indexOf(SponsorBlock.actionFor(category)).coerceAtLeast(0),
                    enabled = SponsorBlock.enabled,
                    iconContent = {
                        Box(Modifier.size(ICON_SIZE), contentAlignment = Alignment.Center) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(category.color))
                        }
                    },
                ) { SponsorBlock.setAction(category, SponsorBlock.Action.entries[it]) }
            }
        }
    }
}

@Composable
private fun ShortsBody(search: SettingsSearch) {
    val context = LocalContext.current
    SearchableSettingsGroup(search, header = stringResource(R.string.ui_shorts)) {
        val title = stringResource(R.string.ui_shorts)
        val line = stringResource(if (ShortsSetting.enabled) R.string.ui_shorts_on_line else R.string.ui_shorts_off_line)
        row(title, line) {
            ToggleRow(SfIcons.Shorts, title, line, ShortsSetting.enabled) { ShortsSetting.set(context, it) }
        }
        val timerTitle = "Shorts feed timer"
        val timerLine = if (ShortsTimer.dailyMinutes == 0) {
            "0 min kill-switch active — Shorts tab and shelves hidden"
        } else if (ShortsTimer.dailyMinutes > 0) {
            "Daily limit: ${ShortsTimer.optionLabel(ShortsTimer.dailyMinutes)}"
        } else {
            "Limit daily Shorts watching (0 min hides Shorts completely)"
        }
        row(timerTitle, timerLine, "timer", "limit", "hide") {
            ChoiceRow(
                SfIcons.Clock,
                timerTitle,
                timerLine,
                ShortsTimer.OPTIONS.map { ShortsTimer.optionLabel(it) },
                ShortsTimer.OPTIONS.indexOf(ShortsTimer.dailyMinutes).coerceAtLeast(0),
            ) { idx ->
                ShortsTimer.setDailyMinutes(context, ShortsTimer.OPTIONS[idx])
            }
        }
    }
}

@Composable
private fun AppearanceBody(search: SettingsSearch) {
    SearchableSettingsGroup(search, header = stringResource(R.string.ui_appearance)) {
        val modeTitle = stringResource(R.string.settings_mode)
        row(modeTitle, stringResource(R.string.ui_mode_system), stringResource(R.string.ui_mode_light), stringResource(R.string.ui_mode_dark)) {
            ChoiceRow(
                Icons.Rounded.DarkMode,
                modeTitle,
                null,
                listOf("system", "light", "dark").map { modeLabel(it) },
                listOf("system", "light", "dark").indexOf(ThemeSettings.mode).coerceAtLeast(0),
            ) { ThemeSettings.chooseMode(listOf("system", "light", "dark")[it]) }
        }
        val amoledTitle = "True AMOLED Black (#000000)"
        val amoledLine = "Use pure black backgrounds in dark mode for OLED power savings"
        row(amoledTitle, amoledLine, "amoled", "oled", "black") {
            ToggleRow(Icons.Rounded.DarkMode, amoledTitle, amoledLine, ThemeSettings.amoledBlack, onCheckedChange = ThemeSettings::chooseAmoledBlack)
        }
        val subsBarTitle = "Show Subscriptions in bottom bar"
        val subsBarLine = "Pin Subs beside Home & You in addition to the top chip bar"
        row(subsBarTitle, subsBarLine, "subscriptions", "nav", "bottom") {
            ToggleRow(SfIcons.Subscriptions, subsBarTitle, subsBarLine, ThemeSettings.showSubsInBottomBar, onCheckedChange = ThemeSettings::chooseShowSubsInBottomBar)
        }
        val colorTitle = stringResource(R.string.settings_channel_colors)
        val colorLine = stringResource(R.string.settings_channel_colors_line)
        row(colorTitle, colorLine) {
            ToggleRow(SfIcons.Palette, colorTitle, colorLine, ChannelColorSetting.enabled, onCheckedChange = ChannelColorSetting::set)
        }
    }
}

@Composable
private fun LanguageBody(search: SettingsSearch) {
    val context = LocalContext.current
    val chosen = AppLanguage.pickedChoice
    val options = listOf("" to phoneLanguageLabel()) + AppLanguage.choices.map { it.tag to it.name }
    if (search.inPage) {
        ChoiceGroup(
            options = options,
            selected = options.firstOrNull { it.first == chosen } ?: (chosen to ""),
            label = { it.second },
            footer = stringResource(R.string.language_line),
        ) { (tag, _) -> context.findActivity()?.let { AppLanguage.pick(it, tag) } }
        return
    }
    SearchableSettingsGroup(search, header = stringResource(R.string.language_title)) {
        options.forEach { (tag, label) ->
            row(label, stringResource(R.string.language_title)) {
                SettingsRow(
                    icon = SfIcons.Language,
                    title = label,
                    showChevron = false,
                    onClick = { context.findActivity()?.let { AppLanguage.pick(it, tag) } },
                )
            }
        }
    }
}

@Composable
private fun NotificationsBody(player: PlayerState, search: SettingsSearch) {
    val context = LocalContext.current
    val toggle = rememberBellToggle(onMessage = { player.actionMessage = it })
    val channels = remember { Bells.on.values.sortedBy { it.name?.lowercase() ?: it.id } }
    SearchableSettingsGroup(search, header = stringResource(R.string.settings_notifications)) {
        if (channels.isEmpty()) {
            row(stringResource(R.string.settings_bells_empty)) {
                Text(
                    stringResource(R.string.settings_bells_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = ROW_INSET, vertical = 14.dp),
                )
            }
        }
        channels.forEach { channel ->
            val on = Bells.isOn(channel.id)
            val name = channel.name ?: channel.id
            row(name, stringResource(R.string.settings_bell_line), "bell") {
                SettingsRow(
                    title = name,
                    subtitle = stringResource(if (on) R.string.settings_bell_line else R.string.settings_off),
                    iconContent = { ChannelAvatar(channel.avatar, name, size = 22) },
                    trailing = {
                        IosSwitch(checked = on, onCheckedChange = { toggle(channel) })
                    },
                    onClick = { toggle(channel) },
                )
            }
        }
        val systemTitle = stringResource(R.string.settings_system_notifications)
        val systemLine = stringResource(R.string.settings_system_notifications_line)
        row(systemTitle, systemLine) {
            SettingsRow(icon = Icons.Rounded.Notifications, title = systemTitle, subtitle = systemLine, onClick = {
                context.openOrSay(
                    Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, context.packageName),
                ) { player.actionMessage = it }
            })
        }
    }
}

@Composable
private fun AboutBody(player: PlayerState, search: SettingsSearch) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shareTitle = stringResource(R.string.settings_crash_share)
    val updateState by com.yuno.update.AppUpdater.uiState.collectAsState()
    val autoCheck by com.yuno.update.AppUpdater.autoCheckEnabled.collectAsState()

    SearchableSettingsGroup(search, header = stringResource(R.string.settings_about)) {
        val versionTitle = "GYTube v${BuildConfig.VERSION_NAME}"
        val buildLine = "Build ${BuildConfig.VERSION_CODE}"
        row(versionTitle, buildLine, "version", "build") {
            SettingsRow(
                icon = Icons.Rounded.Info,
                title = versionTitle,
                subtitle = buildLine,
                showChevron = false,
            )
        }
        val autoCheckTitle = "Auto-check for updates"
        val autoCheckLine = "Check GitHub releases every 12 hours on launch"
        row(autoCheckTitle, autoCheckLine, "update", "auto", "github") {
            ToggleRow(
                icon = Icons.Rounded.SystemUpdateAlt,
                title = autoCheckTitle,
                subtitle = autoCheckLine,
                checked = autoCheck,
            ) { com.yuno.update.AppUpdater.setAutoCheckEnabled(it) }
        }
        val checkTitle = "Check for updates"
        val availableInfo = when (val st = updateState) {
            is com.yuno.update.UpdateUiState.Available -> st.info
            is com.yuno.update.UpdateUiState.Downloading -> st.info
            is com.yuno.update.UpdateUiState.Verifying -> st.info
            is com.yuno.update.UpdateUiState.Installing -> st.info
            is com.yuno.update.UpdateUiState.PermissionRequired -> st.info
            is com.yuno.update.UpdateUiState.Error -> st.info
            else -> null
        }
        val checkSubtitle = when (val st = updateState) {
            is com.yuno.update.UpdateUiState.Checking -> "Checking GitHub releases…"
            is com.yuno.update.UpdateUiState.UpToDate -> st.message ?: "You're on the latest version"
            is com.yuno.update.UpdateUiState.Available -> "Update available (v${st.info.version}) · tap to update"
            is com.yuno.update.UpdateUiState.Downloading -> "Downloading ${(st.progress * 100f).toInt()}%…"
            is com.yuno.update.UpdateUiState.Verifying -> "Verifying APK package…"
            is com.yuno.update.UpdateUiState.Installing -> "Installing update…"
            is com.yuno.update.UpdateUiState.PermissionRequired -> "Permission required · tap to continue"
            is com.yuno.update.UpdateUiState.Error -> st.message
            is com.yuno.update.UpdateUiState.Idle -> "Tap to check yogshm/yunoyt"
        }
        row(checkTitle, checkSubtitle, "update", "check", "latest", "github") {
            SettingsRow(
                icon = Icons.Rounded.SystemUpdateAlt,
                title = checkTitle,
                subtitle = checkSubtitle,
                enabled = updateState !is com.yuno.update.UpdateUiState.Checking,
                trailing = availableInfo?.let { info ->
                    {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFFFF1F42))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = "Update available (v${info.version})",
                                color = Color.White,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                            )
                        }
                    }
                },
                onClick = {
                    if (availableInfo != null) {
                        com.yuno.update.AppUpdater.openDialog()
                    } else {
                        com.yuno.update.AppUpdater.checkManually()
                    }
                },
            )
        }
        val crashTitle = stringResource(R.string.settings_crash_title)
        val crashLine = stringResource(if (CrashLog.newest > 0L) R.string.settings_crash_saved else R.string.settings_crash_none)
        row(crashTitle, crashLine) {
            SettingsRow(icon = Icons.Rounded.BugReport, title = crashTitle, subtitle = crashLine, onClick = {
                scope.launch {
                    val text = withContext(Dispatchers.IO) { CrashLog.report(context) }
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_SUBJECT, "GYTube crash report")
                        .putExtra(Intent.EXTRA_TEXT, text)
                    context.openOrSay(Intent.createChooser(send, shareTitle)) { player.actionMessage = it }
                    CrashLog.markShared()
                }
            })
        }
        val sourceTitle = stringResource(R.string.settings_source)
        val sourceLine = stringResource(R.string.settings_source_line)
        row(sourceTitle, sourceLine, "github") {
            SettingsRow(icon = Icons.Rounded.Code, title = sourceTitle, subtitle = sourceLine, onClick = {
                context.openOrSay(Intent(Intent.ACTION_VIEW, Uri.parse(SourceUrl))) { player.actionMessage = it }
            })
        }
    }
}

@Composable
private fun AccountBody(onSignIn: () -> Unit, onSignedOut: () -> Unit) {
    val profile = Account.profile
    if (profile == null) {
        SettingsGroup(footer = "Guest mode — Sign in for personalized YouTube feeds", topSpacing = 0.dp) {
            SettingsRow(
                icon = SfIcons.Person,
                title = stringResource(R.string.ui_sign_in_with_google),
                subtitle = "Guest mode — Sign in for personalized YouTube feeds",
                onClick = onSignIn,
            )
        }
        return
    }
    val algoSyncText = if (Account.hasBrandAccount) {
        "Algorithm sync: Active (Brand Account)"
    } else {
        "Algorithm sync: Active (Signed-in)"
    }
    val syncStatus by InnerTube.WatchHistorySyncStatus.state.collectAsState()
    val historySyncLine = remember(syncStatus) {
        if (syncStatus.updatedAtMs > 0L) {
            val ageSec = ((System.currentTimeMillis() - syncStatus.updatedAtMs) / 1000L).coerceAtLeast(0L)
            val ageLabel = when {
                ageSec < 60L -> "${ageSec}s ago"
                ageSec < 3600L -> "${ageSec / 60L}m ago"
                else -> "${ageSec / 3600L}h ago"
            }
            "Watch history sync: ${syncStatus.detail} • $ageLabel"
        } else {
            "Watch history sync: ${syncStatus.detail}"
        }
    }
    SettingsGroup(footer = stringResource(R.string.settings_sync_note), topSpacing = 0.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelAvatar(profile.avatar, profile.name, size = 52)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(profile.name, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground, maxLines = 1)
                profile.handle?.let {
                    Spacer(Modifier.height(2.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = algoSyncText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = historySyncLine,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (syncStatus.ok == false) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        RowDivider()
        DestructiveRow(stringResource(R.string.ui_sign_out)) {
            Account.signOut()
            onSignedOut()
        }
    }
}

@Composable
private fun ToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    SettingsRow(
        icon = icon,
        title = title,
        subtitle = subtitle,
        enabled = enabled,
        trailing = { IosSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled) },
        onClick = if (enabled) {{ onCheckedChange(!checked) }} else null,
    )
}

@Composable
private fun ChoiceRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    options: List<String>,
    selectedIndex: Int,
    enabled: Boolean = true,
    iconContent: (@Composable () -> Unit)? = null,
    onSelect: (Int) -> Unit,
) {
    SettingsRow(icon = icon, title = title, subtitle = subtitle, enabled = enabled, iconContent = iconContent)
    SegmentedControl(
        options = options,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        enabled = enabled,
        modifier = Modifier.padding(start = ROW_INSET, end = ROW_INSET, bottom = 14.dp),
    )
}

@Composable
private fun captionShowLabel(show: CaptionSettings.Show): String = when (show) {
    CaptionSettings.Show.Never -> stringResource(R.string.captions_show_never)
    CaptionSettings.Show.Always -> stringResource(R.string.captions_show_always)
    CaptionSettings.Show.Foreign -> stringResource(R.string.captions_show_foreign, CaptionNames.language(CaptionSettings.appLanguage))
}

@Composable
private fun modeLabel(mode: String): String = when (mode) {
    "light" -> stringResource(R.string.ui_mode_light)
    "dark" -> stringResource(R.string.ui_mode_dark)
    else -> stringResource(R.string.ui_mode_system)
}

@Composable
private fun phoneLanguageLabel(): String {
    val phone = AppLanguage.phoneLocale
    val name = AppLanguage.choices.firstOrNull { java.util.Locale.forLanguageTag(it.tag).language == phone.language }?.name
        ?: phone.getDisplayLanguage(phone).replaceFirstChar { it.titlecase(phone) }
    return stringResource(R.string.language_phone_named, name)
}

private fun android.content.Context.openOrSay(intent: Intent, onMessage: (String) -> Unit) {
    try {
        startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: android.content.ActivityNotFoundException) {
        onMessage(str(R.string.settings_no_app))
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}

