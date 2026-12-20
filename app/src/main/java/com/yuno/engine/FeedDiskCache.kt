package com.yuno.engine

import android.content.Context
import android.util.Log
import com.yuno.FeedChip
import com.yuno.FeedPage
import com.yuno.VideoItem
import com.yuno.music.MusicCollectionType
import com.yuno.music.MusicHomePage
import com.yuno.music.MusicMoodChip
import com.yuno.music.MusicShelf
import com.yuno.music.MusicShelfItem
import com.yuno.music.MusicShelfStyle
import com.yuno.music.MusicTrack
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight cold-start JSON snapshot cache (`cacheDir/feed_snapshot_*.json`) for Home and
 * Music Home so the app shows real cards in < 20ms with zero blank skeleton flash while live
 * feeds refresh silently in the background. Stores public display metadata only (zero cookies/tokens).
 */
object FeedDiskCache {
    private const val TAG = "YunoSnapshot"
    private const val HOME_FILE = "feed_snapshot_home.json"
    private const val MUSIC_FILE = "feed_snapshot_music.json"
    private const val MAX_HOME_ITEMS = 25
    private const val MAX_MUSIC_SHELVES = 6
    private const val MAX_MUSIC_ITEMS_PER_SHELF = 12

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun loadHomeSnapshot(context: Context): FeedPage? {
        val file = File(context.cacheDir, HOME_FILE)
        if (!file.exists() || file.length() > 256_000L) return null
        return runCatching {
            val root = JSONObject(file.readText())
            val vids = root.optJSONArray("videos") ?: return null
            val videos = buildList {
                for (i in 0 until vids.length()) {
                    val o = vids.optJSONObject(i) ?: continue
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                    val title = o.optString("title").takeIf { it.isNotBlank() } ?: continue
                    add(
                        VideoItem(
                            id = id,
                            title = title,
                            channel = o.optString("channel"),
                            channelUrl = o.optString("channelUrl").ifBlank { null },
                            thumbnail = o.optString("thumbnail").ifBlank { null },
                            avatar = o.optString("avatar").ifBlank { null },
                            durationSec = o.optLong("durationSec", 0L),
                            views = o.optLong("views", -1L),
                            uploaded = o.optString("uploaded").ifBlank { null },
                            live = o.optBoolean("live", false),
                        ),
                    )
                }
            }
            if (videos.isEmpty()) return null
            val chipArr = root.optJSONArray("chips")
            val chips = buildList {
                if (chipArr != null) {
                    for (i in 0 until chipArr.length()) {
                        val c = chipArr.optJSONObject(i) ?: continue
                        val t = c.optString("title").takeIf { it.isNotBlank() } ?: continue
                        add(FeedChip(t, c.optString("token").ifBlank { null }))
                    }
                }
            }
            FeedPage(videos = videos, next = null, chips = chips)
        }.onFailure {
            Log.w(TAG, "home snapshot load failed", it)
        }.getOrNull()
    }

    fun saveHomeSnapshot(context: Context, page: FeedPage) {
        if (page.videos.isEmpty()) return
        val appContext = context.applicationContext
        val cappedVideos = page.videos.take(MAX_HOME_ITEMS)
        val cappedChips = page.chips.take(18)
        ioScope.launch {
            runCatching {
                val root = JSONObject().apply {
                    put(
                        "videos",
                        JSONArray().apply {
                            cappedVideos.forEach { v ->
                                put(
                                    JSONObject()
                                        .put("id", v.id)
                                        .put("title", v.title)
                                        .put("channel", v.channel)
                                        .put("channelUrl", v.channelUrl.orEmpty())
                                        .put("thumbnail", v.thumbnail.orEmpty())
                                        .put("avatar", v.avatar.orEmpty())
                                        .put("durationSec", v.durationSec)
                                        .put("views", v.views)
                                        .put("uploaded", v.uploaded.orEmpty())
                                        .put("live", v.live),
                                )
                            }
                        },
                    )
                    put(
                        "chips",
                        JSONArray().apply {
                            cappedChips.forEach { c ->
                                put(JSONObject().put("title", c.title).put("token", c.token.orEmpty()))
                            }
                        },
                    )
                }
                writeAtomic(File(appContext.cacheDir, HOME_FILE), root.toString())
            }
        }
    }

