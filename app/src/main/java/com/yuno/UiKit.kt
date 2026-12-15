package com.yuno

import java.util.Locale
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Forward30
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Replay30
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import coil.compose.AsyncImage
import kotlin.math.roundToInt
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import com.yuno.icons.SfIcons

// ── Shapes ─────────────────────────────────────────────────────────────────────

/**
 * Material 3 Expressive "cookie"/"clover" family: a circle whose radius ripples with
 * [lobes] bumps of relative depth [depth]. Used for channel avatars and tile icons.
 */
class LobedShape(private val lobes: Int, private val depth: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = Path()
        val cx = size.width / 2f
        val cy = size.height / 2f
        val steps = 120
        for (i in 0..steps) {
            val t = (i.toFloat() / steps) * 2f * PI.toFloat()
            val r = 1f - depth + depth * cos(lobes * t)
            val x = cx + cx * r * cos(t)
            val y = cy + cy * r * sin(t)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

val CookieShape = LobedShape(lobes = 9, depth = 0.075f)
val SunnyShape = LobedShape(lobes = 8, depth = 0.05f)

// ── Header ─────────────────────────────────────────────────────────────────────

/** Left and right inset of every page, sheet and the mini player. */
internal val PageGutter = 16.dp

/** The top bar's own height under the status inset. */
internal val TopBarContentHeight = 52.dp

/** Room between that bar and the first row. */
internal val TopBarContentGap = 12.dp

@Composable
fun BrandMark(modifier: Modifier = Modifier, size: Dp = 40.dp) {
    androidx.compose.foundation.Canvas(
        modifier = modifier
            .width(size * 1.32f)
            .height(size),
    ) {
        val w = this.size.width
        val h = this.size.height
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFFF2A55), Color(0xFFE60C35), Color(0xFFC90226)),
                start = Offset(0f, 0f),
                end = Offset(w, h),
            ),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(h * 0.30f, h * 0.30f),
        )
        val play = androidx.compose.ui.graphics.Path().apply {
            moveTo(w * 0.22f, h * 0.25f)
            lineTo(w * 0.54f, h * 0.50f)
            lineTo(w * 0.22f, h * 0.75f)
            close()
        }
        drawPath(play, color = Color.White)
        val barW = w * 0.085f
        val r = androidx.compose.ui.geometry.CornerRadius(barW * 0.5f, barW * 0.5f)
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.61f, h * 0.26f),
            size = androidx.compose.ui.geometry.Size(barW, h * 0.48f),
            cornerRadius = r,
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.74f, h * 0.34f),
            size = androidx.compose.ui.geometry.Size(barW, h * 0.32f),
            cornerRadius = r,
        )
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, top: Dp = 22.dp) {
    Text(
        text = text,
        modifier = modifier.padding(start = PageGutter, end = PageGutter, top = top, bottom = 10.dp),
        fontFamily = RoundedHeavy,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 21.sp,
        letterSpacing = (-0.6).sp,
    )
}

/**
 * An invisible strip over the system's home-gesture zone at the very bottom (Derek,
 * 2026-10-12). The page still draws through it, but a touch that starts there never reaches
 * the list beneath: the system only claims the swipe after a few moves, so without this every
 * swipe home first nudged the page up. Place it above the scrolling content, below anything
 * tappable that reaches into the zone.
 */
@Composable
fun BottomGestureGuard(modifier: Modifier = Modifier) {
    Box(
        modifier
            .fillMaxWidth()
            .windowInsetsBottomHeight(WindowInsets.mandatorySystemGestures)
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
    )
}

/** A circular icon button (channel back, share, etc.). */
@Composable
fun CircleAction(icon: ImageVector, contentDescription: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(44.dp)
            .pressable(onClick = onClick)
            .clip(CircleShape)
            .background(c.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription, tint = c.onSurface)
    }
}

/**
 * Full-screen overlays: [background] does not hit-test, so taps on empty space fall through to
 * the tabs underneath. Children are tested first; only gaps consume a no-op click here.
 */
fun Modifier.overlayTouchBlock(): Modifier = composed {
    clickable(
        indication = null,
        interactionSource = remember { MutableInteractionSource() },
        onClick = {},
    )
}

// ── Video cards ────────────────────────────────────────────────────────────────

