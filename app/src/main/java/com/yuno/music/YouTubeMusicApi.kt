package com.yuno.music

import android.util.Log
import androidx.compose.runtime.Immutable
import com.yuno.Account
import com.yuno.QueueItem
import com.yuno.VideoItem
import com.yuno.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@Immutable
data class MusicTrack(
    val videoId: String,
    val title: String,
    val artist: String,
    val artistId: String? = null,
    val album: String? = null,
    val albumId: String? = null,
    val durationText: String? = null,
    val durationSec: Long = 0L,
    val thumbnailUrl: String? = null,
    val isVideo: Boolean = false,
    val isExplicit: Boolean = false,
    val setVideoId: String? = null,
) {
    fun toQueueItem(): QueueItem = QueueItem(
        videoId = videoId,
        title = title,
        channelName = artist,
        thumbnailUrl = thumbnailUrl,
        durationText = durationText ?: durationSec.takeIf { it > 0 }?.let { formatDuration(it * 1000L) },
        durationSec = durationSec,
        channelUrl = artistId?.let { "https://music.youtube.com/channel/$it" },
        live = false,
        albumId = albumId,
        albumName = album,
        artistId = artistId,
    )

    fun toVideoItem(): VideoItem = VideoItem(
        id = videoId,
        title = title,
        channel = artist,
        channelUrl = artistId?.let { "https://music.youtube.com/channel/$it" },
        thumbnail = thumbnailUrl,
        avatar = null,
        durationSec = durationSec,
        views = -1L,
        uploaded = album,
        live = false,
    )
}

enum class MusicCollectionType(val label: String) {
    MIX("Mix"),
    PLAYLIST("Playlist"),
    ALBUM("Album"),
    PODCAST("Podcast"),
    STATION("Radio"),
}

@Immutable
data class MusicCollectionItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val browseId: String? = null,
    val playlistId: String? = null,
    val params: String? = null,
    val videoId: String? = null,
    val type: MusicCollectionType = MusicCollectionType.PLAYLIST,
)

@Immutable
data class MusicArtistItem(
    val browseId: String,
    val name: String,
    val subtitle: String = "",
    val thumbnailUrl: String? = null,
)

enum class MusicShelfStyle {
    SPEED_DIAL,
    QUICK_PICKS_LIST,
    SQUARE_CAROUSEL,
    ARTIST_CIRCLES,
    VIDEO_CAROUSEL,
    MOODS_AND_GENRES_GRID,
}

@Immutable
data class MusicShelfItem(
    val id: String,
    val title: String,
    val subtitle: String,
    val thumbnailUrl: String?,
    val browseId: String? = null,
    val params: String? = null,
    val videoId: String? = null,
    val playlistId: String? = null,
    val isArtist: Boolean = false,
    val isAlbum: Boolean = false,
    val isPlaylist: Boolean = false,
    val isVideo: Boolean = false,
    val collectionType: MusicCollectionType? = null,
    val artistId: String? = null,
    val albumName: String? = null,
    val albumId: String? = null,
    val colorStripe: Long? = null,
) {
    fun toTrack(): MusicTrack? {
        val vid = videoId ?: return null
        return MusicTrack(
            videoId = vid,
            title = title,
            artist = subtitle.substringBefore(" • ").ifBlank { subtitle },
            artistId = artistId,
            album = albumName,
            albumId = albumId,
            thumbnailUrl = thumbnailUrl,
            isVideo = isVideo,
        )
    }

    fun toCollectionItem(): MusicCollectionItem? {
        if (isArtist) return null
        if (browseId == null && playlistId == null) return null
        val type = collectionType ?: when {
            isAlbum -> MusicCollectionType.ALBUM
            playlistId?.startsWith("RD") == true || browseId?.startsWith("VLRD") == true -> MusicCollectionType.MIX
            browseId?.startsWith("MPSP") == true -> MusicCollectionType.PODCAST
            playlistId != null -> MusicCollectionType.STATION
            else -> MusicCollectionType.PLAYLIST
        }
        return MusicCollectionItem(
            id = id,
            title = title,
            subtitle = subtitle,
            thumbnailUrl = thumbnailUrl,
            browseId = browseId,
            playlistId = playlistId,
            params = params,
            videoId = videoId,
            type = type,
        )
    }

    fun toArtistItem(): MusicArtistItem? {
        val bid = browseId?.takeIf { isArtist || it.startsWith("UC") } ?: return null
        return MusicArtistItem(browseId = bid, name = title, subtitle = subtitle, thumbnailUrl = thumbnailUrl)
    }
}

@Immutable
data class MusicShelf(
    val title: String,
    val subtitle: String = "",
    val tracks: List<MusicTrack> = emptyList(),
    val items: List<MusicShelfItem> = emptyList(),
    val isQuickPicks: Boolean = false,
    val browseId: String? = null,
    val params: String? = null,
    val style: MusicShelfStyle = if (isQuickPicks) MusicShelfStyle.QUICK_PICKS_LIST else MusicShelfStyle.SQUARE_CAROUSEL,
    val headerThumbUrl: String? = null,
    val headerArtistBrowseId: String? = null,
    val actionLabel: String? = null,
    val actionWatchPlaylistId: String? = null,
    val actionWatchVideoId: String? = null,
)

@Immutable
data class MusicMoodChip(
    val title: String,
    val browseId: String,
    val params: String? = null,
    val selected: Boolean = false,
)

@Immutable
data class MusicHomePage(
    val chips: List<MusicMoodChip>,
    val shelves: List<MusicShelf>,
    val continuation: String? = null,
) {
    val moodChips: List<MusicMoodChip> get() = chips
    val continuationToken: String? get() = continuation
}

@Immutable
data class TextRun(
    val text: String,
    val bold: Boolean = false,
)

@Immutable
data class MusicQuerySuggestion(
    val query: String,
    val runs: List<TextRun>,
    val isHistory: Boolean,
    val removeFeedbackToken: String? = null,
)

typealias MusicSearchItem = MusicShelfItem

@Immutable
data class MusicSearchSuggestionsResult(
    val queries: List<MusicQuerySuggestion>,
    val entities: List<MusicSearchItem>,
)

@Immutable
data class MusicSearchResult(
    val tracks: List<MusicTrack>,
    val items: List<MusicShelfItem>,
    val continuation: String? = null,
)

@Immutable
data class MusicCollectionPage(
    val title: String,
    val subtitle: String,
    val description: String,
    val thumbnailUrl: String?,
    val type: MusicCollectionType,
    val tracks: List<MusicTrack>,
    val relatedShelves: List<MusicShelf> = emptyList(),
    val radioPlaylistId: String? = null,
    val radioVideoId: String? = null,
    val continuation: String? = null,
    val playlistId: String? = null,
    val isOwnedByUser: Boolean = false,
    val isSavedInLibrary: Boolean = false,
    val saveFeedbackToken: String? = null,
    val unsaveFeedbackToken: String? = null,
)

@Immutable
data class MusicArtistPage(
    val browseId: String,
    val name: String,
    val subscriberText: String,
    val description: String,
    val thumbnailUrl: String?,
    val topSongs: List<MusicTrack>,
    val shelves: List<MusicShelf>,
    val radioPlaylistId: String? = null,
    val radioVideoId: String? = null,
    val shufflePlaylistId: String? = null,
    val shuffleVideoId: String? = null,
)

@Immutable
data class MusicDetailPage(
    val title: String,
    val subtitle: String,
    val description: String,
    val thumbnailUrl: String?,
    val tracks: List<MusicTrack>,
    val shelves: List<MusicShelf>,
    val radioPlaylistId: String? = null,
    val radioVideoId: String? = null,
    val continuation: String? = null,
    val playlistId: String? = null,
    val isOwnedByUser: Boolean = false,
    val isSavedInLibrary: Boolean = false,
    val saveFeedbackToken: String? = null,
    val unsaveFeedbackToken: String? = null,
)

@Immutable
data class MusicAboutArtist(
    val name: String,
    val bio: String,
    val browseId: String? = null,
    val thumbnailUrl: String? = null,
)

@Immutable
data class MusicRelatedData(
    val songs: List<MusicTrack>,
    val collections: List<MusicShelfItem>,
    val aboutArtist: MusicAboutArtist? = null,
)

@Immutable
data class MusicLibraryData(
    val likedSongs: List<MusicTrack>,
    val collections: List<MusicCollectionItem>,
)

@Immutable
data class UserPlaylistSummary(
    val playlistId: String,
    val title: String,
    val subtitle: String = "",
    val thumbnailUrl: String? = null,
    val privacyStatus: String = "PRIVATE",
)

@Immutable
data class ResolvedSongMeta(
    val videoId: String,
    val albumId: String? = null,
    val albumName: String? = null,
    val artistId: String? = null,
    val artistName: String? = null,
)

enum class MusicSearchScope(val label: String) {
    YOUTUBE_MUSIC("YouTube Music"),
    YOUR_LIBRARY("Your Library"),
}

@Immutable
data class MusicTimedLyricLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

enum class MusicSearchFilter(val label: String, val params: String?) {
    ALL("All", null),
    SONGS("Songs", "EgWKAQIIAWoMEAMQBBAJEAoQBRAV"),
    VIDEOS("Videos", "EgWKAQIQAWoMEAMQBBAJEAoQBRAV"),
    ALBUMS("Albums", "EgWKAQIYAWoMEAMQBBAJEAoQBRAV"),
    ARTISTS("Artists", "EgWKAQIgAWoMEAMQBBAJEAoQBRAV"),
    PLAYLISTS("Playlists", "EgWKAQIoAWoMEAMQBBAJEAoQBRAV"),
}

/**
 * Isolated YouTube Music (`WEB_REMIX` + `ANDROID_MUSIC`) InnerTube client.
 * Never alters `Net.kt`, `YouTube.kt`, or `PlayerFallback.kt`.
 */
object YouTubeMusicApi {
    private const val TAG = "YunoMusicApi"
    private const val MUSIC_ORIGIN = "https://music.youtube.com"
    private const val MUSIC_BASE = "https://music.youtube.com/youtubei/v1"
    private const val WEB_REMIX_CLIENT_ID = "67"
    private const val DEFAULT_WEB_REMIX_VERSION = "1.20260901.01.00"
    private const val ANDROID_MUSIC_CLIENT_ID = "21"
    private const val ANDROID_MUSIC_VERSION = "7.21.50"
    private const val WEB_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val ANDROID_MUSIC_UA =
        "com.google.android.apps.youtube.music/7.21.50 (Linux; U; Android 14; en_US) gzip"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .dns(com.yuno.engine.FastDns)
        .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedWebRemixVersion: String = DEFAULT_WEB_REMIX_VERSION

    private val songMetaCache = ConcurrentHashMap<String, ResolvedSongMeta>()

    private fun cacheSongMeta(
        videoId: String,
        albumId: String?,
        albumName: String?,
        artistId: String?,
        artistName: String?,
    ) {
        if (videoId.isBlank()) return
        if (albumId.isNullOrBlank() && artistId.isNullOrBlank()) return
        songMetaCache.compute(videoId) { _, prev ->
            ResolvedSongMeta(
                videoId = videoId,
                albumId = albumId?.takeIf { it.isNotBlank() } ?: prev?.albumId,
                albumName = albumName?.takeIf { it.isNotBlank() } ?: prev?.albumName,
                artistId = artistId?.takeIf { it.isNotBlank() } ?: prev?.artistId,
                artistName = artistName?.takeIf { it.isNotBlank() } ?: prev?.artistName,
            )
        }
    }

    /**
     * On-demand resolver for tracks whose home/mix cards omit `albumId` (`MPREb_...`) or `artistId` (`UC...`).
     * Calls YouTube Music `WEB_REMIX` `/next` (`enablePersistentPlaylistPanel = true`) using our isolated
     * OkHttp client and caches the result per `videoId`.
     */
    suspend fun resolveSongAlbumAndArtist(videoId: String): ResolvedSongMeta? = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (cleanId.isEmpty()) return@withContext null
        val cached = songMetaCache[cleanId]
        if (cached != null && !cached.albumId.isNullOrBlank() && !cached.artistId.isNullOrBlank()) {
            return@withContext cached
        }

        val nextResp = runCatching {
            postMusic(
                endpoint = "next",
                body = JSONObject().apply {
                    put("videoId", cleanId)
                    put("enablePersistentPlaylistPanel", true)
                    put("isAudioOnly", true)
                },
            )
        }.getOrNull() ?: return@withContext cached

        val panels = mutableListOf<JSONObject>()
        collectObjectsByKey(nextResp, "playlistPanelVideoRenderer", panels)
        val matchedPanel = panels.firstOrNull { it.optString("videoId") == cleanId }
            ?: panels.firstOrNull()

        var albumId: String? = cached?.albumId
        var albumName: String? = cached?.albumName
        var artistId: String? = cached?.artistId
        var artistName: String? = cached?.artistName

        if (matchedPanel != null) {
            val (byArtId, byArtName, byAlbId, byAlbName) = extractIdsFromRuns(
                matchedPanel.optJSONObject("longBylineText")?.optJSONArray("runs"),
                matchedPanel.optJSONObject("shortBylineText")?.optJSONArray("runs"),
            )
            if (artistId == null) artistId = byArtId
            if (artistName == null) artistName = byArtName
            if (albumId == null) albumId = byAlbId
            if (albumName == null) albumName = byAlbName

            val (mAlbId, mAlbName, mArtId) = extractAlbumAndArtistFromMenu(matchedPanel.optJSONObject("menu"))
            if (albumId == null) albumId = mAlbId
            if (albumName == null) albumName = mAlbName
            if (artistId == null) artistId = mArtId
        }

        if (albumId == null || artistId == null) {
            val (rootAlbId, rootAlbName, rootArtId) = extractAlbumAndArtistFromMenu(nextResp)
            if (albumId == null) albumId = rootAlbId
            if (albumName == null) albumName = rootAlbName
            if (artistId == null) artistId = rootArtId
        }