    fun loadMusicSnapshot(context: Context): MusicHomePage? {
        val file = File(context.cacheDir, MUSIC_FILE)
        if (!file.exists() || file.length() > 256_000L) return null
        return runCatching {
            val root = JSONObject(file.readText())
            val chipArr = root.optJSONArray("chips")
            val chips = buildList {
                if (chipArr != null) {
                    for (i in 0 until chipArr.length()) {
                        val c = chipArr.optJSONObject(i) ?: continue
                        val title = c.optString("title").takeIf { it.isNotBlank() } ?: continue
                        val bid = c.optString("browseId").takeIf { it.isNotBlank() } ?: continue
                        add(MusicMoodChip(title, bid, c.optString("params").ifBlank { null }))
                    }
                }
            }
            val shelfArr = root.optJSONArray("shelves") ?: return null
            val shelves = buildList {
                for (i in 0 until shelfArr.length()) {
                    val s = shelfArr.optJSONObject(i) ?: continue
                    val title = s.optString("title").takeIf { it.isNotBlank() } ?: continue
                    val styleName = s.optString("style")
                    val style = MusicShelfStyle.entries.firstOrNull { it.name == styleName }
                        ?: MusicShelfStyle.SQUARE_CAROUSEL
                    val itemsArr = s.optJSONArray("items")
                    val items = buildList {
                        if (itemsArr != null) {
                            for (j in 0 until itemsArr.length()) {
                                val it = itemsArr.optJSONObject(j) ?: continue
                                val id = it.optString("id").takeIf { v -> v.isNotBlank() } ?: continue
                                val itemTitle = it.optString("title").takeIf { v -> v.isNotBlank() } ?: continue
                                val colName = it.optString("collectionType").ifBlank { null }
                                add(
                                    MusicShelfItem(
                                        id = id,
                                        title = itemTitle,
                                        subtitle = it.optString("subtitle"),
                                        thumbnailUrl = it.optString("thumbnailUrl").ifBlank { null },
                                        browseId = it.optString("browseId").ifBlank { null },
                                        params = it.optString("params").ifBlank { null },
                                        videoId = it.optString("videoId").ifBlank { null },
                                        playlistId = it.optString("playlistId").ifBlank { null },
                                        isArtist = it.optBoolean("isArtist", false),
                                        isAlbum = it.optBoolean("isAlbum", false),
                                        isPlaylist = it.optBoolean("isPlaylist", false),
                                        isVideo = it.optBoolean("isVideo", false),
                                        collectionType = colName?.let { n -> MusicCollectionType.entries.firstOrNull { c -> c.name == n } },
                                        artistId = it.optString("artistId").ifBlank { null },
                                        albumName = it.optString("albumName").ifBlank { null },
                                        albumId = it.optString("albumId").ifBlank { null },
                                        colorStripe = if (it.has("colorStripe")) it.optLong("colorStripe") else null,
                                    ),
                                )
                            }
                        }
                    }
                    val tracksArr = s.optJSONArray("tracks")
                    val tracks = buildList {
                        if (tracksArr != null) {
                            for (j in 0 until tracksArr.length()) {
                                val tr = tracksArr.optJSONObject(j) ?: continue
                                val vid = tr.optString("videoId").takeIf { v -> v.isNotBlank() } ?: continue
                                val trTitle = tr.optString("title").takeIf { v -> v.isNotBlank() } ?: continue
                                add(
                                    MusicTrack(
                                        videoId = vid,
                                        title = trTitle,
                                        artist = tr.optString("artist"),
                                        artistId = tr.optString("artistId").ifBlank { null },
                                        album = tr.optString("album").ifBlank { null },
                                        albumId = tr.optString("albumId").ifBlank { null },
                                        durationText = tr.optString("durationText").ifBlank { null },
                                        durationSec = tr.optLong("durationSec", 0L),
                                        thumbnailUrl = tr.optString("thumbnailUrl").ifBlank { null },
                                        isVideo = tr.optBoolean("isVideo", false),
                                    ),
                                )
                            }
                        }
                    }
                    if (items.isNotEmpty() || tracks.isNotEmpty()) {
                        add(
                            MusicShelf(
                                title = title,
                                subtitle = s.optString("subtitle"),
                                tracks = tracks,
                                items = items,
                                isQuickPicks = style == MusicShelfStyle.QUICK_PICKS_LIST,
                                browseId = s.optString("browseId").ifBlank { null },
                                params = s.optString("params").ifBlank { null },
                                style = style,
                                headerThumbUrl = s.optString("headerThumbUrl").ifBlank { null },
                                headerArtistBrowseId = s.optString("headerArtistBrowseId").ifBlank { null },
                                actionLabel = s.optString("actionLabel").ifBlank { null },
                            ),
                        )
                    }
                }
            }
            if (shelves.isEmpty()) null else MusicHomePage(chips = chips, shelves = shelves, continuation = null)
        }.onFailure {
            Log.w(TAG, "music snapshot load failed", it)
        }.getOrNull()
    }