/**
 * Starts extracting a video's streams the moment a finger rests on it, ~100+ ms before the
 * tap completes. A touch that turns into a scroll (moves past touch slop within 60 ms)
 * doesn't prefetch. Observes only; never consumes, so clicks and scrolling are unaffected.
 */
fun Modifier.prefetchOnPress(videoId: String): Modifier = pointerInput(videoId) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val slop = viewConfiguration.touchSlop
        val scrolled = withTimeoutOrNull(60) {
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                if (!change.pressed) return@withTimeoutOrNull false
                if ((change.position - down.position).getDistance() > slop) return@withTimeoutOrNull true
            }
            @Suppress("UNREACHABLE_CODE") false
        }
        if (scrolled != true) StreamCache.prefetch(videoId)
    }
}

/** Long-pressing any video opens its options (Play next, Add to queue, …). Provided by the app shell. */
val LocalVideoMenu = staticCompositionLocalOf<(VideoItem) -> Unit> { {} }

/** Home / Subscriptions / channel uploads — the page gutter, so the thumb lines up with the title. */
internal val FeedVideoThumbInset = PageGutter
internal const val FeedVideoThumbRadius = 9

/** Screen bounds of a thumbnail, so a tap can grow the player out of that picture. */
class VideoAnchor {
    var rect: Rect? = null
    var radiusPx: Float = 0f
}

@Composable
fun rememberVideoAnchor(radius: Dp): VideoAnchor {
    val anchor = remember { VideoAnchor() }
    val px = with(LocalDensity.current) { radius.toPx() }
    SideEffect { anchor.radiusPx = px }
    return anchor
}

fun Modifier.videoAnchor(anchor: VideoAnchor): Modifier = onGloballyPositioned { coordinates ->
    val size = coordinates.size
    val topLeft = coordinates.localToScreen(Offset.Zero)
    val bottomRight = coordinates.localToScreen(Offset(size.width.toFloat(), size.height.toFloat()))
    anchor.rect = Rect(topLeft, bottomRight)
}

/** Records this thumbnail, then runs [open]. */
fun VideoAnchor.play(open: () -> Unit) {
    rect?.let { VideoLaunch.offer(it, radiusPx) }
    open()
}

