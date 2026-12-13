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
) {
    fun toTrack(): MusicTrack? {
        val vid = videoId ?: return null
        return MusicTrack(
            videoId = vid,
            title = title,
            artist = subtitle.substringBefore(" • ").ifBlank { subtitle },
            thumbnailUrl = thumbnailUrl,
            isVideo = isVideo,
        )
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
)

@Immutable
data class MusicMoodChip(
    val title: String,
    val browseId: String,
    val params: String? = null,
)

@Immutable
data class MusicHomePage(
    val chips: List<MusicMoodChip>,
    val shelves: List<MusicShelf>,
    val continuation: String? = null,
)

@Immutable
data class MusicSearchResult(
    val tracks: List<MusicTrack>,
    val items: List<MusicShelfItem>,
    val continuation: String? = null,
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
)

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
        .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var cachedWebRemixVersion: String = DEFAULT_WEB_REMIX_VERSION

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
    private fun currentRegion(): String = Locale.getDefault().country.ifBlank { "US" }
    private fun acceptLanguageHeader(): String {
        val tag = Locale.getDefault().toLanguageTag().ifBlank { "en-US" }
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
        val ctx = JSONObject().put(
            "client",
            JSONObject().apply {
                put("clientName", "WEB_REMIX")
                put("clientVersion", version)
                put("hl", currentLang())
                put("gl", currentRegion())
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
            }
        }

        client.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IOException("YT Music $endpoint HTTP ${resp.code}")
            }
            val parsed = JSONObject(raw)
            parsed.optJSONObject("responseContext")?.optString("visitorData")?.takeIf { it.isNotBlank() }?.let {
                if (guestVisitorData.isNullOrBlank()) guestVisitorData = it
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

        val chipCloud = sectionList?.optJSONObject("header")
            ?.optJSONObject("chipCloudRenderer")
            ?.optJSONArray("chips")
        if (chipCloud != null) {
            for (i in 0 until chipCloud.length()) {
                val chip = chipCloud.optJSONObject(i)?.optJSONObject("chipCloudChipRenderer") ?: continue
                val label = chip.optJSONObject("text").runsText()
                val ep = chip.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
                val bid = ep.optString("browseId").takeIf { it.isNotBlank() } ?: continue
                val p = ep.optString("params").takeIf { it.isNotBlank() }
                if (label.isNotBlank()) chips += MusicMoodChip(label, bid, p)
            }
        }

        val sections = sectionList?.optJSONArray("contents")
            ?: root.optJSONObject("continuationContents")?.optJSONObject("sectionListContinuation")?.optJSONArray("contents")

        if (sections != null) {
            for (i in 0 until sections.length()) {
                val obj = sections.optJSONObject(i) ?: continue
                obj.optJSONObject("musicCarouselShelfRenderer")?.let { parseCarouselShelf(it)?.let(shelves::add) }
                obj.optJSONObject("musicShelfRenderer")?.let { parsePlainShelf(it)?.let(shelves::add) }
            }
        }

        val contToken = sectionList?.optJSONArray("continuations")
            ?.optJSONObject(0)
            ?.optJSONObject("nextContinuationData")
            ?.optString("continuation")
            ?.takeIf { it.isNotBlank() }
            ?: root.optJSONObject("continuationContents")
                ?.optJSONObject("sectionListContinuation")
                ?.optJSONArray("continuations")
                ?.optJSONObject(0)
                ?.optJSONObject("nextContinuationData")
                ?.optString("continuation")
                ?.takeIf { it.isNotBlank() }

        return MusicHomePage(chips = chips, shelves = shelves, continuation = contToken)
    }

    private fun parseCarouselShelf(carousel: JSONObject): MusicShelf? {
        val header = carousel.optJSONObject("header")?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
        val title = header?.optJSONObject("title").runsText().ifBlank { "Listen again" }
        val strapline = header?.optJSONObject("strapline").runsText()
        val moreEp = header?.optJSONObject("moreContentButton")?.optJSONObject("buttonRenderer")
            ?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
        val contents = carousel.optJSONArray("contents") ?: return null
        val tracks = mutableListOf<MusicTrack>()
        val items = mutableListOf<MusicShelfItem>()

        for (i in 0 until contents.length()) {
            val entry = contents.optJSONObject(i) ?: continue
            entry.optJSONObject("musicResponsiveListItemRenderer")?.let { r ->
                parseResponsiveListItem(r)?.let { track ->
                    tracks += track
                    items += MusicShelfItem(
                        id = track.videoId,
                        title = track.title,
                        subtitle = track.artist,
                        thumbnailUrl = track.thumbnailUrl,
                        videoId = track.videoId,
                        isVideo = track.isVideo,
                    )
                }
            }
            entry.optJSONObject("musicTwoRowItemRenderer")?.let { r ->
                parseTwoRowItem(r)?.let { item ->
                    items += item
                    if (item.videoId != null && !item.isAlbum && !item.isPlaylist && !item.isArtist) {
                        tracks += MusicTrack(
                            videoId = item.videoId,
                            title = item.title,
                            artist = item.subtitle.substringBefore(" • ").ifBlank { item.subtitle },
                            thumbnailUrl = item.thumbnailUrl,
                            isVideo = item.isVideo,
                        )
                    }
                }
            }
        }
        if (tracks.isEmpty() && items.isEmpty()) return null
        val quickPicks = title.contains("quick pick", ignoreCase = true) ||
            (tracks.size >= 4 && items.all { it.videoId != null && !it.isAlbum && !it.isPlaylist })
        return MusicShelf(
            title = title,
            subtitle = strapline,
            tracks = tracks,
            items = items,
            isQuickPicks = quickPicks,
            browseId = moreEp?.optString("browseId")?.takeIf { it.isNotBlank() },
            params = moreEp?.optString("params")?.takeIf { it.isNotBlank() },
        )
    }

    private fun parsePlainShelf(shelf: JSONObject): MusicShelf? {
        val title = shelf.optJSONObject("title").runsText().ifBlank { "Tracks" }
        val contents = shelf.optJSONArray("contents") ?: return null
        val tracks = mutableListOf<MusicTrack>()
        val items = mutableListOf<MusicShelfItem>()
        for (i in 0 until contents.length()) {
            val entry = contents.optJSONObject(i) ?: continue
            val track = entry.optJSONObject("musicResponsiveListItemRenderer")?.let(::parseResponsiveListItem) ?: continue
            tracks += track
            items += MusicShelfItem(
                id = track.videoId,
                title = track.title,
                subtitle = track.artist,
                thumbnailUrl = track.thumbnailUrl,
                videoId = track.videoId,
                isVideo = track.isVideo,
            )
        }
        if (tracks.isEmpty()) return null
        return MusicShelf(title = title, tracks = tracks, items = items, isQuickPicks = true)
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
        val responsiveHeader = headerObj?.optJSONObject("musicResponsiveHeaderRenderer")
            ?: findObjectByKey(root, "musicResponsiveHeaderRenderer")
        val detailHeader = headerObj?.optJSONObject("musicDetailHeaderRenderer")
        val immersiveHeader = headerObj?.optJSONObject("musicImmersiveHeaderRenderer")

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
        )
    }

    private fun parseRadioPanelTracks(root: JSONObject): List<MusicTrack> {
        val out = mutableListOf<MusicTrack>()
        val tabs = root.optJSONObject("contents")
            ?.optJSONObject("singleColumnMusicWatchNextResultsRenderer")
            ?.optJSONObject("tabbedRenderer")
            ?.optJSONObject("watchNextTabbedResultsRenderer")
            ?.optJSONArray("tabs")
            ?: return out

        val contents = tabs.optJSONObject(0)
            ?.optJSONObject("tabRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("musicQueueRenderer")
            ?.optJSONObject("content")
            ?.optJSONObject("playlistPanelRenderer")
            ?.optJSONArray("contents")
            ?: return out

        for (i in 0 until contents.length()) {
            val item = contents.optJSONObject(i)?.optJSONObject("playlistPanelVideoRenderer") ?: continue
            val vid = item.optString("videoId").takeIf { it.isNotBlank() } ?: continue
            val title = item.optJSONObject("title").runsText().takeIf { it.isNotBlank() } ?: continue
            val longBylineRuns = item.optJSONObject("longBylineText")?.optJSONArray("runs")
                ?: item.optJSONObject("shortBylineText")?.optJSONArray("runs")
            val artist = longBylineRuns?.runsList()?.firstOrNull { !DURATION_REGEX.matches(it) && it != " • " }
                ?: item.optJSONObject("shortBylineText").runsText().ifBlank { "YouTube Music" }
            val durText = item.optJSONObject("lengthText").runsText().takeIf { DURATION_REGEX.matches(it) }
            val thumb = item.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.bestThumb()
            out += MusicTrack(
                videoId = vid,
                title = title,
                artist = artist,
                durationText = durText,
                durationSec = parseDurationSeconds(durText),
                thumbnailUrl = squareArtworkUrl(thumb),
            )
        }
        return out
    }

    private fun parseTwoRowItem(r: JSONObject): MusicShelfItem? {
        val title = r.optJSONObject("title").runsText().takeIf { it.isNotBlank() } ?: return null
        val subtitle = r.optJSONObject("subtitle").runsText()
        val thumb = r.optJSONObject("thumbnailRenderer")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.bestThumb()
        val nav = r.optJSONObject("navigationEndpoint")
        val watchEp = nav?.optJSONObject("watchEndpoint")
        val watchPlaylistEp = nav?.optJSONObject("watchPlaylistEndpoint")
        val browseEp = nav?.optJSONObject("browseEndpoint")
        val videoId = watchEp?.optString("videoId")?.takeIf { it.isNotBlank() }
        val playlistId = watchEp?.optString("playlistId")?.takeIf { it.isNotBlank() }
            ?: watchPlaylistEp?.optString("playlistId")?.takeIf { it.isNotBlank() }
        val browseId = browseEp?.optString("browseId")?.takeIf { it.isNotBlank() }
        val params = browseEp?.optString("params")?.takeIf { it.isNotBlank() }
        val pageType = browseEp?.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType").orEmpty()
        val isArtist = pageType == "MUSIC_PAGE_TYPE_ARTIST" || browseId?.startsWith("UC") == true
        val isAlbum = pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId?.startsWith("MPRE") == true
        val isPlaylist = pageType == "MUSIC_PAGE_TYPE_PLAYLIST" || browseId?.startsWith("VL") == true || playlistId != null
        val isVideo = videoId != null && !isAlbum && !isPlaylist && subtitle.contains("views", ignoreCase = true)

        val finalId = videoId ?: browseId ?: playlistId ?: title
        if (videoId == null && browseId == null && playlistId == null) return null

        return MusicShelfItem(
            id = finalId,
            title = title,
            subtitle = subtitle,
            thumbnailUrl = squareArtworkUrl(thumb),
            browseId = browseId,
            params = params,
            videoId = videoId,
            playlistId = playlistId,
            isArtist = isArtist,
            isAlbum = isAlbum,
            isPlaylist = isPlaylist,
            isVideo = isVideo,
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
        val nav = r.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: return null
        val browseId = nav.optString("browseId").takeIf { it.isNotBlank() } ?: return null
        val params = nav.optString("params").takeIf { it.isNotBlank() }
        val pageType = nav.optJSONObject("browseEndpointContextSupportedConfigs")
            ?.optJSONObject("browseEndpointContextMusicConfig")
            ?.optString("pageType").orEmpty()
        val thumb = r.optJSONObject("thumbnail")?.optJSONObject("musicThumbnailRenderer")
            ?.optJSONObject("thumbnail")?.optJSONArray("thumbnails")?.bestThumb()
        return MusicShelfItem(
            id = browseId,
            title = title,
            subtitle = subtitle,
            thumbnailUrl = squareArtworkUrl(thumb),
            browseId = browseId,
            params = params,
            isArtist = pageType == "MUSIC_PAGE_TYPE_ARTIST" || browseId.startsWith("UC"),
            isAlbum = pageType == "MUSIC_PAGE_TYPE_ALBUM" || browseId.startsWith("MPRE"),
            isPlaylist = pageType == "MUSIC_PAGE_TYPE_PLAYLIST" || browseId.startsWith("VL"),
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

        if (subtitleRuns != null) {
            for (i in 0 until subtitleRuns.length()) {
                val run = subtitleRuns.optJSONObject(i) ?: continue
                val txt = run.optString("text").trim()
                val ep = run.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint") ?: continue
                val bid = ep.optString("browseId").takeIf { it.isNotBlank() } ?: continue
                val pageType = ep.optJSONObject("browseEndpointContextSupportedConfigs")
                    ?.optJSONObject("browseEndpointContextMusicConfig")
                    ?.optString("pageType").orEmpty()
                if (pageType == "MUSIC_PAGE_TYPE_ARTIST" || bid.startsWith("UC")) {
                    if (artistId == null) artistId = bid
                    if (txt.isNotBlank()) linkedArtists += txt
                } else if (pageType == "MUSIC_PAGE_TYPE_ALBUM" || bid.startsWith("MPRE")) {
                    if (albumId == null) {
                        albumId = bid
                        albumName = txt.takeIf { it.isNotBlank() }
                    }
                }
            }
        }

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
        )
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
