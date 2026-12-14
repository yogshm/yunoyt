package com.yuno

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.annotation.StringRes
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DoNotDisturbOn
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.WatchLater
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import android.view.inputmethod.InputMethodManager
import com.yuno.icons.SfIcons

// ── Long-press options ─────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoOptionsSheet(
    video: VideoItem,
    player: PlayerState,
    onDismiss: () -> Unit,
    onRemoveFromHistory: ((VideoItem) -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surfaceContainerLow,
    ) {
        Row(Modifier.padding(horizontal = 20.dp).padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Thumbnail(video.thumbnail, Modifier.width(112.dp).aspectRatio(16f / 9f), radius = 14)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(video.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(video.channel, color = c.onSurfaceVariant, fontSize = 13.sp, maxLines = 1)
            }
        }
        OptionRow(Icons.Rounded.PlaylistPlay, "Play next in queue") { player.playNext(video); onDismiss() }
        OptionRow(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to queue") { player.addToQueue(video); onDismiss() }
        if (Account.signedIn) {
            OptionRow(Icons.Rounded.WatchLater, stringResource(R.string.ui_save_to_watch_later)) { player.saveToWatchLater(video); onDismiss() }
            OptionRow(Icons.Rounded.LibraryAdd, stringResource(R.string.ui_save_to_playlist)) { onDismiss(); player.openPlaylists(video) }
        }
        video.channelUrl?.let { channelUrl ->
            val openChannel = LocalChannelOpener.current
            OptionRow(Icons.Rounded.Person, "Go to channel") {
                onDismiss()
                player.fullscreen = false
                player.expanded = false
                openChannel(channelUrl)
            }
        }
        OptionRow(Icons.Rounded.Share, stringResource(R.string.ui_share)) {
            shareLink(context, "https://youtu.be/${video.id}", video.title)
            onDismiss()
        }
        onRemoveFromHistory?.let { remove ->
            OptionRow(Icons.Rounded.DeleteOutline, "Remove from watch history") {
                remove(video)
                onDismiss()
            }
        }
        video.feedback?.notInterested?.let {
            OptionRow(Icons.Rounded.DoNotDisturbOn, stringResource(R.string.ui_not_interested)) { player.notInterested(video); onDismiss() }
        }
        video.feedback?.dontRecommend?.let {
            OptionRow(Icons.Rounded.RemoveCircleOutline, stringResource(R.string.ui_dont_recommend_channel)) { player.dontRecommendChannel(video); onDismiss() }
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ── Save to playlist (GitHub issue #12) ─────────────────────────────────────────

/**
 * Every playlist on the account (Watch later first) with a check for the ones holding the
 * video; a tap adds or removes it there and then. "New playlist" makes one with the video in it.
 * Writes run in [PlayerState], so closing the sheet never cancels one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveToPlaylistSheet(player: PlayerState, video: VideoItem, maxHeight: Dp) {
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = player::closePlaylists,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = c.surfaceContainerLow,
        // The video above stays as it is, as with the comments; a tap there still closes the sheet.
        scrimColor = Color.Transparent,
    ) {
        // Always exactly [maxHeight] tall (where the comments panel rests), handle and nav bar
        // included, like the comments: a sheet sized to its content set off for the spinner's
        // height and changed course when the playlists arrived (a hiccup mid-rise). Sized here,
        // not on the sheet: a size on the sheet's own modifier also becomes the height it rests
        // against, so it hung from the top.
        val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val listHeight = (maxHeight - SheetHandleHeight - nav).coerceAtLeast(240.dp)
        Box(Modifier.height(listHeight)) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
            Text(
                stringResource(R.string.ui_save_to_playlist),
                fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 21.sp,
                modifier = Modifier.padding(horizontal = PageGutter),
            )
            Text(
                video.title, color = c.onSurfaceVariant, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = PageGutter, end = PageGutter, top = 2.dp, bottom = 10.dp),
            )
            val choices = player.playlistChoices
            val error = player.playlistError
            when {
                error != null -> Column(Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error, color = c.onSurfaceVariant, fontSize = 14.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    PillButton(stringResource(R.string.ui_try_again), { player.openPlaylists(video) })
                }
                choices == null -> PlaylistChoiceSkeletons()
                else -> {
                    choices.forEach { choice ->
                        PlaylistChoiceRow(choice) { player.setInPlaylist(video, choice, add = choice.contains != true) }
                    }
                    NewPlaylistRow { title, privacy -> player.createPlaylist(video, title, privacy) }
                }
            }
        }
        // "Saved to …" lands over the list: the sheet is its own window, so the player's own
        // note would sit hidden underneath it.
        SheetMessage(player.actionMessage, Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp))
        }
    }
}

/** The player's confirmation pill inside a sheet: rises and fades in, sinks out (the player clears it). */
@Composable
private fun SheetMessage(message: String?, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    val reduced = rememberReducedMotion()
    // Keeps the last text while it fades out.
    val last = remember { arrayOfNulls<String>(1) }
    if (message != null) last[0] = message
    val t by animateFloatAsState(
        if (message != null) 1f else 0f,
        if (reduced) snap() else if (message != null) spring(dampingRatio = 0.7f, stiffness = 520f) else tween(180, easing = Motion.Exit),
        label = "sheetMessage",
    )
    val text = last[0] ?: return
    if (t == 0f && message == null) return
    Box(
        modifier
            .graphicsLayer {
                alpha = t.coerceIn(0f, 1f)
                translationY = (1f - t) * 24.dp.toPx()
                val sc = 0.9f + 0.1f * t
                scaleX = sc; scaleY = sc
            }
            .clip(CircleShape)
            .background(c.inverseSurface)
            .padding(horizontal = 18.dp, vertical = 11.dp),
    ) { Text(text, color = c.inverseOnSurface, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
}

/** Material's drag handle: 4 dp bar with 22 dp above and below. */
private val SheetHandleHeight = 48.dp

@Composable
private fun PlaylistChoiceRow(choice: PlaylistChoice, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val on = choice.contains == true
    Row(
        Modifier.fillMaxWidth().pressable(pressedScale = 0.98f, onClick = onClick).padding(horizontal = PageGutter, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (choice.id == "WL") SfIcons.Clock else SfIcons.PlaylistPlay, null, tint = c.onSurface)
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            Text(choice.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            privacyLabel(choice.privacy)?.let { Text(stringResource(it), color = c.onSurfaceVariant, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        }
        Spacer(Modifier.width(12.dp))
        // Streamlined checklist checkbox indicator (rounded square with animated primary check).
        val reduced = rememberReducedMotion()
        val fill by androidx.compose.animation.animateColorAsState(
            if (on) c.primary else Color.Transparent, if (reduced) snap() else tween(200), label = "choiceFill",
        )
        val borderColor = if (on) c.primary else c.onSurfaceVariant.copy(alpha = 0.55f)
        val checkShape = RoundedCornerShape(7.dp)
        Box(
            Modifier
                .size(24.dp)
                .squishOn(on)
                .clip(checkShape)
                .background(fill, checkShape)
                .border(1.5.dp, borderColor, checkShape),
            contentAlignment = Alignment.Center,
        ) {
            if (on) Icon(SfIcons.Check, "Saved", tint = c.onPrimary, modifier = Modifier.size(16.dp))
        }
    }
}

@StringRes
private fun privacyLabel(privacy: String?): Int? = when (privacy) {
    "PRIVATE" -> R.string.ui_privacy_private
    "UNLISTED" -> R.string.ui_privacy_unlisted
    "PUBLIC" -> R.string.ui_privacy_public
    else -> null
}

@Composable
private fun NewPlaylistRow(onCreate: (title: String, privacy: String) -> Unit) {
    val c = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    if (!open) {
        OptionRow(SfIcons.Add, "New playlist") { open = true }
        return
    }
    var title by remember { mutableStateOf("") }
    var privacy by remember { mutableStateOf("PRIVATE") }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val view = LocalView.current
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    fun create() {
        val name = title.trim()
        if (name.isEmpty()) return
        // As on every field: Done closes the keyboard (the window-level hide comes later or the IME undoes it).
        focus.clearFocus(force = true)
        keyboard?.hide()
        view.postDelayed({ view.context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(view.windowToken, 0) }, 120)
        onCreate(name, privacy)
        open = false
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = PageGutter, vertical = 8.dp)) {
        Box(
            Modifier.fillMaxWidth().height(56.dp).clip(CircleShape).background(c.surfaceContainerHigh).padding(horizontal = 20.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (title.isEmpty()) Text(stringResource(R.string.ui_playlist_name), color = c.onSurfaceVariant, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            BasicTextField(
                value = title,
                onValueChange = { title = it.take(150) },
                singleLine = true,
                textStyle = OwnDirectionText.merge(TextStyle(color = c.onSurface, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, capitalization = KeyboardCapitalization.Sentences),
                keyboardActions = KeyboardActions(onDone = { create() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focusRequester).onPreviewKeyEvent { e ->
                    if (e.key == Key.Enter || e.key == Key.NumPadEnter) {
                        if (e.type == KeyEventType.KeyDown) create()
                        true
                    } else false
                },
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("PRIVATE", "UNLISTED", "PUBLIC").forEach { key ->
                    val on = privacy == key
                    Box(
                        Modifier
                            .pressable { privacy = key }
                            .clip(RoundedCornerShape(if (on) 18.dp else 10.dp))
                            .background(if (on) c.secondaryContainer else c.surfaceContainerHighest)
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                    ) { Text(stringResource(privacyLabel(key)!!), color = if (on) c.onSecondaryContainer else c.onSurfaceVariant, fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                }
            }
            Spacer(Modifier.width(8.dp))
            val ready = title.isNotBlank()
            Box(
                Modifier
                    .pressable(enabled = ready, onClick = ::create)
                    .clip(CircleShape)
                    .background(c.primary)
                    .graphicsLayer { alpha = if (ready) 1f else 0.4f }
                    .padding(horizontal = 18.dp, vertical = 9.dp),
            ) { Text(stringResource(R.string.ui_create), color = c.onPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp) }
        }
    }
}

@Composable
private fun OptionRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().pressable(pressedScale = 0.98f, onClick = onClick).padding(horizontal = PageGutter, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = c.onSurface)
        Spacer(Modifier.width(18.dp))
        Text(label, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
    }
}

// ── Queue ──────────────────────────────────────────────────────────────────────

/** Card under the player when something is queued; opens the queue sheet. */
@Composable
fun QueueCard(player: PlayerState, onOpen: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val queue = player.queue
    // Once the queue empties (Clear, or its last video started), the card keeps what it
    // showed while it slides away and its space closes.
    var shown by remember { mutableStateOf(queue.firstOrNull()?.let { it to queue.size }) }
    LaunchedEffect(queue) { if (queue.isNotEmpty()) shown = queue.first() to queue.size }
    val leaving = queue.isEmpty()
    val (next, count) = queue.firstOrNull()?.let { it to queue.size } ?: shown ?: return
    val slide = remember { Animatable(0f) }
    val size = remember { Animatable(1f, visibilityThreshold = 0.0005f) }
    LaunchedEffect(leaving) {
        if (!leaving) { slide.snapTo(0f); size.snapTo(1f); return@LaunchedEffect }
        slide.animateTo(1f, tween(SlideAwayMs, easing = Motion.Exit))
        size.animateTo(0f, QueueCloseSpec)
        if (player.queue.isEmpty()) shown = null
    }
    SlideAway(slide = { slide.value }, size = { size.value }) {
        Row(
            Modifier
                .padding(top = 16.dp)
                .fillMaxWidth()
                .pressable(enabled = !leaving, pressedScale = 0.98f, onClick = onOpen)
                .clip(RoundedCornerShape(24.dp))
                .background(c.secondaryContainer)
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Thumbnail(next.thumbnail, Modifier.width(88.dp).aspectRatio(16f / 9f), radius = 12)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    plural(R.plurals.ui_queue_count, count.toLong(), count),
                    color = c.onSecondaryContainer, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp,
                )
                Text(next.title, color = c.onSecondaryContainer, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            // Its own tap: clearing doesn't open the sheet.
            Row(
                Modifier
                    .pressable(enabled = !leaving) { player.clearQueue() }
                    .clip(CircleShape)
                    .background(c.secondary)
                    .padding(start = 10.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(SfIcons.ClearAll, null, tint = c.onSecondary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.ui_clear), color = c.onSecondary, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(player: PlayerState, onDismiss: () -> Unit) {
    val dark = isDarkTheme()
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = if (dark) Color(0xFF161616) else c.surfaceContainerLow,
    ) {
        QueuePanelContent(
            player = player,
            darkChrome = dark,
            onDismiss = onDismiss,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.68f),
        )
    }
}

@Composable
fun FullscreenQueueDrawer(player: PlayerState, onDismiss: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            )
            .windowInsetsPadding(WindowInsets.displayCutout)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(420.dp)
                .frostedSurface(
                    shape = RoundedCornerShape(20.dp),
                    dark = true,
                    containerColor = Color(0xEB161616),
                    borderColor = Color.White.copy(alpha = 0.14f),
                    elevation = 16.dp,
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                ),
        ) {
            QueuePanelContent(
                player = player,
                darkChrome = true,
                onDismiss = onDismiss,
                modifier = Modifier.fillMaxSize().padding(top = 14.dp),
            )
        }
    }
}

@Composable
internal fun QueuePanelContent(
    player: PlayerState,
    darkChrome: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val items = player.queueItems
    val curIdx = player.queueIndex
    val upcomingCount = if (curIdx >= 0) (items.size - (curIdx + 1)).coerceAtLeast(0) else 0
    val titleColor = if (darkChrome) Color.White else c.onSurface
    val subColor = if (darkChrome) Color.White.copy(alpha = 0.7f) else c.onSurfaceVariant
    val dividerColor = if (darkChrome) Color.White.copy(alpha = 0.09f) else c.outlineVariant.copy(alpha = 0.5f)
    val listState = rememberLazyListState()

    Column(modifier) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = PageGutter).padding(bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Queue", fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, color = titleColor)
                if (items.isNotEmpty()) {
                    val posText = if (curIdx in items.indices) "${curIdx + 1} / ${items.size}" else "${items.size} queued"
                    val subText = if (upcomingCount > 0) "$posText · $upcomingCount up next" else posText
                    Text(subText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = subColor)
                }
            }
            if (items.isNotEmpty()) {
                Text(
                    stringResource(R.string.ui_clear),
                    color = if (darkChrome) Color(0xFFFF4E6E) else c.primary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.5.sp,
                    modifier = Modifier
                        .clip(CircleShape)
                        .pressable { player.clearQueue() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
                Spacer(Modifier.width(4.dp))
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(if (darkChrome) Color.White.copy(alpha = 0.12f) else c.surfaceContainerHigh)
                    .pressable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Close queue", tint = titleColor, modifier = Modifier.size(18.dp))
            }
        }
        HorizontalDivider(thickness = 1.dp, color = dividerColor)
        if (items.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).padding(horizontal = PageGutter, vertical = 32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Your queue is empty — tap ⋮ on any video to Play next or Add to queue",
                    color = subColor,
                    fontSize = 13.5.sp,
                    lineHeight = 19.sp,
                    textAlign = TextAlign.Center,
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(vertical = 8.dp),
            ) {
                itemsIndexed(items, key = { _, item -> item.uid }, contentType = { _, _ -> "queue_row" }) { index, entry ->
                    val isCurrent = index == curIdx
                    val rowBg = when {
                        isCurrent && darkChrome -> Color(0x28FF0033)
                        isCurrent -> c.primary.copy(alpha = 0.12f)
                        else -> Color.Transparent
                    }
                    Column(Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 3.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(rowBg)
                                .pressable(pressedScale = 0.99f) { player.playQueueAt(index) }
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(96.dp)
                                    .aspectRatio(16f / 9f)
                                    .clip(RoundedCornerShape(10.dp)),
                            ) {
                                Thumbnail(
                                    url = entry.thumbnailUrl,
                                    videoId = entry.videoId,
                                    radius = 10,
                                    modifier = Modifier.fillMaxSize(),
                                )
                                if (isCurrent) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopStart)
                                            .padding(4.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xE6FF0033))
                                            .padding(horizontal = 5.dp, vertical = 2.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = "Now playing", tint = Color.White, modifier = Modifier.size(12.dp))
                                    }
                                }
                                entry.durationText?.takeIf { it.isNotBlank() }?.let { dur ->
                                    Text(
                                        dur,
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(4.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(if (entry.live) Color(0xE6CC0000) else Color(0xCC000000))
                                            .padding(horizontal = 4.dp, vertical = 1.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    entry.title.ifBlank { entry.videoId },
                                    color = titleColor,
                                    fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.Bold,
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (entry.channelName.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(
                                        entry.channelName,
                                        color = subColor,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .pressable(enabled = index > 0) { player.moveQueueItem(index, index - 1) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Rounded.KeyboardArrowUp,
                                        contentDescription = "Move up",
                                        tint = if (index > 0) subColor else subColor.copy(alpha = 0.25f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .pressable(enabled = index < items.lastIndex) { player.moveQueueItem(index, index + 1) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "Move down",
                                        tint = if (index < items.lastIndex) subColor else subColor.copy(alpha = 0.25f),
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .pressable { player.removeQueueAt(index) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Remove from queue", tint = subColor, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                        if (index < items.lastIndex) {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = dividerColor,
                                modifier = Modifier.padding(horizontal = 18.dp),
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
    }
}

private const val SlideAwayMs = 300
private const val SlideAwayStaggerMs = 40
private val QueueCloseSpec = spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = 0.0005f)

/**
 * Clearing the queue: [content] slides right by [slide] (0..1, fully past the edge at 1)
 * and keeps [size] of its height, so the space it leaves can close smoothly. Both are read
 * per frame in layout only.
 */
@Composable
private fun SlideAway(slide: () -> Float, size: () -> Float = { 1f }, content: @Composable () -> Unit) {
    Layout(content) { measurables, constraints ->
        val placeable = measurables.single().measure(constraints)
        layout(placeable.width, (placeable.height * size()).roundToInt()) {
            // Past the right edge entirely, padding and shadow included.
            placeable.placeRelativeWithLayer(0, 0) { translationX = slide() * (placeable.width + 24.dp.toPx()) }
        }
    }
}

// ── SponsorBlock settings (inside the account sheet) ───────────────────────────

@Composable
fun SponsorBlockSettings() {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        SettingSwitchRow("SponsorBlock", "Skip sponsor reads and other segments", SponsorBlock.enabled, SponsorBlock::updateEnabled)
        if (SponsorBlock.enabled) {
            Spacer(Modifier.height(10.dp))
            SponsorBlock.Category.entries.forEach { category -> CategoryRow(category) }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "Segments from SponsorBlock (sponsor.ajay.app), a community project. Data licensed CC BY-NC-SA 4.0.",
            color = c.onSurfaceVariant, fontSize = 11.5.sp, lineHeight = 16.sp,
        )
    }
}

@Composable
private fun CategoryRow(category: SponsorBlock.Category) {
    val c = MaterialTheme.colorScheme
    val current = SponsorBlock.actionFor(category)
    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(10.dp).clip(CircleShape).background(category.color))
            Spacer(Modifier.width(8.dp))
            Text(category.label, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SponsorBlock.Action.entries.forEach { action ->
                val on = action == current
                Box(
                    Modifier
                        .pressable { SponsorBlock.setAction(category, action) }
                        .clip(RoundedCornerShape(if (on) 18.dp else 10.dp))
                        .background(if (on) c.secondaryContainer else c.surfaceContainerHighest)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                ) {
                    Text(action.label, color = if (on) c.onSecondaryContainer else c.onSurfaceVariant, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

// ── Shorts (inside the account sheet) ─────────────────────────────────────────

/** GitHub issue #21: the Shorts tab can go (and with it its feed and the shorts kept on disk). */
@Composable
fun ShortsSettings() {
    val context = LocalContext.current
    SettingSwitchRow(
        "Shorts",
        if (ShortsSetting.enabled) "Show the Shorts tab" else "The Shorts tab is hidden and no Shorts are loaded",
        ShortsSetting.enabled,
    ) { ShortsSetting.set(context, it) }
}

/**
 * A setting's title and line, with its switch. The layout is the English one in every language
 * (supportsRtl="false"), except this: on an RTL phone (Arabic) the switch sits LEFT of the words and
 * is mirrored (on = thumb to the left), as in Android's own Settings there (checked 2026-10-30, Display
 * › Dark theme in Arabic) and as Derek allowed.
 */
@Composable
private fun SettingSwitchRow(title: String, line: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val c = MaterialTheme.colorScheme
    val rtl = rememberRtlLanguage()
    val toggle = @Composable {
        CompositionLocalProvider(LocalLayoutDirection provides if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr) {
            Switch(checked = checked, onCheckedChange = onCheckedChange, colors = SwitchDefaults.colors(checkedTrackColor = c.primary))
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (rtl) {
            toggle()
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
            Text(line, color = c.onSurfaceVariant, fontSize = 13.sp)
        }
        if (!rtl) toggle()
    }
}

// ── Appearance (inside the account sheet) ──────────────────────────────────────

/** System, Light or Dark. An older AMOLED choice reads as Dark. */
@Composable
fun AppearanceSettings() {
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Text("Appearance", fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("system" to "System", "light" to "Light", "dark" to "Dark").forEach { (key, label) ->
                val on = ThemeSettings.mode == key
                Box(
                    Modifier
                        .pressable { ThemeSettings.chooseMode(key) }
                        .clip(RoundedCornerShape(if (on) 18.dp else 10.dp))
                        .background(if (on) c.secondaryContainer else c.surfaceContainerHighest)
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) { Text(label, color = if (on) c.onSecondaryContainer else c.onSurfaceVariant, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, softWrap = false) }
            }
        }
        Spacer(Modifier.height(12.dp))
        SettingSwitchRow(
            "True AMOLED Black (#000000)",
            "Pure black backgrounds in dark mode",
            ThemeSettings.amoledBlack,
            ThemeSettings::chooseAmoledBlack,
        )
        Spacer(Modifier.height(10.dp))
        SettingSwitchRow(
            "Show Subscriptions in bottom bar",
            "Pin Subs beside Home & You",
            ThemeSettings.showSubsInBottomBar,
            ThemeSettings::chooseShowSubsInBottomBar,
        )
    }
}
