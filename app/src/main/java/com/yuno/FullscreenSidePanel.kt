package com.yuno

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * YouTube landscape right-hand translucent side panel for Comments, Chapters, Description, or Queue.
 * Placed beside the video inside [FullscreenPlayer]'s Row so playback continues smoothly while the
 * video resizes on the left. Supports swipe-right-to-dismiss and close `X`.
 */
@Composable
fun FullscreenRightSidePanel(
    state: PlayerState,
    sheet: PlayerSheet,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    var dragX by remember(sheet) { mutableFloatStateOf(0f) }
    val dismissThresholdPx = with(density) { 80.dp.toPx() }
    val dragState = rememberDraggableState { delta ->
        dragX = (dragX + delta).coerceAtLeast(0f)
    }

    Box(
        modifier = modifier
            .fillMaxHeight()
            .offset { IntOffset(dragX.roundToInt(), 0) }
            .draggable(
                state = dragState,
                orientation = Orientation.Horizontal,
                onDragStopped = { velocity ->
                    if (dragX > dismissThresholdPx || velocity > 900f) {
                        onDismiss()
                    }
                    dragX = 0f
                },
            )
            .background(Color(0xEE121212))
            .border(0.75.dp, Color.White.copy(alpha = 0.12f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .windowInsetsPadding(WindowInsets.displayCutout),
    ) {
        when (sheet) {
            PlayerSheet.Queue -> {
                QueuePanelContent(
                    player = state,
                    darkChrome = true,
                    onDismiss = onDismiss,
                    modifier = Modifier.fillMaxSize().padding(top = 12.dp),
                )
            }
            PlayerSheet.Comments -> {
                val countLabel = state.comments.total.takeIf { it > 0 }?.let { formatCount(it.toLong()) }
                SidePanelFrame(
                    title = "Comments",
                    subtitle = countLabel,
                    onDismiss = onDismiss,
                ) {
                    FullscreenCommentsSideBody(
                        state = state.comments,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            PlayerSheet.Chapters -> {
                val chapters = state.resolvedChapters()
                val activeIndex = chapters.indexOfLast { it.startMs <= state.positionMs }.coerceAtLeast(0)
                SidePanelFrame(
                    title = "Chapters",
                    subtitle = if (chapters.isNotEmpty()) "${activeIndex + 1} of ${chapters.size}" else null,
                    onDismiss = onDismiss,
                ) {
                    if (chapters.isEmpty()) {
                        Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
                            Text("No chapters for this video", color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 8.dp),
                        ) {
                            itemsIndexed(chapters, key = { idx, ch -> "${ch.startMs}-$idx" }) { idx, ch ->
                                val isCurrent = idx == activeIndex
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 3.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (isCurrent) Color(0x28FF0033) else Color.Transparent)
                                        .pressable(pressedScale = 0.98f) {
                                            state.seekTo(ch.startMs)
                                            if (!ChaptersStayOpen.on) onDismiss()
                                        }
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    if (!ch.thumbnailUrl.isNullOrBlank()) {
                                        Box(
                                            Modifier
                                                .width(84.dp)
                                                .aspectRatio(16f / 9f)
                                                .clip(RoundedCornerShape(8.dp)),
                                        ) {
                                            Thumbnail(ch.thumbnailUrl, Modifier.fillMaxSize(), radius = 8)
                                        }
                                    }
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(
                                            ch.title,
                                            color = Color.White,
                                            fontSize = 13.5.sp,
                                            fontWeight = if (isCurrent) FontWeight.ExtraBold else FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Box(
                                                Modifier
                                                    .clip(RoundedCornerShape(5.dp))
                                                    .background(if (isCurrent) Color(0xFFFF0033) else Color.White.copy(alpha = 0.14f))
                                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                                            ) {
                                                Text(
                                                    formatDuration(ch.startMs),
                                                    color = Color.White,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Bold,
                                                )
                                            }
                                            if (isCurrent) {
                                                Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFFFF4E6E), modifier = Modifier.size(14.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            PlayerSheet.Description -> {
                val item = state.current
                val details = state.details
                val chapters = state.resolvedChapters()
                SidePanelFrame(
                    title = "Description",
                    subtitle = item?.channel?.takeIf { it.isNotBlank() },
                    onDismiss = onDismiss,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!item?.title.isNullOrBlank()) {
                            Text(
                                item?.title.orEmpty(),
                                color = Color.White,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                lineHeight = 20.sp,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            details?.likes?.takeIf { it > 0 }?.let { likes ->
                                DescriptionStatPill(value = formatCount(likes), label = "Likes", modifier = Modifier.weight(1f))
                            }
                            state.displayDislikes?.let { dislikes ->
                                DescriptionStatPill(value = formatCount(dislikes), label = "Dislikes", modifier = Modifier.weight(1f))
                            }
                            item?.views?.takeIf { it >= 0 }?.let { views ->
                                DescriptionStatPill(value = formatCount(views), label = "Views", modifier = Modifier.weight(1f))
                            }
                            item?.uploaded?.takeIf { it.isNotBlank() }?.let { ago ->
                                DescriptionStatPill(value = ago, label = "Uploaded", modifier = Modifier.weight(1f))
                            }
                        }
                        val desc = details?.description?.trim().orEmpty()
                        Text(
                            desc.ifBlank { "No description." },
                            color = Color.White.copy(alpha = 0.86f),
                            fontSize = 13.5.sp,
                            lineHeight = 19.sp,
                        )
                        if (chapters.isNotEmpty()) {
                            HorizontalDivider(thickness = 1.dp, color = Color.White.copy(alpha = 0.1f))
                            Text(
                                "Chapters",
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                            chapters.forEach { ch ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .pressable { state.seekTo(ch.startMs) }
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Text(
                                        formatDuration(ch.startMs),
                                        color = Color(0xFF90CAF9),
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Text(
                                        ch.title,
                                        color = Color.White.copy(alpha = 0.9f),
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            else -> Unit
        }
    }
}

@Composable
private fun SidePanelFrame(
    title: String,
    subtitle: String?,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = Color.White,
                    fontFamily = RoundedHeavy,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        subtitle,
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.12f))
                    .pressable(onClick = onDismiss),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Close $title", tint = Color.White, modifier = Modifier.size(18.dp))
            }
        }
        HorizontalDivider(thickness = 1.dp, color = Color.White.copy(alpha = 0.1f))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun DescriptionStatPill(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(2.dp))
        Text(label, color = Color.White.copy(alpha = 0.65f), fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
