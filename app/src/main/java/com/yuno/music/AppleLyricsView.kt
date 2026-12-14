package com.yuno.music

import android.view.HapticFeedbackConstants
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Apple Music-inspired synced lyrics canvas:
 * - Active line illuminates bright white with subtle spring scale;
 * - Inactive lines fade cleanly with distance falloff (no heavy blur passes, locked 120Hz);
 * - Word/syllable-timed lines render a smooth left-to-right gradient sweep at display frame rate;
 * - Tapping any line seeks directly with haptic feedback;
 * - Supports ML Kit line-by-line translation and manual lyric query search fallback.
 */
@Composable
fun AppleLyricsView(
    videoId: String,
    title: String,
    artist: String,
    durationSec: Long,
    positionMs: Long,
    isPlaying: Boolean,
    accentColor: Color,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    artworkUrl: String? = null,
    dominantColor: Color = Color(0xFF1A1A20),
    darkVibrantColor: Color = Color(0xFF101015),
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val view = LocalView.current

    var lyricsResult by remember(videoId) { mutableStateOf(LyricsRepository.cached(videoId)) }
    var loading by remember(videoId) { mutableStateOf(lyricsResult == null) }
    var translatedLines by remember(videoId) { mutableStateOf<List<String>?>(null) }
    var showTranslation by remember(videoId) { mutableStateOf(false) }
    var translating by remember(videoId) { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var selectionRange by remember(videoId) { mutableStateOf<IntRange?>(null) }
    var sharingCard by remember { mutableStateOf(false) }

    // Smooth 120Hz frame-interpolated playback clock for buttery karaoke word sweep between 250ms polls.
    var interpolatedPosMs by remember(videoId) { mutableLongStateOf(positionMs) }
    LaunchedEffect(videoId, positionMs, isPlaying, lyricsResult?.isWordSynced) {
        interpolatedPosMs = positionMs
        if (!isPlaying || lyricsResult?.isWordSynced != true) return@LaunchedEffect
        var lastNs = 0L
        while (isActive) {
            withFrameNanos { nowNs ->
                if (lastNs != 0L) {
                    val deltaMs = (nowNs - lastNs) / 1_000_000L
                    interpolatedPosMs += deltaMs.coerceIn(0L, 48L)
                }
                lastNs = nowNs
            }
        }
    }

    LaunchedEffect(videoId, title, artist) {
        if (lyricsResult == null) {
            loading = true
            lyricsResult = LyricsRepository.getLyrics(
                videoId = videoId,
                title = title,
                artist = artist,
                durationSec = durationSec,
            )
            loading = false
        }
    }

    fun toggleTranslation() {
        val result = lyricsResult ?: return
        if (showTranslation) {
            showTranslation = false
            return
        }
        if (translatedLines != null) {
            showTranslation = true
            return
        }
        if (translating) return
        translating = true
        scope.launch {
            val out = LyricsRepository.translateLines(result.lines)
            if (out != null) {
                translatedLines = out
                showTranslation = true
            }
            translating = false
        }
    }

    val lines = lyricsResult?.lines.orEmpty()
    val isSynced = lyricsResult?.isSynced == true
    val activeIndex = remember(lines, interpolatedPosMs, isSynced) {
        if (!isSynced || lines.isEmpty()) -1
        else findActiveLyricIndex(lines, interpolatedPosMs)
    }

    val listState = rememberLazyListState()
    var userDragging by remember(videoId) { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            userDragging = true
        } else if (userDragging) {
            delay(3_200L)
            userDragging = false
        }
    }

    LaunchedEffect(activeIndex, userDragging, isSynced) {
        if (isSynced && !userDragging && activeIndex >= 0 && activeIndex < lines.size) {
            runCatching {
                listState.animateScrollToItem(
                    index = activeIndex,
                    scrollOffset = -180,
                )
            }
        }
    }

    Column(modifier = modifier.fillMaxSize()) {
        // Subtle top utility strip for Translate + Search / Retry lyrics
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = when {
                    loading -> "Finding synced lyrics..."
                    lyricsResult != null -> buildString {
                        append(lyricsResult!!.source)
                        if (lyricsResult!!.isWordSynced) append(" · Word sync")
                        else if (lyricsResult!!.isSynced) append(" · Synced")
                    }
                    else -> "Lyrics unavailable"
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = 0.62f),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (lines.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(
                                if (showTranslation) accentColor.copy(alpha = 0.35f)
                                else Color.White.copy(alpha = 0.14f),
                            )
                            .clickable(enabled = !translating) { toggleTranslation() }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        if (translating) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 1.6.dp,
                                color = Color.White,
                            )
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Translate,
                                    contentDescription = "Translate lyrics",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (showTranslation) "Translated" else "Translate",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = Color.White,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                }
                IconButton(
                    onClick = { searchOpen = true },
                    modifier = Modifier.size(30.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search lyrics",
                        tint = Color.White.copy(alpha = 0.78f),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            when {
                loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White.copy(alpha = 0.85f))
                    }
                }
                lines.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 32.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            text = "No lyrics found for this track",
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White.copy(alpha = 0.86f),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Try searching with a cleaner song title or artist name.",
                            fontSize = 13.sp,
                            color = Color.White.copy(alpha = 0.56f),
                            textAlign = TextAlign.Center,
                        )
                        Spacer(Modifier.height(16.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(Color.White.copy(alpha = 0.16f))
                                    .clickable {
                                        loading = true
                                        scope.launch {
                                            lyricsResult = LyricsRepository.getLyrics(
                                                videoId, title, artist, durationSec, forceRefresh = true,
                                            )
                                            loading = false
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 9.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Refresh, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Retry", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(accentColor.copy(alpha = 0.36f))
                                    .clickable { searchOpen = true }
                                    .padding(horizontal = 16.dp, vertical = 9.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Search, null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Search", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                }
                            }
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                drawRect(
                                    brush = Brush.verticalGradient(
                                        0f to Color.Transparent,
                                        0.08f to Color.White,
                                        0.88f to Color.White,
                                        1f to Color.Transparent,
                                    ),
                                    blendMode = BlendMode.DstIn,
                                )
                            },
                        contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 48.dp, bottom = 140.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                    ) {
                        itemsIndexed(
                            items = lines,
                            key = { idx, item -> "${idx}_${item.timeMs}_${item.text.hashCode()}" },
                        ) { idx, line ->
                            val isActive = !isSynced || idx == activeIndex
                            val distance = if (activeIndex >= 0) abs(idx - activeIndex) else 0
                            val targetAlpha = when {
                                !isSynced -> 0.92f
                                isActive -> 1.0f
                                distance == 1 -> 0.44f
                                distance == 2 -> 0.36f
                                else -> 0.28f
                            }
                            val lineAlpha by animateFloatAsState(
                                targetValue = targetAlpha,
                                animationSpec = tween(220),
                                label = "lyricAlpha",
                            )
                            val lineScale by animateFloatAsState(
                                targetValue = if (isSynced && isActive) 1.03f else 0.96f,
                                animationSpec = spring(dampingRatio = 0.82f, stiffness = 420f),
                                label = "lyricScale",
                            )
                            val alignRight = line.alignment == LyricAlignment.END
                            val translated = if (showTranslation) translatedLines?.getOrNull(idx) else null
                            val sel = selectionRange
                            val inSelectionMode = sel != null
                            val isSelected = sel != null && idx in sel

                            LyricRowItem(
                                line = line,
                                translatedText = translated,
                                isActive = if (inSelectionMode) isSelected else (isActive && isSynced),
                                selectionMode = inSelectionMode,
                                selected = isSelected,
                                accentColor = accentColor,
                                currentPosMs = interpolatedPosMs,
                                alpha = if (inSelectionMode) (if (isSelected) 1f else 0.30f) else lineAlpha,
                                scale = if (inSelectionMode) (if (isSelected) 1.01f else 0.98f) else lineScale,
                                alignEnd = alignRight,
                                onLongClick = {
                                    view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                    selectionRange = idx..idx
                                },
                                onClick = {
                                    val curSel = selectionRange
                                    if (curSel != null) {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        selectionRange = when {
                                            curSel.first == idx && curSel.last == idx -> null
                                            idx == curSel.first -> (curSel.first + 1)..curSel.last
                                            idx == curSel.last -> curSel.first..(curSel.last - 1)
                                            idx < curSel.first && (curSel.last - idx + 1) <= 4 -> idx..curSel.last
                                            idx > curSel.last && (idx - curSel.first + 1) <= 4 -> curSel.first..idx
                                            idx in curSel -> idx..idx
                                            else -> idx..idx
                                        }
                                    } else if (line.isSynced) {
                                        view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                                        onSeek(line.timeMs)
                                        userDragging = false
                                    }
                                },
                            )
                        }

                        lyricsResult?.credit?.let { credit ->
                            item(key = "lyrics_credit") {
                                Text(
                                    text = credit,
                                    fontSize = 12.sp,
                                    color = Color.White.copy(alpha = 0.42f),
                                    modifier = Modifier.padding(top = 12.dp),
                                )
                            }
                        }
                    }

                    if (selectionRange != null) {
                        val range = selectionRange!!
                        val count = (range.last - range.first + 1).coerceIn(1, 4)
                        Row(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(Color(0xEB18181E))
                                .border(0.8.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(22.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "$count line${if (count == 1) "" else "s"} selected (max 4)",
                                color = Color.White,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f))
                                    .clickable { selectionRange = null }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            ) {
                                Text("Cancel", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .clickable(enabled = !sharingCard) {
                                        val pickedText = range
                                            .mapNotNull { i -> lines.getOrNull(i)?.text?.takeIf { it.isNotBlank() } }
                                            .take(4)
                                        if (pickedText.isEmpty()) return@clickable
                                        sharingCard = true
                                        scope.launch {
                                            val uri = runCatching {
                                                LyricCardGenerator.createAndShare(
                                                    context = context,
                                                    title = title,
                                                    artist = artist,
                                                    artworkUrl = artworkUrl,
                                                    selectedLines = pickedText,
                                                    dominantColor = dominantColor,
                                                    darkVibrantColor = darkVibrantColor,
                                                    vibrantColor = accentColor,
                                                )
                                            }.getOrNull()
                                            sharingCard = false
                                            selectionRange = null
                                            if (uri != null) {
                                                LyricCardGenerator.launchShareIntent(context, uri, title)
                                            }
                                        }
                                    }
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                    if (sharingCard) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = Color.Black)
                                    } else {
                                        Icon(Icons.Rounded.Share, null, tint = Color.Black, modifier = Modifier.size(15.dp))
                                    }
                                    Text("Share Card", color = Color.Black, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    } else if (isSynced && userDragging && activeIndex >= 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 14.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(Color.Black.copy(alpha = 0.55f))
                                .border(0.75.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(20.dp))
                                .clickable {
                                    userDragging = false
                                    scope.launch {
                                        runCatching { listState.animateScrollToItem(activeIndex, -180) }
                                    }
                                }
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Text("Sync to song", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                        }
                    }
                }
            }
        }
    }

    if (searchOpen) {
        ManualLyricsSearchDialog(
            initialTitle = title,
            initialArtist = artist,
            onDismiss = { searchOpen = false },
            onSearch = { qTitle, qArtist ->
                searchOpen = false
                loading = true
                translatedLines = null
                showTranslation = false
                scope.launch {
                    lyricsResult = LyricsRepository.searchManual(
                        videoId = videoId,
                        customTitle = qTitle,
                        customArtist = qArtist,
                        durationSec = durationSec,
                    )
                    loading = false
                }
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LyricRowItem(
    line: LyricLine,
    translatedText: String?,
    isActive: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    accentColor: Color,
    currentPosMs: Long,
    alpha: Float,
    scale: Float,
    alignEnd: Boolean,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
) {
    val textAlign = if (alignEnd) TextAlign.End else TextAlign.Start
    var layoutResult by remember(line.text) { mutableStateOf<TextLayoutResult?>(null) }

    val activeSweepFraction = remember(line, isActive, currentPosMs, selectionMode) {
        if (selectionMode || !isActive || !line.isSynced) 0f
        else computeLineSweepFraction(line, currentPosMs)
    }

    val color by animateColorAsState(
        targetValue = if (selected || isActive) Color.White else Color.White.copy(alpha = alpha),
        animationSpec = tween(180),
        label = "lyricColor",
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (selected) {
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(accentColor.copy(alpha = 0.28f))
                        .border(1.2.dp, Color.White.copy(alpha = 0.65f), RoundedCornerShape(14.dp))
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                } else Modifier,
            )
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(if (alignEnd) 1f else 0f, 0.5f)
            },
        horizontalAlignment = if (alignEnd) Alignment.End else Alignment.Start,
    ) {
        val baseStyle = androidx.compose.ui.text.TextStyle(
            fontSize = if (line.background) 20.sp else 25.sp,
            lineHeight = if (line.background) 27.sp else 33.sp,
            fontWeight = FontWeight.Bold,
            textAlign = textAlign,
        )

        if (isActive && line.words.isNotEmpty() && layoutResult != null) {
            Box {
                // Dim layer of the active line (un-sung words wait cleanly)
                Text(
                    text = line.text,
                    style = baseStyle,
                    color = Color.White.copy(alpha = 0.42f),
                    onTextLayout = { layoutResult = it },
                )
                // Bright lit sweep across visual lines proportional to sung words
                Text(
                    text = line.text,
                    style = baseStyle,
                    color = Color.White,
                    modifier = Modifier
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithContent {
                            val layout = layoutResult ?: run { drawContent(); return@drawWithContent }
                            val lineCount = layout.lineCount
                            val totalChars = line.text.length.coerceAtLeast(1)
                            val targetChar = (activeSweepFraction * totalChars).coerceIn(0f, totalChars.toFloat())
                            val currentIdx = targetChar.toInt().coerceIn(0, totalChars - 1)
                            val currentVisualLine = layout.getLineForOffset(currentIdx)
                            val charX = layout.getHorizontalPosition(currentIdx, usePrimaryDirection = true)
                            val feather = 26.dp.toPx()

                            for (vl in 0..currentVisualLine.coerceAtMost(lineCount - 1)) {
                                val top = layout.getLineTop(vl)
                                val bottom = layout.getLineBottom(vl)
                                val lLeft = layout.getLineLeft(vl)
                                val lRight = layout.getLineRight(vl)
                                val endX = if (vl < currentVisualLine) lRight else (charX + feather * 0.45f).coerceIn(lLeft, lRight)
                                if (endX <= lLeft) continue
                                clipRect(
                                    left = lLeft,
                                    top = top,
                                    right = endX,
                                    bottom = bottom,
                                ) {
                                    this@drawWithContent.drawContent()
                                }
                            }
                        },
                )
            }
        } else {
            Text(
                text = line.text,
                style = baseStyle,
                color = color,
                onTextLayout = { layoutResult = it },
                modifier = Modifier.alpha(if (isActive) 1f else alpha),
            )
        }

        if (!translatedText.isNullOrBlank() && translatedText != line.text) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = translatedText,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = Color.White.copy(alpha = if (isActive) 0.85f else (alpha * 0.85f).coerceAtLeast(0.28f)),
                textAlign = textAlign,
            )
        }
    }
}

