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
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Radio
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
 * BitChord-inspired YouTube Music Artist Screen (`UC...` channels):
 * - Ambient `ArtworkPalette` backdrop + 1200×1200 circular avatar;
 * - **Shuffle** and **Radio** pills (starting artist mix/radio cleanly);
 * - Top Songs list (`Play` + `⋮` queue menu) and clickable Albums / Singles / Related Artists carousels.
 */
@Composable
fun MusicArtistScreen(
    artist: MusicArtistItem,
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

    var page by remember(artist.browseId) { mutableStateOf<MusicArtistPage?>(null) }
    var loading by remember(artist.browseId) { mutableStateOf(true) }
    var error by remember(artist.browseId) { mutableStateOf<String?>(null) }

    fun load() {
        scope.launch {
            loading = true
            error = null
            runCatching {
                YouTubeMusicApi.fetchArtist(
                    browseId = artist.browseId,
                    nameHint = artist.name,
                    thumbHint = artist.thumbnailUrl,
                )
            }.onSuccess {
                page = it
                loading = false
            }.onFailure { err ->
                error = err.message ?: "Couldn't load artist"
                loading = false
            }
        }
    }

    LaunchedEffect(artist.browseId) { load() }

    val displayArt = remember(page?.thumbnailUrl, artist.thumbnailUrl) {
        YouTubeMusicApi.upgradeArtworkUrl(page?.thumbnailUrl ?: artist.thumbnailUrl, 1200)
            .ifBlank { artist.thumbnailUrl.orEmpty() }
    }
    val palette = rememberArtworkPalette(displayArt.ifBlank { null }, artist.thumbnailUrl)
    val washColor by animateColorAsState(palette.wash, tween(600), label = "artistWash")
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
                        0f to washColor.copy(alpha = 0.45f),
                        0.45f to washColor.copy(alpha = 0.14f),
                        0.75f to Color.Transparent,
                    ),
                )
            },
    ) {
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
            Text("Artist", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = c.onSurface.copy(alpha = 0.85f))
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
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding + 28.dp),
                ) {
                    item(key = "artist_header") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            AsyncImage(
                                model = artRequest,
                                contentDescription = data.name,
                                contentScale = ContentScale.Crop,
                                filterQuality = FilterQuality.High,
                                modifier = Modifier
                                    .size(168.dp)
                                    .shadow(20.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.5f))
                                    .clip(CircleShape)
                                    .background(c.surfaceContainerHigh),
                            )
                            Spacer(Modifier.height(16.dp))
                            Text(
                                text = data.name,
                                fontSize = 26.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.onSurface,
                                textAlign = TextAlign.Center,
                            )
                            if (data.subscriberText.isNotBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = data.subscriberText,
                                    fontSize = 13.sp,
                                    color = c.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                            Spacer(Modifier.height(16.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Button(
                                    onClick = {
                                        val vid = data.shuffleVideoId
                                        val pid = data.shufflePlaylistId
                                        if (pid != null || vid != null) {
                                            scope.launch {
                                                val list = YouTubeMusicApi.startRadio(vid.orEmpty(), pid)
                                                if (list.isNotEmpty()) player.playMusicQueue(list, shuffle = true)
                                                else if (data.topSongs.isNotEmpty()) player.playMusicQueue(data.topSongs, shuffle = true)
                                            }
                                        } else if (data.topSongs.isNotEmpty()) {
                                            player.playMusicQueue(data.topSongs, shuffle = true)
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = c.onSurface, contentColor = c.background),
                                    shape = RoundedCornerShape(24.dp),
                                    modifier = Modifier.weight(1f).height(44.dp),
                                ) {
                                    Icon(Icons.Rounded.Shuffle, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Shuffle", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val vid = data.radioVideoId ?: data.topSongs.firstOrNull()?.videoId
                                        val pid = data.radioPlaylistId
                                        if (pid != null || vid != null) {
                                            scope.launch {
                                                val list = YouTubeMusicApi.startRadio(vid.orEmpty(), pid)
                                                if (list.isNotEmpty()) player.playMusicQueue(list, shuffle = false)
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(24.dp),
                                    modifier = Modifier.weight(1f).height(44.dp),
                                ) {
                                    Icon(Icons.Rounded.Radio, null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Radio", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                    }

                    if (data.topSongs.isNotEmpty()) {
                        item(key = "artist_songs_hdr") {
                            Text(
                                text = "Top songs",
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                color = c.onSurface,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            )
                        }
                        itemsIndexed(
                            items = data.topSongs,
                            key = { idx, t -> "top_${idx}_${t.videoId}" },
                            contentType = { _, _ -> "artist_top_song" },
                        ) { idx, track ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { player.playMusicQueue(data.topSongs, startIndex = idx) }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AsyncImage(
                                    model = YouTubeMusicApi.upgradeArtworkUrl(track.thumbnailUrl, 240),
                                    contentDescription = track.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(c.surfaceContainerHigh),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(track.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = c.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = buildString {
                                            append(track.album ?: track.artist)
                                            track.durationText?.let { append(" · ").append(it) }
                                        },
                                        fontSize = 12.sp,
                                        color = c.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                IconButton(onClick = { onMenuTrack(track) }) {
                                    Icon(Icons.Rounded.MoreVert, "Options", tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }

                    itemsIndexed(
                        items = data.shelves,
                        key = { idx, shelf -> "art_shelf_${idx}_${shelf.title}" },
                        contentType = { _, shelf -> shelf.style.name },
                    ) { _, shelf ->
                        if (shelf.items.isNotEmpty()) {
                            Column(Modifier.fillMaxWidth().padding(top = 18.dp)) {
                                Text(
                                    text = shelf.title,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = c.onSurface,
                                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                                ) {
                                    itemsIndexed(
                                        shelf.items,
                                        key = { i, it -> "${i}_${it.id}" },
                                        contentType = { _, it -> if (it.isArtist) "artist_circle" else "square_card" },
                                    ) { _, item ->
                                        Column(
                                            modifier = Modifier
                                                .width(150.dp)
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
                                                    .size(150.dp)
                                                    .clip(if (item.isArtist) CircleShape else RoundedCornerShape(12.dp))
                                                    .background(c.surfaceContainerHigh),
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            Text(item.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            if (item.subtitle.isNotBlank()) {
                                                Text(item.subtitle, fontSize = 12.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
}
