package com.yuno.music

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.yuno.Account
import kotlinx.coroutines.launch

/** Global version signal so Library refreshes automatically after playlist/album edits. */
object MusicLibrarySync {
    var version by mutableIntStateOf(0)
        private set

    fun bump() {
        version++
    }
}

/**
 * Stores ONLY the IDs of YouTube Music playlists pinned to the top of Music Library in `"playback"`
 * `SharedPreferences` (zero local audio data).
 */
object MusicPinnedPlaylists {
    private const val KEY_PINNED = "music_pinned_playlist_ids"
    var pinnedIds by mutableStateOf<Set<String>>(emptySet())
        private set

    fun initIfNeeded(context: Context) {
        if (pinnedIds.isNotEmpty()) return
        val sp = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        pinnedIds = sp.getStringSet(KEY_PINNED, emptySet()).orEmpty().toSet()
    }

    fun isPinned(playlistId: String?): Boolean {
        val clean = playlistId?.removePrefix("VL")?.trim().orEmpty()
        return clean.isNotEmpty() && clean in pinnedIds
    }

    fun toggle(context: Context, playlistId: String): Boolean {
        val clean = playlistId.removePrefix("VL").trim()
        if (clean.isEmpty()) return false
        initIfNeeded(context)
        val next = pinnedIds.toMutableSet()
        val nowPinned = if (clean in next) {
            next.remove(clean)
            false
        } else {
            next.add(clean)
            true
        }
        pinnedIds = next
        context.getSharedPreferences("playback", Context.MODE_PRIVATE)
            .edit()
            .putStringSet(KEY_PINNED, next)
            .apply()
        return nowPinned
    }
}

