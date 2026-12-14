package com.yuno.music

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Favorite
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yuno.Account
import com.yuno.PlayerState
import kotlinx.coroutines.launch

/**
 * Dedicated Yuno Music Library Hub:
 * - **Liked Songs** card (`WEB_REMIX` `FEmusic_liked_videos` / `VLLM` when signed in, local likes fallback when signed out);
 * - **Saved Playlists & Albums** horizontal square shelf (`MusicCollectionScreen`);
 * - **Recently Played** horizontal shelf backed by local `SharedPreferences` ([MusicHistoryStore]).
 */
@Composable
fun MusicLibraryScreen(
    player: PlayerState,
    bottomPadding: Dp,
    onBack: () -> Unit,
    onOpenCollection: (MusicCollectionItem) -> Unit,
    onMenuTrack: (MusicTrack) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val signedIn = Account.signedIn

    var libraryData by remember(signedIn) { mutableStateOf<MusicLibraryData?>(null) }
    var loading by remember(signedIn) { mutableStateOf(signedIn) }

    LaunchedEffect(signedIn) {
        if (signedIn) {
            loading = true
            libraryData = runCatching { YouTubeMusicApi.fetchLibraryData() }.getOrNull()
            loading = false
        } else {
            loading = false
        }
    }

    val likedSongs = remember(signedIn, libraryData, MusicHistoryStore.localLikedTracks) {
        if (signedIn && !libraryData?.likedSongs.isNullOrEmpty()) {
            libraryData!!.likedSongs
        } else {
            MusicHistoryStore.localLikedTracks
        }
    }
    val collections = libraryData?.collections.orEmpty()
    val recentTracks = MusicHistoryStore.recentTracks

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(c.background),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(54.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = c.onSurface)
            }
            Text(
                text = "Music Library",
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                color = c.onSurface,
            )
            Spacer(Modifier.weight(1f))
            if (loading) {
                CircularProgressIndicator(
                    modifier = Modifier.padding(end = 14.dp).size(18.dp),
                    strokeWidth = 2.dp,
                    color = Color(0xFFFF0033),
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = bottomPadding + 28.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            // Liked Songs Hero Card
            item(key = "lib_liked_card") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF3E1830), Color(0xFF1F162B), c.surfaceContainerHigh),
                            ),
                        )
                        .clickable {
                            if (likedSongs.isNotEmpty()) {
                                player.playMusicQueue(likedSongs, startIndex = 0, shuffle = false)
                            } else if (signedIn) {
                                onOpenCollection(
                                    MusicCollectionItem(
                                        id = "LM",
                                        title = "Liked Music",
                                        subtitle = "Your liked songs",
                                        thumbnailUrl = null,
                                        browseId = "FEmusic_liked_videos",
                                        type = MusicCollectionType.PLAYLIST,
                                    ),
                                )
                            }
                        }
                        .padding(18.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brush.linearGradient(listOf(Color(0xFFFF0033), Color(0xFFFF4E78)))),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Favorite, null, tint = Color.White, modifier = Modifier.size(28.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = "Liked Songs",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White,
                            )
                            Text(
                                text = when {
                                    likedSongs.isNotEmpty() -> "${likedSongs.size} songs"
                                    signedIn && loading -> "Syncing your liked music..."
                                    signedIn -> "Tap to browse liked music"
                                    else -> "Like any song to save it locally"
                                },
                                fontSize = 13.sp,
                                color = Color.White.copy(alpha = 0.75f),
                            )
                        }
                    }
                    if (likedSongs.isNotEmpty()) {
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = { player.playMusicQueue(likedSongs, startIndex = 0, shuffle = false) },
                                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                                shape = RoundedCornerShape(22.dp),
                                modifier = Modifier.weight(1f).height(40.dp),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Play", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                            OutlinedButton(
                                onClick = { player.playMusicQueue(likedSongs, startIndex = 0, shuffle = true) },
                                shape = RoundedCornerShape(22.dp),
                                modifier = Modifier.weight(1f).height(40.dp),
                            ) {
                                Icon(Icons.Rounded.Shuffle, null, tint = Color.White, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Shuffle", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            // Recently Played Horizontal Shelf
            item(key = "lib_recent_shelf") {
                Column(Modifier.fillMaxWidth()) {
                    Text(
                        text = "Recently played",
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.onSurface,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                    Spacer(Modifier.height(8.dp))
                    if (recentTracks.isEmpty()) {
                        Text(
                            text = "Songs you play in GYTube Music appear here for instant replay.",
                            color = c.onSurfaceVariant,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    } else {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            itemsIndexed(
                                items = recentTracks,
                                key = { idx, t -> "recent_${idx}_${t.videoId}" },
                            ) { idx, track ->
                                Column(
                                    modifier = Modifier
                                        .width(136.dp)
                                        .clickable {
                                            player.playMusicQueue(recentTracks, startIndex = idx, shuffle = false)
                                        },
                                ) {
                                    AsyncImage(
                                        model = YouTubeMusicApi.upgradeArtworkUrl(track.thumbnailUrl, 480),
                                        contentDescription = track.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(136.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(c.surfaceContainerHigh),
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = track.title,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = track.artist,
                                        fontSize = 12.sp,
                                        color = c.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Saved Playlists & Albums (Signed-in)
            if (collections.isNotEmpty()) {
                item(key = "lib_collections_shelf") {
                    Column(Modifier.fillMaxWidth()) {
                        Text(
                            text = "Saved playlists & albums",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                        Spacer(Modifier.height(8.dp))
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            itemsIndexed(collections, key = { idx, item -> "lib_col_${idx}_${item.id}" }) { _, item ->
                                Column(
                                    modifier = Modifier
                                        .width(148.dp)
                                        .clickable { onOpenCollection(item) },
                                ) {
                                    AsyncImage(
                                        model = YouTubeMusicApi.upgradeArtworkUrl(item.thumbnailUrl, 480),
                                        contentDescription = item.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(148.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(c.surfaceContainerHigh),
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = item.title,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (item.subtitle.isNotBlank()) {
                                        Text(
                                            text = item.subtitle,
                                            fontSize = 12.sp,
                                            color = c.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Preview rows of Liked Songs when available
            if (likedSongs.isNotEmpty()) {
                item(key = "lib_liked_hdr") {
                    Text(
                        text = "Liked tracks",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.onSurface,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                itemsIndexed(
                    items = likedSongs.take(30),
                    key = { idx, t -> "liked_${idx}_${t.videoId}" },
                ) { idx, track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { player.playMusicQueue(likedSongs, startIndex = idx, shuffle = false) }
                            .padding(horizontal = 16.dp, vertical = 6.dp),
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
                            Text(track.artist, fontSize = 12.sp, color = c.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = { onMenuTrack(track) }) {
                            Icon(Icons.Rounded.MoreVert, "Options", tint = c.onSurfaceVariant, modifier = Modifier.size(20.dp))
                        }
                    }
                }
            }
        }
    }
}