        val resolved = ResolvedSongMeta(
            videoId = cleanId,
            albumId = albumId,
            albumName = albumName,
            artistId = artistId,
            artistName = artistName,
        )
        songMetaCache[cleanId] = resolved
        resolved
    }

    @Volatile
    private var cachedVersionAtMs: Long = 0L

    @Volatile
    private var guestVisitorData: String? = null

    private val VERSION_REGEX = Regex("""\"INNERTUBE_CLIENT_VERSION\"\s*:\s*\"([^\"]+)\"""")
    private val VISITOR_REGEX = Regex("""\"VISITOR_DATA\"\s*:\s*\"([^\"]+)\"""")
    private val GOOGLE_ART_PARAMS = Regex("""=(?:w\d+-h\d+|s\d+)[^&]*""")
    private val YTIMG_FILE_REGEX = Regex("""(hqdefault|mqdefault|default|sddefault|maxresdefault)(\.\w+)""")
    private val DURATION_REGEX = Regex("""^\d+(?::\d{2}){1,2}$""")

    /**
     * Strictly upgrades YouTube Music & YouTube video cover art URLs to razor-sharp [targetSize]×[targetSize]
     * (`=w1200-h1200-l90-rj` for googleusercontent/ggpht, and `maxresdefault.jpg` -> `sddefault.jpg` ->
     * `hqdefault.jpg` fallback chain for `i.ytimg.com`).
     */
    fun upgradeArtworkUrl(
        url: String?,
        targetSize: Int = 1200,
        ytimgFallbackStep: Int = 0,
    ): String {
        if (url.isNullOrBlank()) return ""
        val clean = url.trim()
        if (clean.contains("googleusercontent.com", ignoreCase = true) ||
            clean.contains("ggpht.com", ignoreCase = true)
        ) {
            val replacement = "=w$targetSize-h$targetSize-l90-rj"
            return if (GOOGLE_ART_PARAMS.containsMatchIn(clean)) {
                clean.replace(GOOGLE_ART_PARAMS, replacement)
            } else {
                "$clean$replacement"
            }
        }
        if (clean.contains("i.ytimg.com/vi/", ignoreCase = true) &&
            YTIMG_FILE_REGEX.containsMatchIn(clean)
        ) {
            val fileName = when (ytimgFallbackStep) {
                0 -> "maxresdefault.jpg"
                1 -> "sddefault.jpg"
                else -> "hqdefault.jpg"
            }
            return clean.replace(YTIMG_FILE_REGEX, fileName)
        }
        return clean
    }

    /** Upgrades artwork URLs cleanly to crisp square covers (defaults to 1200×1200). */
    fun squareArtworkUrl(url: String?, sizePx: Int = 1200): String? =
        upgradeArtworkUrl(url, targetSize = sizePx).takeIf { it.isNotBlank() }

    private fun refreshShellConfigIfNeeded() {
        val now = System.currentTimeMillis()
        if (now - cachedVersionAtMs < 6 * 3_600_000L && !guestVisitorData.isNullOrBlank()) return
        runCatching {
            val req = Request.Builder()
                .url(MUSIC_ORIGIN)
                .header("User-Agent", WEB_UA)
                .header("Accept-Language", acceptLanguageHeader())
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use
                val html = resp.body?.string().orEmpty()
                VERSION_REGEX.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let {
                    cachedWebRemixVersion = it
                }
                VISITOR_REGEX.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }?.let {
                    if (guestVisitorData.isNullOrBlank()) guestVisitorData = it
                }
                cachedVersionAtMs = now
            }
        }
    }

    private fun currentLang(): String = Locale.getDefault().language.ifBlank { "en" }
    private fun currentRegion(): String = Locale.getDefault().country.ifBlank { "IN" }
    private fun acceptLanguageHeader(): String {
        val tag = Locale.getDefault().toLanguageTag().ifBlank { "en-IN" }
        return "$tag,en;q=0.9"
    }

    private fun postMusic(
        endpoint: String,
        body: JSONObject,
        anonymous: Boolean = false,
        query: Map<String, String> = emptyMap(),
    ): JSONObject {
        refreshShellConfigIfNeeded()
        val version = cachedWebRemixVersion
        val visitor = Account.visitorData()?.takeIf { !anonymous && Account.signedIn } ?: guestVisitorData
        val tz = TimeZone.getDefault()
        val ctx = JSONObject().put(
            "client",
            JSONObject().apply {
                put("clientName", "WEB_REMIX")
                put("clientVersion", version)
                put("hl", currentLang())
                put("gl", currentRegion())
                put("timeZone", tz.id)
                put("utcOffsetMinutes", tz.getOffset(System.currentTimeMillis()) / 60_000)
                if (!visitor.isNullOrBlank()) put("visitorData", visitor)
            },
        )
        val payload = JSONObject(body.toString()).put("context", ctx)
        val qs = buildString {
            append("?prettyPrint=false")
            query.forEach { (k, v) ->
                append('&').append(k).append('=').append(android.net.Uri.encode(v))
            }
        }
        val builder = Request.Builder()
            .url("$MUSIC_BASE/$endpoint$qs")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", WEB_UA)
            .header("Origin", MUSIC_ORIGIN)
            .header("Referer", "$MUSIC_ORIGIN/")
            .header("X-Origin", MUSIC_ORIGIN)
            .header("X-YouTube-Client-Name", WEB_REMIX_CLIENT_ID)
            .header("X-YouTube-Client-Version", version)
            .header("Accept-Language", acceptLanguageHeader())

        if (!visitor.isNullOrBlank()) {
            builder.header("X-Goog-Visitor-Id", visitor)
        }
        if (!anonymous && Account.signedIn) {
            val cookie = Account.cookieHeader()
            val auth = Account.authorization(MUSIC_ORIGIN)
            if (cookie.isNotBlank() && auth != null) {
                builder.header("Cookie", cookie)
                builder.header("Authorization", auth)
                builder.header("X-Goog-AuthUser", "0")
                Account.pageId()?.let { builder.header("X-Goog-PageId", it) }
            }
        }

        client.newCall(builder.build()).execute().use { resp ->
            if (!anonymous && Account.signedIn) {
                Account.absorbSetCookies(resp.headers("Set-Cookie"))
            }
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("YT Music $endpoint HTTP ${resp.code}")
            }
            val parsed = JSONObject(raw)
            parsed.optJSONObject("responseContext")?.optString("visitorData")?.takeIf { it.isNotBlank() }?.let { v ->
                if (!anonymous && Account.signedIn) Account.updateVisitorData(v)
                else if (guestVisitorData.isNullOrBlank()) guestVisitorData = v
            }
            return parsed
        }
    }

    private fun postAndroidMusic(endpoint: String, body: JSONObject): JSONObject {
        val visitor = guestVisitorData
        val ctx = JSONObject().put(
            "client",
            JSONObject().apply {
                put("clientName", "ANDROID_MUSIC")
                put("clientVersion", ANDROID_MUSIC_VERSION)
                put("androidSdkVersion", 34)
                put("hl", currentLang())
                put("gl", currentRegion())
                if (!visitor.isNullOrBlank()) put("visitorData", visitor)
            },
        )
        val payload = JSONObject(body.toString()).put("context", ctx)
        val builder = Request.Builder()
            .url("$MUSIC_BASE/$endpoint?prettyPrint=false")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", ANDROID_MUSIC_UA)
            .header("X-YouTube-Client-Name", ANDROID_MUSIC_CLIENT_ID)
            .header("X-YouTube-Client-Version", ANDROID_MUSIC_VERSION)
            .header("Accept-Language", acceptLanguageHeader())
        if (!visitor.isNullOrBlank()) builder.header("X-Goog-Visitor-Id", visitor)

        client.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw IOException("YT Android Music $endpoint HTTP ${resp.code}")
            return JSONObject(raw)
        }
    }

    suspend fun fetchHome(
        browseId: String = "FEmusic_home",
        params: String? = null,
        continuation: String? = null,
    ): MusicHomePage = withContext(Dispatchers.IO) {
        val resp = if (!continuation.isNullOrBlank()) {
            postMusic(
                endpoint = "browse",
                body = JSONObject().put("continuation", continuation),
                query = mapOf("ctoken" to continuation, "continuation" to continuation, "type" to "next"),
            )
        } else {
            postMusic(
                endpoint = "browse",
                body = JSONObject().apply {
                    put("browseId", browseId)
                    if (!params.isNullOrBlank()) put("params", params)
                },
            )
        }
        parseHomeResponse(resp)
    }

    suspend fun fetchMusicHome(
        browseId: String = "FEmusic_home",
        params: String? = null,
    ): MusicHomePage = fetchHome(browseId = browseId, params = params, continuation = null)

    suspend fun fetchMusicHomeContinuation(continuationToken: String): MusicHomePage =
        fetchHome(continuation = continuationToken)

    suspend fun fetchMusicExplore(): MusicHomePage =
        fetchHome(browseId = "FEmusic_explore")

    suspend fun searchMusic(query: String, filter: MusicSearchFilter = MusicSearchFilter.ALL): MusicSearchResult =
        withContext(Dispatchers.IO) {
            val resp = postMusic(
                endpoint = "search",
                body = JSONObject().apply {
                    put("query", query)
                    filter.params?.let { put("params", it) }
                },
                anonymous = !Account.signedIn,
            )
            parseSearchResponse(resp)
        }

    suspend fun fetchMusicSearchSuggestions(input: String): MusicSearchSuggestionsResult =
        withContext(Dispatchers.IO) {
            val resp = postMusic(
                endpoint = "music/get_search_suggestions",
                body = JSONObject().put("input", input),
                anonymous = !Account.signedIn,
            )
            parseSearchSuggestionsResponse(resp)
        }

    suspend fun removeMusicSearchHistorySuggestion(feedbackToken: String): Boolean =
        withContext(Dispatchers.IO) {
            if (!Account.signedIn || feedbackToken.isBlank()) return@withContext false
            runCatching {
                postMusic(
                    endpoint = "feedback",
                    body = JSONObject().put("feedbackTokens", JSONArray().put(feedbackToken)),
                    anonymous = false,
                )
                true
            }.getOrDefault(false)
        }

    suspend fun browseDetail(browseId: String, params: String? = null): MusicDetailPage =
        withContext(Dispatchers.IO) {
            val resp = postMusic(
                endpoint = "browse",
                body = JSONObject().apply {
                    put("browseId", browseId)
                    if (!params.isNullOrBlank()) put("params", params)
                },
            )
            parseDetailResponse(resp)
        }

    /**
     * Unified fetcher for Albums (`MPREb_` / `OLAK5uy_`), Playlists (`VL...` / `PL...` / `LM`),
     * Podcasts (`MPSP...`), and Mixes / Stations (`RD...` / `RDTMAK...` / `RDCLAK...`).
     * Automatically falls back to `WEB_REMIX` `/next` with `enablePersistentPlaylistPanel = true`
     * when a Mix has no static `/browse` shelf.
     */
    suspend fun fetchCollection(
        browseId: String? = null,
        playlistId: String? = null,
        params: String? = null,
        videoId: String? = null,
        titleHint: String = "",
        subtitleHint: String = "",
        thumbHint: String? = null,
        typeHint: MusicCollectionType? = null,
    ): MusicCollectionPage = withContext(Dispatchers.IO) {
        val rawPlaylist = playlistId?.removePrefix("VL")?.takeIf { it.isNotBlank() }
            ?: browseId?.removePrefix("VL")?.takeIf { browseId.startsWith("VL") || browseId.startsWith("RD") }
        val isGeneratedMix = (rawPlaylist?.startsWith("RD") == true) ||
            (browseId?.startsWith("VLRD") == true) ||
            (browseId?.startsWith("RD") == true) ||
            (typeHint == MusicCollectionType.MIX) ||
            (typeHint == MusicCollectionType.STATION)

        val browseTarget = when {
            !browseId.isNullOrBlank() && !browseId.startsWith("RD") -> browseId
            !rawPlaylist.isNullOrBlank() && !rawPlaylist.startsWith("RD") -> "VL$rawPlaylist"
            else -> null
        }

        var page: MusicDetailPage? = null
        var continuationToken: String? = null

        if (browseTarget != null && !isGeneratedMix) {
            runCatching {
                val resp = postMusic(
                    endpoint = "browse",
                    body = JSONObject().apply {
                        put("browseId", browseTarget)
                        if (!params.isNullOrBlank()) put("params", params)
                    },
                )
                page = parseDetailResponse(resp)
                continuationToken = extractCollectionContinuation(resp)
                // Mirror BitChord's albumPageOf(): albums can expose short previews while pointing to OLAK5uy_ backing list.
                if (browseTarget.startsWith("MPREb")) {
                    val backingPid = page?.radioPlaylistId?.takeIf { !it.startsWith("RD") }
                    if (!backingPid.isNullOrBlank()) {
                        val backingResp = runCatching {
                            postMusic("browse", JSONObject().put("browseId", "VL${backingPid.removePrefix("VL")}"))
                        }.getOrNull()
                        val backingPage = backingResp?.let(::parseDetailResponse)
                        val backingCont = backingResp?.let(::extractCollectionContinuation)
                        if (backingPage != null && (backingPage.tracks.size > (page?.tracks?.size ?: 0) || backingCont != null)) {
                            page = page?.copy(
                                tracks = backingPage.tracks.ifEmpty { page?.tracks.orEmpty() },
                                radioPlaylistId = page?.radioPlaylistId ?: backingPage.radioPlaylistId,
                            )
                            if (continuationToken == null) continuationToken = backingCont
                        }
                    }
                }
            }
        }

        // If browse returned zero tracks (or this is an RD*/RDTMAK*/RDCLAK* Mix / Station), fetch via /next queue.
        if (page == null || page!!.tracks.isEmpty()) {
            val nextPlaylistId = rawPlaylist ?: page?.radioPlaylistId
            if (!nextPlaylistId.isNullOrBlank()) {
                val nextResp = runCatching {
                    postMusic(
                        endpoint = "next",
                        body = JSONObject().apply {
                            put("playlistId", nextPlaylistId)
                            if (!videoId.isNullOrBlank()) put("videoId", videoId)
                            if (!params.isNullOrBlank()) put("params", params)
                            put("enablePersistentPlaylistPanel", true)
                            put("isAudioOnly", true)
                        },
                    )
                }.getOrNull()
                if (nextResp != null) {
                    val mixTracks = parseRadioPanelTracks(nextResp)
                    val panelTitle = findObjectByKey(nextResp, "playlistPanelRenderer")?.optString("title")?.takeIf { it.isNotBlank() }
                    val fallbackArt = upgradeArtworkUrl(
                        page?.thumbnailUrl ?: thumbHint ?: mixTracks.firstOrNull()?.thumbnailUrl,
                        1200,
                    ).takeIf { it.isNotBlank() }
                    val resolvedType = typeHint ?: when {
                        nextPlaylistId.startsWith("RD") -> MusicCollectionType.MIX
                        browseTarget?.startsWith("MPRE") == true -> MusicCollectionType.ALBUM
                        else -> MusicCollectionType.PLAYLIST
                    }
                    return@withContext MusicCollectionPage(
                        title = titleHint.ifBlank { panelTitle ?: page?.title.orEmpty() }.ifBlank { "Mix" },
                        subtitle = subtitleHint.ifBlank { page?.subtitle.orEmpty() }.ifBlank { "${mixTracks.size} songs" },
                        description = page?.description.orEmpty(),
                        thumbnailUrl = fallbackArt,
                        type = resolvedType,
                        tracks = mixTracks,
                        relatedShelves = page?.shelves.orEmpty(),
                        radioPlaylistId = nextPlaylistId,
                        radioVideoId = mixTracks.firstOrNull()?.videoId,
                        continuation = null,
                    )
                }
            }
        }

        val resolvedPage = page ?: MusicDetailPage(
            title = titleHint.ifBlank { "Collection" },
            subtitle = subtitleHint,
            description = "",
            thumbnailUrl = upgradeArtworkUrl(thumbHint, 1200).takeIf { it.isNotBlank() },
            tracks = emptyList(),
            shelves = emptyList(),
        )
        val resolvedType = typeHint ?: when {
            browseTarget?.startsWith("MPRE") == true -> MusicCollectionType.ALBUM
            browseTarget?.startsWith("MPSP") == true -> MusicCollectionType.PODCAST
            browseTarget?.startsWith("VLRD") == true || rawPlaylist?.startsWith("RD") == true -> MusicCollectionType.MIX
            else -> MusicCollectionType.PLAYLIST
        }
        val finalArt = upgradeArtworkUrl(
            resolvedPage.thumbnailUrl ?: thumbHint ?: resolvedPage.tracks.firstOrNull()?.thumbnailUrl,
            1200,
        ).takeIf { it.isNotBlank() }
        val finalTitle = resolvedPage.title.takeUnless { it == "Collection" && titleHint.isNotBlank() } ?: titleHint.ifBlank { "Collection" }
        val albumBrowseId = browseTarget?.takeIf { resolvedType == MusicCollectionType.ALBUM && it.startsWith("MPRE") }
        val finalTracks = if (albumBrowseId != null) {
            resolvedPage.tracks.map { tr ->
                val enriched = tr.copy(
                    albumId = tr.albumId ?: albumBrowseId,
                    album = tr.album ?: finalTitle,
                )
                cacheSongMeta(enriched.videoId, enriched.albumId, enriched.album, enriched.artistId, enriched.artist)
                enriched
            }
        } else {
            resolvedPage.tracks
        }
        MusicCollectionPage(
            title = finalTitle,
            subtitle = resolvedPage.subtitle.ifBlank { subtitleHint },
            description = resolvedPage.description,
            thumbnailUrl = finalArt,
            type = resolvedType,
            tracks = finalTracks,
            relatedShelves = resolvedPage.shelves,
            radioPlaylistId = resolvedPage.radioPlaylistId ?: rawPlaylist,
            radioVideoId = resolvedPage.radioVideoId,
            continuation = continuationToken,
            playlistId = resolvedPage.playlistId ?: rawPlaylist ?: browseTarget?.takeIf { it.startsWith("VL") }?.removePrefix("VL"),
            isOwnedByUser = resolvedPage.isOwnedByUser,
            isSavedInLibrary = resolvedPage.isSavedInLibrary,
            saveFeedbackToken = resolvedPage.saveFeedbackToken,
            unsaveFeedbackToken = resolvedPage.unsaveFeedbackToken,
        )
    }

    suspend fun fetchCollectionContinuation(token: String): Pair<List<MusicTrack>, String?> =
        withContext(Dispatchers.IO) {
            val resp = postMusic(
                endpoint = "browse",
                body = JSONObject().put("continuation", token),
                query = mapOf("ctoken" to token, "continuation" to token, "type" to "next"),
            )
            val tracks = mutableListOf<MusicTrack>()
            val cont = resp.optJSONObject("continuationContents")
            val appended = resp.optJSONArray("onResponseReceivedActions")?.optJSONObject(0)
                ?.optJSONObject("appendContinuationItemsAction")
            val shelfRows = cont?.optJSONObject("musicPlaylistShelfContinuation")?.optJSONArray("contents")
                ?: cont?.optJSONObject("musicShelfContinuation")?.optJSONArray("contents")
                ?: appended?.optJSONArray("continuationItems")
            if (shelfRows != null) {
                for (i in 0 until shelfRows.length()) {
                    shelfRows.optJSONObject(i)?.optJSONObject("musicResponsiveListItemRenderer")?.let { r ->
                        parseResponsiveListItem(r)?.let(tracks::add)
                    }
                }
            }
            val nextToken = extractCollectionContinuation(resp)
            tracks to nextToken
        }

    suspend fun fetchArtist(browseId: String, nameHint: String = "", thumbHint: String? = null): MusicArtistPage =
        withContext(Dispatchers.IO) {
            val resp = postMusic(
                endpoint = "browse",
                body = JSONObject().put("browseId", browseId),
            )
            parseArtistPageResponse(resp, browseId, nameHint, thumbHint)
        }

    /**
     * Fetches the YouTube Music `Related` tab for [videoId] lazily via `/next` -> `/browse` (`MPTR...`),
     * returning similar songs, recommended playlists/albums, and an About the Artist bio card.
     */
    suspend fun fetchRelatedTab(videoId: String): MusicRelatedData = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext MusicRelatedData(emptyList(), emptyList(), null)
        val nextResp = runCatching {
            postMusic(
                endpoint = "next",
                body = JSONObject().apply {
                    put("videoId", videoId)
                    put("isAudioOnly", true)
                },
            )
        }.getOrNull() ?: return@withContext MusicRelatedData(emptyList(), emptyList(), null)

        val tabs = nextResp.optJSONObject("contents")
            ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
            ?.optJSONObject("tabbedRenderer")
            ?.optJSONObject("watchNextTabbedResultsRenderer")
            ?.optJSONArray("tabs")

        var relatedBrowseId: String? = null
        var relatedParams: String? = null
        if (tabs != null) {
            for (i in 0 until tabs.length()) {
                val tab = tabs.optJSONObject(i)?.optJSONObject("tabRenderer") ?: continue
                val title = tab.optString("title")
                val ep = tab.optJSONObject("endpoint")?.optJSONObject("browseEndpoint") ?: continue
                val bid = ep.optString("browseId").takeIf { it.isNotBlank() } ?: continue
                val pageType = ep.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType").orEmpty()
                if (pageType == "MUSIC_PAGE_TYPE_TRACK_RELATED" ||
                    bid.startsWith("MPTR") ||
                    title.equals("Related", ignoreCase = true)
                ) {
                    relatedBrowseId = bid
                    relatedParams = ep.optString("params").takeIf { it.isNotBlank() }
                    break
                }
            }
        }

        // Extract primary track artist hint from the watch panel so "About the artist" always links cleanly.
        val firstPanel = findObjectByKey(nextResp, "playlistPanelVideoRenderer")
        var fallbackArtistName = ""
        var fallbackArtistId: String? = null
        var fallbackArtistThumb: String? = null
        val panelRuns = firstPanel?.optJSONObject("longBylineText")?.optJSONArray("runs")
        if (panelRuns != null) {
            for (i in 0 until panelRuns.length()) {
                val r = panelRuns.optJSONObject(i) ?: continue
                val bid = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
                if (!bid.isNullOrBlank() && bid.startsWith("UC")) {
                    fallbackArtistName = r.optString("text").trim()
                    fallbackArtistId = bid
                    break
                }
            }
        }
        if (fallbackArtistThumb == null) {
            fallbackArtistThumb = firstPanel?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.bestThumb()
        }

        if (relatedBrowseId == null) {
            return@withContext MusicRelatedData(emptyList(), emptyList(), null)
        }

        val browseResp = runCatching {
            postMusic(
                endpoint = "browse",
                body = JSONObject().apply {
                    put("browseId", relatedBrowseId)
                    if (!relatedParams.isNullOrBlank()) put("params", relatedParams)
                },
            )
        }.getOrNull() ?: return@withContext MusicRelatedData(emptyList(), emptyList(), null)

        val songs = mutableListOf<MusicTrack>()
        val collections = mutableListOf<MusicShelfItem>()
        var aboutArtist: MusicAboutArtist? = null

        val sections = browseResp.optJSONObject("contents")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")
            ?: findObjectByKey(browseResp, "sectionListRenderer")?.optJSONArray("contents")

        if (sections != null) {
            for (i in 0 until sections.length()) {
                val sec = sections.optJSONObject(i) ?: continue
                sec.optJSONObject("musicCarouselShelfRenderer")?.let { carousel ->
                    parseCarouselShelf(carousel)?.let { shelf ->
                        if (shelf.tracks.isNotEmpty() && songs.isEmpty()) {
                            songs += shelf.tracks
                        } else {
                            shelf.items.forEach { item ->
                                if (item.toCollectionItem() != null || item.isArtist) {
                                    collections += item
                                } else if (item.toTrack() != null) {
                                    songs += item.toTrack()!!
                                }
                            }
                        }
                    }
                }
                sec.optJSONObject("musicShelfRenderer")?.let { shelfObj ->
                    parsePlainShelf(shelfObj)?.tracks?.let { list ->
                        if (list.isNotEmpty()) songs += list
                    }
                }
                sec.optJSONObject("musicDescriptionShelfRenderer")?.let { desc ->
                    val bio = desc.optJSONObject("description").runsText().trim()
                    val header = desc.optJSONObject("header").runsText().trim()
                    if (bio.isNotBlank()) {
                        val subName = header
                            .removePrefix("About ")
                            .ifBlank { fallbackArtistName.ifBlank { "Artist" } }
                        aboutArtist = MusicAboutArtist(
                            name = subName,
                            bio = bio,
                            browseId = fallbackArtistId,
                            thumbnailUrl = squareArtworkUrl(fallbackArtistThumb),
                        )
                    }
                }
            }
        }

        MusicRelatedData(
            songs = songs.distinctBy { it.videoId }.filter { it.videoId != videoId },
            collections = collections.distinctBy { it.id },
            aboutArtist = aboutArtist,
        )
    }

    /**
     * Fetches signed-in Music Library data (`Liked songs` + `Playlists` + `Albums`).
     */
    @Volatile
    private var cachedLibrary: Pair<Long, MusicLibraryData>? = null

    fun invalidateLibraryCache() {
        cachedLibrary = null
    }

    suspend fun fetchLibraryData(forceRefresh: Boolean = false): MusicLibraryData = withContext(Dispatchers.IO) {
        if (!Account.signedIn) return@withContext MusicLibraryData(emptyList(), emptyList())
        if (!forceRefresh) {
            cachedLibrary?.takeIf { System.currentTimeMillis() - it.first < 30_000L }?.let { return@withContext it.second }
        }
        var liked = runCatching {
            val resp = postMusic("browse", JSONObject().put("browseId", "FEmusic_liked_videos"))
            parseDetailResponse(resp).tracks
        }.getOrDefault(emptyList())
        if (liked.isEmpty()) {
            liked = runCatching {
                val resp = postMusic("browse", JSONObject().put("browseId", "VLLM"))
                parseDetailResponse(resp).tracks
            }.getOrDefault(emptyList())
        }

        val cols = LinkedHashMap<String, MusicCollectionItem>()
        for (browseId in listOf("FEmusic_liked_playlists", "FEmusic_liked_albums")) {
            runCatching {
                val resp = postMusic("browse", JSONObject().put("browseId", browseId))
                val parsed = parseHomeResponse(resp)
                parsed.shelves.forEach { shelf ->
                    shelf.items.forEach { item ->
                        item.toCollectionItem()?.let { c -> cols.putIfAbsent(c.id, c) }
                    }
                }
                val rows = mutableListOf<JSONObject>()
                collectObjectsByKey(resp, "musicTwoRowItemRenderer", rows)
                rows.forEach { row ->
                    parseTwoRowItem(row)?.toCollectionItem()?.let { c -> cols.putIfAbsent(c.id, c) }
                }
                val listRows = mutableListOf<JSONObject>()
                collectObjectsByKey(resp, "musicResponsiveListItemRenderer", listRows)
                listRows.forEach { row ->
                    parseResponsiveBrowseItem(row)?.toCollectionItem()?.let { c -> cols.putIfAbsent(c.id, c) }
                }
            }
        }
        val result = MusicLibraryData(likedSongs = liked, collections = cols.values.toList())
        cachedLibrary = System.currentTimeMillis() to result
        result
    }

    /** Searches strictly inside the signed-in user's synced YouTube Music Library (zero local device files). */
    suspend fun searchLibrary(query: String, filter: MusicSearchFilter = MusicSearchFilter.ALL): MusicSearchResult =
        withContext(Dispatchers.IO) {
            if (!Account.signedIn) {
                throw IllegalStateException("Sign in to search your YouTube Music Library")
            }
            val q = query.trim().lowercase(Locale.ROOT)
            val data = fetchLibraryData()
            val matchedTracks = if (filter in setOf(MusicSearchFilter.ALL, MusicSearchFilter.SONGS, MusicSearchFilter.VIDEOS)) {
                data.likedSongs.filter { t ->
                    val matchesType = when (filter) {
                        MusicSearchFilter.SONGS -> !t.isVideo
                        MusicSearchFilter.VIDEOS -> t.isVideo
                        else -> true
                    }
                    matchesType && (q.isEmpty() ||
                        t.title.lowercase(Locale.ROOT).contains(q) ||
                        t.artist.lowercase(Locale.ROOT).contains(q) ||
                        t.album?.lowercase(Locale.ROOT)?.contains(q) == true)
                }
            } else emptyList()

            val matchedCols = if (filter in setOf(MusicSearchFilter.ALL, MusicSearchFilter.ALBUMS, MusicSearchFilter.PLAYLISTS)) {
                data.collections.filter { col ->
                    val matchesType = when (filter) {
                        MusicSearchFilter.ALBUMS -> col.type == MusicCollectionType.ALBUM
                        MusicSearchFilter.PLAYLISTS -> col.type != MusicCollectionType.ALBUM
                        else -> true
                    }
                    matchesType && (q.isEmpty() ||
                        col.title.lowercase(Locale.ROOT).contains(q) ||
                        col.subtitle.lowercase(Locale.ROOT).contains(q))
                }
            } else emptyList()

            val shelfItems = buildList {
                matchedTracks.forEach { t ->
                    add(
                        MusicShelfItem(
                            id = t.videoId,
                            title = t.title,
                            subtitle = listOfNotNull(t.artist.takeIf { it.isNotBlank() }, t.durationText).joinToString(" • "),
                            thumbnailUrl = t.thumbnailUrl,
                            videoId = t.videoId,
                            isVideo = t.isVideo,
                        ),
                    )
                }
                matchedCols.forEach { c ->
                    add(
                        MusicShelfItem(
                            id = c.id,
                            title = c.title,
                            subtitle = c.subtitle,
                            thumbnailUrl = c.thumbnailUrl,
                            browseId = c.browseId,
                            playlistId = c.playlistId,
                            params = c.params,
                            isAlbum = c.type == MusicCollectionType.ALBUM,
                            isPlaylist = c.type != MusicCollectionType.ALBUM,
                            collectionType = c.type,
                        ),
                    )
                }
            }
            MusicSearchResult(tracks = matchedTracks, items = shelfItems, continuation = null)
        }

    // -------------------------------------------------------------------------
    // Playlist & Library Mutation APIs (`WEB_REMIX`, signed-in only)
    // -------------------------------------------------------------------------

    private fun requireSignedInMusicAccount() {
        if (!Account.signedIn) {
            throw IllegalStateException("Sign in to manage YouTube Music playlists & library")
        }
    }

    suspend fun fetchUserEditablePlaylists(): List<UserPlaylistSummary> = withContext(Dispatchers.IO) {
        requireSignedInMusicAccount()
        val resp = postMusic("browse", JSONObject().put("browseId", "FEmusic_liked_playlists"))
        val out = LinkedHashMap<String, UserPlaylistSummary>()
        val twoRows = mutableListOf<JSONObject>()
        collectObjectsByKey(resp, "musicTwoRowItemRenderer", twoRows)
        for (r in twoRows) {
            val item = parseTwoRowItem(r) ?: continue
            val rawPid = (item.playlistId ?: item.browseId?.removePrefix("VL")).orEmpty()
            if (rawPid.isBlank() || rawPid == "LM" || rawPid == "SE" || rawPid.startsWith("RD")) continue
            if (!rawPid.startsWith("PL") && !item.isPlaylist) continue
            out.putIfAbsent(
                rawPid,
                UserPlaylistSummary(
                    playlistId = rawPid,
                    title = item.title,
                    subtitle = item.subtitle,
                    thumbnailUrl = upgradeArtworkUrl(item.thumbnailUrl, 600).takeIf { it.isNotBlank() },
                ),
            )
        }
        val listRows = mutableListOf<JSONObject>()
        collectObjectsByKey(resp, "musicResponsiveListItemRenderer", listRows)
        for (r in listRows) {
            val item = parseResponsiveBrowseItem(r) ?: continue
            val rawPid = (item.playlistId ?: item.browseId?.removePrefix("VL")).orEmpty()
            if (rawPid.isBlank() || rawPid == "LM" || rawPid == "SE" || rawPid.startsWith("RD")) continue
            out.putIfAbsent(
                rawPid,
                UserPlaylistSummary(
                    playlistId = rawPid,
                    title = item.title,
                    subtitle = item.subtitle,
                    thumbnailUrl = upgradeArtworkUrl(item.thumbnailUrl, 600).takeIf { it.isNotBlank() },
                ),
            )
        }
        out.values.toList()
    }

    suspend fun createPlaylist(
        title: String,
        description: String = "",
        privacyStatus: String = "PRIVATE",
    ): String = withContext(Dispatchers.IO) {
        requireSignedInMusicAccount()
        val cleanTitle = title.trim()
        require(cleanTitle.isNotEmpty()) { "Playlist title cannot be empty" }
        val body = JSONObject()
            .put("title", cleanTitle)
            .put("privacyStatus", privacyStatus)
        if (description.isNotBlank()) body.put("description", description.trim())
        val resp = postMusic("playlist/create", body)
        invalidateLibraryCache()
        resp.optString("playlistId").takeIf { it.isNotBlank() }
            ?: throw IOException("Couldn't create YouTube Music playlist")
    }

    suspend fun renamePlaylist(
        playlistId: String,
        newTitle: String,
        newDescription: String? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        requireSignedInMusicAccount()
        val pid = playlistId.removePrefix("VL").trim()
        val cleanTitle = newTitle.trim()
        require(pid.isNotBlank() && cleanTitle.isNotBlank()) { "Invalid playlist or title" }
        val actions = JSONArray().put(
            JSONObject()
                .put("action", "ACTION_SET_PLAYLIST_NAME")
                .put("playlistName", cleanTitle),
        )
        if (!newDescription.isNullOrBlank()) {
            actions.put(
                JSONObject()
                    .put("action", "ACTION_SET_PLAYLIST_DESCRIPTION")
                    .put("playlistDescription", newDescription.trim()),
            )
        }
        val resp = postMusic(
            "browse/edit_playlist",
            JSONObject().put("playlistId", pid).put("actions", actions),
        )
        invalidateLibraryCache()
        resp.optString("status") == "STATUS_SUCCEEDED" || resp.length() > 0
    }

    suspend fun deletePlaylist(playlistId: String): Boolean = withContext(Dispatchers.IO) {
        requireSignedInMusicAccount()
        val pid = playlistId.removePrefix("VL").trim()
        require(pid.isNotBlank()) { "Missing playlistId" }
        postMusic("playlist/delete", JSONObject().put("playlistId", pid))
        invalidateLibraryCache()
        true
    }

    suspend fun addSongsToPlaylist(playlistId: String, videoIds: List<String>): Boolean = withContext(Dispatchers.IO) {
        requireSignedInMusicAccount()
        val pid = playlistId.removePrefix("VL").trim()
        val cleanIds = videoIds.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (pid.isBlank() || cleanIds.isEmpty()) return@withContext false
        val actions = JSONArray()
        cleanIds.forEach { vid ->
            actions.put(
                JSONObject()
                    .put("action", "ACTION_ADD_VIDEO")
                    .put("addedVideoId", vid)
                    .put("dedupePolicy", "DEDUPE_POLICY_SKIP"),
            )
        }
        val resp = postMusic(
            "browse/edit_playlist",
            JSONObject().put("playlistId", pid).put("actions", actions),
        )
        invalidateLibraryCache()
        resp.optString("status") == "STATUS_SUCCEEDED" || resp.length() > 0
    }

    suspend fun removeSongFromPlaylist(
        playlistId: String,
        videoId: String,
        setVideoId: String,
    ): Boolean = withContext(Dispatchers.IO) {
        requireSignedInMusicAccount()
        val pid = playlistId.removePrefix("VL").trim()
        if (pid.isBlank() || videoId.isBlank() || setVideoId.isBlank()) return@withContext false
        val actions = JSONArray().put(
            JSONObject()
                .put("action", "ACTION_REMOVE_VIDEO")
                .put("removedVideoId", videoId)
                .put("setVideoId", setVideoId),
        )
        val resp = postMusic(
            "browse/edit_playlist",
            JSONObject().put("playlistId", pid).put("actions", actions),
        )
        invalidateLibraryCache()
        resp.optString("status") == "STATUS_SUCCEEDED" || resp.length() > 0
    }

    suspend fun reorderPlaylistSong(
        playlistId: String,
        setVideoId: String,
        movedBeforeSetVideoId: String?,
        fallbackAfterSetVideoId: String? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        requireSignedInMusicAccount()
        val pid = playlistId.removePrefix("VL").trim()
        if (pid.isBlank() || setVideoId.isBlank()) return@withContext false
        val actionObj = if (!movedBeforeSetVideoId.isNullOrBlank()) {
            JSONObject()
                .put("action", "ACTION_MOVE_VIDEO_BEFORE")
                .put("setVideoId", setVideoId)
                .put("movedBeforeSetVideoId", movedBeforeSetVideoId)
        } else if (!fallbackAfterSetVideoId.isNullOrBlank()) {
            JSONObject()
                .put("action", "ACTION_MOVE_VIDEO_AFTER")
                .put("setVideoId", setVideoId)
                .put("movedAfterSetVideoId", fallbackAfterSetVideoId)
        } else {
            return@withContext false
        }
        val resp = postMusic(
            "browse/edit_playlist",
            JSONObject().put("playlistId", pid).put("actions", JSONArray().put(actionObj)),
        )
        invalidateLibraryCache()
        resp.optString("status") == "STATUS_SUCCEEDED" || resp.length() > 0
    }

    suspend fun toggleSaveCollectionToLibrary(
        playlistId: String?,
        save: Boolean,
        feedbackToken: String? = null,
    ): Boolean = withContext(Dispatchers.IO) {
        requireSignedInMusicAccount()
        if (!feedbackToken.isNullOrBlank()) {
            postMusic(
                "feedback",
                JSONObject()
                    .put("feedbackTokens", JSONArray().put(feedbackToken))
                    .put("isFeedbackTokenUnencrypted", false)
                    .put("shouldMerge", false),
            )
            invalidateLibraryCache()
            return@withContext true
        }
        val pid = playlistId?.removePrefix("VL")?.trim().orEmpty()
        if (pid.isBlank()) return@withContext false
        postMusic(
            if (save) "like/like" else "like/removelike",
            JSONObject().put("target", JSONObject().put("playlistId", pid)),
        )
        invalidateLibraryCache()
        true
    }

    suspend fun setSongLike(videoId: String, status: com.yuno.LikeStatus): Boolean = withContext(Dispatchers.IO) {
        requireSignedInMusicAccount()
        val endpoint = when (status) {
            com.yuno.LikeStatus.Like -> "like/like"
            com.yuno.LikeStatus.Dislike -> "like/dislike"
            com.yuno.LikeStatus.None -> "like/removelike"
        }
        postMusic(
            endpoint = endpoint,
            body = JSONObject().put("target", JSONObject().put("videoId", videoId)),
            anonymous = false,
        )
        invalidateLibraryCache()
        true
    }

    internal fun currentWebRemixVersion(): String {
        refreshShellConfigIfNeeded()
        return cachedWebRemixVersion
    }

    /**
     * Resolves signed-in YouTube Music (`WEB_REMIX` -> `TVHTML5` -> `WatchPage`) playback tracking URLs
     * so Music Mode listens & skips report `stats/playback` and `stats/watchtime`.
     */
    fun resolveMusicWatchSession(videoId: String): com.yuno.InnerTube.WatchSession? =
        com.yuno.InnerTube.resolveWatchSession(videoId, isMusic = true)

    /**
     * Lazily fetches `playerConfig.audioConfig.loudnessDb` from `WEB_REMIX /player` for Music Mode
     * loudness normalization without modifying `YouTube.kt`.
     */
    suspend fun ensureTrackLoudnessDb(videoId: String): Float? = withContext(Dispatchers.IO) {
        if (videoId.isBlank()) return@withContext null
        MusicLoudnessCache.cachedDb(videoId)?.let { return@withContext it }
        runCatching {
            val resp = postMusic("player", JSONObject().put("videoId", videoId), anonymous = false)
            val audioCfg = resp.optJSONObject("playerConfig")?.optJSONObject("audioConfig")
                ?: return@runCatching null
            val rawDb = when {
                audioCfg.has("loudnessDb") -> audioCfg.optDouble("loudnessDb", Double.NaN)
                audioCfg.has("perceptualLoudnessDb") -> audioCfg.optDouble("perceptualLoudnessDb", Double.NaN)
                else -> Double.NaN
            }
            if (!rawDb.isNaN()) {
                val db = rawDb.toFloat()
                MusicLoudnessCache.putDb(videoId, db)
                db
            } else null
        }.getOrNull()
    }

    /**
     * Fetches YouTube Music Radio queue (`RDAMVM<videoId>`) or playlist mix for instant infinite playback.
     */
    suspend fun startRadio(videoId: String, playlistId: String? = null): List<MusicTrack> =
        withContext(Dispatchers.IO) {
            runCatching {
                val resp = postMusic(
                    endpoint = "next",
                    body = JSONObject().apply {
                        put("videoId", videoId)
                        put("playlistId", playlistId ?: "RDAMVM$videoId")
                        put("isAudioOnly", true)
                    },
                )
                parseRadioPanelTracks(resp)
            }.getOrElse { e ->
                Log.w(TAG, "startRadio($videoId) failed", e)
                emptyList()
            }
        }

    fun startRadioBlocking(videoId: String, playlistId: String? = null): List<MusicTrack> =
        runCatching {
            val resp = postMusic(
                endpoint = "next",
                body = JSONObject().apply {
                    put("videoId", videoId)
                    put("playlistId", playlistId ?: "RDAMVM$videoId")
                    put("isAudioOnly", true)
                },
            )
            parseRadioPanelTracks(resp)
        }.getOrElse { emptyList() }

    /**
     * Queries `ANDROID_MUSIC` (`next` -> Lyrics tab -> `browse`) for YouTube Music timed or plain lyrics.
     */
    suspend fun fetchYouTubeMusicLyrics(videoId: String): Pair<List<MusicTimedLyricLine>, String?>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val nextResp = postAndroidMusic("next", JSONObject().put("videoId", videoId))
                val browseId = findLyricsBrowseId(nextResp) ?: return@runCatching null
                val browseResp = postAndroidMusic("browse", JSONObject().put("browseId", browseId))
                parseAndroidMusicLyrics(browseResp)
            }.getOrNull()
        }

    // -------------------------------------------------------------------------
    // JSON Parsers
    // -------------------------------------------------------------------------

    private fun parseHomeResponse(root: JSONObject): MusicHomePage {
        val chips = mutableListOf<MusicMoodChip>()
        val shelves = mutableListOf<MusicShelf>()

        val sectionList = root.optJSONObject("contents")
            ?.optJSONObject("singleColumnBrowseResultsRenderer")
            ?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")

        val chipCloudObj = sectionList?.optJSONObject("header")?.optJSONObject("chipCloudRenderer")
            ?: findObjectByKey(root, "chipCloudRenderer")
        val chipArray = chipCloudObj?.optJSONArray("chips")
        if (chipArray != null) {
            for (i in 0 until chipArray.length()) {
                val chip = chipArray.optJSONObject(i)?.optJSONObject("chipCloudChipRenderer") ?: continue
                val label = chip.optJSONObject("text").runsText()
                val selected = chip.optBoolean("isSelected", false)
                val ep = chip.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                    ?: chip.optJSONObject("onDeselectedCommand")?.optJSONObject("browseEndpoint")
                    ?: continue
                val bid = ep.optString("browseId").takeIf { it.isNotBlank() } ?: continue
                val p = ep.optString("params").takeIf { it.isNotBlank() }
                if (label.isNotBlank()) chips += MusicMoodChip(label, bid, p, selected = selected)
            }
        }

        val sectionArrays = mutableListOf<JSONArray>()
        sectionList?.optJSONArray("contents")?.let(sectionArrays::add)
        root.optJSONObject("continuationContents")
            ?.optJSONObject("sectionListContinuation")
            ?.optJSONArray("contents")
            ?.let(sectionArrays::add)
        root.optJSONArray("onResponseReceivedActions")?.let { actions ->
            for (i in 0 until actions.length()) {
                val action = actions.optJSONObject(i) ?: continue
                action.optJSONObject("appendContinuationItemsAction")
                    ?.optJSONArray("continuationItems")
                    ?.let(sectionArrays::add)
                action.optJSONObject("reloadContinuationItemsCommand")
                    ?.optJSONArray("continuationItems")
                    ?.let(sectionArrays::add)
            }
        }

        var inlineContToken: String? = null
        for (sections in sectionArrays) {
            for (i in 0 until sections.length()) {
                val obj = sections.optJSONObject(i) ?: continue
                obj.optJSONObject("musicCarouselShelfRenderer")?.let { parseCarouselShelf(it)?.let(shelves::add) }
                obj.optJSONObject("musicShelfRenderer")?.let { parsePlainShelf(it)?.let(shelves::add) }
                obj.optJSONObject("gridRenderer")?.let { parseGridShelf(it)?.let(shelves::add) }
                obj.optJSONObject("musicCardShelfRenderer")?.let { card ->
                    parseCardShelf(card)?.let { item ->
                        shelves += MusicShelf(
                            title = card.optJSONObject("header")?.optJSONObject("musicCardShelfHeaderBasicRenderer")
                                ?.optJSONObject("title").runsText().ifBlank { "Featured" },
                            tracks = listOfNotNull(item.toTrack()),
                            items = listOf(item),
                            style = MusicShelfStyle.SQUARE_CAROUSEL,
                        )
                    }
                }
                if (inlineContToken == null) {
                    inlineContToken = extractContinuationFromRenderer(obj)
                }
            }
        }

        val contToken = extractNextContinuationToken(sectionList?.optJSONArray("continuations"))
            ?: extractNextContinuationToken(
                root.optJSONObject("continuationContents")
                    ?.optJSONObject("sectionListContinuation")
                    ?.optJSONArray("continuations"),
            )
            ?: inlineContToken

        return MusicHomePage(chips = chips, shelves = shelves, continuation = contToken)
    }

    private fun extractNextContinuationToken(continuations: JSONArray?): String? {
        if (continuations == null) return null
        for (i in 0 until continuations.length()) {
            val item = continuations.optJSONObject(i) ?: continue
            val token = item.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf { it.isNotBlank() }
                ?: item.optJSONObject("reloadContinuationData")?.optString("continuation")?.takeIf { it.isNotBlank() }
            if (token != null) return token
        }
        return null
    }

    private fun extractContinuationFromRenderer(obj: JSONObject): String? {
        val cir = obj.optJSONObject("continuationItemRenderer") ?: return null
        val ep = cir.optJSONObject("continuationEndpoint") ?: return null
        return ep.optJSONObject("continuationCommand")?.optString("token")?.takeIf { it.isNotBlank() }
            ?: ep.optJSONObject("nextContinuationData")?.optString("continuation")?.takeIf { it.isNotBlank() }
            ?: ep.optJSONObject("commandExecutorCommand")?.optJSONArray("commands")?.let { cmds ->
                (0 until cmds.length()).firstNotNullOfOrNull { idx ->
                    cmds.optJSONObject(idx)?.optJSONObject("continuationCommand")
                        ?.optString("token")?.takeIf { it.isNotBlank() }
                }
            }
    }

    private fun parseGridShelf(grid: JSONObject): MusicShelf? {
        val header = grid.optJSONObject("header")?.optJSONObject("gridHeaderRenderer")
        val title = header?.optJSONObject("title").runsText().ifBlank { "Explore" }
        val contents = grid.optJSONArray("items") ?: return null
        val tracks = mutableListOf<MusicTrack>()
        val items = mutableListOf<MusicShelfItem>()
        var hasNavButtons = false
        for (i in 0 until contents.length()) {
            val entry = contents.optJSONObject(i) ?: continue
            entry.optJSONObject("musicNavigationButtonRenderer")?.let { btn ->
                parseNavigationButton(btn)?.let { item ->
                    items += item
                    hasNavButtons = true
                }
            }
            entry.optJSONObject("musicTwoRowItemRenderer")?.let { r ->
                parseTwoRowItem(r)?.let { item ->
                    items += item
                    if (item.videoId != null && !item.isAlbum && !item.isPlaylist && !item.isArtist) {
                        item.toTrack()?.let(tracks::add)
                    }
                }
            }
            entry.optJSONObject("musicResponsiveListItemRenderer")?.let { r ->
                parseResponsiveListItem(r)?.let { track ->
                    tracks += track
                    items += trackToShelfItem(track)
                }
            }
            entry.optJSONObject("musicMultiRowListItemRenderer")?.let { r ->
                parseMultiRowListItem(r)?.let { item ->
                    items += item
                    item.toTrack()?.let(tracks::add)
                }
            }
        }
        if (items.isEmpty() && tracks.isEmpty()) return null
        val style = classifyShelfStyle(
            title = title,
            items = items,
            tracks = tracks,
            hasListRows = false,
            hasNavButtons = hasNavButtons,
        )
        return MusicShelf(
            title = title,
            tracks = tracks,
            items = items,
            isQuickPicks = style == MusicShelfStyle.QUICK_PICKS_LIST,
            style = style,
        )
    }

    private fun parseCarouselShelf(carousel: JSONObject): MusicShelf? {
        val header = carousel.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
        val title = header?.optJSONObject("title").runsText().ifBlank { "Listen again" }
        val strapline = header?.optJSONObject("strapline").runsText()
        val headerThumbUrl = header?.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?.bestThumb()
            ?.let { squareArtworkUrl(it, 300) }
        val headerArtistBrowseId = extractArtistIdFromRuns(header?.optJSONObject("title")?.optJSONArray("runs"))
            ?: extractArtistIdFromRuns(header?.optJSONObject("strapline")?.optJSONArray("runs"))

        val moreBtn = header?.optJSONObject("moreContentButton")?.optJSONObject("buttonRenderer")
        val actionLabel = moreBtn?.optJSONObject("text").runsText().takeIf { it.isNotBlank() }
        val moreNav = moreBtn?.optJSONObject("navigationEndpoint") ?: moreBtn?.optJSONObject("command")
        val moreBrowseEp = moreNav?.optJSONObject("browseEndpoint")
        val moreWatchPlEp = moreNav?.optJSONObject("watchPlaylistEndpoint")
        val moreWatchEp = moreNav?.optJSONObject("watchEndpoint")
        val actionWatchPlaylistId = moreWatchPlEp?.optString("playlistId")?.takeIf { it.isNotBlank() }
            ?: moreWatchEp?.optString("playlistId")?.takeIf { it.isNotBlank() }
        val actionWatchVideoId = moreWatchEp?.optString("videoId")?.takeIf { it.isNotBlank() }

        val contents = carousel.optJSONArray("contents") ?: return null
        val tracks = mutableListOf<MusicTrack>()
        val items = mutableListOf<MusicShelfItem>()
        var hasListRows = false
        var hasNavButtons = false

        for (i in 0 until contents.length()) {
            val entry = contents.optJSONObject(i) ?: continue
            entry.optJSONObject("musicResponsiveListItemRenderer")?.let { r ->
                parseResponsiveListItem(r)?.let { track ->
                    hasListRows = true
                    tracks += track
                    items += trackToShelfItem(track)
                }
            }
            entry.optJSONObject("musicMultiRowListItemRenderer")?.let { r ->
                parseMultiRowListItem(r)?.let { item ->
                    hasListRows = true
                    items += item
                    item.toTrack()?.let(tracks::add)
                }
            }
            entry.optJSONObject("musicNavigationButtonRenderer")?.let { btn ->
                parseNavigationButton(btn)?.let { item ->
                    hasNavButtons = true
                    items += item
                }
            }
            entry.optJSONObject("musicTwoRowItemRenderer")?.let { r ->
                parseTwoRowItem(r)?.let { item ->
                    items += item
                    if (item.videoId != null && !item.isAlbum && !item.isPlaylist && !item.isArtist) {
                        item.toTrack()?.let(tracks::add)
                    }
                }
            }
        }
        if (tracks.isEmpty() && items.isEmpty()) return null

        val style = classifyShelfStyle(
            title = title,
            items = items,
            tracks = tracks,
            hasListRows = hasListRows,
            hasNavButtons = hasNavButtons,
        )
        return MusicShelf(
            title = title,
            subtitle = strapline,
            tracks = tracks,
            items = items,
            isQuickPicks = style == MusicShelfStyle.QUICK_PICKS_LIST,
            browseId = moreBrowseEp?.optString("browseId")?.takeIf { it.isNotBlank() },
            params = moreBrowseEp?.optString("params")?.takeIf { it.isNotBlank() }
                ?: moreWatchPlEp?.optString("params")?.takeIf { it.isNotBlank() },
            style = style,
            headerThumbUrl = headerThumbUrl,
            headerArtistBrowseId = headerArtistBrowseId,
            actionLabel = actionLabel,
            actionWatchPlaylistId = actionWatchPlaylistId,
            actionWatchVideoId = actionWatchVideoId,
        )
    }

    private fun parsePlainShelf(shelf: JSONObject): MusicShelf? {
        val title = shelf.optJSONObject("title").runsText().ifBlank { "Tracks" }
        val strapline = shelf.optJSONObject("strapline").runsText()
        val bottomEp = shelf.optJSONObject("bottomEndpoint")?.optJSONObject("browseEndpoint")
        val contents = shelf.optJSONArray("contents") ?: return null
        val tracks = mutableListOf<MusicTrack>()
        val items = mutableListOf<MusicShelfItem>()
        var hasNavButtons = false
        for (i in 0 until contents.length()) {
            val entry = contents.optJSONObject(i) ?: continue
            entry.optJSONObject("musicResponsiveListItemRenderer")?.let(::parseResponsiveListItem)?.let { track ->
                tracks += track
                items += trackToShelfItem(track)
            }
            entry.optJSONObject("musicMultiRowListItemRenderer")?.let(::parseMultiRowListItem)?.let { item ->
                items += item
                item.toTrack()?.let(tracks::add)
            }
            entry.optJSONObject("musicTwoRowItemRenderer")?.let(::parseTwoRowItem)?.let { item ->
                items += item
                if (item.videoId != null && !item.isAlbum && !item.isPlaylist && !item.isArtist) {
                    item.toTrack()?.let(tracks::add)
                }
            }
            entry.optJSONObject("musicNavigationButtonRenderer")?.let(::parseNavigationButton)?.let { item ->
                hasNavButtons = true
                items += item
            }
        }
        if (items.isEmpty() && tracks.isEmpty()) return null
        val style = classifyShelfStyle(
            title = title,
            items = items,
            tracks = tracks,
            hasListRows = tracks.isNotEmpty(),
            hasNavButtons = hasNavButtons,
        )
        return MusicShelf(
            title = title,
            subtitle = strapline,
            tracks = tracks,
            items = items,
            isQuickPicks = style == MusicShelfStyle.QUICK_PICKS_LIST,
            browseId = bottomEp?.optString("browseId")?.takeIf { it.isNotBlank() },
            params = bottomEp?.optString("params")?.takeIf { it.isNotBlank() },
            style = style,
        )
    }

    private fun classifyShelfStyle(
        title: String,
        items: List<MusicShelfItem>,
        tracks: List<MusicTrack>,
        hasListRows: Boolean,
        hasNavButtons: Boolean,
    ): MusicShelfStyle {
        if (hasNavButtons || (items.isNotEmpty() && items.all { it.colorStripe != null })) {
            return MusicShelfStyle.MOODS_AND_GENRES_GRID
        }
        val lower = title.lowercase(Locale.ROOT)
        if (items.isNotEmpty() && items.count { it.isArtist } >= (items.size + 1) / 2) {
            return MusicShelfStyle.ARTIST_CIRCLES
        }
        if (lower.contains("speed dial") ||
            ((lower.contains("listen again") || lower.contains("your favorites")) && items.size >= 6 && !hasListRows)
        ) {
            return MusicShelfStyle.SPEED_DIAL
        }
        if (items.isNotEmpty() && (
                items.count { it.isVideo } >= (items.size + 1) / 2 ||
                    lower.contains("music video") ||
                    lower.contains("live performance")
                )
        ) {
            return MusicShelfStyle.VIDEO_CAROUSEL
        }
        if (hasListRows || lower.contains("quick pick") ||
            ((lower.contains("trending") || lower.contains("recommended songs")) && tracks.size >= 4)
        ) {
            return MusicShelfStyle.QUICK_PICKS_LIST
        }
        return MusicShelfStyle.SQUARE_CAROUSEL
    }

    private fun trackToShelfItem(track: MusicTrack): MusicShelfItem = MusicShelfItem(
        id = track.videoId,
        title = track.title,
        subtitle = track.artist,
        thumbnailUrl = track.thumbnailUrl,
        videoId = track.videoId,
        isVideo = track.isVideo,
        artistId = track.artistId,
        albumName = track.album,
        albumId = track.albumId,
    )

    private fun extractArtistIdFromRuns(runs: JSONArray?): String? {
        if (runs == null) return null
        for (i in 0 until runs.length()) {
            val ep = runs.optJSONObject(i)?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
            val bid = ep.optString("browseId").takeIf { it.isNotBlank() } ?: continue
            val pt = ep.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType").orEmpty()
            if (bid.startsWith("UC") || pt == "MUSIC_PAGE_TYPE_ARTIST") return bid
        }
        return null
    }

    private fun parseNavigationButton(btn: JSONObject): MusicShelfItem? {
        val label = btn.optJSONObject("buttonText").runsText().trim().takeIf { it.isNotBlank() } ?: return null
        val ep = btn.optJSONObject("clickCommand")?.optJSONObject("browseEndpoint") ?: return null
        val browseId = ep.optString("browseId").takeIf { it.isNotBlank() } ?: return null
        val params = ep.optString("params").takeIf { it.isNotBlank() }
        val stripe = btn.optJSONObject("solid")?.optLong("leftStripeColor", 0L)?.takeIf { it != 0L }
            ?: 0xFFFF2A55L
        return MusicShelfItem(
            id = "nav_${label}_${params.orEmpty()}",
            title = label,
            subtitle = "",
            thumbnailUrl = null,
            browseId = browseId,
            params = params,
            colorStripe = stripe,
        )
    }

    private fun parseMultiRowListItem(r: JSONObject): MusicShelfItem? {
        val title = r.optJSONObject("title").runsText().takeIf { it.isNotBlank() } ?: return null
        val subtitle = r.optJSONObject("subtitle").runsText()
            .ifBlank { r.optJSONObject("description").runsText() }
        val thumb = r.optJSONObject("thumbnail")
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?.bestThumb()
        val nav = r.optJSONObject("onTap")
            ?: r.optJSONObject("overlayPlayButton")?.optJSONObject("musicPlayButtonRenderer")?.optJSONObject("playNavigationEndpoint")
        val watchEp = nav?.optJSONObject("watchEndpoint")
        val browseEp = nav?.optJSONObject("browseEndpoint")
        val videoId = watchEp?.optString("videoId")?.takeIf { it.isNotBlank() }
        val browseId = browseEp?.optString("browseId")?.takeIf { it.isNotBlank() }
        val params = browseEp?.optString("params")?.takeIf { it.isNotBlank() }
        val playlistId = watchEp?.optString("playlistId")?.takeIf { it.isNotBlank() }
        if (videoId == null && browseId == null) return null
        val isPodcast = browseId?.startsWith("MPSP") == true
        val isAlbum = browseId?.startsWith("MPRE") == true
        val isArtist = browseId?.startsWith("UC") == true
        val isPlaylist = browseId?.startsWith("VL") == true || browseId?.startsWith("PL") == true || isPodcast
        return MusicShelfItem(
            id = videoId ?: browseId ?: title,
            title = title,
            subtitle = subtitle,
            thumbnailUrl = squareArtworkUrl(thumb, 480),
            browseId = browseId,
            params = params,
            videoId = videoId,
            playlistId = playlistId,
            isArtist = isArtist,
            isAlbum = isAlbum,
            isPlaylist = isPlaylist,
            collectionType = when {
                isPodcast -> MusicCollectionType.PODCAST
                isAlbum -> MusicCollectionType.ALBUM
                isPlaylist -> MusicCollectionType.PLAYLIST
                else -> null
            },
        )
    }

    private fun parseSearchSuggestionsResponse(root: JSONObject): MusicSearchSuggestionsResult {
        val queries = mutableListOf<MusicQuerySuggestion>()
        val entities = mutableListOf<MusicSearchItem>()
        val seenQueries = HashSet<String>()
        val seenEntityIds = HashSet<String>()

        val sections = root.optJSONArray("contents") ?: return MusicSearchSuggestionsResult(emptyList(), emptyList())
        for (i in 0 until sections.length()) {
            val section = sections.optJSONObject(i)
                ?.optJSONObject("searchSuggestionsSectionRenderer")
                ?.optJSONArray("contents")
                ?: continue
            for (j in 0 until section.length()) {
                val entry = section.optJSONObject(j) ?: continue
                entry.optJSONObject("historySuggestionRenderer")?.let { h ->
                    val runs = parseTextRuns(h.optJSONObject("suggestion"))
                    val query = runs.joinToString("") { it.text }.trim()
                        .ifBlank {
                            h.optJSONObject("navigationEndpoint")
                                ?.optJSONObject("searchEndpoint")
                                ?.optString("query")
                                .orEmpty()
                                .trim()
                        }
                    if (query.isNotEmpty() && seenQueries.add(query.lowercase(Locale.ROOT))) {
                        val fbToken = h.optJSONObject("serviceEndpoint")
                            ?.optJSONObject("feedbackEndpoint")
                            ?.optString("feedbackToken")
                            ?.takeIf { it.isNotBlank() }
                        queries += MusicQuerySuggestion(
                            query = query,
                            runs = runs.ifEmpty { listOf(TextRun(query, bold = false)) },
                            isHistory = true,
                            removeFeedbackToken = fbToken,
                        )
                    }
                }
                entry.optJSONObject("searchSuggestionRenderer")?.let { s ->
                    val runs = parseTextRuns(s.optJSONObject("suggestion"))
                    val query = runs.joinToString("") { it.text }.trim()
                        .ifBlank {
                            s.optJSONObject("navigationEndpoint")
                                ?.optJSONObject("searchEndpoint")
                                ?.optString("query")
                                .orEmpty()
                                .trim()
                        }
                    if (query.isNotEmpty() && seenQueries.add(query.lowercase(Locale.ROOT))) {
                        queries += MusicQuerySuggestion(
                            query = query,
                            runs = runs.ifEmpty { listOf(TextRun(query, bold = true)) },
                            isHistory = false,
                            removeFeedbackToken = null,
                        )
                    }
                }
                entry.optJSONObject("musicResponsiveListItemRenderer")?.let { r ->
                    parseSuggestionEntityItem(r)?.let { entity ->
                        if (seenEntityIds.add(entity.id)) {
                            entities += entity
                        }
                    }
                }
            }
        }
        return MusicSearchSuggestionsResult(queries = queries, entities = entities)
    }

    private fun parseTextRuns(obj: JSONObject?): List<TextRun> {
        if (obj == null) return emptyList()
        val arr = obj.optJSONArray("runs")
        if (arr == null || arr.length() == 0) {
            val simple = obj.optString("simpleText")
            return if (simple.isNotEmpty()) listOf(TextRun(simple, bold = false)) else emptyList()
        }
        return buildList {
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                val text = r.optString("text")
                if (text.isNotEmpty()) {
                    add(TextRun(text = text, bold = r.optBoolean("bold", false)))
                }
            }
        }
    }

    private fun parseSuggestionEntityItem(r: JSONObject): MusicShelfItem? {
        val cols = r.optJSONArray("flexColumns")
        val rawSubtitle = cols?.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            .runsText()
        val track = parseResponsiveListItem(r)
        if (track != null) {
            val sub = rawSubtitle.ifBlank {
                listOfNotNull(
                    if (track.isVideo) "Video" else "Song",
                    track.artist.takeIf { it.isNotBlank() },
                    track.durationText,
                ).joinToString(" • ")
            }
            return MusicShelfItem(
                id = track.videoId,
                title = track.title,
                subtitle = sub,
                thumbnailUrl = upgradeArtworkUrl(track.thumbnailUrl, 320).ifBlank { track.thumbnailUrl },
                videoId = track.videoId,
                isVideo = track.isVideo,
                artistId = track.artistId,
                albumName = track.album,
                albumId = track.albumId,
            )
        }
        return parseResponsiveBrowseItem(r)
    }

    private fun parseSearchResponse(root: JSONObject): MusicSearchResult {
        val tracks = mutableListOf<MusicTrack>()
        val items = mutableListOf<MusicShelfItem>()
        val sections = root.optJSONObject("contents")
            ?.optJSONObject("tabbedSearchResultsRenderer")
            ?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")
            ?: return MusicSearchResult(emptyList(), emptyList(), null)

        for (i in 0 until sections.length()) {
            val section = sections.optJSONObject(i) ?: continue
            val card = section.optJSONObject("musicCardShelfRenderer")
            if (card != null) {
                parseCardShelf(card)?.let { topItem ->
                    items += topItem
                    topItem.toTrack()?.let(tracks::add)
                }
            }
            val shelf = section.optJSONObject("musicShelfRenderer") ?: continue
            val rows = shelf.optJSONArray("contents") ?: continue
            for (j in 0 until rows.length()) {
                val r = rows.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                val track = parseResponsiveListItem(r)
                if (track != null) {
                    tracks += track
                    items += MusicShelfItem(
                        id = track.videoId,
                        title = track.title,
                        subtitle = track.artist,
                        thumbnailUrl = track.thumbnailUrl,
                        videoId = track.videoId,
                        isVideo = track.isVideo,
                    )
                } else {
                    parseResponsiveBrowseItem(r)?.let(items::add)
                }
            }
        }
        return MusicSearchResult(tracks = tracks, items = items, continuation = null)
    }

    private fun parseCardShelf(card: JSONObject): MusicShelfItem? {
        val title = card.optJSONObject("title").runsText().takeIf { it.isNotBlank() } ?: return null
        val subtitle = card.optJSONObject("subtitle").runsText()
        val thumb = card.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails").bestThumb()
        val ep = card.optJSONObject("onTap")
        val videoId = ep?.optJSONObject("watchEndpoint")?.optString("videoId")?.takeIf { it.isNotBlank() }
        val browseEp = ep?.optJSONObject("browseEndpoint")
        val browseId = browseEp?.optString("browseId")?.takeIf { it.isNotBlank() }
        val params = browseEp?.optString("params")?.takeIf { it.isNotBlank() }
        return MusicShelfItem(
            id = videoId ?: browseId ?: title,
            title = title,
            subtitle = subtitle,
            thumbnailUrl = squareArtworkUrl(thumb),
            browseId = browseId,
            params = params,
            videoId = videoId,
            isArtist = browseId?.startsWith("UC") == true,
            isAlbum = browseId?.startsWith("MPRE") == true,
            isPlaylist = browseId?.startsWith("VL") == true,
        )
    }

    private fun parseDetailResponse(root: JSONObject): MusicDetailPage {
        val headerObj = root.optJSONObject("header")
        val editableHeader = headerObj?.optJSONObject("musicEditablePlaylistDetailHeaderRenderer")
            ?: findObjectByKey(root, "musicEditablePlaylistDetailHeaderRenderer")
        val editableInnerHeader = editableHeader?.optJSONObject("header")?.optJSONObject("musicResponsiveHeaderRenderer")
            ?: editableHeader?.optJSONObject("header")?.optJSONObject("musicDetailHeaderRenderer")
        val responsiveHeader = editableHeader?.optJSONObject("header")?.optJSONObject("musicResponsiveHeaderRenderer")
            ?: headerObj?.optJSONObject("musicResponsiveHeaderRenderer")
            ?: findObjectByKey(root, "musicResponsiveHeaderRenderer")
        val detailHeader = headerObj?.optJSONObject("musicDetailHeaderRenderer")
        val immersiveHeader = headerObj?.optJSONObject("musicImmersiveHeaderRenderer")

        val isOwned = editableHeader != null
        val headerPid = editableHeader?.optString("playlistId")?.takeIf { it.isNotBlank() }

        var savedInLibrary = false
        var saveFbToken: String? = null
        var unsaveFbToken: String? = null
        var likePid: String? = null
        val actionRoot = editableInnerHeader ?: responsiveHeader ?: detailHeader
        val toggleBtns = mutableListOf<JSONObject>()
        if (actionRoot != null) collectObjectsByKey(actionRoot, "toggleButtonRenderer", toggleBtns)
        for (tb in toggleBtns) {
            val iconType = tb.optJSONObject("defaultIcon")?.optString("iconType").orEmpty()
            val toggledIcon = tb.optJSONObject("toggledIcon")?.optString("iconType").orEmpty()
            if (iconType.contains("LIBRARY") || iconType.contains("BOOKMARK") || toggledIcon.contains("LIBRARY")) {
                savedInLibrary = tb.optBoolean("isToggled", false)
                saveFbToken = tb.optJSONObject("defaultServiceEndpoint")?.optJSONObject("feedbackEndpoint")?.optString("feedbackToken")?.takeIf { it.isNotBlank() }
                unsaveFbToken = tb.optJSONObject("toggledServiceEndpoint")?.optJSONObject("feedbackEndpoint")?.optString("feedbackToken")?.takeIf { it.isNotBlank() }
                break
            }
        }
        val likeBtns = mutableListOf<JSONObject>()
        if (actionRoot != null) collectObjectsByKey(actionRoot, "likeButtonRenderer", likeBtns)
        for (lb in likeBtns) {
            val status = lb.optString("likeStatus")
            if (status == "LIKE") savedInLibrary = true
            likePid = lb.optJSONObject("target")?.optString("playlistId")?.takeIf { it.isNotBlank() } ?: likePid
        }

        val title = responsiveHeader?.optJSONObject("title").runsText()
            .ifBlank { detailHeader?.optJSONObject("title").runsText() }
            .ifBlank { immersiveHeader?.optJSONObject("title").runsText() }
        val subtitle = responsiveHeader?.optJSONObject("subtitle").runsText()
            .ifBlank { detailHeader?.optJSONObject("subtitle").runsText() }
            .ifBlank { immersiveHeader?.optJSONObject("subscriptionButton")?.optJSONObject("subscribeButtonRenderer")?.optJSONObject("subscriberCountText").runsText() }
        val description = responsiveHeader?.optJSONObject("description")?.optJSONObject("musicDescriptionShelfRenderer")?.optJSONObject("description").runsText()
            .ifBlank { detailHeader?.optJSONObject("description").runsText() }
            .ifBlank { immersiveHeader?.optJSONObject("description").runsText() }
        val rawThumb = (responsiveHeader?.optJSONObject("thumbnail")
            ?: detailHeader?.optJSONObject("thumbnail")
            ?: immersiveHeader?.optJSONObject("thumbnail"))
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?.bestThumb()

        val tracks = mutableListOf<MusicTrack>()
        val shelves = mutableListOf<MusicShelf>()
        val fallbackCredits = ArtistAlbumCredits(artistName = subtitle.substringAfter("•").trim().takeIf { it.isNotBlank() })

        val twoCol = root.optJSONObject("contents")?.optJSONObject("twoColumnBrowseResultsRenderer")
        val singleCol = root.optJSONObject("contents")?.optJSONObject("singleColumnBrowseResultsRenderer")
        val sections = twoCol?.optJSONObject("secondaryContents")?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")
            ?: singleCol?.optJSONArray("tabs")?.optJSONObject(0)?.optJSONObject("tabRenderer")?.optJSONObject("content")?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")

        if (sections != null) {
            for (i in 0 until sections.length()) {
                val sec = sections.optJSONObject(i) ?: continue
                val shelfObj = sec.optJSONObject("musicShelfRenderer")
                    ?: sec.optJSONObject("musicPlaylistShelfRenderer")
                if (shelfObj != null) {
                    val rows = shelfObj.optJSONArray("contents")
                    if (rows != null) {
                        for (j in 0 until rows.length()) {
                            val r = rows.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                            val t = parseResponsiveListItem(r, fallbackCredits, fallbackThumb = rawThumb)
                            if (t != null) tracks += t
                        }
                    }
                }
                sec.optJSONObject("musicCarouselShelfRenderer")?.let { parseCarouselShelf(it)?.let(shelves::add) }
            }
        }

        val radioEp = immersiveHeader?.optJSONObject("startRadioButton")?.optJSONObject("buttonRenderer")?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
            ?: findObjectByKey(root, "watchPlaylistEndpoint")
        val radioPlaylistId = radioEp?.optString("playlistId")?.takeIf { it.isNotBlank() }
        val radioVideoId = radioEp?.optString("videoId")?.takeIf { it.isNotBlank() } ?: tracks.firstOrNull()?.videoId

        return MusicDetailPage(
            title = title.ifBlank { "Collection" },
            subtitle = subtitle,
            description = description,
            thumbnailUrl = squareArtworkUrl(rawThumb),
            tracks = tracks,
            shelves = shelves,
            radioPlaylistId = radioPlaylistId,
            radioVideoId = radioVideoId,
            playlistId = headerPid ?: likePid ?: radioPlaylistId?.takeUnless { it.startsWith("RD") },
            isOwnedByUser = isOwned,
            isSavedInLibrary = savedInLibrary,
            saveFeedbackToken = saveFbToken,
            unsaveFeedbackToken = unsaveFbToken,
        )
    }

    private fun parseRadioPanelTracks(root: JSONObject): List<MusicTrack> {
        val out = LinkedHashMap<String, MusicTrack>()
        val panels = mutableListOf<JSONObject>()
        collectObjectsByKey(root, "playlistPanelVideoRenderer", panels)
        for (item in panels) {
            val vid = item.optString("videoId").takeIf { it.isNotBlank() } ?: continue
            val title = item.optJSONObject("title").runsText().takeIf { it.isNotBlank() } ?: continue
            val bylineRuns = item.optJSONObject("longBylineText")?.optJSONArray("runs")
                ?: item.optJSONObject("shortBylineText")?.optJSONArray("runs")
            val bylineParts = bylineRuns?.runsList().orEmpty()
            val artist = bylineParts.takeWhile { !it.contains("•") }.joinToString("").trim()
                .ifBlank { item.optJSONObject("shortBylineText").runsText().substringBefore(" • ").trim() }
                .ifBlank { "YouTube Music" }
            val durText = item.optJSONObject("lengthText").runsText().takeIf { DURATION_REGEX.matches(it) }
            val thumb = item.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.bestThumb()
            val (runArtistId, _, runAlbumId, runAlbumName) = extractIdsFromRuns(
                bylineRuns,
                item.optJSONObject("shortBylineText")?.optJSONArray("runs"),
            )
            val (menuAlbumId, menuAlbumName, menuArtistId) = extractAlbumAndArtistFromMenu(item.optJSONObject("menu"))
            val artistId = runArtistId ?: menuArtistId
            val albumId = runAlbumId ?: menuAlbumId
            val albumName = runAlbumName ?: menuAlbumName
            cacheSongMeta(vid, albumId, albumName, artistId, artist)
            out.putIfAbsent(
                vid,
                MusicTrack(
                    videoId = vid,
                    title = title,
                    artist = artist,
                    artistId = artistId,
                    album = albumName,
                    albumId = albumId,
                    durationText = durText,
                    durationSec = parseDurationSeconds(durText),
                    thumbnailUrl = squareArtworkUrl(thumb),
                    isVideo = bylineParts.any { it.contains("views", ignoreCase = true) },
                ),
            )
        }
        return out.values.toList()
    }

    private fun extractCollectionContinuation(root: JSONObject): String? {
        val twoCol = root.optJSONObject("contents")?.optJSONObject("twoColumnBrowseResultsRenderer")
        val secCont = twoCol?.optJSONObject("secondaryContents")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")
            ?.optJSONObject(0)
        val shelf = secCont?.optJSONObject("musicPlaylistShelfRenderer")
            ?: secCont?.optJSONObject("musicShelfRenderer")
            ?: findObjectByKey(root, "musicPlaylistShelfRenderer")
            ?: findObjectByKey(root, "musicPlaylistShelfContinuation")
        return shelf?.optJSONArray("continuations")
            ?.optJSONObject(0)
            ?.optJSONObject("nextContinuationData")
            ?.optString("continuation")
            ?.takeIf { it.isNotBlank() }
            ?: findObjectByKey(root, "nextContinuationData")?.optString("continuation")?.takeIf { it.isNotBlank() }
    }

    private fun parseArtistPageResponse(
        root: JSONObject,
        browseId: String,
        nameHint: String,
        thumbHint: String?,
    ): MusicArtistPage {
        val headerObj = root.optJSONObject("header")
        val immersive = headerObj?.optJSONObject("musicImmersiveHeaderRenderer")
            ?: findObjectByKey(root, "musicImmersiveHeaderRenderer")
        val visual = headerObj?.optJSONObject("musicVisualHeaderRenderer")
            ?: findObjectByKey(root, "musicVisualHeaderRenderer")
        val responsive = headerObj?.optJSONObject("musicResponsiveHeaderRenderer")
            ?: findObjectByKey(root, "musicResponsiveHeaderRenderer")

        val activeHeader = immersive ?: visual ?: responsive
        val name = activeHeader?.optJSONObject("title").runsText().ifBlank { nameHint }.ifBlank { "Artist" }
        val subCount = immersive?.optJSONObject("subscriptionButton")
            ?.optJSONObject("subscribeButtonRenderer")
            ?.optJSONObject("subscriberCountText")
            .runsText()
            .ifBlank { activeHeader?.optJSONObject("subtitle").runsText() }
        val monthly = immersive?.optJSONObject("monthlyListenerCount").runsText()
        val subscriberText = listOf(monthly, subCount).filter { it.isNotBlank() }.distinct().joinToString(" · ")
        val description = findObjectByKey(root, "musicDescriptionShelfRenderer")
            ?.optJSONObject("description").runsText()
            .ifBlank { immersive?.optJSONObject("description").runsText() }

        val rawThumb = (immersive?.optJSONObject("thumbnail")
            ?: visual?.optJSONObject("foregroundThumbnail")
            ?: visual?.optJSONObject("thumbnail")
            ?: responsive?.optJSONObject("thumbnail"))
            ?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.optJSONArray("thumbnails")
            ?.bestThumb()

        val radioEp = immersive?.optJSONObject("startRadioButton")?.optJSONObject("buttonRenderer")
            ?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
        val playEp = immersive?.optJSONObject("playButton")?.optJSONObject("buttonRenderer")
            ?.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")

        val topSongs = mutableListOf<MusicTrack>()
        val shelves = mutableListOf<MusicShelf>()
        val credit = ArtistAlbumCredits(artistName = name)
        val sections = root.optJSONObject("contents")
            ?.optJSONObject("singleColumnBrowseResultsRenderer")
            ?.optJSONArray("tabs")
            ?.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("sectionListRenderer")
            ?.optJSONArray("contents")

        if (sections != null) {
            for (i in 0 until sections.length()) {
                val sec = sections.optJSONObject(i) ?: continue
                sec.optJSONObject("musicShelfRenderer")?.let { shelf ->
                    val rows = shelf.optJSONArray("contents")
                    if (rows != null) {
                        for (j in 0 until rows.length()) {
                            val r = rows.optJSONObject(j)?.optJSONObject("musicResponsiveListItemRenderer") ?: continue
                            parseResponsiveListItem(r, credit, fallbackThumb = rawThumb)?.let(topSongs::add)
                        }
                    }
                }
                sec.optJSONObject("musicCarouselShelfRenderer")?.let { carousel ->
                    parseCarouselShelf(carousel)?.let(shelves::add)
                }
            }
        }

        return MusicArtistPage(
            browseId = browseId,
            name = name,
            subscriberText = subscriberText,
            description = description,
            thumbnailUrl = upgradeArtworkUrl(rawThumb ?: thumbHint, 1200).takeIf { it.isNotBlank() },
            topSongs = topSongs,
            shelves = shelves,
            radioPlaylistId = radioEp?.optString("playlistId")?.takeIf { it.isNotBlank() },
            radioVideoId = radioEp?.optString("videoId")?.takeIf { it.isNotBlank() } ?: topSongs.firstOrNull()?.videoId,
            shufflePlaylistId = playEp?.optString("playlistId")?.takeIf { it.isNotBlank() },
            shuffleVideoId = playEp?.optString("videoId")?.takeIf { it.isNotBlank() } ?: topSongs.firstOrNull()?.videoId,
        )
    }

    private fun parseTwoRowItem(r: JSONObject): MusicShelfItem? {
        val title = r.optJSONObject("title").runsText().takeIf { it.isNotBlank() } ?: return null
        val subtitle = r.optJSONObject("subtitle").runsText()
        val thumb = r.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.bestThumb()
        val nav = r.optJSONObject("navigationEndpoint")
        val overlayPlayNav = r.optJSONObject("thumbnailOverlay")
            ?.optJSONObject("musicItemThumbnailOverlayRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicPlayButtonRenderer")
            ?.optJSONObject("playNavigationEndpoint")

        val watchEp = nav?.optJSONObject("watchEndpoint") ?: overlayPlayNav?.optJSONObject("watchEndpoint")
        val watchPlaylistEp = nav?.optJSONObject("watchPlaylistEndpoint") ?: overlayPlayNav?.optJSONObject("watchPlaylistEndpoint")
        val browseEp = nav?.optJSONObject("browseEndpoint")

        val videoId = watchEp?.optString("videoId")?.takeIf { it.isNotBlank() }
        val playlistId = watchEp?.optString("playlistId")?.takeIf { it.isNotBlank() }
            ?: watchPlaylistEp?.optString("playlistId")?.takeIf { it.isNotBlank() }
        val browseId = browseEp?.optString("browseId")?.takeIf { it.isNotBlank() }
        val params = browseEp?.optString("params")?.takeIf { it.isNotBlank() }
            ?: watchPlaylistEp?.optString("params")?.takeIf { it.isNotBlank() }
            ?: watchEp?.optString("params")?.takeIf { it.isNotBlank() }

        // Handle BitChord's `MPED<videoId>` non-music upload trick safely
        val resolvedVideoId = videoId ?: browseId?.takeIf { it.startsWith("MPED") }?.removePrefix("MPED")
        val resolvedBrowseId = browseId?.takeUnless { it.startsWith("MPED") }

        val pageType = browseEp?.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType").orEmpty()

        val isArtist = pageType == "MUSIC_PAGE_TYPE_ARTIST" || resolvedBrowseId?.startsWith("UC") == true
        val isAlbum = pageType == "MUSIC_PAGE_TYPE_ALBUM" || resolvedBrowseId?.startsWith("MPRE") == true
        val isPodcast = pageType.contains("PODCAST", ignoreCase = true) || resolvedBrowseId?.startsWith("MPSP") == true
        val isSongAutoRadio = playlistId?.startsWith("RDAMVM") == true && watchPlaylistEp == null && resolvedBrowseId == null
        val isCollectionPlaylist = !isSongAutoRadio && (
            watchPlaylistEp != null ||
                pageType == "MUSIC_PAGE_TYPE_PLAYLIST" ||
                resolvedBrowseId?.startsWith("VL") == true ||
                resolvedBrowseId?.startsWith("PL") == true ||
                resolvedBrowseId?.startsWith("OLAK") == true ||
                playlistId != null ||
                isPodcast
            )
        val isMixId = !isSongAutoRadio && (
            playlistId?.startsWith("RD") == true ||
                playlistId?.startsWith("RDTMAK") == true ||
                resolvedBrowseId?.startsWith("VLRD") == true
            )
        val isPlaylist = !isArtist && !isAlbum && isCollectionPlaylist

        val colType = when {
            isAlbum -> MusicCollectionType.ALBUM
            isPodcast -> MusicCollectionType.PODCAST
            isMixId -> MusicCollectionType.MIX
            isPlaylist && resolvedBrowseId == null && playlistId != null -> MusicCollectionType.STATION
            isPlaylist -> MusicCollectionType.PLAYLIST
            else -> null
        }
        val aspectRatio = r.optString("aspectRatio")
        val isVideoAspect = aspectRatio.contains("16_9", ignoreCase = true) || aspectRatio.contains("RECTANGLE", ignoreCase = true)
        val isVideo = resolvedVideoId != null && !isAlbum && !isPlaylist && !isArtist &&
            (isVideoAspect || subtitle.contains("views", ignoreCase = true) || subtitle.startsWith("video", ignoreCase = true))

        val (subArtistId, _, subAlbumId, subAlbumName) = extractIdsFromRuns(
            r.optJSONObject("subtitle")?.optJSONArray("runs"),
        )
        val (menuAlbumId, menuAlbumName, menuArtistId) = extractAlbumAndArtistFromMenu(r.optJSONObject("menu"))
        val itemArtistId = subArtistId ?: menuArtistId
        val itemAlbumId = subAlbumId ?: menuAlbumId
        val itemAlbumName = subAlbumName ?: menuAlbumName
        if (resolvedVideoId != null && !isAlbum && !isPlaylist && !isArtist) {
            cacheSongMeta(resolvedVideoId, itemAlbumId, itemAlbumName, itemArtistId, subtitle.substringBefore(" • "))
        }

        val finalId = resolvedBrowseId ?: playlistId ?: resolvedVideoId ?: title
        if (resolvedVideoId == null && resolvedBrowseId == null && playlistId == null) return null

        val resolvedThumb = if (isVideoAspect && thumb != null && !thumb.contains("i.ytimg.com", ignoreCase = true)) {
            thumb
        } else {
            squareArtworkUrl(thumb)
        }

        return MusicShelfItem(
            id = finalId,
            title = title,
            subtitle = subtitle,
            thumbnailUrl = resolvedThumb,
            browseId = resolvedBrowseId,
            params = params,
            videoId = resolvedVideoId,
            playlistId = playlistId,
            isArtist = isArtist,
            isAlbum = isAlbum,
            isPlaylist = isPlaylist,
            isVideo = isVideo,
            collectionType = colType,
            artistId = itemArtistId,
            albumName = itemAlbumName,
            albumId = itemAlbumId,
        )
    }

    private fun parseResponsiveBrowseItem(r: JSONObject): MusicShelfItem? {
        val cols = r.optJSONArray("flexColumns") ?: return null
        val title = cols.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text").runsText().takeIf { it.isNotBlank() } ?: return null
        val subtitle = cols.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text").runsText()
        val nav = r.optJSONObject("navigationEndpoint") ?: return null
        val browseEp = nav.optJSONObject("browseEndpoint")
        val watchPlEp = nav.optJSONObject("watchPlaylistEndpoint")
            ?: r.optJSONObject("overlay")
                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("musicPlayButtonRenderer")
                ?.optJSONObject("playNavigationEndpoint")
                ?.optJSONObject("watchPlaylistEndpoint")
        val browseId = browseEp?.optString("browseId")?.takeIf { it.isNotBlank() }
        val playlistId = watchPlEp?.optString("playlistId")?.takeIf { it.isNotBlank() }
        if (browseId == null && playlistId == null) return null
        val params = browseEp?.optString("params")?.takeIf { it.isNotBlank() }
            ?: watchPlEp?.optString("params")?.takeIf { it.isNotBlank() }
        val pageType = browseEp?.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType").orEmpty()
        val thumb = r.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.bestThumb()
        val isArtist = pageType == "MUSIC_PAGE_TYPE_ARTIST" || browseId?.startsWith("UC") == true
        val isAlbum = pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId?.startsWith("MPRE") == true
        val isPodcast = pageType.contains("PODCAST", ignoreCase = true) || browseId?.startsWith("MPSP") == true
        val isMix = playlistId?.startsWith("RD") == true || browseId?.startsWith("VLRD") == true
        val isPlaylist = !isArtist && !isAlbum && (
            pageType == "MUSIC_PAGE_TYPE_PLAYLIST" ||
                browseId?.startsWith("VL") == true ||
                browseId?.startsWith("PL") == true ||
                browseId?.startsWith("OLAK") == true ||
                playlistId != null ||
                isPodcast
            )
        val colType = when {
            isAlbum -> MusicCollectionType.ALBUM
            isPodcast -> MusicCollectionType.PODCAST
            isMix -> MusicCollectionType.MIX
            isPlaylist -> MusicCollectionType.PLAYLIST
            else -> null
        }
        return MusicShelfItem(
            id = browseId ?: playlistId ?: title,
            title = title,
            subtitle = subtitle,
            thumbnailUrl = upgradeArtworkUrl(thumb, 320).ifBlank { squareArtworkUrl(thumb) },
            browseId = browseId,
            playlistId = playlistId,
            params = params,
            isArtist = isArtist,
            isAlbum = isAlbum,
            isPlaylist = isPlaylist,
            collectionType = colType,
        )
    }

    private data class ArtistAlbumCredits(val artistName: String? = null)

    private fun parseResponsiveListItem(
        r: JSONObject,
        fallback: ArtistAlbumCredits = ArtistAlbumCredits(),
        fallbackThumb: String? = null,
    ): MusicTrack? {
        val videoId = r.optJSONObject("playlistItemData")?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: r.optJSONObject("overlay")
                ?.optJSONObject("musicItemThumbnailOverlayRenderer")
                ?.optJSONObject("content")
                ?.optJSONObject("musicPlayButtonRenderer")
                ?.optJSONObject("playNavigationEndpoint")
                ?.optJSONObject("watchEndpoint")
                ?.optString("videoId")?.takeIf { it.isNotBlank() }
            ?: return null

        val cols = r.optJSONArray("flexColumns") ?: return null
        val title = cols.optJSONObject(0)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text").runsText().takeIf { it.isNotBlank() } ?: return null

        val subtitleRuns = cols.optJSONObject(1)
            ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
            ?.optJSONObject("text")
            ?.optJSONArray("runs")
        val subtitle = subtitleRuns.fullText()
        val parts = subtitle.split(" • ").map { it.trim() }.filter { it.isNotBlank() }

        val durationText = parts.lastOrNull()?.takeIf { DURATION_REGEX.matches(it) }
            ?: r.optJSONArray("fixedColumns")?.optJSONObject(0)
                ?.optJSONObject("musicResponsiveListItemFixedColumnRenderer")
                ?.optJSONObject("text").runsText().takeIf { DURATION_REGEX.matches(it) }

        val typeWords = setOf("song", "video", "episode", "podcast")
        val rowType = parts.firstOrNull()?.lowercase(Locale.ROOT)?.takeIf { it in typeWords }
        var artistId: String? = null
        var albumId: String? = null
        var albumName: String? = null
        val linkedArtists = mutableListOf<String>()

        for (cIdx in 0 until cols.length()) {
            val colRuns = cols.optJSONObject(cIdx)
                ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
                ?.optJSONObject("text")
                ?.optJSONArray("runs") ?: continue
            for (i in 0 until colRuns.length()) {
                val run = colRuns.optJSONObject(i) ?: continue
                val txt = run.optString("text").trim()
                val ep = run.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
                val bid = ep.optString("browseId").takeIf { it.isNotBlank() } ?: continue
                val pageType = ep.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType").orEmpty()
                if (pageType == "MUSIC_PAGE_TYPE_ARTIST" || bid.startsWith("UC")) {
                    if (artistId == null) artistId = bid
                    if (cIdx > 0 && txt.isNotBlank() && txt !in linkedArtists) linkedArtists += txt
                } else if (pageType == "MUSIC_PAGE_TYPE_ALBUM" || bid.startsWith("MPRE")) {
                    if (albumId == null) {
                        albumId = bid
                        albumName = txt.takeIf { it.isNotBlank() }
                    }
                }
            }
        }
        val (menuAlbumId, menuAlbumName, menuArtistId) = extractAlbumAndArtistFromMenu(r.optJSONObject("menu"))
        if (albumId == null) albumId = menuAlbumId
        if (albumName == null) albumName = menuAlbumName
        if (artistId == null) artistId = menuArtistId

        val cleanArtist = linkedArtists.joinToString(", ").takeIf { it.isNotBlank() }
            ?: parts.firstOrNull {
                it.lowercase(Locale.ROOT) !in typeWords &&
                    !DURATION_REGEX.matches(it) &&
                    !it.endsWith("plays", ignoreCase = true) &&
                    !it.endsWith("views", ignoreCase = true)
            }
            ?: fallback.artistName
            ?: "YouTube Music"

        val thumbs = r.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumbUrl = squareArtworkUrl(thumbs?.bestThumb() ?: fallbackThumb)

        val badges = r.optJSONArray("badges")
        var isExplicit = false
        if (badges != null) {
            for (b in 0 until badges.length()) {
                val icon = badges.optJSONObject(b)
                    ?.optJSONObject("musicInlineBadgeRenderer")
                    ?.optJSONObject("icon")
                    ?.optString("iconType")
                if (icon == "MUSIC_EXPLICIT_BADGE") isExplicit = true
            }
        }

        val itemData = r.optJSONObject("playlistItemData")
        val setVideoId = itemData?.optString("playlistSetVideoId")?.takeIf { it.isNotBlank() }
            ?: run {
                val menuActions = mutableListOf<JSONObject>()
                r.optJSONObject("menu")?.let { collectObjectsByKey(it, "playlistEditEndpoint", menuActions) }
                menuActions.firstNotNullOfOrNull { ep ->
                    val arr = ep.optJSONArray("actions") ?: return@firstNotNullOfOrNull null
                    (0 until arr.length()).firstNotNullOfOrNull { idx ->
                        arr.optJSONObject(idx)?.optString("setVideoId")?.takeIf { it.isNotBlank() }
                    }
                }
            }

        cacheSongMeta(videoId, albumId, albumName, artistId, cleanArtist)
        return MusicTrack(
            videoId = videoId,
            title = title,
            artist = cleanArtist,
            artistId = artistId,
            album = albumName,
            albumId = albumId,
            durationText = durationText,
            durationSec = parseDurationSeconds(durationText),
            thumbnailUrl = thumbUrl,
            isVideo = rowType == "video",
            isExplicit = isExplicit,
            setVideoId = setVideoId,
        )
    }

    private data class RunBrowseIds(
        val artistId: String? = null,
        val artistName: String? = null,
        val albumId: String? = null,
        val albumName: String? = null,
    )

    private fun extractIdsFromRuns(vararg runArrays: JSONArray?): RunBrowseIds {
        var artistId: String? = null
        var artistName: String? = null
        var albumId: String? = null
        var albumName: String? = null
        for (runs in runArrays) {
            if (runs == null) continue
            for (i in 0 until runs.length()) {
                val run = runs.optJSONObject(i) ?: continue
                val txt = run.optString("text").trim()
                val ep = run.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
                val bid = ep.optString("browseId").takeIf { it.isNotBlank() } ?: continue
                val pageType = ep.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType").orEmpty()
                if (pageType == "MUSIC_PAGE_TYPE_ARTIST" || bid.startsWith("UC")) {
                    if (artistId == null) {
                        artistId = bid
                        artistName = txt.takeIf { it.isNotBlank() }
                    }
                } else if (pageType == "MUSIC_PAGE_TYPE_ALBUM" || bid.startsWith("MPRE")) {
                    if (albumId == null) {
                        albumId = bid
                        albumName = txt.takeIf { it.isNotBlank() }
                    }
                }
            }
        }
        return RunBrowseIds(artistId = artistId, artistName = artistName, albumId = albumId, albumName = albumName)
    }

    private fun extractAlbumAndArtistFromMenu(menuRoot: JSONObject?): Triple<String?, String?, String?> {
        if (menuRoot == null) return Triple(null, null, null)
        val navItems = mutableListOf<JSONObject>()
        collectObjectsByKey(menuRoot, "menuNavigationItemRenderer", navItems)
        var albumId: String? = null
        var albumName: String? = null
        var artistId: String? = null
        for (navItem in navItems) {
            val ep = navItem.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
            val bid = ep.optString("browseId").takeIf { it.isNotBlank() } ?: continue
            val pageType = ep.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType").orEmpty()
            val iconType = navItem.optJSONObject("icon")?.optString("iconType").orEmpty()
            val label = navItem.optJSONObject("text").runsText().trim()
            if (pageType == "MUSIC_PAGE_TYPE_ALBUM" || bid.startsWith("MPRE") || iconType == "ALBUM") {
                if (albumId == null) {
                    albumId = bid
                    albumName = label.takeIf {
                        it.isNotBlank() &&
                            !it.equals("Go to album", ignoreCase = true) &&
                            !it.equals("View album", ignoreCase = true)
                    }
                }
            } else if (pageType == "MUSIC_PAGE_TYPE_ARTIST" || bid.startsWith("UC") || iconType == "ARTIST") {
                if (artistId == null) artistId = bid
            }
        }
        return Triple(albumId, albumName, artistId)
    }

    private fun findLyricsBrowseId(nextResp: JSONObject): String? {
        val tabs = nextResp.optJSONObject("contents")
            ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
            ?.optJSONObject("tabbedRenderer")
            ?.optJSONObject("watchNextTabbedResultsRenderer")
            ?.optJSONArray("tabs")
            ?: return null
        for (i in 0 until tabs.length()) {
            val tab = tabs.optJSONObject(i)?.optJSONObject("tabRenderer") ?: continue
            val ep = tab.optJSONObject("endpoint")?.optJSONObject("browseEndpoint") ?: continue
            val bid = ep.optString("browseId").takeIf { it.isNotBlank() } ?: continue
            val pageType = ep.optJSONObject("browseEndpointContextSupportedConfigs")
                ?.optJSONObject("browseEndpointContextMusicConfig")
                ?.optString("pageType")
            if (bid.startsWith("MPLYt") || pageType == "MUSIC_PAGE_TYPE_TRACK_LYRICS") return bid
        }
        return null
    }

    private fun parseAndroidMusicLyrics(browseResp: JSONObject): Pair<List<MusicTimedLyricLine>, String?>? {
        val timedModel = findObjectByKey(browseResp, "timedLyricsModel")
        val timedArray = timedModel?.optJSONObject("lyricsData")?.optJSONArray("timedLyricsData")
        val credit = timedModel?.optJSONObject("lyricsData")?.optString("sourceMessage")?.takeIf { it.isNotBlank() }
        if (timedArray != null && timedArray.length() > 0) {
            val out = mutableListOf<MusicTimedLyricLine>()
            for (i in 0 until timedArray.length()) {
                val row = timedArray.optJSONObject(i) ?: continue
                val text = row.optString("lyricLine").trim()
                if (text.isBlank()) continue
                val range = row.optJSONObject("cueRange") ?: continue
                val startMs = range.optString("startTimeMilliseconds").toLongOrNull()
                    ?: range.optLong("startTimeMilliseconds", -1L)
                val endMs = range.optString("endTimeMilliseconds").toLongOrNull()
                    ?: range.optLong("endTimeMilliseconds", startMs + 3_000L)
                if (startMs >= 0L) out += MusicTimedLyricLine(startMs, maxOf(endMs, startMs + 500L), text)
            }
            if (out.isNotEmpty()) return out to credit
        }
        val shelf = findObjectByKey(browseResp, "musicDescriptionShelfRenderer") ?: return null
        val plainText = shelf.optJSONObject("description").runsText().trim()
        if (plainText.isBlank()) return null
        val footer = shelf.optJSONObject("footer").runsText().takeIf { it.isNotBlank() }
        val lines = plainText.lines().map { it.trim() }.filter { it.isNotBlank() }
            .map { MusicTimedLyricLine(-1L, -1L, it) }
        return if (lines.isNotEmpty()) lines to footer else null
    }

    private fun JSONObject?.runsText(): String {
        if (this == null) return ""
        optString("simpleText").takeIf { it.isNotBlank() }?.let { return it }
        return optJSONArray("runs").fullText()
    }

    private fun JSONArray?.fullText(): String {
        if (this == null) return ""
        return buildString {
            for (i in 0 until length()) {
                append(optJSONObject(i)?.optString("text").orEmpty())
            }
        }
    }

    private fun JSONArray.runsList(): List<String> = buildList {
        for (i in 0 until length()) {
            val t = optJSONObject(i)?.optString("text")?.trim().orEmpty()
            if (t.isNotEmpty()) add(t)
        }
    }

    private fun JSONArray?.bestThumb(): String? {
        if (this == null || length() == 0) return null
        var best: String? = null
        var maxScore = -1
        for (i in 0 until length()) {
            val t = optJSONObject(i) ?: continue
            val u = t.optString("url").takeIf { it.isNotBlank() } ?: continue
            val score = t.optInt("width", 0) * t.optInt("height", 0)
            if (score >= maxScore) {
                maxScore = score
                best = u
            }
        }
        return best
    }

    private fun findObjectByKey(root: Any?, key: String): JSONObject? {
        when (root) {
            is JSONObject -> {
                root.optJSONObject(key)?.let { return it }
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    findObjectByKey(root.opt(k), key)?.let { return it }
                }
            }
            is JSONArray -> {
                for (i in 0 until root.length()) {
                    findObjectByKey(root.opt(i), key)?.let { return it }
                }
            }
        }
        return null
    }

    private fun collectObjectsByKey(root: Any?, key: String, out: MutableList<JSONObject>) {
        when (root) {
            is JSONObject -> {
                root.optJSONObject(key)?.let(out::add)
                val keys = root.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    collectObjectsByKey(root.opt(k), key, out)
                }
            }
            is JSONArray -> {
                for (i in 0 until root.length()) {
                    collectObjectsByKey(root.opt(i), key, out)
                }
            }
        }
    }

    private fun parseDurationSeconds(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val parts = text.split(":").mapNotNull { it.trim().toLongOrNull() }
        return when (parts.size) {
            2 -> parts[0] * 60L + parts[1]
            3 -> parts[0] * 3600L + parts[1] * 60L + parts[2]
            else -> 0L
        }
    }
}
