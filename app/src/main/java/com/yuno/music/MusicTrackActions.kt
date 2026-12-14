package com.yuno.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yuno.QueueItem
import com.yuno.VideoItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

fun QueueItem.toMusicTrack(): MusicTrack {
    val cleanArtistId = artistId
        ?: channelUrl?.substringAfter("/channel/")?.substringBefore("?")?.takeIf { it.startsWith("UC") }
    return MusicTrack(
        videoId = videoId,
        title = title,
        artist = channelName.ifBlank { "YouTube Music" },
        artistId = cleanArtistId,
        album = albumName,
        albumId = albumId,
        durationText = durationText,
        durationSec = durationSec,
        thumbnailUrl = thumbnailUrl,
    )
}

fun VideoItem.toMusicTrack(queueMatch: QueueItem? = null): MusicTrack {
    val cleanArtistId = queueMatch?.artistId
        ?: channelUrl?.substringAfter("/channel/")?.substringBefore("?")?.takeIf { it.startsWith("UC") }
    return MusicTrack(
        videoId = id,
        title = title,
        artist = channel.ifBlank { "YouTube Music" },
        artistId = cleanArtistId,
        album = queueMatch?.albumName ?: uploaded,
        albumId = queueMatch?.albumId,
        durationText = null,
        durationSec = durationSec,
        thumbnailUrl = thumbnail,
    )
}

/**
 * Shared `"Go to album"` launcher across Music Home, Search, Collections, Artist, and Player/Drawer.
 * Opens immediately when `track.albumId` is present; otherwise queries YouTube Music `/next` on demand.
 */
fun launchOpenSongAlbum(
    scope: CoroutineScope,
    track: MusicTrack,
    onStatusToast: (String?) -> Unit,
    onReady: (MusicCollectionItem) -> Unit,
) {
    val directAlbumId = track.albumId?.takeIf { it.isNotBlank() }
    if (directAlbumId != null) {
        onStatusToast(null)
        onReady(
            MusicCollectionItem(
                id = directAlbumId,
                title = track.album ?: track.title,
                subtitle = track.artist,
                thumbnailUrl = track.thumbnailUrl,
                browseId = directAlbumId,
                type = MusicCollectionType.ALBUM,
            ),
        )
        return
    }
    scope.launch {
        onStatusToast("Opening album...")
        val resolved = runCatching {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                YouTubeMusicApi.resolveSongAlbumAndArtist(track.videoId)
            }
        }.getOrNull()
        val aid = resolved?.albumId?.takeIf { it.isNotBlank() }
        if (aid != null) {
            onStatusToast(null)
            onReady(
                MusicCollectionItem(
                    id = aid,
                    title = resolved.albumName ?: track.album ?: track.title,
                    subtitle = resolved.artistName ?: track.artist,
                    thumbnailUrl = track.thumbnailUrl,
                    browseId = aid,
                    type = MusicCollectionType.ALBUM,
                ),
            )
        } else {
            onStatusToast("No album available for this track")
        }
    }
}

/**
 * Shared `"Go to artist"` launcher across Music surfaces and the active Music Player / Drawer.
 */
fun launchOpenSongArtist(
    scope: CoroutineScope,
    track: MusicTrack,
    onStatusToast: (String?) -> Unit,
    onReady: (MusicArtistItem) -> Unit,
) {
    val directArtistId = track.artistId?.takeIf { it.startsWith("UC") }
    if (directArtistId != null) {
        onStatusToast(null)
        onReady(
            MusicArtistItem(
                browseId = directArtistId,
                name = track.artist,
                thumbnailUrl = track.thumbnailUrl,
            ),
        )
        return
    }
    scope.launch {
        onStatusToast("Opening artist...")
        val resolved = runCatching {
            kotlinx.coroutines.withContext(Dispatchers.IO) {
                YouTubeMusicApi.resolveSongAlbumAndArtist(track.videoId)
            }
        }.getOrNull()
        val aid = resolved?.artistId?.takeIf { it.startsWith("UC") }
        if (aid != null) {
            onStatusToast(null)
            onReady(
                MusicArtistItem(
                    browseId = aid,
                    name = resolved.artistName ?: track.artist,
                    thumbnailUrl = track.thumbnailUrl,
                ),
            )
        } else {
            onStatusToast("No artist page available for this track")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicTrackOptionsSheet(
    track: MusicTrack,
    currentOpenAlbumId: String? = null,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onGoToAlbum: () -> Unit,
    onGoToArtist: () -> Unit,
    onStartRadio: () -> Unit,
    onOpenAsVideo: () -> Unit,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    contentColor: Color = MaterialTheme.colorScheme.onSurface,
) {
    val subColor = contentColor.copy(alpha = 0.68f)
    val sameAlbumOpen = !currentOpenAlbumId.isNullOrBlank() && currentOpenAlbumId == track.albumId
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = containerColor,
        contentColor = contentColor,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 8.dp)) {
                AsyncImage(
                    model = YouTubeMusicApi.upgradeArtworkUrl(track.thumbnailUrl, 320),
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(48.dp).clip(RoundedCornerShape(8.dp)),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(track.artist)
                            track.album?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                        },
                        fontSize = 12.sp,
                        color = subColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            MusicMenuActionRow(Icons.AutoMirrored.Rounded.QueueMusic, "Play next in queue", contentColor, onPlayNext)
            MusicMenuActionRow(Icons.AutoMirrored.Rounded.PlaylistAdd, "Add to queue", contentColor, onAddToQueue)
            MusicMenuActionRow(Icons.Rounded.LibraryMusic, "Add to playlist", contentColor, onAddToPlaylist)
            if (!sameAlbumOpen) {
                MusicMenuActionRow(Icons.Rounded.Album, "Go to album", contentColor, onGoToAlbum)
            }
            MusicMenuActionRow(Icons.Rounded.Person, "Go to artist", contentColor, onGoToArtist)
            MusicMenuActionRow(Icons.Rounded.Radio, "Start radio", contentColor, onStartRadio)
            MusicMenuActionRow(Icons.Rounded.OndemandVideo, "Open as Video", contentColor, onOpenAsVideo)
        }
    }
}

@Composable
private fun MusicMenuActionRow(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(14.dp))
        Text(label, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = tint)
    }
}
