package com.yuno

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

private val ScrubberRed = Color(0xFFFF0033)
private val AbLoopAccent = Color(0xFF40C4FF)

/**
 * YouTube Pro scrubber supporting:
 * - Most Replayed translucent cubic Bezier heatmap wave directly above the track
 * - Segmented chapter gaps (`2.dp` breaks between chapters)
 * - SponsorBlock overlay segments + A-B loop range markers
 * - Relative dragging + upward drag (> 36dp) to expand a fine-seek storyboard filmstrip
 */
@Composable
fun Scrubber(
    segments: List<SponsorBlock.Segment>,
    positionMs: Long,
    bufferedMs: Long,
    durationMs: Long,
    enabled: Boolean,
    onPreview: (ms: Long, fraction: Float, filmstrip: Boolean) -> Unit,
    onSeek: (Long) -> Unit,
    onDraggingChanged: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
    chapters: List<InnerTube.ChapterInfo> = emptyList(),
    heatmap: List<InnerTube.HeatmapMarker> = emptyList(),
    abLoopStartMs: Long? = null,
    abLoopEndMs: Long? = null,
    active: Boolean = true,
    relativeDrag: Boolean = false,
    edgeToEdge: Boolean = false,
    edgeTouchPadAbove: Dp = EdgeScrubTouchPadAbove,
    tapToSeek: Boolean = true,
    track: Color = Color.White.copy(alpha = 0.3f),
    buffered: Color = Color.White.copy(alpha = 0.5f),
    played: Color = Color.White,
    trackHeight: Dp = 4.dp,
    touchHeight: Dp = 24.dp,
    knob: Dp = 7.dp,
    knobDragging: Dp = 9.dp,
) {
    val haptic = LocalHapticFeedback.current
    var dragFraction by remember { mutableStateOf<Float?>(null) }
    var filmstripOpen by remember { mutableStateOf(false) }
    val currentPositionMs by rememberUpdatedState(positionMs)
    val duration = durationMs.coerceAtLeast(1L)
    val playedFraction = dragFraction ?: (positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val bufferedFraction = (bufferedMs.toFloat() / duration).coerceIn(0f, 1f)
    val dragging = dragFraction != null
    val chromeActive = active || dragging
    val playedColor by animateColorAsState(
        if (chromeActive) ScrubberRed else played,
        tween(160, easing = Motion.Emphasized),
        label = "scrubPlayed",
    )
    val heatmapAlpha by animateFloatAsState(
        targetValue = if (chromeActive && heatmap.isNotEmpty()) 1f else 0f,
        animationSpec = tween(180, easing = Motion.Emphasized),
        label = "heatmapAlpha",
    )
    val knobRadius by animateDpAsState(if (dragging) knobDragging else knob, label = "knob")
    val h = if (edgeToEdge && !dragging) 2.dp else trackHeight
    val insetEnds = !edgeToEdge

    val chapterSpans = remember(chapters, duration) {
        if (chapters.isEmpty() || duration <= 1L) {
            listOf(0f to 1f)
        } else {
            val marks = chapters.map { (it.startMs.toFloat() / duration).coerceIn(0f, 1f) }
                .filter { it > 0.005f && it < 0.995f }
                .distinct()
                .sorted()
            val boundaries = buildList {
                add(0f)
                addAll(marks)
                add(1f)
            }
            boundaries.zipWithNext().filter { (a, b) -> b > a + 0.002f }.ifEmpty { listOf(0f to 1f) }
        }
    }

    val heatmapPath = remember { Path() }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(touchHeight)
            .pointerInput(enabled, durationMs, relativeDrag, tapToSeek, edgeToEdge, trackHeight) {
                if (!enabled || durationMs <= 0) return@pointerInput
                val slop = viewConfiguration.touchSlop * 0.35f
                val endInset = if (edgeToEdge) 0f else (trackHeight / 2).toPx()
                val filmstripEnterPx = 36.dp.toPx()
                val filmstripExitPx = 18.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val width = (size.width - endInset * 2f).coerceAtLeast(1f)
                    var fraction = (currentPositionMs.toFloat() / duration).coerceIn(0f, 1f)
                    var dragged = false
                    var slopAccum = Offset.Zero
                    var dragStartY = down.position.y
                    var isFilmstrip = false
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: run {
                            filmstripOpen = false
                            if (dragged) onDraggingChanged(false)
                            break
                        }
                        if (!change.pressed) {
                            if (dragged) onSeek((fraction * durationMs).toLong())
                            else if (tapToSeek) {
                                val x = (change.position.x - endInset).coerceIn(0f, width)
                                onSeek((x / width * durationMs).toLong())
                            }
                            dragFraction = null
                            filmstripOpen = false
                            if (dragged) onDraggingChanged(false)
                            break
                        }
                        val delta = change.positionChange()
                        if (!dragged) {
                            slopAccum += delta
                            if (slopAccum.getDistance() < slop) continue
                            dragged = true
                            dragStartY = change.position.y
                            onDraggingChanged(true)
                            fraction = (currentPositionMs.toFloat() / duration).coerceIn(0f, 1f)
                            dragFraction = fraction
                            onPreview((fraction * durationMs).toLong(), fraction, false)
                        } else {
                            val pulledUpPx = dragStartY - change.position.y
                            val nextFilmstrip = if (!isFilmstrip) pulledUpPx > filmstripEnterPx else pulledUpPx > filmstripExitPx
                            if (nextFilmstrip != isFilmstrip) {
                                isFilmstrip = nextFilmstrip
                                filmstripOpen = isFilmstrip
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            val sensitivity = if (isFilmstrip) 0.35f else 1f
                            fraction = if (relativeDrag || isFilmstrip) {
                                (fraction + (delta.x * sensitivity) / width).coerceIn(0f, 1f)
                            } else {
                                ((change.position.x - endInset) / width).coerceIn(0f, 1f)
                            }
                            dragFraction = fraction
                            onPreview((fraction * durationMs).toLong(), fraction, isFilmstrip)
                        }
                        change.consume()
                    }
                }
            },
    ) {
        val trackH = h.toPx()
        val centerY = if (edgeToEdge) edgeTouchPadAbove.toPx() else size.height / 2f
        val y = centerY - trackH / 2f
        val r = CornerRadius(trackH / 2f)
        val endInset = if (insetEnds) trackH / 2f else 0f
        val trackW = (size.width - endInset * 2f).coerceAtLeast(1f)
        val left = endInset

        // Most Replayed cubic Bezier wave rising cleanly above the track.
        if (heatmapAlpha > 0.01f && heatmap.size >= 2) {
            val maxWaveH = 22.dp.toPx()
            val baseWaveY = y - 1.5.dp.toPx()
            heatmapPath.reset()
            heatmapPath.moveTo(left, baseWaveY)
            var prevX = left
            var prevY = baseWaveY
            val points = heatmap.map { marker ->
                val centerFrac = ((marker.startMs + marker.durationMs * 0.5f) / duration.toFloat()).coerceIn(0f, 1f)
                val x = left + trackW * centerFrac
                val yPt = baseWaveY - maxWaveH * marker.intensity.coerceIn(0f, 1f)
                x to yPt
            }
            points.forEachIndexed { idx, (px, py) ->
                if (idx == 0) {
                    heatmapPath.lineTo(px, py)
                } else {
                    val midX = (prevX + px) * 0.5f
                    heatmapPath.cubicTo(midX, prevY, midX, py, px, py)
                }
                prevX = px
                prevY = py
            }
            heatmapPath.lineTo(left + trackW, baseWaveY)
            heatmapPath.close()
            drawPath(heatmapPath, color = Color.White.copy(alpha = 0.28f * heatmapAlpha))
        }

        // Segmented track with 2.dp transparent chapter gaps.
        val halfGapPx = if (chapterSpans.size > 1) 1.dp.toPx() else 0f
        chapterSpans.forEachIndexed { index, (startFrac, endFrac) ->
            val segStartFrac = if (index == 0) startFrac else startFrac
            val segEndFrac = endFrac
            val rawX0 = left + trackW * segStartFrac + if (index > 0) halfGapPx else 0f
            val rawX1 = left + trackW * segEndFrac - if (index < chapterSpans.lastIndex) halfGapPx else 0f
            if (rawX1 <= rawX0) return@forEachIndexed
            val segW = rawX1 - rawX0
            val activeHover = dragging && playedFraction in startFrac..endFrac && chapterSpans.size > 1
            val segH = if (activeHover) trackH * 1.45f else trackH
            val segY = centerY - segH / 2f
            val segR = CornerRadius(segH / 2f)

            drawRoundRect(track, Offset(rawX0, segY), Size(segW, segH), segR)

            if (bufferedFraction > segStartFrac) {
                val bufEndFrac = bufferedFraction.coerceAtMost(segEndFrac)
                val bufX1 = (left + trackW * bufEndFrac - if (index < chapterSpans.lastIndex) halfGapPx else 0f)
                if (bufX1 > rawX0) {
                    drawRoundRect(buffered, Offset(rawX0, segY), Size(bufX1 - rawX0, segH), segR)
                }
            }
            if (playedFraction > segStartFrac) {
                val playEndFrac = playedFraction.coerceAtMost(segEndFrac)
                val playX1 = (left + trackW * playEndFrac - if (index < chapterSpans.lastIndex && playEndFrac >= segEndFrac) halfGapPx else 0f)
                if (playX1 > rawX0) {
                    drawRoundRect(playedColor, Offset(rawX0, segY), Size(playX1 - rawX0, segH), segR)
                }
            }
        }

        // SponsorBlock colored segment highlights.
        segments.forEach { seg ->
            val x0 = left + trackW * (seg.startMs.toFloat() / duration).coerceIn(0f, 1f)
            val x1 = left + trackW * (seg.endMs.toFloat() / duration).coerceIn(0f, 1f)
            if (x1 > x0) drawRoundRect(seg.category.color, Offset(x0, y), Size(x1 - x0, trackH), r)
        }

        // A–B Loop interval highlight & boundary tick pins.
        val aMs = abLoopStartMs
        val bMs = abLoopEndMs
        if (aMs != null && bMs != null && bMs > aMs + 300L) {
            val xA = left + trackW * (aMs.toFloat() / duration).coerceIn(0f, 1f)
            val xB = left + trackW * (bMs.toFloat() / duration).coerceIn(0f, 1f)
            if (xB > xA) {
                drawRoundRect(AbLoopAccent.copy(alpha = 0.85f), Offset(xA, y - 0.5.dp.toPx()), Size(xB - xA, trackH + 1.dp.toPx()), r)
            }
        }
        val tickHalf = trackH + 4.dp.toPx()
        if (aMs != null) {
            val xA = (left + trackW * (aMs.toFloat() / duration).coerceIn(0f, 1f))
            drawLine(AbLoopAccent, Offset(xA, centerY - tickHalf), Offset(xA, centerY + tickHalf), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }
        if (bMs != null) {
            val xB = (left + trackW * (bMs.toFloat() / duration).coerceIn(0f, 1f))
            drawLine(AbLoopAccent, Offset(xB, centerY - tickHalf), Offset(xB, centerY + tickHalf), strokeWidth = 2.dp.toPx(), cap = StrokeCap.Round)
        }

        if (chromeActive) {
            val knobR = knobRadius.toPx()
            val knobX = (left + trackW * playedFraction).coerceIn(left + knobR, left + trackW - knobR)
            drawCircle(playedColor, radius = knobR, center = Offset(knobX, centerY))
        }
    }
}