@Composable
fun Thumbnail(
    url: String?,
    modifier: Modifier = Modifier,
    radius: Int = 22,
    videoId: String? = null,
    portrait: Boolean = false,
) {
    ResolvedThumbnail(
        url = url,
        videoId = videoId,
        portrait = portrait,
        modifier = modifier
            .clip(RoundedCornerShape(radius.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
}

/**
 * Flow's card image: [ThumbnailUrlResolver] picks `hq720`, then `hqdefault` when that file is missing.
 * A picture that is not a YouTube video thumbnail is loaded as given.
 */
@Composable
fun ResolvedThumbnail(
    url: String?,
    modifier: Modifier = Modifier,
    videoId: String? = null,
    portrait: Boolean = false,
    contentScale: ContentScale = ContentScale.Crop,
) {
    val models = remember(url, videoId, portrait) {
        val id = videoId ?: url?.let(::ytVideoIdFromThumbUrl).orEmpty()
        if (id.isNotBlank()) {
            ThumbnailUrlResolver.resolveVideoThumbnailCandidates(id, url, ThumbnailQuality.HIGH, portrait)
        } else {
            listOfNotNull(url?.takeIf { it.isNotBlank() })
        }
    }
    var index by remember(models) { mutableIntStateOf(0) }
    val model = models.getOrNull(index)
    if (model.isNullOrEmpty()) {
        Box(modifier)
        return
    }
    AsyncImage(
        model = model,
        contentDescription = null,
        contentScale = contentScale,
        modifier = modifier,
        onError = { if (index < models.lastIndex) index += 1 },
    )
}

@Composable
fun DurationPill(seconds: Long, modifier: Modifier = Modifier, small: Boolean = false, live: Boolean = false) {
    if (!live && seconds <= 0) return
    val fontSize = if (small) 10.5.sp else 11.5.sp
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(if (live) Color(0xFFCC0000) else Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = if (small) 5.dp else 6.dp, vertical = if (small) 1.dp else 2.dp),
    ) {
        Text(
            if (live) stringResource(R.string.player_live) else formatDuration(seconds * 1000),
            color = Color.White,
            fontSize = fontSize,
            lineHeight = fontSize,
            fontWeight = FontWeight.Bold,
        )
    }
}

/**
 * A channel's (or the account's) picture: always a circle, as on YouTube (Derek, 2026-10-10).
 * Only someone with no picture at all gets the cookie-shaped initial.
 */
@Composable
fun ChannelAvatar(
    url: String?,
    name: String,
    size: Int = 40,
    selected: Boolean = false,
    /** Reserve space for a selection ring so layout does not shift when [selected] toggles. */
    ringSlot: Boolean = false,
) {
    val c = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val minPx = remember(size, density) {
        (size.dp.value * density.density * 2f).roundToInt().coerceIn(88, 240)
    }
    val model = remember(url, minPx) { url?.let { sharpenChannelAvatarUrl(normalizeChannelAvatarUrl(it), minPx) } }
    val outer = if (ringSlot) (size + 4).dp else size.dp
    Box(modifier = Modifier.size(outer), contentAlignment = Alignment.Center) {
        if (selected) {
            Box(Modifier.fillMaxSize().border(2.dp, Color.White, CircleShape))
        }
    Box(
        modifier = Modifier.size(size.dp).clip(if (url != null) CircleShape else CookieShape).background(c.tertiaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().trimStart('@').take(1).uppercase(),
            color = c.onTertiaryContainer,
            fontWeight = FontWeight.Black,
            fontSize = (size * 0.4f).sp,
        )
        if (model != null) {
            AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.size(size.dp))
        }
    }
    }
}

/** Full-width feed row: inset thumbnail, then avatar + title + meta. */
@Composable
fun VideoCard(video: VideoItem, onClick: () -> Unit, modifier: Modifier = Modifier, metaColor: Color? = null) {
    val c = MaterialTheme.colorScheme
    val menu = LocalVideoMenu.current
    val anchor = rememberVideoAnchor(FeedVideoThumbRadius.dp)
    Column(
        modifier
            .fillMaxWidth()
            .padding(bottom = 16.dp)
            .prefetchOnPress(video.id)
            .pressable(
                pressedScale = 0.97f,
                lift = true,
                liftPadding = PaddingValues(horizontal = PageGutter),
                onLongClick = { menu(video) },
                onClick = { anchor.play(onClick) },
            ),
    ) {
        Box(
            Modifier
                .padding(horizontal = 12.dp)
                .videoAnchor(anchor)
                .clip(RoundedCornerShape(12.dp)),
        ) {
            Thumbnail(
                video.thumbnail,
                Modifier.fillMaxWidth().aspectRatio(16f / 9f),
                radius = 12,
                videoId = video.id,
            )
            DurationPill(video.durationSec, Modifier.align(Alignment.BottomEnd).padding(6.dp), live = video.live)
            ResumeBar(video.id, Modifier.align(Alignment.BottomStart))
        }
        Row(
            modifier = Modifier.padding(start = PageGutter, end = 6.dp, top = 11.dp, bottom = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            val openChannel = LocalChannelOpener.current
            Box(Modifier.pressable(enabled = video.channelUrl != null) { video.channelUrl?.let(openChannel) }) {
                ChannelAvatar(video.feedAvatar(), video.channel)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                FadingTitle(
                    text = video.title,
                    style = TextStyle(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.5.sp,
                        lineHeight = 20.sp,
                    ),
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    metaLine(video.channel, video.views, video.uploaded),
                    color = metaColor ?: c.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .pressable(onClick = { menu(video) }),
                contentAlignment = Alignment.Center,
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
}

/** Compact row used for "More videos" under the player. */
@Composable
fun VideoRow(video: VideoItem, onClick: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    val menu = LocalVideoMenu.current
    val anchor = rememberVideoAnchor(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .prefetchOnPress(video.id)
            .pressable(pressedScale = 0.97f, lift = true, onLongClick = { menu(video) }, onClick = { anchor.play(onClick) }),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(140.dp).videoAnchor(anchor)) {
            Thumbnail(video.thumbnail, Modifier.fillMaxWidth().aspectRatio(16f / 9f), radius = 16)
            DurationPill(video.durationSec, Modifier.align(Alignment.BottomEnd).padding(6.dp), small = true, live = video.live)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            FadingTitle(
                text = video.title,
                style = TextStyle(fontWeight = FontWeight.Bold, fontSize = 14.sp, lineHeight = 18.sp),
            )
            Spacer(Modifier.height(4.dp))
            Text(
                listOfNotNull(video.channel.ifBlank { null }, video.views.takeIf { it >= 0 }?.let { "${formatCount(it)} views" }).joinDots(),
                color = c.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (trailing != null) {
            trailing()
        } else {
            Box(
                Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .pressable(onClick = { menu(video) }),
                contentAlignment = Alignment.Center,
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
}

/** How much of a video was watched, as a thin primary bar along the thumbnail's bottom. */
@Composable
fun ResumeBar(videoId: String, modifier: Modifier = Modifier) {
    val progress = CloudResumeStore.effectiveProgress(videoId) ?: return
    val c = MaterialTheme.colorScheme
    Box(modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.45f))) {
        Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(c.primary))
    }
}

// ── Empty / error states ───────────────────────────────────────────────────────

/** One line in the middle of the page. Empty pages use this. */
@Composable
fun EmptyLine(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text,
            Modifier.padding(horizontal = 32.dp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = PageGutter + 6.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier.size(72.dp).clip(SunnyShape).background(c.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, tint = c.onPrimaryContainer, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(title, fontFamily = RoundedHeavy, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(body, color = c.onSurfaceVariant, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
        if (action != null) {
            Spacer(Modifier.height(20.dp))
            action()
        }
    }
}

@Composable
fun PillButton(text: String, onClick: () -> Unit, icon: ImageVector? = null) {
    val c = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .pressable(onClick = onClick)
            .height(44.dp)
            .clip(CircleShape)
            .background(c.primary)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, null, tint = c.onPrimary, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = c.onPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

// ── Formatting ─────────────────────────────────────────────────────────────────

fun formatDuration(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    // Latin digits in every language, like the rest of the (English) UI: the default locale gave an
    // Arabic phone "٢٣:٥٧" beside "views", and "%.1f" a "٫" that removeSuffix(".0") never matched.
    return if (h > 0) "%d:%02d:%02d".format(Locale.US, h, m, s) else "%d:%02d".format(Locale.US, m, s)
}

fun formatCount(n: Long): String = when {
    n < 1_000 -> n.toString()
    n < 1_000_000 -> trimmed(n / 1_000.0) + "K"
    n < 1_000_000_000 -> trimmed(n / 1_000_000.0) + "M"
    else -> trimmed(n / 1_000_000_000.0) + "B"
}

fun compactQuantity(n: Long): Long = when {
    n >= 1_000_000 -> 1_000_000
    n >= 1_000 -> 1_000
    else -> n
}

fun viewsLine(views: Long): String = plural(R.plurals.views_count, compactQuantity(views), formatCount(views))

fun subscribersLine(subscribers: Long): String = plural(R.plurals.subscribers_count, compactQuantity(subscribers), formatCount(subscribers))

/** Channel subscriber / video counts (e.g. 4.85M, 1.1K). */
fun formatStatCount(n: Long): String = when {
    n < 1_000 -> n.toString()
    n < 1_000_000 -> statCompact(n / 1_000.0, "K")
    n < 1_000_000_000 -> statCompact(n / 1_000_000.0, "M")
    else -> statCompact(n / 1_000_000_000.0, "B")
}

@Composable
fun ChannelNameWithBadge(
    name: String,
    verified: Boolean,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 20.sp,
    maxLines: Int = 2,
    letterSpacing: TextUnit = TextUnit.Unspecified,
) {
    val c = MaterialTheme.colorScheme
    val badge = if (fontSize >= 22.sp) 18.dp else 16.dp
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            name,
            modifier = Modifier.weight(1f, fill = false),
            fontFamily = RoundedHeavy,
            fontWeight = FontWeight.ExtraBold,
            fontSize = fontSize,
            letterSpacing = letterSpacing,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
        )
        if (verified) {
            Spacer(Modifier.width(5.dp))
            Icon(SfIcons.Verified, "Verified", Modifier.size(badge), tint = c.onSurfaceVariant)
        }
    }
}

fun channelStatLine(subscribers: Long, videoCount: Long): String = listOfNotNull(
    subscribers.takeIf { it > 0 }?.let { "${formatStatCount(it)} subscribers" },
    videoCount.takeIf { it > 0 }?.let { "${formatStatCount(it)} videos" },
).joinToString(" · ")

private fun trimmed(v: Double): String =
    if (v >= 100 || v == Math.floor(v)) v.toLong().toString() else "%.1f".format(Locale.US, v).removeSuffix(".0")

private fun statCompact(v: Double, suffix: String): String {
    val text = when {
        v >= 100 -> "%.0f".format(v)
        v >= 10 -> "%.1f".format(v)
        else -> "%.2f".format(v)
    }.trimEnd('0').trimEnd('.')
    return text + suffix
}

fun metaLine(channel: String, views: Long, uploaded: String?): String =
    listOfNotNull(
        channel.ifBlank { null },
        views.takeIf { it >= 0 }?.let { "${formatCount(it)} views" },
        displayAge(uploaded)?.ifBlank { null },
    ).joinDots()

private val ENGLISH_AGE = Regex("^(?:(streamed(?: live)?|premiered)\\s+)?(\\d+)\\s+(second|minute|hour|day|week|month|year)s?\\s+ago$", RegexOption.IGNORE_CASE)

private fun latinDigits(locale: Locale): android.icu.util.ULocale =
    android.icu.util.ULocale.forLocale(locale).setKeywordValue("numbers", "latn")

/**
 * An age as YouTube writes it in English ("3 days ago", "Streamed 2 hours ago", "just now") in the
 * app's language. Anything else (a date) is shown as it came.
 */
fun displayAge(english: String?): String? {
    if (english == null) return null
    val text = english.trim()
    if (AppLanguage.locale.language == "en") return text
    if (text.equals("just now", ignoreCase = true)) return str(R.string.age_just_now)
    val m = ENGLISH_AGE.matchEntire(text) ?: return text
    val unit = when (m.groupValues[3].lowercase()) {
        "second" -> android.icu.text.RelativeDateTimeFormatter.RelativeUnit.SECONDS
        "minute" -> android.icu.text.RelativeDateTimeFormatter.RelativeUnit.MINUTES
        "hour" -> android.icu.text.RelativeDateTimeFormatter.RelativeUnit.HOURS
        "day" -> android.icu.text.RelativeDateTimeFormatter.RelativeUnit.DAYS
        "week" -> android.icu.text.RelativeDateTimeFormatter.RelativeUnit.WEEKS
        "month" -> android.icu.text.RelativeDateTimeFormatter.RelativeUnit.MONTHS
        else -> android.icu.text.RelativeDateTimeFormatter.RelativeUnit.YEARS
    }
    val age = android.icu.text.RelativeDateTimeFormatter.getInstance(latinDigits(AppLanguage.locale))
        .format(m.groupValues[2].toDouble(), android.icu.text.RelativeDateTimeFormatter.Direction.LAST, unit)
    return when {
        m.groupValues[1].startsWith("streamed", ignoreCase = true) -> str(R.string.age_streamed, age)
        m.groupValues[1].isNotEmpty() -> str(R.string.age_premiered, age)
        else -> age
    }
}

/**
 * "Channel · 2.4M views · 5 years ago" with each part a bidi isolate (FSI … PDI), so one part's
 * direction never pulls in the next: an Arabic channel name took the following "2.4" into its own
 * right-to-left run and showed "2.4 قرآن كريم M views".
 */
fun List<String>.joinDots(): String = joinToString(" · ") { "\u2068$it\u2069" }

/** Android's share sheet for a link (a video, a short). */
fun shareLink(context: android.content.Context, url: String, title: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, url)
        .putExtra(android.content.Intent.EXTRA_SUBJECT, title)
    context.startActivity(android.content.Intent.createChooser(send, null))
}

/**
 * The −/+ glyph for a jump of [seconds] ([SeekStep]): Material's own for 5, 10 and 30. Material has
 * no 15, 20 or 25, so they're put together from its pieces: its arrows, its "1", "0" and "5" (moved into
 * place: Material's digits are all 2.89 of the 24 viewport wide, the shifts below are measured from its
 * paths), and a "2" drawn to match them ([twoAt]: same height, stroke and width).
 */
fun seekIcon(forward: Boolean, seconds: Int = SeekStep.seconds): ImageVector = when (seconds) {
    5 -> if (forward) Icons.Rounded.Forward5 else Icons.Rounded.Replay5
    15 -> if (forward) forward15 else replay15
    20 -> if (forward) forward20 else replay20
    25 -> if (forward) forward25 else replay25
    30 -> if (forward) Icons.Rounded.Forward30 else Icons.Rounded.Replay30
    else -> if (forward) Icons.Rounded.Forward10 else Icons.Rounded.Replay10
}

// The 10's arrow + "1", and the 5's "5" where the 10's "0" stands.
private val replay15 by lazy { seekGlyph("Rounded.Replay15", Icons.Rounded.Replay10, keep = listOf(0, 1), five = Icons.Rounded.Replay5 to 1.71f) }
private val forward15 by lazy { seekGlyph("Rounded.Forward15", Icons.Rounded.Forward10, keep = listOf(0, 1), five = Icons.Rounded.Forward5 to 1.77f) }
// The 30's arrow and "0", a "2" where its "3" stands.
private val replay20 by lazy { seekGlyph("Rounded.Replay20", Icons.Rounded.Replay30, keep = listOf(0, 2, 3), twoAt = 8.63f) }
private val forward20 by lazy { seekGlyph("Rounded.Forward20", Icons.Rounded.Forward30, keep = listOf(0, 2, 3), twoAt = 8.61f) }
// The 30's arrow, a "2" for its "3", and the 5's "5" where its "0" stands.
private val replay25 by lazy { seekGlyph("Rounded.Replay25", Icons.Rounded.Replay30, keep = listOf(0), twoAt = 8.63f, five = Icons.Rounded.Replay5 to 1.84f) }
private val forward25 by lazy { seekGlyph("Rounded.Forward25", Icons.Rounded.Forward30, keep = listOf(0), twoAt = 8.61f, five = Icons.Rounded.Forward5 to 1.89f) }

/**
 * [base]'s subpaths at [keep] (the arrow is 0, then each digit outline), plus a "2" whose left edge is at
 * [twoAt] and a Material "5" taken from [five]'s icon and shifted right by its number.
 */
private fun seekGlyph(name: String, base: ImageVector, keep: List<Int>, twoAt: Float? = null, five: Pair<ImageVector, Float>? = null): ImageVector {
    val parts = subpaths(base)
    val builder = ImageVector.Builder(name, base.defaultWidth, base.defaultHeight, base.viewportWidth, base.viewportHeight, autoMirror = false)
        .addPath(keep.flatMap { parts[it] }, fill = SolidColor(Color.Black))
    if (twoAt != null) {
        builder.addPath(
            twoAt(twoAt), stroke = SolidColor(Color.Black), strokeLineWidth = DigitStroke,
            strokeLineCap = StrokeCap.Butt, strokeLineJoin = StrokeJoin.Miter, strokeLineMiter = 4f,
        )
    }
    if (five != null) {
        builder.addGroup(translationX = five.second).addPath(subpaths(five.first)[1], fill = SolidColor(Color.Black)).clearGroup()
    }
    return builder.build()
}

/** Material's digits: 11.68 – 16.06 tall, 2.89 wide, strokes 0.84 thick. */
private const val DigitStroke = 0.84f

/** A "2" in the box [left] … [left] + 2.89 × 11.68 … 16.06, drawn as a 0.84 stroke along its middle. */
private fun twoAt(left: Float): List<PathNode> {
    val h = DigitStroke / 2
    val bottom = 16.06f - h
    return listOf(
        PathNode.MoveTo(left + 0.46f, 13.18f),
        PathNode.CurveTo(left + 0.46f, 12.45f, left + 0.95f, 12.1f, left + 1.46f, 12.1f),
        PathNode.CurveTo(left + 2.03f, 12.1f, left + 2.46f, 12.5f, left + 2.46f, 13.06f),
        PathNode.CurveTo(left + 2.46f, 13.47f, left + 2.27f, 13.77f, left + 1.97f, 14.1f),
        PathNode.LineTo(left + h + 0.03f, bottom),
        PathNode.LineTo(left + 2.89f, bottom),
    )
}

/** An icon's one path cut at each close: arrow first, then each digit's outline (each starts with an absolute move). */
private fun subpaths(icon: ImageVector): List<List<PathNode>> {
    val nodes = icon.root.filterIsInstance<VectorPath>().flatMap { it.pathData }
    val out = mutableListOf<List<PathNode>>()
    var current = mutableListOf<PathNode>()
    nodes.forEach { node ->
        current += node
        if (node == PathNode.Close) { out += current; current = mutableListOf() }
    }
    if (current.isNotEmpty()) out += current
    return out
}

@Composable
fun seekLabel(side: Int): String = SeekStep.seconds.let { n ->
    androidx.compose.ui.res.pluralStringResource(
        if (side < 0) R.plurals.ui_seek_back else R.plurals.ui_seek_forward,
        n,
        n.toString(),
    )
}