private fun findActiveLyricIndex(lines: List<LyricLine>, posMs: Long): Int {
    var best = -1
    for (i in lines.indices) {
        val t = lines[i].timeMs
        if (t >= 0L && t <= posMs + 140L) {
            best = i
        } else if (t > posMs + 140L) {
            break
        }
    }
    return best
}

private fun computeLineSweepFraction(line: LyricLine, posMs: Long): Float {
    val words = line.words
    if (words.isEmpty()) {
        val span = (line.endMs - line.timeMs).coerceAtLeast(300L)
        return ((posMs - line.timeMs).toFloat() / span.toFloat()).coerceIn(0f, 1f)
    }
    val totalLen = line.text.length.coerceAtLeast(1)
    var charCursor = 0
    for (word in words) {
        val foundAt = line.text.indexOf(word.text, startIndex = charCursor)
        val wordStartChar = if (foundAt >= 0) foundAt else charCursor
        val wordLen = word.text.length.coerceAtLeast(1)
        if (posMs <= word.startMs) {
            return (wordStartChar.toFloat() / totalLen.toFloat()).coerceIn(0f, 1f)
        }
        if (posMs < word.endMs) {
            val dur = (word.endMs - word.startMs).coerceAtLeast(40L)
            val wordFrac = ((posMs - word.startMs).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            val charPos = wordStartChar + wordFrac * wordLen
            return (charPos / totalLen.toFloat()).coerceIn(0f, 1f)
        }
        charCursor = wordStartChar + wordLen
    }
    return 1f
}

@Composable
private fun ManualLyricsSearchDialog(
    initialTitle: String,
    initialArtist: String,
    onDismiss: () -> Unit,
    onSearch: (String, String) -> Unit,
) {
    var title by remember { mutableStateOf(initialTitle) }
    var artist by remember { mutableStateOf(initialArtist) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search lyrics") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Song title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artist") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSearch(title.trim(), artist.trim()) },
                enabled = title.isNotBlank(),
            ) {
                Text("Find")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