/**
 * Floating scrub preview card (`160.dp x 90.dp`) above the user's finger during scrubbing,
 * seamlessly expanding into a horizontal 7-frame storyboard filmstrip when dragged upward.
 */
@Composable
fun ScrubPreviewOverlay(
    state: PlayerState,
    previewMs: Long,
    fraction: Float,
    filmstripOpen: Boolean,
    fullscreen: Boolean,
    modifier: Modifier = Modifier,
) {
    val details = state.details
    val videoId = state.current?.id
    val durationMs = state.durationMs.coerceAtLeast(1L)
    val sheets = rememberStoryboardSheets(state)
    val boards = details?.storyboards.orEmpty()
    val chapterTitle = state.chapterAt(previewMs)

    if (filmstripOpen) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.62f))
                .padding(vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = if (chapterTitle != null) "${formatDuration(previewMs)} · $chapterTitle" else formatDuration(previewMs),
                color = Color.White,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(6.dp))
            val tileStepMs = remember(durationMs) {
                (durationMs / 40L).coerceIn(2_000L, 12_000L)
            }
            val tileW = if (fullscreen) 104.dp else 88.dp
            val tileH = tileW * 9f / 16f
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (offset in -3..3) {
                        val tileMs = (previewMs + offset * tileStepMs).coerceIn(0L, durationMs)
                        val isCenter = offset == 0
                        Box(
                            Modifier
                                .size(
                                    width = if (isCenter) tileW * 1.18f else tileW,
                                    height = if (isCenter) tileH * 1.18f else tileH,
                                )
                                .clip(RoundedCornerShape(if (isCenter) 8.dp else 5.dp))
                                .background(Color(0xFF141414))
                                .then(
                                    if (isCenter) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp))
                                    else Modifier.graphicsLayer { alpha = 0.65f },
                                ),
                        ) {
                            PreviewFrameTile(
                                videoId = videoId,
                                thumbnailFallback = state.current?.thumbnail,
                                sheets = sheets,
                                boards = boards,
                                ms = tileMs,
                                durationMs = durationMs,
                                modifier = Modifier.fillMaxSize(),
                            )
                        }
                    }
                }
                Box(
                    Modifier
                        .width(2.5.dp)
                        .height(tileH * 1.24f)
                        .background(ScrubberRed, RoundedCornerShape(2.dp)),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Fine scrubbing · drag down to exit filmstrip",
                color = Color.White.copy(alpha = 0.68f),
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        return
    }

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val cardW = 160.dp
        val cardH = 90.dp
        val maxWpx = with(density) { maxWidth.toPx() }
        val cardWpx = with(density) { cardW.toPx() }
        val marginPx = with(density) { 12.dp.toPx() }
        val rawCenterX = (maxWpx * fraction.coerceIn(0f, 1f))
        val clampedLeft = (rawCenterX - cardWpx / 2f).coerceIn(marginPx, (maxWpx - cardWpx - marginPx).coerceAtLeast(marginPx))

        Column(
            modifier = Modifier
                .offset { IntOffset(clampedLeft.roundToInt(), 0) }
                .width(cardW),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(cardW, cardH)
                    .shadow(14.dp, RoundedCornerShape(8.dp), ambientColor = Color.Black, spotColor = Color.Black)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF121212))
                    .border(1.2.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(8.dp)),
            ) {
                PreviewFrameTile(
                    videoId = videoId,
                    thumbnailFallback = state.current?.thumbnail,
                    sheets = sheets,
                    boards = boards,
                    ms = previewMs,
                    durationMs = durationMs,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 5.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color.Black.copy(alpha = 0.78f))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        formatDuration(previewMs),
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
            if (!chapterTitle.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = chapterTitle,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun PreviewFrameTile(
    videoId: String?,
    thumbnailFallback: String?,
    sheets: StoryboardSheets,
    boards: List<Storyboard>,
    ms: Long,
    durationMs: Long,
    modifier: Modifier = Modifier,
) {
    val hasBoards = boards.isNotEmpty()
    Box(modifier.clipToBounds()) {
        Thumbnail(thumbnailFallback, Modifier.fillMaxSize(), radius = 0)
        if (hasBoards) {
            StoryboardThumb(sheets, boards, ms, durationMs, Modifier.fillMaxSize())
        } else {
            ScrubVideoPreview(videoId, ms, Modifier.fillMaxSize())
        }
    }
}