    fun saveMusicSnapshot(context: Context, page: MusicHomePage) {
        if (page.shelves.isEmpty()) return
        val appContext = context.applicationContext
        val cappedShelves = page.shelves.take(MAX_MUSIC_SHELVES)
        val cappedChips = page.chips.take(16)
        ioScope.launch {
            runCatching {
                val root = JSONObject().apply {
                    put(
                        "chips",
                        JSONArray().apply {
                            cappedChips.forEach { c ->
                                put(
                                    JSONObject()
                                        .put("title", c.title)
                                        .put("browseId", c.browseId)
                                        .put("params", c.params.orEmpty()),
                                )
                            }
                        },
                    )
                    put(
                        "shelves",
                        JSONArray().apply {
                            cappedShelves.forEach { shelf ->
                                put(
                                    JSONObject()
                                        .put("title", shelf.title)
                                        .put("subtitle", shelf.subtitle)
                                        .put("style", shelf.style.name)
                                        .put("browseId", shelf.browseId.orEmpty())
                                        .put("params", shelf.params.orEmpty())
                                        .put("headerThumbUrl", shelf.headerThumbUrl.orEmpty())
                                        .put("headerArtistBrowseId", shelf.headerArtistBrowseId.orEmpty())
                                        .put("actionLabel", shelf.actionLabel.orEmpty())
                                        .put(
                                            "items",
                                            JSONArray().apply {
                                                shelf.items.take(MAX_MUSIC_ITEMS_PER_SHELF).forEach { it ->
                                                    put(
                                                        JSONObject()
                                                            .put("id", it.id)
                                                            .put("title", it.title)
                                                            .put("subtitle", it.subtitle)
                                                            .put("thumbnailUrl", it.thumbnailUrl.orEmpty())
                                                            .put("browseId", it.browseId.orEmpty())
                                                            .put("params", it.params.orEmpty())
                                                            .put("videoId", it.videoId.orEmpty())
                                                            .put("playlistId", it.playlistId.orEmpty())
                                                            .put("isArtist", it.isArtist)
                                                            .put("isAlbum", it.isAlbum)
                                                            .put("isPlaylist", it.isPlaylist)
                                                            .put("isVideo", it.isVideo)
                                                            .put("collectionType", it.collectionType?.name.orEmpty())
                                                            .put("artistId", it.artistId.orEmpty())
                                                            .put("albumName", it.albumName.orEmpty())
                                                            .put("albumId", it.albumId.orEmpty())
                                                            .apply {
                                                                it.colorStripe?.let { cs -> put("colorStripe", cs) }
                                                            },
                                                    )
                                                }
                                            },
                                        )
                                        .put(
                                            "tracks",
                                            JSONArray().apply {
                                                shelf.tracks.take(MAX_MUSIC_ITEMS_PER_SHELF).forEach { tr ->
                                                    put(
                                                        JSONObject()
                                                            .put("videoId", tr.videoId)
                                                            .put("title", tr.title)
                                                            .put("artist", tr.artist)
                                                            .put("artistId", tr.artistId.orEmpty())
                                                            .put("album", tr.album.orEmpty())
                                                            .put("albumId", tr.albumId.orEmpty())
                                                            .put("durationText", tr.durationText.orEmpty())
                                                            .put("durationSec", tr.durationSec)
                                                            .put("thumbnailUrl", tr.thumbnailUrl.orEmpty())
                                                            .put("isVideo", tr.isVideo),
                                                    )
                                                }
                                            },
                                        ),
                                )
                            }
                        },
                    )
                }
                writeAtomic(File(appContext.cacheDir, MUSIC_FILE), root.toString())
            }
        }
    }

    fun clearSnapshots(context: Context) {
        File(context.cacheDir, HOME_FILE).delete()
        File(context.cacheDir, MUSIC_FILE).delete()
    }

    private fun writeAtomic(target: File, text: String) {
        val tmp = File(target.path + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(target)
    }
}
