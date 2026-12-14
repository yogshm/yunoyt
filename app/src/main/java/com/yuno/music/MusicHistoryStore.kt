package com.yuno.music

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.yuno.VideoItem
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Lightweight SharedPreferences JSON store for Music Mode:
 * - Recently Played tracks (capped at 50 entries, newest first)
 * - Local Liked Songs fallback (when signed out)
 * - In-app Music navigation bridge (Collection / Artist deep jumps from inside Now Playing sheet)
 */
object MusicHistoryStore {
    private const val PREFS = "music_history"
    private const val KEY_RECENT = "recent_tracks"
    private const val KEY_LIKED = "liked_tracks"
    private const val MAX_RECENT = 50

    private var prefs: SharedPreferences? = null

    var recentTracks by mutableStateOf<List<MusicTrack>>(emptyList())
        private set

    var localLikedTracks by mutableStateOf<List<MusicTrack>>(emptyList())
        private set

    fun init(context: Context) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        prefs = sp
        recentTracks = decodeList(sp.getString(KEY_RECENT, null))
        localLikedTracks = decodeList(sp.getString(KEY_LIKED, null))
    }

    fun recordPlayed(item: VideoItem) {
        if (item.id.isBlank()) return
        val track = MusicTrack(
            videoId = item.id,
            title = item.title.ifBlank { item.id },
            artist = item.channel.ifBlank { "YouTube Music" },
            channelUrl = item.channelUrl,
            thumbnailUrl = item.thumbnail,
            durationSec = item.durationSec,
        )
        recordPlayed(track)
    }

    fun recordPlayed(track: MusicTrack) {
        if (track.videoId.isBlank()) return
        val next = (listOf(track) + recentTracks.filterNot { it.videoId == track.videoId }).take(MAX_RECENT)
        recentTracks = next
        prefs?.edit()?.putString(KEY_RECENT, encodeList(next))?.apply()
    }

    fun updateMetadata(item: VideoItem) {
        if (item.id.isBlank() || item.title.isBlank()) return
        var changed = false
        val updatedRecent = recentTracks.map { t ->
            if (t.videoId == item.id && (t.title != item.title || t.thumbnailUrl == null)) {
                changed = true
                t.copy(
                    title = item.title,
                    artist = item.channel.ifBlank { t.artist },
                    thumbnailUrl = item.thumbnail ?: t.thumbnailUrl,
                    durationSec = item.durationSec.takeIf { it > 0L } ?: t.durationSec,
                )
            } else t
        }
        if (changed) {
            recentTracks = updatedRecent
            prefs?.edit()?.putString(KEY_RECENT, encodeList(updatedRecent))?.apply()
        }
    }

    fun isLocalLiked(videoId: String): Boolean = localLikedTracks.any { it.videoId == videoId }

    fun setLocalLiked(track: MusicTrack, liked: Boolean) {
        val next = if (liked) {
            listOf(track) + localLikedTracks.filterNot { it.videoId == track.videoId }
        } else {
            localLikedTracks.filterNot { it.videoId == track.videoId }
        }
        localLikedTracks = next
        prefs?.edit()?.putString(KEY_LIKED, encodeList(next))?.apply()
    }

    private fun MusicTrack(
        videoId: String,
        title: String,
        artist: String,
        channelUrl: String?,
        thumbnailUrl: String?,
        durationSec: Long,
    ) = MusicTrack(
        videoId = videoId,
        title = title,
        artist = artist,
        artistId = channelUrl?.substringAfter("/channel/", "")?.takeIf { it.startsWith("UC") },
        thumbnailUrl = thumbnailUrl,
        durationSec = durationSec,
    )

    private fun encodeList(list: List<MusicTrack>): String {
        val arr = JSONArray()
        list.forEach { t ->
            arr.put(
                JSONObject()
                    .put("id", t.videoId)
                    .put("title", t.title)
                    .put("artist", t.artist)
                    .put("artistId", t.artistId ?: "")
                    .put("album", t.album ?: "")
                    .put("albumId", t.albumId ?: "")
                    .put("dur", t.durationSec)
                    .put("durText", t.durationText ?: "")
                    .put("thumb", t.thumbnailUrl ?: ""),
            )
        }
        return arr.toString()
    }

    private fun decodeList(raw: String?): List<MusicTrack> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").takeIf { it.isNotBlank() } ?: continue
                    add(
                        MusicTrack(
                            videoId = id,
                            title = o.optString("title").ifBlank { id },
                            artist = o.optString("artist").ifBlank { "YouTube Music" },
                            artistId = o.optString("artistId").ifBlank { null },
                            album = o.optString("album").ifBlank { null },
                            albumId = o.optString("albumId").ifBlank { null },
                            durationText = o.optString("durText").ifBlank { null },
                            durationSec = o.optLong("dur", 0L),
                            thumbnailUrl = o.optString("thumb").ifBlank { null },
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}

/**
 * Coordinates opening Music Collections / Artists directly from inside [MusicPlayerScreen]
 * (`RELATED` tab) without coupling `PlayerSheet` dialog dependencies.
 */
object MusicNavBridge {
    var pendingCollection by mutableStateOf<MusicCollectionItem?>(null)
    var pendingArtist by mutableStateOf<MusicArtistItem?>(null)
}

/**
 * Per-track loudness normalization cache (`loudnessDb -> linear gain 0.45f..1.0f`)
 * for Music Mode (`MUSIC_AUDIO_ONLY`).
 */
object MusicLoudnessCache {
    private val dbByVideoId = ConcurrentHashMap<String, Float>()

    fun cachedDb(videoId: String): Float? = dbByVideoId[videoId]

    fun putDb(videoId: String, loudnessDb: Float) {
        if (videoId.isBlank() || loudnessDb.isNaN()) return
        dbByVideoId[videoId] = loudnessDb
    }

    fun gainFor(videoId: String?, enabled: Boolean): Float {
        if (!enabled || videoId.isNullOrBlank()) return 1f
        val db = dbByVideoId[videoId] ?: return 1f
        if (db <= 0f) return 1f
        return Math.pow(10.0, (-db / 20.0)).toFloat().coerceIn(0.45f, 1.0f)
    }
}