/**
 * BitChord-style "Add to playlist" dark frosted modal sheet backed directly by YouTube Music (`WEB_REMIX`).
 * Supports adding both a single track and multiple selected tracks (`videoIds`) in one batch request.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddToPlaylistSheet(
    videoIds: List<String>,
    subtitleHint: String? = null,
    onDismiss: () -> Unit,
    onMessage: (String) -> Unit,
) {
    val cleanIds = remember(videoIds) { videoIds.filter { it.isNotBlank() }.distinct() }
    val signedIn = Account.signedIn
    val scope = rememberCoroutineScope()

    var playlists by remember { mutableStateOf<List<UserPlaylistSummary>>(emptyList()) }
    var loading by remember { mutableStateOf(signedIn) }
    var error by remember { mutableStateOf<String?>(null) }
    val addedMap = remember { mutableStateMapOf<String, Boolean>() }
    var addingId by remember { mutableStateOf<String?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    LaunchedEffect(signedIn) {
        if (!signedIn) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        error = null
        runCatching { YouTubeMusicApi.fetchUserEditablePlaylists() }
            .onSuccess {
                playlists = it
                loading = false
            }
            .onFailure { t ->
                error = t.message ?: "Couldn't load your playlists"
                loading = false
            }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xF518181D),
        contentColor = Color.White,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 14.dp, bottom = 24.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .size(width = 36.dp, height = 4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.28f)),
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Add to playlist",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    if (!subtitleHint.isNullOrBlank()) {
                        Text(
                            text = subtitleHint,
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.65f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else if (cleanIds.size > 1) {
                        Text(
                            text = "${cleanIds.size} songs selected",
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.65f),
                        )
                    }
                }
                if (signedIn) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(18.dp))
                            .background(Color.White.copy(alpha = 0.14f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                            .clickable { showCreateDialog = true }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Add, null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("New playlist", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            when {
                !signedIn -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(Icons.Rounded.Lock, null, tint = Color.White.copy(alpha = 0.72f), modifier = Modifier.size(32.dp))
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "Sign in to manage YouTube Music playlists & library",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Medium,
                            color = Color.White.copy(alpha = 0.85f),
                        )
                    }
                }
                loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.4.dp)
                    }
                }
                error != null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(error.orEmpty(), color = Color.White.copy(alpha = 0.75f), fontSize = 13.5.sp)
                    }
                }
                playlists.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = "No playlists yet. Tap + New playlist above to create one.",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 13.5.sp,
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        items(playlists, key = { it.playlistId }) { pl ->
                            val isAdded = addedMap[pl.playlistId] == true
                            val isBusy = addingId == pl.playlistId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable(enabled = !isBusy && cleanIds.isNotEmpty()) {
                                        scope.launch {
                                            addingId = pl.playlistId
                                            runCatching { YouTubeMusicApi.addSongsToPlaylist(pl.playlistId, cleanIds) }
                                                .onSuccess { ok ->
                                                    if (ok) {
                                                        addedMap[pl.playlistId] = true
                                                        MusicLibrarySync.bump()
                                                        onMessage("Added to ${pl.title}")
                                                    } else {
                                                        onMessage("Couldn't add to ${pl.title}")
                                                    }
                                                }
                                                .onFailure { t ->
                                                    onMessage(t.message ?: "Couldn't add to ${pl.title}")
                                                }
                                            addingId = null
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(Color.White.copy(alpha = 0.10f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    if (!pl.thumbnailUrl.isNullOrBlank()) {
                                        AsyncImage(
                                            model = pl.thumbnailUrl,
                                            contentDescription = pl.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.matchParentSize(),
                                        )
                                    } else {
                                        Icon(
                                            Icons.AutoMirrored.Rounded.PlaylistPlay,
                                            null,
                                            tint = Color.White.copy(alpha = 0.72f),
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = pl.title,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (pl.subtitle.isNotBlank()) {
                                        Text(
                                            text = pl.subtitle,
                                            fontSize = 12.sp,
                                            color = Color.White.copy(alpha = 0.62f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (isBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                                } else if (isAdded) {
                                    Icon(
                                        Icons.Rounded.CheckCircle,
                                        contentDescription = "Added",
                                        tint = Color(0xFF4CD964),
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        CreateMusicPlaylistDialog(
            pendingVideoIds = cleanIds,
            onDismiss = { showCreateDialog = false },
            onCreated = { pid, createdTitle ->
                showCreateDialog = false
                playlists = listOf(
                    UserPlaylistSummary(
                        playlistId = pid,
                        title = createdTitle,
                        subtitle = if (cleanIds.isEmpty()) "0 songs" else "${cleanIds.size} songs",
                    ),
                ) + playlists
                if (cleanIds.isNotEmpty()) {
                    addedMap[pid] = true
                    onMessage("Added to $createdTitle")
                } else {
                    onMessage("Created \"$createdTitle\"")
                }
            },
            onMessage = onMessage,
        )
    }
}

@Composable
fun CreateMusicPlaylistDialog(
    pendingVideoIds: List<String> = emptyList(),
    onDismiss: () -> Unit,
    onCreated: (playlistId: String, title: String) -> Unit,
    onMessage: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var privacy by remember { mutableStateOf("PRIVATE") }
    var creating by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!creating) onDismiss() },
        containerColor = Color(0xFF1C1C22),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = {
            Text("New playlist", fontSize = 18.sp, fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Title") },
                    singleLine = true,
                    enabled = !creating,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color.White,
                        unfocusedBorderColor = Color.White.copy(alpha = 0.35f),
                        focusedLabelColor = Color.White,
                        unfocusedLabelColor = Color.White.copy(alpha = 0.65f),
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "PRIVATE" to "Private",
                        "UNLISTED" to "Unlisted",
                        "PUBLIC" to "Public",
                    ).forEach { (code, label) ->
                        val selected = privacy == code
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (selected) Color.White else Color.White.copy(alpha = 0.12f))
                                .clickable(enabled = !creating) { privacy = code }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (selected) Color.Black else Color.White,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanTitle = title.trim()
                    if (cleanTitle.isEmpty() || creating) return@Button
                    creating = true
                    scope.launch {
                        runCatching {
                            val pid = YouTubeMusicApi.createPlaylist(title = cleanTitle, privacyStatus = privacy)
                            if (pendingVideoIds.isNotEmpty()) {
                                YouTubeMusicApi.addSongsToPlaylist(pid, pendingVideoIds)
                            }
                            pid
                        }.onSuccess { pid ->
                            creating = false
                            MusicLibrarySync.bump()
                            onCreated(pid, cleanTitle)
                        }.onFailure { t ->
                            creating = false
                            onMessage(t.message ?: "Couldn't create playlist")
                        }
                    }
                },
                enabled = title.isNotBlank() && !creating,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            ) {
                Text(if (creating) "Creating..." else "Create", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !creating) {
                Text("Cancel", color = Color.White.copy(alpha = 0.78f))
            }
        },
    )
}

@Composable
fun RenameMusicPlaylistDialog(
    playlistId: String,
    currentTitle: String,
    onDismiss: () -> Unit,
    onRenamed: (String) -> Unit,
    onMessage: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var title by remember(currentTitle) { mutableStateOf(currentTitle) }
    var saving by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        containerColor = Color(0xFF1C1C22),
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text("Rename playlist", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Playlist title") },
                singleLine = true,
                enabled = !saving,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color.White,
                    unfocusedBorderColor = Color.White.copy(alpha = 0.35f),
                    focusedLabelColor = Color.White,
                    unfocusedLabelColor = Color.White.copy(alpha = 0.65f),
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            Button(
                onClick = {
                    val clean = title.trim()
                    if (clean.isEmpty() || saving) return@Button
                    saving = true
                    scope.launch {
                        runCatching { YouTubeMusicApi.renamePlaylist(playlistId, clean) }
                            .onSuccess {
                                saving = false
                                MusicLibrarySync.bump()
                                onRenamed(clean)
                            }
                            .onFailure { t ->
                                saving = false
                                onMessage(t.message ?: "Couldn't rename playlist")
                            }
                    }
                },
                enabled = title.isNotBlank() && !saving,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            ) {
                Text(if (saving) "Saving..." else "Save", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) {
                Text("Cancel", color = Color.White.copy(alpha = 0.78f))
            }
        },
    )
}
