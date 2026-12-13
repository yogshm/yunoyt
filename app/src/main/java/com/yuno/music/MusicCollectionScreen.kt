package com.yuno.music

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.yuno.PlayerState
import com.yuno.rememberArtworkPalette
import kotlinx.coroutines.launch

/**
 * BitChord-inspired Collection / Mix / Album / Playlist / Station screen:
 * - Resolves browsable albums/playlists (`MPREb_`, `VL...`, `PL...`, `OLAK5uy_`) AND
 *   generated mixes/stations (`RD...`, `RDTMAK...`, `RDCLAK...`) seamlessly;
 * - Ambient `ArtworkPalette` header backdrop + crisp `220.dp` 1200×1200 cover art;
 * - **Play** and **Shuffle** pills + tracklist loading the full collection into `QueueManager`.
 */
@Composable
fun MusicCollectionScreen(
    request: MusicCollectionItem,
    player: PlayerState,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpenCollection: (MusicCollectionItem) -> Unit,
    onOpenArtist: (MusicArtistItem) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var page by remember(request) { mutableStateOf<MusicCollectionPage?>(null) }
    var loading by remember(request) { mutableStateOf(true) }
    var error by remember(request) { mutableStateOf<String?>(null) }
    var loadingMore by remember(request) { mutableStateOf(false) }

    fun load() {
        scope.launch {
            loading = true
            error = null
            runCatching {
                YouTubeMusicApi.fetchCollection(
                    browseId = request.browseId,
                    playlistId = request.playlistId,
                    params = request.params,
                    videoId = request.videoId,
                    titleHint = request.title,
                    subtitleHint = request.subtitle,
                    thumbHint = request.thumbnailUrl,
                    typeHint = request.type,
                )
            }.onSuccess { loaded ->
                page = loaded
                loading = false
            }.onFailure { err ->
                error = err.message ?: "Couldn't load collection"
                loading = false
            }
        }
    }

    LaunchedEffect(request) { load() }

    val displayArt = remember(page?.thumbnailUrl, request.thumbnailUrl) {
        YouTubeMusicApi.upgradeArtworkUrl(page?.thumbnailUrl ?: request.thumbnailUrl, 1200)
            .ifBlank { request.thumbnailUrl.orEmpty() }
    }
    val palette = rememberArtworkPalette(displayArt.ifBlank { null }, request.thumbnailUrl)
    val washColor by animateColorAsState(palette.wash, tween(600), label = "colWash")
    val artRequest = remember(displayArt, context) {
        ImageRequest.Builder(context)
            .data(displayArt)
            .size(coil.size.Size.ORIGINAL)
            .crossfade(220)
            .build()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.background)
            .drawBehind {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to washColor.copy(alpha = 0.42f),
                        0.42f to washColor.copy(alpha = 0.12f),
                        0.72f to Color.Transparent,
                    ),
                )
            },
    ) {
        // Clean Top Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(52.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = c.onSurface)
            }
            Text(
                text = page?.type?.label ?: request.type.label,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = c.onSurface.copy(alpha = 0.85f),
            )
        }

        when {
            loading && page == null -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color(0xFFFF0033))
                }
            }
            error != null && page == null -> {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(error.orEmpty(), color = c.onSurfaceVariant, fontSize = 14.sp, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(12.dp))
                    Button(onClick = { load() }) { Text("Retry") }
                }
            }
            else -> {
                val data = page ?: return
                val tracks = data.tracks
                val isAlbum = data.type == MusicCollectionType.ALBUM
                val currentPlayingId = player.current?.id

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding + 28.dp),
                ) {
                    item(key = "col_header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AsyncImage(
                                model = artRequest,
                                contentDescription = data.title,
                                contentScale = ContentScale.Crop,
                                filterQuality = FilterQuality.High,
                                modifier = Modifier
                                    .size(220.dp)
                                    .shadow(20.dp, RoundedCornerShape(14.dp), spotColor = Color.Black.copy(alpha = 0.5f))
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(c.surfaceContainerHigh),
                            )
                            Spacer(Modifier.height(18.dp))
                            Text(
                                text = data.title,
                                fontSize = 23.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.onSurface,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val subText = data.subtitle.ifBlank {
                                if (tracks.isNotEmpty()) "${data.type.label} · ${tracks.size} songs" else data.type.label
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = subText,
                                fontSize = 13.sp,
                                color = c.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (data.description.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = data.description,
                                    fontSize = 12.sp,
                                    color = c.onSurfaceVariant.copy(alpha = 0.8f),
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Spacer(Modifier.height(16.dp))

                            if (tracks.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Button(
                                        onClick = { player.playMusicQueue(tracks, startIndex = 0, shuffle = false) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = c.onSurface,
                                            contentColor = c.background,
                                        ),
                                        shape = RoundedCornerShape(24.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp),
                                    ) {
                                        Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(20.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Play", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    }
                                    OutlinedButton(
                                        onClick = { player.playMusicQueue(tracks, startIndex = 0, shuffle = true) },
                                        shape = RoundedCornerShape(24.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(44.dp),
                                    ) {
                                        Icon(Icons.Rounded.Shuffle, null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Shuffle", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    }
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                        }
                    }

                    if (tracks.isEmpty()) {
                        item(key = "col_empty") {
                            Box(
                                modifier = Modifier.fillMaxWidth().padding(32.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "No playable songs found in this collection.",
                                    color = c.onSurfaceVariant,
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = tracks,
                            key = { idx, t -> "${idx}_${t.videoId}" },
                            contentType = { _, _ -> "collection_track" },
                        ) { idx, track ->
                            val isPlaying = currentPlayingId == track.videoId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        player.playMusicQueue(tracks, startIndex = idx, shuffle = false)
                                    }
                                    .background(if (isPlaying) c.primary.copy(alpha = 0.08f) else Color.Transparent)
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (isAlbum) {
                                    Box(
                                        modifier = Modifier.width(34.dp),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (isPlaying) {
                                            Icon(Icons.Rounded.Equalizer, null, tint = c.primary, modifier = Modifier.size(18.dp))
                                        } else {
                                            Text(
                                                text = "${idx + 1}",
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = c.onSurfaceVariant,
                                            )
                                        }
                                    }
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(c.surfaceContainerHigh),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        AsyncImage(
                                            model = YouTubeMusicApi.upgradeArtworkUrl(track.thumbnailUrl, 240),
                                            contentDescription = track.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                        if (isPlaying) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .background(Color.Black.copy(alpha = 0.48f)),
                                                contentAlignment = Alignment.Center,
                                            ) {
                                                Icon(Icons.Rounded.Equalizer, null, tint = Color.White, modifier = Modifier.size(20.dp))
                                            }
                                        }
                                    }
                                }

                                Spacer(Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = track.title,
                                        fontSize = 14.sp,
                                        fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.SemiBold,
                                        color = if (isPlaying) c.primary else c.onSurface,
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

                                IconButton(onClick = { onMenuTrack(track) }) {
                                    Icon(
                                        imageVector = Icons.Rounded.MoreVert,
                                        contentDescription = "Track options",
                                        tint = c.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }

                        val contToken = data.continuation
                        if (!contToken.isNullOrBlank()) {
                            item(key = "col_load_more") {
                                LaunchedEffect(contToken) {
                                    if (!loadingMore) {
                                        loadingMore = true
                                        runCatching { YouTubeMusicApi.fetchCollectionContinuation(contToken) }
                                            .onSuccess { (moreTracks, nextToken) ->
                                                val seen = tracks.mapTo(HashSet()) { it.videoId }
                                                val appended = tracks + moreTracks.filter { seen.add(it.videoId) }
                                                page = data.copy(tracks = appended, continuation = nextToken)
                                            }
                                        loadingMore = false
                                    }
                                }
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
                                }
                            }
                        }
                    }

                    itemsIndexed(
                        items = data.relatedShelves,
                        key = { idx, shelf -> "rel_${idx}_${shelf.title}" },
                    ) { _, shelf ->
                        if (shelf.items.isNotEmpty()) {
                            Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
                                Text(
                                    text = shelf.title,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.onSurface,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    itemsIndexed(shelf.items, key = { i, it -> "${i}_${it.id}" }) { _, item ->
                                        Column(
                                            modifier = Modifier
                                                .width(140.dp)
                                                .clickable {
                                                    item.toArtistItem()?.let(onOpenArtist)
                                                        ?: item.toCollectionItem()?.let(onOpenCollection)
                                                        ?: item.toTrack()?.let { player.playMusicTrack(it) }
                                                },
                                        ) {
                                            AsyncImage(
                                                model = YouTubeMusicApi.upgradeArtworkUrl(item.thumbnailUrl, 480),
                                                contentDescription = item.title,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .size(140.dp)
                                                    .clip(if (item.isArtist) CircleShape else RoundedCornerShape(10.dp))
                                                    .background(c.surfaceContainerHigh),
                                            )
                                            Spacer(Modifier.height(6.dp))
                                            Text(item.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
