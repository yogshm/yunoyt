package com.yuno

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.random.Random

@Immutable
data class Profile(val name: String, val handle: String?, val avatar: String?)

@Immutable
data class PlaylistRef(val id: String, val title: String, val thumbnail: String?, val subtitle: String?)

/** A playlist a video can be saved to, and whether it's in it ([contains] null: not known). */
@Immutable
data class PlaylistChoice(val id: String, val title: String, val contains: Boolean?, val privacy: String?)

@Immutable
data class ChannelRef(val id: String, val name: String, val avatar: String?)

enum class HistoryEntryType { VIDEO, SHORT, MUSIC }

enum class HistoryFilter(val label: String) {
    ALL("All"),
    VIDEOS("Videos"),
    SHORTS("Shorts"),
    MUSIC("Music"),
}

@Immutable
data class HistoryEntry(
    val video: VideoItem,
    val watchedPercent: Float? = null,
    val removeToken: String? = null,
    val type: HistoryEntryType = HistoryEntryType.VIDEO,
    val watchedAtMs: Long = 0L,
)

@Immutable
data class HistorySection(
    val dateHeader: String,
    val entries: List<HistoryEntry>,
)

@Immutable
data class HistoryPage(
    val sections: List<HistorySection>,
    val continuation: String? = null,
)

/**
 * One page of a feed plus the token for the next page, if any. [chips]: the category chips
 * YouTube put over the feed (Home's first page only; empty everywhere else).
 */
@Immutable
data class FeedPage(
    val videos: List<VideoItem>,
    val next: String?,
    val chips: List<FeedChip> = emptyList(),
    val filters: List<ChannelFilterGroup> = emptyList(),
    /** A playlist's first page only. Flow's `VideoPlaylistPage` owner and description. */
    val playlistHeader: PlaylistHeaderInfo? = null,
)

/** The playlist header Flow reads off the browse: the owner, and the description when YouTube sent one. */
data class PlaylistHeaderInfo(val owner: String?, val description: String)

/**
 * One of Home's category chips ("All", "Music", "Gaming", "Recently uploaded"…), titled as
 * YouTube sent it. [token] is the continuation that loads the chip's own feed; null for the
 * chip that stands for the plain feed ("All", the one selected on the first page).
 */
@Immutable
data class FeedChip(val title: String, val token: String?)

/**
 * One row of a channel tab's filter bar, as Flow reads it. A dropdown is a sheet
 * (Latest, Popular, Oldest). The other row is ordinary chips (Members only, Public).
 * [ChannelFilterOption.token] is a continuation, or `browse-params:` plus browse params.
 */
@Immutable
data class ChannelFilterGroup(val dropdown: Boolean, val options: List<ChannelFilterOption>)

@Immutable
data class ChannelFilterOption(val label: String, val token: String?, val selected: Boolean = false)

/** A page of playlists (a channel's Playlists tab) and the token for the next one. */
@Immutable
data class PlaylistPage(val playlists: List<PlaylistRef>, val next: String?)

/** One community post on a channel's Posts tab. */
@Immutable
data class CommunityPost(
    val id: String,
    val author: String,
    val avatar: String?,
    val text: String,
    val image: String?,
    val ago: String,
    val likes: String,
    val comments: String,
)

data class PostsPage(val posts: List<CommunityPost>, val next: String?)

/**
 * The channel page's tabs, by YouTube's English titles. About is not one of those tabs;
 * the page appends it. Posts is YouTube's Community tab.
 */
enum class ChannelTab(val title: String) {
    Home("Home"),
    Videos("Videos"),
    Shorts("Shorts"),
    Live("Live"),
    Shows("Shows"),
    Podcasts("Podcasts"),
    Playlists("Playlists"),
    Posts("Posts"),
    About("About"),
}

/** Where a channel shelf's "See all" goes: one of the channel's tabs, or a playlist page. */
sealed interface ShelfLink {
    data class Tab(val tab: ChannelTab) : ShelfLink
    data class Playlist(val ref: PlaylistRef) : ShelfLink
}

/**
 * One row of a channel's Home tab, as the creator arranged it ("Videos", "Popular videos", a
 * playlist's row, "Shorts", "Featured channels"). Usually one kind of item per shelf.
 */
@Immutable
data class ChannelShelf(
    val title: String,
    val videos: List<VideoItem> = emptyList(),
    val shorts: List<VideoItem> = emptyList(),
    val playlists: List<PlaylistRef> = emptyList(),
    val channels: List<ChannelRef> = emptyList(),
    val link: ShelfLink? = null,
)

/**
 * A channel page's Home tab: which tabs the channel has (each with its browse params), the
 * featured video and the shelves. [subscribed] only signed in (null otherwise or not shown).
 */
@Immutable
data class ChannelHome(
    val tabs: Map<ChannelTab, String>,
    val featured: VideoItem?,
    val shelves: List<ChannelShelf>,
    val subscribed: Boolean? = null,
    /** The channel's @handle, from the page's vanity URL. */
    val handle: String? = null,
    /** The About panel (links, and the full description), fetched from the header's continuation. */
    val about: ChannelAboutInfo? = null,
)

/** One row of a channel's About panel. [icon] is the site's favicon when YouTube sent one. */
@Immutable
data class ChannelLink(val title: String, val display: String, val url: String, val icon: String?)

/** What the About continuation returns. Any field is missing when YouTube didn't send it. */
@Immutable
data class ChannelAboutInfo(
    val description: String? = null,
    val country: String? = null,
    val joined: String? = null,
    val views: String? = null,
    val videos: String? = null,
    val subscribers: String? = null,
    val canonical: String? = null,
    val links: List<ChannelLink> = emptyList(),
)

enum class LikeStatus { Like, Dislike, None }

@Immutable
data class VideoAccountState(val like: LikeStatus, val subscribed: Boolean?, val channelId: String?, val bell: Boolean? = null)

/** One channel of the account's subscriptions list, with its bell (true = "All"; null = not given). */
data class SubscribedChannel(val ref: ChannelRef, val bell: Boolean?)

class NotSignedInException : IOException("Not signed in")

/**
 * YouTube answered a signed-in request with an error status. [message] stays English (it's logged, and
 * Feeds shows messages that start with "YouTube"); [getLocalizedMessage] is the same in the app's language.
 */
class YouTubeRefusedException(val code: Int) : IOException(
    if (code == 401 || code == 403) "YouTube rejected the session ($code). Try signing in again." else "YouTube returned $code",
) {
    override fun getLocalizedMessage(): String =
        if (code == 401 || code == 403) str(R.string.app_error_session_rejected, code.toString())
        else str(R.string.app_error_youtube_returned, code.toString())
}

/**
 * The signed-in Google session (user chose full sync, 2026-10-04).
 *
 * Sign-in happens on Google's own page in a WebView; afterwards only the youtube.com
 * cookies are kept, encrypted with a Keystore key ([SecureStore]). Requests are authorized
 * the way youtube.com itself does it (SAPISIDHASH). Cookies YouTube rotates in responses
 * are merged back in so the session stays alive.
 */
object Account {
    var profile by mutableStateOf<Profile?>(null)
        private set
    val signedIn get() = profile != null

    private var store: SecureStore? = null
    private val cookies = linkedMapOf<String, String>()
    @Volatile private var clientVersion = FALLBACK_CLIENT_VERSION
    @Volatile private var visitorData: String? = null
    @Volatile private var dataSyncId: String? = null
    @Volatile private var pageId: String? = null
    @Volatile private var lastConfigAtMs: Long = 0L

    val hasBrandAccount: Boolean get() = !pageId.isNullOrBlank()

    fun init(context: Context) {
        val s = SecureStore(context, "account").also { store = it }
        s.get(KEY_COOKIES)?.let { parseCookieHeader(it, cookies) }
        s.get(KEY_CLIENT_VERSION)
            ?.takeIf { it.matches(CLIENT_VERSION_PATTERN) && it != "2.20261101.00.00" }
            ?.let { clientVersion = it }
            ?: run { clientVersion = FALLBACK_CLIENT_VERSION }
        visitorData = s.get(KEY_VISITOR)
        dataSyncId = s.get(KEY_DATA_SYNC)
        pageId = s.get(KEY_PAGE_ID)?.ifBlank { null }
        lastConfigAtMs = s.get(KEY_CONFIG_AT)?.toLongOrNull() ?: 0L
        val name = s.get(KEY_NAME)
        if (name != null && hasValidSessionCookies()) {
            profile = Profile(name, s.get(KEY_HANDLE), s.get(KEY_AVATAR))
        }
    }

    /** True once the WebView's cookies prove a completed YouTube sign-in. */
    fun looksSignedIn(cookieHeader: String?): Boolean {
        val names = cookieHeader.orEmpty().split(';').map { it.substringBefore('=').trim() }.toSet()
        return ("SAPISID" in names || "__Secure-3PAPISID" in names) && "LOGIN_INFO" in names
    }

    /** Takes over the WebView session: stores the cookies, then loads the account's name and active Brand Account pageId. */
    suspend fun completeSignIn(cookieHeader: String) = withContext(Dispatchers.IO) {
        synchronized(cookies) {
            cookies.clear()
            parseCookieHeader(cookieHeader, cookies)
        }
        persistCookies()
        refreshClientConfig()
        val menu = runCatching { InnerTube.post("account/account_menu", JSONObject()) }.getOrNull()
        var found: Profile? = null
        var menuPageId: String? = null
        // A fallback name is stored with the session, so it stays in the language of the sign-in.
        val fallbackName = str(R.string.app_account_fallback_name)
        menu?.walk { key, obj ->
            if (key == "activeAccountHeaderRenderer" && found == null) {
                found = Profile(
                    name = obj.text("accountName") ?: fallbackName,
                    handle = obj.text("channelHandle"),
                    avatar = obj.optJSONObject("accountPhoto")?.thumbnails()?.lastOrNull(),
                )
            }
            if (key == "accountItemRenderer" && obj.optBoolean("isSelected", false) && menuPageId == null) {
                menuPageId = obj.optJSONObject("serviceEndpoint")
                    ?.optJSONObject("selectActiveIdentityEndpoint")
                    ?.collectStrings("pageId")
                    ?.firstOrNull { it.isNotBlank() }
            }
        }
        if (!menuPageId.isNullOrBlank()) {
            pageId = menuPageId
            store?.put(KEY_PAGE_ID, menuPageId)
        }
        val p = found ?: Profile(fallbackName, null, null)
        store?.apply {
            put(KEY_NAME, p.name); put(KEY_HANDLE, p.handle); put(KEY_AVATAR, p.avatar)
        }
        withContext(Dispatchers.Main) { profile = p }
    }

    fun signOut() {
        synchronized(cookies) { cookies.clear() }
        store?.clear()
        ResumeStore.clear()
        CloudResumeStore.clear()
        InnerTube.WatchHistorySyncStatus.reset()
        visitorData = null
        dataSyncId = null
        pageId = null
        lastConfigAtMs = 0L
        profile = null
        // The bells are the account's; signed out there are none (and no new-video notifications).
        Bells.clear()
        android.webkit.CookieManager.getInstance().apply { removeAllCookies(null); flush() }
    }

    private val configClient by lazy {
        Net.client.newBuilder()
            .connectTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
            .callTimeout(3, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    /** youtube.com embeds the current web client version; strict 3s timeout prevents blocking InnerTube. */
    private fun refreshClientConfig() {
        runCatching {
            val lang = Locale.getDefault().language.ifBlank { "en" }
            val request = Request.Builder().url("https://www.youtube.com/?hl=$lang")
                .header("User-Agent", Net.USER_AGENT)
                .header("Accept-Language", acceptLanguageHeader())
                .apply {
                    val cookie = cookieHeader()
                    if (cookie.isNotEmpty() && hasValidSessionCookies()) header("Cookie", cookie)
                }
                .build()
            configClient.newCall(request).execute().use { r ->
                absorbSetCookies(r.headers("Set-Cookie"))
                val html = r.body?.string().orEmpty()
                Regex("\"INNERTUBE_CLIENT_VERSION\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                    ?.takeIf { it.matches(CLIENT_VERSION_PATTERN) }
                    ?.let { clientVersion = it }
                Regex("\"VISITOR_DATA\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                    ?.ifBlank { null }?.let { updateVisitorData(it) }
                val rawDataSync = Regex("\"DATASYNC_ID\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                val delegatedId = Regex("\"DELEGATED_SESSION_ID\":\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                    ?.ifBlank { null }
                rawDataSync?.substringBefore("||")?.ifBlank { null }?.let { dataSyncId = it }
                val datasyncParts = rawDataSync?.split("||").orEmpty()
                val inferredPageId = delegatedId ?: datasyncParts.takeIf { it.size >= 2 && it[1].isNotBlank() }?.get(0)?.ifBlank { null }
                if (!inferredPageId.isNullOrBlank()) {
                    pageId = inferredPageId
                    store?.put(KEY_PAGE_ID, inferredPageId)
                }
            }
            // If signed in and delegated pageId wasn't found in HTML, verify via account_menu once.
            if (hasValidSessionCookies() && pageId == null && store?.get(KEY_PAGE_ID_CHECKED) != "1") {
                runCatching {
                    val menu = InnerTube.post("account/account_menu", JSONObject())
                    var selectedPageId: String? = null
                    menu.walk { key, obj ->
                        if (key == "accountItemRenderer" && obj.optBoolean("isSelected", false) && selectedPageId == null) {
                            selectedPageId = obj.optJSONObject("serviceEndpoint")
                                ?.optJSONObject("selectActiveIdentityEndpoint")
                                ?.collectStrings("pageId")
                                ?.firstOrNull { it.isNotBlank() }
                        }
                    }
                    if (!selectedPageId.isNullOrBlank()) {
                        pageId = selectedPageId
                        store?.put(KEY_PAGE_ID, selectedPageId)
                    }
                    store?.put(KEY_PAGE_ID_CHECKED, "1")
                }
            }
            lastConfigAtMs = System.currentTimeMillis()
            store?.put(KEY_CLIENT_VERSION, clientVersion)
            store?.put(KEY_VISITOR, visitorData)
            store?.put(KEY_DATA_SYNC, dataSyncId)
            store?.put(KEY_CONFIG_AT, lastConfigAtMs.toString())
        }.onFailure {
            if (!clientVersion.matches(CLIENT_VERSION_PATTERN)) clientVersion = FALLBACK_CLIENT_VERSION
        }
    }

    /**
     * Guest Home needs a stable visitor id so YouTube can keep recommending. Fetches one from
     * youtube.com when signed out and none is stored yet, or refreshes client config periodically.
     */
    fun ensureVisitor() {
        val stale = System.currentTimeMillis() - lastConfigAtMs > CONFIG_REFRESH_MS
        if (visitorData != null && !stale && (!signedIn || store?.get(KEY_PAGE_ID_CHECKED) == "1")) return
        refreshClientConfig()
    }

    internal fun clientVersion() = clientVersion
    internal fun visitorData() = visitorData
    internal fun dataSyncId() = dataSyncId
    internal fun pageId() = pageId

    internal fun updateVisitorData(nextVisitor: String?) {
        val clean = nextVisitor?.trim()?.ifBlank { null } ?: return
        if (clean != visitorData) {
            visitorData = clean
            store?.put(KEY_VISITOR, clean)
        }
    }

    internal fun acceptLanguageHeader(): String {
        val tag = Locale.getDefault().toLanguageTag().ifBlank { "en-US" }
        return "$tag,en;q=0.9"
    }

    internal fun hasValidSessionCookies(): Boolean = synchronized(cookies) {
        !cookies["SAPISID"].isNullOrBlank() || !cookies["__Secure-3PAPISID"].isNullOrBlank()
    }

    internal fun cookieHeader(): String = synchronized(cookies) { cookies.entries.joinToString("; ") { "${it.key}=${it.value}" } }

    /** youtube.com's own request signature: SHA-1 of "timestamp SAPISID origin". */
    internal fun authorization(origin: String = ORIGIN): String? {
        val ts = System.currentTimeMillis() / 1000
        fun hash(secret: String): String {
            val digest = MessageDigest.getInstance("SHA-1").digest("$ts $secret $origin".toByteArray())
            return "${ts}_" + digest.joinToString("") { "%02x".format(it) }
        }
        val (sapisid, p1, p3) = synchronized(cookies) {
            Triple(cookies["SAPISID"] ?: cookies["__Secure-3PAPISID"], cookies["__Secure-1PAPISID"], cookies["__Secure-3PAPISID"])
        }
        sapisid ?: return null
        return buildString {
            append("SAPISIDHASH ").append(hash(sapisid))
            p1?.let { append(" SAPISID1PHASH ").append(hash(it)) }
            p3?.let { append(" SAPISID3PHASH ").append(hash(it)) }
        }
    }

    /** Merges rotated cookies from a response (Google refreshes __Secure-*PSIDTS regularly). */
    internal fun absorbSetCookies(setCookies: List<String>) {
        if (setCookies.isEmpty()) return
        var changed = false
        synchronized(cookies) {
            setCookies.forEach { header ->
                val pair = header.substringBefore(';')
                val name = pair.substringBefore('=').trim()
                val value = pair.substringAfter('=', "").trim()
                if (name.isEmpty()) return@forEach
                if (cookies[name] != value) { cookies[name] = value; changed = true }
            }
        }
        if (changed) persistCookies()
    }

    private fun persistCookies() = store?.put(KEY_COOKIES, cookieHeader())

    private fun parseCookieHeader(header: String, into: MutableMap<String, String>) {
        header.split(';').forEach { part ->
            val name = part.substringBefore('=').trim()
            if (name.isNotEmpty()) into[name] = part.substringAfter('=', "").trim()
        }
    }

    const val ORIGIN = "https://www.youtube.com"
    private const val FALLBACK_CLIENT_VERSION = "2.20260901.00.00"
    private val CLIENT_VERSION_PATTERN = Regex("^2\\.\\d{8}\\.\\d{2}\\.\\d{2}$")
    private const val CONFIG_REFRESH_MS = 6 * 60 * 60 * 1000L
    private const val KEY_COOKIES = "cookies"
    private const val KEY_CLIENT_VERSION = "client_version"
    private const val KEY_VISITOR = "visitor"
    private const val KEY_DATA_SYNC = "data_sync_id"
    private const val KEY_PAGE_ID = "page_id"
    private const val KEY_PAGE_ID_CHECKED = "page_id_checked"
    private const val KEY_CONFIG_AT = "config_at"
    private const val KEY_NAME = "name"
    private const val KEY_HANDLE = "handle"
    private const val KEY_AVATAR = "avatar"
}

/**
 * YouTube's internal web API ("InnerTube"), signed in. Reads: home, subscriptions,
 * channels, history, playlists. Writes: like/dislike, subscribe, Watch later, watch history
 * and watch time.
 */
object InnerTube {
    private const val BASE = "https://www.youtube.com/youtubei/v1/"
    private const val MUSIC_BASE = "https://music.youtube.com/youtubei/v1/"
    private const val MUSIC_ORIGIN = "https://music.youtube.com"
    private const val TV_CLIENT_NAME = "TVHTML5"
    private const val TV_CLIENT_ID = "7"
    private const val TV_CLIENT_VERSION = "7.20250901.10.00"
    private const val CHROME_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    private const val TV_UA =
        "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
    private val JSON_TYPE = "application/json".toMediaType()

    /** Isolated authenticated OkHttpClient for Watch History (`FEhistory`, `feedback`, `stats/playback`, `stats/watchtime`) — never touches Net.kt. */
    private val historyHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(com.yuno.engine.FastDns)
            .connectionPool(ConnectionPool(4, 3, TimeUnit.MINUTES))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    private fun buildClientContext(
        clientName: String = "WEB",
        clientVersion: String = Account.clientVersion(),
    ): JSONObject {
        val locale = Locale.getDefault()
        val tz = TimeZone.getDefault()
        val hl = locale.language.ifBlank { "en" }
        val gl = locale.country.ifBlank { "IN" }
        val offsetMin = tz.getOffset(System.currentTimeMillis()) / 60_000
        return JSONObject().put(
            "client",
            JSONObject()
                .put("clientName", clientName)
                .put("clientVersion", clientVersion)
                .put("hl", hl)
                .put("gl", gl)
                .put("timeZone", tz.id)
                .put("utcOffsetMinutes", offsetMin)
                .apply { Account.visitorData()?.let { put("visitorData", it) } },
        )
    }

    private fun Request.Builder.applyAccountHeaders(
        auth: String?,
        clientNameId: String = "1",
        clientVer: String = Account.clientVersion(),
        origin: String = Account.ORIGIN,
        userAgent: String = Net.USER_AGENT,
    ): Request.Builder {
        header("User-Agent", userAgent)
        header("Accept-Language", Account.acceptLanguageHeader())
        if (auth != null) {
            header("Cookie", Account.cookieHeader())
            header("Authorization", auth)
            header("X-Goog-AuthUser", "0")
            Account.pageId()?.let { header("X-Goog-PageId", it) }
        }
        header("Origin", origin)
        header("X-Origin", origin)
        header("Referer", "$origin/")
        header("X-YouTube-Client-Name", clientNameId)
        header("X-YouTube-Client-Version", clientVer)
        Account.visitorData()?.let { header("X-Goog-Visitor-Id", it) }
        return this
    }

    private fun postAuthenticatedHistory(endpoint: String, body: JSONObject): JSONObject {
        val auth = Account.authorization() ?: throw NotSignedInException()
        body.put("context", buildClientContext())
        val request = Request.Builder()
            .url("$BASE$endpoint?prettyPrint=false")
            .post(body.toString().toRequestBody(JSON_TYPE))
            .applyAccountHeaders(auth)
            .build()
        historyHttpClient.newCall(request).execute().use { r ->
            Account.absorbSetCookies(r.headers("Set-Cookie"))
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw YouTubeRefusedException(r.code)
            return JSONObject(text).also { parsed ->
                parsed.optJSONObject("responseContext")?.optString("visitorData")?.ifBlank { null }?.let {
                    Account.updateVisitorData(it)
                }
            }
        }
    }

    /** Signed in when there's a session, otherwise anonymous (public pages like channels). */
    internal fun postAny(endpoint: String, body: JSONObject): JSONObject =
        if (Account.signedIn) post(endpoint, body) else post(endpoint, body, anonymous = true)

    internal fun post(endpoint: String, body: JSONObject, anonymous: Boolean = false): JSONObject {
        val auth = if (anonymous) null else Account.authorization() ?: throw NotSignedInException()
        body.put("context", buildClientContext())
        val request = Request.Builder()
            .url("$BASE$endpoint?prettyPrint=false")
            .post(body.toString().toRequestBody(JSON_TYPE))
            .applyAccountHeaders(auth)
            .build()
        Net.client.newCall(request).execute().use { r ->
            if (auth != null) Account.absorbSetCookies(r.headers("Set-Cookie"))
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw YouTubeRefusedException(r.code)
            return JSONObject(text).also { parsed ->
                parsed.optJSONObject("responseContext")?.optString("visitorData")?.ifBlank { null }?.let {
                    Account.updateVisitorData(it)
                }
            }
        }
    }

    // ── Reads ──────────────────────────────────────────────────────────────────

    suspend fun browse(browseId: String, continuation: String? = null): FeedPage = withContext(Dispatchers.IO) {
        val body = if (continuation != null) JSONObject().put("continuation", continuation) else JSONObject().put("browseId", browseId)
        parseFeed(post("browse", body))
    }

    private const val BROWSE_CHIP_PREFIX = "browse-chip:"

    /**
     * Home. [next] is either the feed's own next page or a category chip's token: a chip loads
     * as a continuation or browse params of FEwhat_to_watch. The first page also carries the chips.
     */
    suspend fun home(next: String? = null): FeedPage = withContext(Dispatchers.IO) {
        val body = when {
            next == null -> JSONObject().put("browseId", "FEwhat_to_watch")
            next.startsWith(BROWSE_CHIP_PREFIX) -> {
                val payload = next.removePrefix(BROWSE_CHIP_PREFIX)
                val sep = payload.indexOf('|')
                val bid = (if (sep >= 0) payload.substring(0, sep) else payload).ifBlank { "FEwhat_to_watch" }
                val params = if (sep >= 0) payload.substring(sep + 1) else ""
                JSONObject().put("browseId", bid).apply {
                    if (params.isNotBlank()) put("params", params)
                }
            }
            else -> JSONObject().put("continuation", next)
        }
        val root = post("browse", body)
        val page = parseFeed(root)
        if (next == null) page.copy(chips = parseHomeChips(root)) else page
    }

    /**
     * Guest Home. Anonymous `FEwhat_to_watch` is an empty "history is off" wall, and Trending
     * is consent-blocked the same way — anonymous search still returns real videos.
     */
    suspend fun guestHome(next: String? = null): FeedPage = withContext(Dispatchers.IO) {
        if (!Account.signedIn) Account.ensureVisitor()
        if (next == null) {
            val browsePage = runCatching {
                val root = post("browse", JSONObject().put("browseId", "FEwhat_to_watch"), anonymous = true)
                val parsed = parseFeed(root)
                if (parsed.videos.isNotEmpty()) parsed.copy(chips = parseHomeChips(root)) else null
            }.getOrNull()
            if (browsePage != null) return@withContext browsePage
        }
        val body = if (next != null) JSONObject().put("continuation", next)
        else JSONObject().put("query", GUEST_HOME_QUERY)
        val page = parseFeed(postAny("search", body))
        if (page.videos.isNotEmpty() || next != null) return@withContext page
        // NewPipe search as a last resort (same path as the Search tab).
        val videos = YouTube.search(GUEST_HOME_QUERY)
        if (videos.isEmpty()) throw IOException("Couldn't load recommendations.")
        FeedPage(videos, null)
    }

    /** Broad query so guest Home looks like a normal feed of popular videos. */
    private const val GUEST_HOME_QUERY = "popular videos"

    /**
     * A channel's uploads (Videos tab), members-only ones filtered out like everywhere else. The
     * first page carries the tab's sort as chips (Latest · Popular · Oldest); a chip's token is a
     * continuation that reloads the list in that order, read like any next page.
     */
    /**
     * Videos on this channel matching [query]. The same browse as the Videos tab, with YouTube's
     * search-tab params and the query on the body (Flow's `channelSearch`).
     */
    suspend fun channelSearch(channelId: String, query: String, continuation: String? = null): FeedPage = withContext(Dispatchers.IO) {
        val body = if (continuation != null) JSONObject().put("continuation", continuation)
        else JSONObject().put("browseId", channelId).put("params", "EgZzZWFyY2jyBgQKAloA").put("query", query)
        parseFeed(postAny("browse", body))
    }

    suspend fun channelVideos(channelId: String, continuation: String? = null): FeedPage = withContext(Dispatchers.IO) {
        val params = continuation?.takeIf { it.startsWith(BROWSE_PARAMS) }?.removePrefix(BROWSE_PARAMS)
        val token = continuation?.takeUnless { it.startsWith(BROWSE_PARAMS) }
        val body = when {
            params != null -> JSONObject().put("browseId", channelId).put("params", params)
            token != null -> JSONObject().put("continuation", token)
            else -> JSONObject().put("browseId", channelId).put("params", CHANNEL_VIDEOS_TAB)
        }
        val root = postAny("browse", body)
        val page = parseFeed(root)
        // A continuation page often has no chip bar. The caller keeps the bar it already has.
        if (token == null) page.copy(chips = parseHomeChips(root), filters = parseChannelFilters(root)) else page
    }

    /** A channel's Live tab: the same browse as Videos, with the streams kept in. */
    suspend fun channelLive(channelId: String, params: String, continuation: String? = null): FeedPage = withContext(Dispatchers.IO) {
        val browse = continuation?.takeIf { it.startsWith(BROWSE_PARAMS) }?.removePrefix(BROWSE_PARAMS)
        val token = continuation?.takeUnless { it.startsWith(BROWSE_PARAMS) }
        val body = when {
            browse != null -> JSONObject().put("browseId", channelId).put("params", browse)
            token != null -> JSONObject().put("continuation", token)
            else -> JSONObject().put("browseId", channelId).put("params", params)
        }
        val root = postAny("browse", body)
        val page = parseFeed(root, includeLive = true)
        if (token == null) page.copy(chips = parseHomeChips(root), filters = parseChannelFilters(root)) else page
    }

    /** A filter option that reloads the tab as a fresh browse, not a continuation. */
    internal const val BROWSE_PARAMS = "browse-params:"

    /** The channel page's Videos tab selector (as on youtube.com, 2026-10-06). */
    private const val CHANNEL_VIDEOS_TAB = "EgZ2aWRlb3PyBgQKAjoA"

    /**
     * A channel page's Home tab (the page itself, no params), anonymous when signed out: the
     * tabs it has, the featured video and the creator's shelves. Signed in, the subscribe
     * button's state comes along and its bell goes to [Bells].
     */
    suspend fun channelHome(channelId: String, name: String?, avatar: String?): ChannelHome = withContext(Dispatchers.IO) {
        val root = postAny("browse", JSONObject().put("browseId", channelId))
        val about = root.channelAboutContinuation()?.let { token ->
            runCatching { parseChannelAbout(postAny("browse", JSONObject().put("continuation", token))) }.getOrNull()
        }
        val home = parseChannelHome(root, channelId).copy(about = about)
        if (!Account.signedIn) return@withContext home
        var subscribed: Boolean? = null
        var bell: Boolean? = null
        root.walk { key, obj ->
            if ((key == "subscribeButtonRenderer" || key == "subscriptionStateEntity") && obj.has("subscribed") && subscribed == null) {
                subscribed = obj.optBoolean("subscribed")
            }
            if (key == "subscriptionNotificationToggleButtonRenderer" && bell == null) bell = parseBell(obj)
        }
        Bells.learn(channelId, subscribed, bell, name, avatar)
        home.copy(subscribed = subscribed)
    }

    /** A channel's Shorts tab, a page at a time ([params]: the tab's, from [ChannelHome.tabs]). */
    suspend fun channelShorts(channelId: String, params: String, continuation: String? = null): FeedPage = withContext(Dispatchers.IO) {
        val body = if (continuation != null) JSONObject().put("continuation", continuation)
        else JSONObject().put("browseId", channelId).put("params", params)
        parseChannelShorts(postAny("browse", body))
    }

    /** A channel's Playlists tab, a page at a time. */
    suspend fun channelPlaylists(channelId: String, params: String, continuation: String? = null): PlaylistPage = withContext(Dispatchers.IO) {
        val body = if (continuation != null) JSONObject().put("continuation", continuation)
        else JSONObject().put("browseId", channelId).put("params", params)
        val root = postAny("browse", body)
        PlaylistPage(parsePlaylists(root), parseFeed(root).next)
    }

    /** A channel's Posts tab (community), a page at a time. */
    suspend fun channelPosts(channelId: String, params: String, continuation: String? = null, author: String, avatar: String?): PostsPage = withContext(Dispatchers.IO) {
        val body = if (continuation != null) JSONObject().put("continuation", continuation)
        else JSONObject().put("browseId", channelId).put("params", params)
        parseCommunityPosts(postAny("browse", body), author, avatar)
    }

    /** `backstagePostRenderer` rows, the same posts Flow's community page reads. */
    internal fun parseCommunityPosts(root: JSONObject, author: String, avatar: String?): PostsPage {
        val posts = LinkedHashMap<String, CommunityPost>()
        var next: String? = null
        root.walk { key, obj ->
            if (key == "backstagePostRenderer" || key == "postRenderer") {
                val id = obj.optString("postId").ifBlank { return@walk }
                val image = obj.optJSONObject("backstageAttachment")?.collectStrings("url")
                    ?.lastOrNull { it.contains("ytimg") || it.contains("ggpht") }?.let(::absoluteUrl)
                posts.putIfAbsent(id, CommunityPost(
                    id = id,
                    author = obj.text("authorText")?.ifBlank { null } ?: author,
                    avatar = obj.optJSONObject("authorThumbnail")?.thumbnails()?.lastOrNull()?.let(::absoluteUrl) ?: avatar,
                    text = obj.text("contentText").orEmpty(),
                    image = image,
                    ago = obj.text("publishedTimeText").orEmpty(),
                    likes = obj.text("voteCount").orEmpty(),
                    comments = obj.optJSONObject("actionButtons")
                        ?.optJSONObject("commentActionButtonsRenderer")
                        ?.optJSONObject("replyButton")
                        ?.optJSONObject("buttonRenderer")
                        ?.text("text").orEmpty(),
                ))
            }
            if ((key == "continuationItemRenderer" || key == "continuationItemViewModel") && next == null) {
                next = obj.collectStrings("token").firstOrNull()
            }
        }
        return PostsPage(posts.values.toList(), next)
    }

    suspend fun subscriptionsFeed(next: String? = null): FeedPage = withContext(Dispatchers.IO) {
        val body = if (next != null) JSONObject().put("continuation", next) else JSONObject().put("browseId", "FEsubscriptions")
        parseSubscriptionsFeed(post("browse", body))
    }
    /**
     * Fetches date-grouped YouTube Watch History (`FEhistory`) with support for search [query]
     * and infinite-scroll [continuation] via [InnerTube]'s isolated authenticated client.
     */
    suspend fun fetchHistory(query: String? = null, continuation: String? = null): HistoryPage = withContext(Dispatchers.IO) {
        val body = when {
            !continuation.isNullOrBlank() -> JSONObject().put("continuation", continuation)
            !query.isNullOrBlank() -> JSONObject().put("browseId", "FEhistory").put("query", query.trim())
            else -> JSONObject().put("browseId", "FEhistory")
        }
        parseHistoryPage(postAuthenticatedHistory("browse", body))
    }

    suspend fun fetchHistoryContinuation(token: String): HistoryPage = fetchHistory(continuation = token)

    /** Removes a single item from the signed-in YouTube Watch History via `youtubei/v1/feedback`. */
    suspend fun removeFromWatchHistory(feedbackToken: String): Boolean = withContext(Dispatchers.IO) {
        if (feedbackToken.isBlank() || !Account.signedIn) return@withContext false
        val answer = postAuthenticatedHistory(
            "feedback",
            JSONObject()
                .put("feedbackTokens", JSONArray().put(feedbackToken))
                .put("isFeedbackTokenUnencrypted", false)
                .put("shouldMerge", false),
        )
        answer.optJSONArray("feedbackResponses")?.optJSONObject(0)?.optBoolean("isProcessed", true) ?: true
    }

    suspend fun history(next: String? = null): FeedPage {
        val page = fetchHistory(continuation = next)
        return FeedPage(page.sections.flatMap { s -> s.entries.map { it.video } }, page.continuation)
    }

    /**
     * One page of search. Filters and sorting ride in [params] (Flow's `videoSearch`); paging rides
     * in [continuation]. Anonymous when signed out, the same way guest Home searches.
     */
    suspend fun search(query: String, params: String? = null, continuation: String? = null): SearchPage = withContext(Dispatchers.IO) {
        val body = if (continuation != null) JSONObject().put("continuation", continuation)
        else JSONObject().put("query", query).apply { if (!params.isNullOrBlank()) put("params", params) }
        parseSearch(postAny("search", body))
    }

    /**
     * Flow's `toSearchResultsPage`: videos, channels, playlists and shelves, in the feed's own
     * order. A shelf stays a shelf. Walking into it would turn a Shorts strip into ordinary
     * results, which is not the page YouTube (or Flow) arranged. The walk stays inside the
     * search feed, not the whole response.
     */
    internal fun parseSearch(root: JSONObject): SearchPage {
        val hits = mutableListOf<SearchHit>()
        val seen = HashSet<String>()
        var next: String? = null
        val entries = root.searchFeedEntries()
        if (entries.isEmpty()) {
            val page = parseFeed(root, includeLive = true)
            return SearchPage(page.videos.map { SearchHit.Video(it) }, page.next)
        }
        entries.forEachIndexed { index, entry ->
            entry.searchContinuation()?.let { if (next == null) next = it }
            when (val hit = entry.toSearchHit(index)) {
                null -> Unit
                is SearchHit.Shelf -> hits += hit
                else -> if (seen.add(hit.identityKey())) hits += hit
            }
        }
        return SearchPage(hits.foldChannelLatest(), next)
    }

    private fun JSONObject.searchFeedEntries(): List<JSONObject> {
        val sectionList = optJSONObject("contents")
            ?.optJSONObject("twoColumnSearchResultsRenderer")
            ?.optJSONObject("primaryContents")
            ?.optJSONObject("sectionListRenderer")
        if (sectionList != null) return sectionList.optJSONArray("contents").flattenSearchSections()
        val commands = optJSONArray("onResponseReceivedCommands") ?: return emptyList()
        val out = mutableListOf<JSONObject>()
        for (i in 0 until commands.length()) {
            commands.optJSONObject(i)
                ?.optJSONObject("appendContinuationItemsAction")
                ?.optJSONArray("continuationItems")
                ?.flattenSearchSections()
                ?.let(out::addAll)
        }
        return out
    }

    /** Flow's `flattenItemSections`: an item section opens into its contents; anything else stays one entry. */
    private fun JSONArray?.flattenSearchSections(): List<JSONObject> {
        if (this == null) return emptyList()
        val out = mutableListOf<JSONObject>()
        for (i in 0 until length()) {
            val entry = optJSONObject(i) ?: continue
            val contents = entry.optJSONObject("itemSectionRenderer")?.optJSONArray("contents")
            if (contents == null) out += entry
            else for (j in 0 until contents.length()) contents.optJSONObject(j)?.let(out::add)
        }
        return out
    }

    /** Flow's continuation token: the entry itself, not a token buried in some other renderer. */
    private fun JSONObject.searchContinuation(): String? =
        optJSONObject("continuationItemRenderer")
            ?.optJSONObject("continuationEndpoint")
            ?.optJSONObject("continuationCommand")
            ?.optString("token")
            ?.ifBlank { null }
            ?: optJSONObject("continuationItemViewModel")?.collectStrings("token")?.firstOrNull()

    /**
     * One feed entry. From Flow's `toFeedShelf` then `toFeedItem`: a shelf container is a strip,
     * and anything else is the one renderer it actually is. No walk into its children.
     */
    private fun JSONObject.toSearchHit(index: Int): SearchHit? {
        optJSONObject("gridShelfViewModel")?.let { return it.toGridShelf(index) }
        val shelf = optJSONObject("shelfRenderer")
            ?: optJSONObject("reelShelfRenderer")
            ?: optJSONObject("richShelfRenderer")
        if (shelf != null) return shelf.toVideoShelf(index)
        return parseSearchItem()
    }

    /** Flow's `toGridShelf`: a `gridShelfViewModel` is the Shorts strip. */
    private fun JSONObject.toGridShelf(index: Int): SearchHit.Shelf? {
        val videos = optJSONArray("contents").toShelfVideos()
        val posts = if (videos.isEmpty()) parseCommunityPosts(this, "", null).posts else emptyList()
        if (videos.isEmpty() && posts.isEmpty()) return null
        val title = optJSONObject("header")
            ?.optJSONObject("sectionHeaderViewModel")
            ?.text("headline")
            ?.takeIf { it.isNotBlank() }
        val first = videos.firstOrNull()?.id ?: posts.first().id
        return SearchHit.Shelf(
            id = "grid:$index:${title.orEmpty()}:$first",
            title = title,
            kind = if (posts.isNotEmpty()) SearchShelfKind.POSTS else SearchShelfKind.SHORTS,
            videos = videos,
            posts = posts,
            collapsedItemCount = jsonInt(opt("minCollapsedItemCount")),
        )
    }

    /** Flow's `shelfItems`: a list shelf is videos, never a Shorts grid. */
    private fun JSONObject.toVideoShelf(index: Int): SearchHit.Shelf? {
        val videos = shelfItemNodes().toShelfVideos()
        val posts = if (videos.isEmpty()) parseCommunityPosts(this, "", null).posts else emptyList()
        if (videos.isEmpty() && posts.isEmpty()) return null
        val title = text("title")?.takeIf { it.isNotBlank() }
        val first = videos.firstOrNull()?.id ?: posts.first().id
        return SearchHit.Shelf(
            id = "shelf:$index:${title.orEmpty()}:$first",
            title = title,
            kind = if (posts.isNotEmpty()) SearchShelfKind.POSTS else SearchShelfKind.VIDEOS,
            videos = videos,
            posts = posts,
            collapsedItemCount = optJSONObject("content")
                ?.optJSONObject("verticalListRenderer")
                ?.let { jsonInt(it.opt("collapsedItemCount")) },
        )
    }

    /** Flow's `shelfItems` containers, in the same order. */
    private fun JSONObject.shelfItemNodes(): JSONArray? {
        optJSONArray("items")?.let { return it }
        optJSONArray("contents")?.let { return it }
        val content = optJSONObject("content") ?: return null
        content.optJSONObject("verticalListRenderer")?.optJSONArray("items")?.let { return it }
        return content.optJSONObject("horizontalListRenderer")?.optJSONArray("items")
            ?: content.optJSONObject("expandedShelfContentsRenderer")?.optJSONArray("items")
            ?: content.optJSONObject("gridRenderer")?.optJSONArray("items")
    }

    private fun JSONArray?.toShelfVideos(): List<VideoItem> {
        if (this == null) return emptyList()
        val out = LinkedHashMap<String, VideoItem>()
        for (i in 0 until length()) {
            val hit = optJSONObject(i)?.parseSearchItem() as? SearchHit.Video ?: continue
            out.putIfAbsent(hit.item.id, hit.item)
        }
        return out.values.toList()
    }

    /** Flow's `toFeedItem`: the renderer on this node, or the one inside `richItemRenderer`. */
    private fun JSONObject.parseSearchItem(): SearchHit? {
        val content = optJSONObject("richItemRenderer")?.optJSONObject("content") ?: this
        content.optJSONObject("videoRenderer")?.toSearchVideo()?.let { return it }
        content.optJSONObject("gridVideoRenderer")?.toSearchVideo()?.let { return it }
        content.optJSONObject("compactVideoRenderer")?.toSearchVideo()?.let { return it }
        content.optJSONObject("lockupViewModel")?.let { lockup ->
            when (lockup.optString("contentType")) {
                "LOCKUP_CONTENT_TYPE_VIDEO" -> lockup.toSearchLockup()?.let { return it }
                else -> playlistOf("lockupViewModel", lockup)?.let { return SearchHit.Playlist(it) }
            }
        }
        content.optJSONObject("playlistRenderer")?.let { playlistOf("playlistRenderer", it) }?.let { return SearchHit.Playlist(it) }
        content.optJSONObject("gridPlaylistRenderer")?.let { playlistOf("gridPlaylistRenderer", it) }?.let { return SearchHit.Playlist(it) }
        content.optJSONObject("gridShowRenderer")?.let { playlistOf("gridShowRenderer", it) }?.let { return SearchHit.Playlist(it) }
        content.optJSONObject("showRenderer")?.let { playlistOf("showRenderer", it) }?.let { return SearchHit.Playlist(it) }
        content.optJSONObject("channelRenderer")?.toSearchChannel()?.let { return it }
        content.optJSONObject("gridChannelRenderer")?.toSearchChannel()?.let { return it }
        content.optJSONObject("shortsLockupViewModel")?.toSearchShort()?.let { return it }
        content.optJSONObject("reelItemRenderer")?.toSearchShort()?.let { return it }
        return null
    }

    private fun JSONObject.toSearchVideo(): SearchHit.Video? {
        if (isMembersOnly(this)) return null
        return parseVideoRenderer(this)?.let { SearchHit.Video(it, short = false) }
    }

    private fun JSONObject.toSearchLockup(): SearchHit.Video? {
        if (isMembersOnly(this)) return null
        return parseLockup(this)?.let { SearchHit.Video(it, short = false) }
    }

    private fun JSONObject.toSearchShort(): SearchHit.Video? =
        parseShortLockup(this)?.let { SearchHit.Video(it, short = true) }

    /**
     * Flow's channel card. The two count fields are not reliably what their names say — a live
     * channel puts the @handle under subscriberCountText — so each label is classified by its text.
     */
    private fun JSONObject.toSearchChannel(): SearchHit.Channel? {
        val id = optString("channelId").takeIf { it.startsWith("UC") } ?: return null
        val name = text("title")?.takeIf { it.isNotBlank() } ?: return null
        val labels = listOfNotNull(text("subscriberCountText"), text("videoCountText"))
        val handle = labels.firstOrNull { it.startsWith("@") }
        val subscribers = labels.firstOrNull { !it.startsWith("@") && !it.contains("video", ignoreCase = true) }
        val videoCount = labels.firstOrNull { it.contains("video", ignoreCase = true) }
        val meta = listOfNotNull(handle, subscribers, videoCount).joinToString(" · ").ifBlank { null }
        return SearchHit.Channel(
            ChannelRef(id, name, thumbnails()?.lastOrNull()?.let(::absoluteUrl)),
            meta,
        )
    }

    private fun jsonInt(value: Any?): Int? = when (value) {
        is Number -> value.toInt()
        is String -> value.toIntOrNull()
        else -> null
    }

    /** A playlist's videos; anonymous when signed out, so a channel's public playlists open too. */
    suspend fun playlist(id: String, next: String? = null): FeedPage = withContext(Dispatchers.IO) {
        val body = if (next != null) JSONObject().put("continuation", next) else JSONObject().put("browseId", "VL$id")
        val root = postAny("browse", body)
        val page = parseFeed(root)
        if (next != null) page else page.copy(playlistHeader = parsePlaylistHeader(root))
    }

    /**
     * Flow's `toVideoPlaylistPage` header: the owner from `pageHeaderViewModel`'s avatar stack
     * (or the older `playlistHeaderRenderer`), and the description from
     * `descriptionPreviewViewModel`, or the sidebar when that is what arrived.
     */
    internal fun parsePlaylistHeader(root: JSONObject): PlaylistHeaderInfo {
        val pageHeader = root.findObject("pageHeaderViewModel")
        val legacy = root.findObject("playlistHeaderRenderer")
        val sidebar = root.findObject("playlistSidebarPrimaryInfoRenderer")
        val owner = pageHeader?.playlistHeaderOwner() ?: legacy?.playlistLegacyOwner()
        val description = pageHeader
            ?.optJSONObject("description")
            ?.optJSONObject("descriptionPreviewViewModel")
            ?.text("description")
            ?: sidebar?.text("description")
        return PlaylistHeaderInfo(owner, description?.trim().orEmpty())
    }

    /** "by Name" in the header's avatar stack. From Flow's `headerOwner`. */
    private fun JSONObject.playlistHeaderOwner(): String? {
        val metadata = optJSONObject("metadata") ?: return null
        var name: String? = null
        metadata.walk { key, obj ->
            if (name != null || key != "avatarStackViewModel") return@walk
            name = obj.text("text")?.removePrefix("by ")?.trim()?.ifBlank { null }
        }
        return name
    }

    /** The older header's `ownerText`. From Flow's `legacyOwner`. */
    private fun JSONObject.playlistLegacyOwner(): String? =
        text("ownerText")?.trim()?.ifBlank { null }

    suspend fun channelAvatarUrl(channelId: String): String? = withContext(Dispatchers.IO) {
        val root = postAny("browse", JSONObject().put("browseId", channelId))
        parseChannelAvatar(root.optJSONObject("header"))
    }

    internal fun parseChannelAvatar(header: JSONObject?): String? {
        if (header == null) return null
        var url: String? = null
        header.walk { key, obj ->
            if (url != null) return@walk
            if (key == "avatarViewModel" || key == "decoratedAvatarViewModel") {
                obj.optJSONObject("image")?.optJSONArray("sources")?.widestSourceUrl()?.let { url = it }
            }
        }
        return url?.let { normalizeChannelAvatarUrl(absoluteUrl(it)) }
    }

    suspend fun channels(): List<ChannelRef> = withContext(Dispatchers.IO) {
        val out = LinkedHashMap<String, ChannelRef>()
        post("browse", JSONObject().put("browseId", "FEchannels")).walk { key, obj ->
            if (key == "channelRenderer" || key == "gridChannelRenderer") {
                val id = obj.optString("channelId").ifBlank { return@walk }
                out.getOrPut(id) {
                    ChannelRef(id, obj.text("title") ?: "", obj.thumbnails()?.lastOrNull()?.let(::absoluteUrl))
                }
            }
        }
        out.values.toList()
    }

    suspend fun playlists(): List<PlaylistRef> = withContext(Dispatchers.IO) {
        parsePlaylists(post("browse", JSONObject().put("browseId", "FEplaylist_aggregation"))).filterNot { it.id == "WL" || it.id == "LL" }
    }

    /** Every playlist a response lists (old grid/list renderers or lockups), in order. */
    internal fun parsePlaylists(root: JSONObject): List<PlaylistRef> {
        val out = LinkedHashMap<String, PlaylistRef>()
        root.walk { key, obj -> playlistOf(key, obj)?.let { out.putIfAbsent(it.id, it) } }
        return out.values.toList()
    }

    private fun playlistOf(key: String, obj: JSONObject): PlaylistRef? = when (key) {
        "gridPlaylistRenderer", "playlistRenderer" -> obj.optString("playlistId").ifBlank { null }?.let { id ->
            PlaylistRef(id, obj.text("title") ?: "", obj.thumbnails()?.lastOrNull()?.let(::absoluteUrl), obj.text("videoCountText") ?: obj.text("videoCountShortText"))
        }
        "gridShowRenderer", "showRenderer" -> showPlaylist(obj)
        "lockupViewModel" -> if (obj.optString("contentType") !in PLAYLIST_LOCKUPS) null
        else obj.optString("contentId").ifBlank { null }?.let { id ->
            val meta = obj.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel")
            PlaylistRef(
                id = id,
                title = meta?.optJSONObject("title")?.optString("content").orEmpty(),
                thumbnail = obj.firstImageSource(),
                subtitle = obj.collectStrings("text").firstOrNull { it.contains("video", ignoreCase = true) },
            )
        }
        else -> null
    }

    /** Lockups Flow files as playlist rows: a playlist, a podcast, an album, or a course. */
    private val PLAYLIST_LOCKUPS = setOf(
        "LOCKUP_CONTENT_TYPE_PLAYLIST",
        "LOCKUP_CONTENT_TYPE_PODCAST",
        "LOCKUP_CONTENT_TYPE_ALBUM",
        "LOCKUP_CONTENT_TYPE_COURSE",
    )

    /**
     * A show is a playlist under another name, as Flow's `toShowItem`: the browse id is the
     * playlist id behind a "VL" prefix, and the picture sits under `showCustomThumbnailRenderer`.
     */
    private fun showPlaylist(obj: JSONObject): PlaylistRef? {
        val id = obj.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
            ?.removePrefix("VL")?.ifBlank { null } ?: return null
        val title = obj.text("title") ?: return null
        val thumb = obj.optJSONObject("thumbnailRenderer")
            ?.optJSONObject("showCustomThumbnailRenderer")
            ?.optJSONObject("thumbnail")
            ?.thumbnails()?.lastOrNull()?.let(::absoluteUrl)
        val overlays = obj.optJSONArray("thumbnailOverlays")
        var count: String? = null
        if (overlays != null) {
            for (i in 0 until overlays.length()) {
                count = overlays.optJSONObject(i)?.collectStrings("text")?.firstOrNull { it.any(Char::isDigit) }
                if (count != null) break
            }
        }
        return PlaylistRef(id, title, thumb, count)
    }

    /**
     * Like state, subscription and bell for a video, from the signed-in watch page data. The bell
     * it reports is kept in [Bells] (every page that shows it keeps the local copy current).
     */
    suspend fun videoState(videoId: String): VideoAccountState = withContext(Dispatchers.IO) {
        val next = post("next", JSONObject().put("videoId", videoId))
        val state = parseVideoState(next)
        val owner = next.findObject("videoOwnerRenderer")
        state.channelId?.let { Bells.learn(it, state.subscribed, state.bell, owner?.text("title"), owner?.thumbnails()?.lastOrNull()?.let(::absoluteUrl)) }
        val recs = parseWatchNextRecommendations(next, videoId)
        if (recs.isNotEmpty()) AutoplayEngine.putRecommendations(videoId, recs)
        state
    }

    @Immutable
    data class HeatmapMarker(
        val startMs: Long,
        val durationMs: Long,
        val intensity: Float,
    )

    @Immutable
    data class ChapterInfo(
        val startMs: Long,
        val title: String,
        val thumbnailUrl: String? = null,
    )

    data class RelatedChip(
        val label: String,
        val selected: Boolean,
        val continuationToken: String? = null,
    )

    data class WatchNextData(
        val videos: List<VideoItem>,
        val chips: List<RelatedChip>,
        val heatmap: List<HeatmapMarker> = emptyList(),
        val chapters: List<ChapterInfo> = emptyList(),
    )

    /**
     * Fetches YouTube's official server-computed Autoplay recommendation, Up Next sidebar list,
     * and filter chips (`relatedChipCloudRenderer`) from `youtubei/v1/next`.
     */
    suspend fun watchNextData(videoId: String): WatchNextData = withContext(Dispatchers.IO) {
        val next = postAny("next", JSONObject().put("videoId", videoId))
        val data = parseWatchNextData(next, videoId)
        if (data.videos.isNotEmpty()) AutoplayEngine.putRecommendations(videoId, data.videos)
        data
    }

    /** Loads filtered related videos when tapping a chip inside Fullscreen "More videos". */
    suspend fun watchNextFilter(currentVideoId: String, continuationToken: String): List<VideoItem> =
        withContext(Dispatchers.IO) {
            val next = postAny("next", JSONObject().put("continuation", continuationToken))
            parseSecondaryVideos(next, currentVideoId)
        }

    /**
     * Fetches YouTube's official server-computed Autoplay recommendation and Up Next sidebar list
     * from `youtubei/v1/next` (works both signed-in and anonymous via `visitorData`).
     */
    suspend fun watchNextRecommendations(videoId: String): List<VideoItem> = withContext(Dispatchers.IO) {
        fetchWatchNextSync(videoId)
    }

    fun fetchWatchNextSync(videoId: String): List<VideoItem> {
        val next = postAny("next", JSONObject().put("videoId", videoId))
        val items = parseWatchNextRecommendations(next, videoId)
        if (items.isNotEmpty()) AutoplayEngine.putRecommendations(videoId, items)
        return items
    }

    private fun isAdRenderer(obj: JSONObject): Boolean {
        val text = obj.toString()
        return text.contains("adSlotRenderer") ||
            text.contains("promotedSparkles") ||
            text.contains("promotedVideoRenderer") ||
            text.contains("compactPromotedVideoRenderer")
    }

    private fun parseSecondaryVideos(root: JSONObject, currentVideoId: String): List<VideoItem> {
        val ordered = LinkedHashMap<String, VideoItem>()
        runCatching {
            val secondaryRoot = root.optJSONObject("contents")
                ?.optJSONObject("twoColumnWatchNextResults")
                ?.optJSONObject("secondaryResults")
                ?.optJSONObject("secondaryResults")
            (secondaryRoot ?: root).walk { key, obj ->
                runCatching {
                    when (key) {
                        "lockupViewModel" -> {
                            val ct = obj.optString("contentType")
                            val isVideoLockup = ct == "LOCKUP_CONTENT_TYPE_VIDEO" || (ct.isEmpty() && obj.optString("contentId").length == 11)
                            if (isVideoLockup && !isMembersOnly(obj) && !isLive(obj) && !isMovie(obj) && !isAdRenderer(obj)) {
                                parseLockup(obj)?.takeIf { it.id != currentVideoId }?.let { ordered[it.id] = it }
                            }
                        }
                        "compactVideoRenderer", "videoRenderer" -> {
                            if (!isMembersOnly(obj) && !isLive(obj) && !isMovie(obj) && !isAdRenderer(obj)) {
                                parseVideoRenderer(obj)?.takeIf { it.id != currentVideoId }?.let { ordered.putIfAbsent(it.id, it) }
                            }
                        }
                        "compactRadioRenderer", "radioRenderer" -> {
                            parseMixCard(obj)?.takeIf { it.id != currentVideoId }?.let { ordered.putIfAbsent(it.id, it) }
                        }
                    }
                }
            }
        }
        return ordered.values.toList()
    }

    private fun parseRelatedChips(root: JSONObject): List<RelatedChip> {
        val chips = mutableListOf<RelatedChip>()
        val seen = HashSet<String>()
        runCatching {
            val secondary = root.optJSONObject("contents")
                ?.optJSONObject("twoColumnWatchNextResults")
                ?.optJSONObject("secondaryResults")
                ?: root
            secondary.walk { key, obj ->
                when (key) {
                    "chipCloudChipRenderer" -> {
                        val label = obj.text("text")?.trim()?.takeIf { it.isNotBlank() } ?: return@walk
                        val token = obj.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("continuationCommand")
                            ?.optString("token")
                            ?.ifBlank { null }
                        if (seen.add(label.lowercase())) {
                            chips += RelatedChip(
                                label = label,
                                selected = obj.optBoolean("isSelected", false),
                                continuationToken = token,
                            )
                        }
                    }
                    "chipViewModel" -> {
                        val label = obj.optString("text").trim().ifBlank { obj.text("text")?.trim().orEmpty() }
                            .takeIf { it.isNotBlank() } ?: return@walk
                        val token = obj.optJSONObject("onTap")
                            ?.optJSONObject("innertubeCommand")
                            ?.optJSONObject("continuationCommand")
                            ?.optString("token")
                            ?.ifBlank { null }
                        if (seen.add(label.lowercase())) {
                            chips += RelatedChip(
                                label = label,
                                selected = obj.optBoolean("selected", false),
                                continuationToken = token,
                            )
                        }
                    }
                }
            }
        }
        return chips
    }

    internal fun parseWatchNextData(next: JSONObject, currentVideoId: String): WatchNextData =
        WatchNextData(
            videos = parseWatchNextRecommendations(next, currentVideoId),
            chips = parseRelatedChips(next),
            heatmap = parseHeatmapMarkers(next),
            chapters = parseWatchChapters(next),
        )

    internal fun parseHeatmapMarkers(root: JSONObject): List<HeatmapMarker> {
        val out = ArrayList<HeatmapMarker>()
        runCatching {
            root.forEachObject { obj ->
                obj.optJSONObject("heatMarkerRenderer")?.let { hm ->
                    val startMs = hm.optLong("timeRangeStartMillis", -1L)
                    val durationMs = hm.optLong("markerDurationMillis", 0L)
                    val score = hm.optDouble("heatMarkerIntensityScoreNormalized", Double.NaN)
                    if (startMs >= 0L && durationMs > 0L && !score.isNaN()) {
                        out += HeatmapMarker(
                            startMs = startMs,
                            durationMs = durationMs,
                            intensity = score.toFloat().coerceIn(0f, 1f),
                        )
                    }
                }
                if (obj.optString("markerType") == "MARKER_TYPE_HEATMAP" || obj.has("heatMarkersDecorations")) {
                    val arr = obj.optJSONArray("markers")
                    if (arr != null) {
                        for (i in 0 until arr.length()) {
                            val m = arr.optJSONObject(i) ?: continue
                            val startMs = m.optLong("startMillis", m.optLong("timeRangeStartMillis", -1L))
                            val durationMs = m.optLong("durationMillis", m.optLong("markerDurationMillis", 0L))
                            val score = m.optDouble(
                                "intensityScoreNormalized",
                                m.optDouble("heatMarkerIntensityScoreNormalized", Double.NaN),
                            )
                            if (startMs >= 0L && durationMs > 0L && !score.isNaN()) {
                                out += HeatmapMarker(
                                    startMs = startMs,
                                    durationMs = durationMs,
                                    intensity = score.toFloat().coerceIn(0f, 1f),
                                )
                            }
                        }
                    }
                }
            }
        }
        return out
            .distinctBy { it.startMs }
            .sortedBy { it.startMs }
    }

    internal fun parseWatchChapters(root: JSONObject): List<ChapterInfo> {
        val byStart = LinkedHashMap<Long, ChapterInfo>()
        runCatching {
            root.forEachObject { obj ->
                val ch = obj.optJSONObject("chapterRenderer")
                if (ch != null) {
                    val title = ch.text("title")?.trim()?.ifBlank { null }
                    val startMs = ch.optLong("timeRangeStartMillis", -1L)
                    val thumb = ch.thumbnails()?.lastOrNull()?.let(::absoluteUrl)
                    if (title != null && startMs >= 0L) {
                        val existing = byStart[startMs]
                        if (existing == null || (existing.thumbnailUrl == null && thumb != null)) {
                            byStart[startMs] = ChapterInfo(startMs = startMs, title = title, thumbnailUrl = thumb)
                        }
                    }
                }
                val item = obj.optJSONObject("macroMarkersListItemRenderer")
                if (item != null) {
                    val title = item.text("title")?.trim()?.ifBlank { null }
                    val watchSec = item.optJSONObject("onTap")
                        ?.optJSONObject("watchEndpoint")
                        ?.optLong("startTimeSeconds", -1L)
                        ?: item.optJSONObject("navigationEndpoint")
                            ?.optJSONObject("watchEndpoint")
                            ?.optLong("startTimeSeconds", -1L)
                        ?: -1L
                    val timeLabel = item.text("timeDescription")?.trim()
                    val startMs = if (watchSec >= 0L) watchSec * 1000L else parseDuration(timeLabel) * 1000L
                    val validStart = if (watchSec >= 0L || (timeLabel != null && DURATION.matches(timeLabel))) startMs else -1L
                    val thumb = item.optJSONObject("thumbnailDetails")?.thumbnails()?.lastOrNull()?.let(::absoluteUrl)
                        ?: item.thumbnails()?.lastOrNull()?.let(::absoluteUrl)
                    if (title != null && validStart >= 0L) {
                        val existing = byStart[validStart]
                        if (existing == null || (existing.thumbnailUrl == null && thumb != null)) {
                            byStart[validStart] = ChapterInfo(startMs = validStart, title = title, thumbnailUrl = thumb)
                        }
                    }
                }
            }
        }
        return byStart.values.sortedBy { it.startMs }
    }

    /**
     * Parses `youtubei/v1/next` recommendations:
     * 1. Extracts `autoplay` video (`playerOverlayAutoplayRenderer` / `autoplay.sets[0].autoplayVideo.watchEndpoint.videoId`).
     * 2. Extracts ordered `secondaryResults` (`lockupViewModel` first, `compactVideoRenderer`/`videoRenderer` fallback).
     * Places the official Autoplay pick first (enriched with matching sidebar metadata) followed by unique sidebar picks.
     */
    internal fun parseWatchNextRecommendations(next: JSONObject, currentVideoId: String): List<VideoItem> {
        val ordered = LinkedHashMap<String, VideoItem>()
        parseSecondaryVideos(next, currentVideoId).forEach { ordered[it.id] = it }

        val autoplayNode = runCatching {
            next.optJSONObject("contents")
                ?.optJSONObject("twoColumnWatchNextResults")
                ?.optJSONObject("autoplay")
                ?.optJSONObject("autoplay")
        }.getOrNull()
        val firstSet = runCatching { autoplayNode?.optJSONArray("sets")?.optJSONObject(0) }.getOrNull()
        val overlayAutoplay = runCatching {
            next.optJSONObject("playerOverlays")
                ?.optJSONObject("playerOverlayRenderer")
                ?.optJSONObject("autoplay")
                ?.optJSONObject("playerOverlayAutoplayRenderer")
        }.getOrNull()

        val autoplayId = runCatching {
            firstSet
                ?.optJSONObject("autoplayVideo")
                ?.optJSONObject("watchEndpoint")
                ?.optString("videoId")
                ?.takeIf { it.length == 11 && it != currentVideoId }
                ?: overlayAutoplay
                    ?.optJSONObject("nextButton")
                    ?.optJSONObject("buttonRenderer")
                    ?.optJSONObject("navigationEndpoint")
                    ?.optJSONObject("watchEndpoint")
                    ?.optString("videoId")
                    ?.takeIf { it.length == 11 && it != currentVideoId }
                ?: overlayAutoplay
                    ?.optString("videoId")
                    ?.takeIf { it.length == 11 && it != currentVideoId }
        }.getOrNull()

        if (autoplayId == null) {
            return ordered.values.toList()
        }

        val sidebarMatch = ordered.remove(autoplayId)
        val autoplayItem = sidebarMatch ?: runCatching {
            val title = overlayAutoplay?.text("videoTitle")
                ?: firstSet?.optJSONObject("autoplayVideoRenderer")?.text("title")
                ?: ""
            val byline = overlayAutoplay?.text("byline")
                ?: overlayAutoplay?.text("shortBylineText")
                ?: ""
            val durationText = overlayAutoplay?.optJSONArray("thumbnailOverlays")
                ?.let { arr ->
                    (0 until arr.length()).firstNotNullOfOrNull {
                        arr.optJSONObject(it)?.optJSONObject("thumbnailOverlayTimeStatusRenderer")?.text("text")
                    }
                }
            VideoItem(
                id = autoplayId,
                title = title,
                channel = byline,
                channelUrl = overlayAutoplay?.optJSONObject("byline")?.collectStrings("browseId")?.firstOrNull { it.startsWith("UC") }?.let { "https://www.youtube.com/channel/$it" },
                thumbnail = sharpenFeedThumbnail("https://i.ytimg.com/vi/$autoplayId/hqdefault.jpg", autoplayId),
                avatar = null,
                durationSec = parseDuration(durationText),
                views = -1,
                uploaded = null,
            )
        }.getOrNull() ?: return ordered.values.toList()

        return buildList(ordered.size + 1) {
            add(autoplayItem)
            addAll(ordered.values)
        }
    }

    internal fun parseVideoState(next: JSONObject): VideoAccountState {
        var like = LikeStatus.None
        var subscribed: Boolean? = null
        var channelId: String? = null
        var bell: Boolean? = null
        next.walk { key, obj ->
            when (key) {
                "likeStatusEntity" -> like = when (obj.optString("likeStatus")) {
                    "LIKE" -> LikeStatus.Like
                    "DISLIKE" -> LikeStatus.Dislike
                    else -> like
                }
                "subscribeButtonRenderer" -> {
                    if (obj.has("subscribed")) subscribed = obj.optBoolean("subscribed")
                    obj.optString("channelId").ifBlank { null }?.let { channelId = it }
                }
                "subscriptionStateEntity" -> if (obj.has("subscribed")) subscribed = obj.optBoolean("subscribed")
                "subscriptionNotificationToggleButtonRenderer" -> if (bell == null) bell = parseBell(obj)
                "videoOwnerRenderer" -> obj.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")
                    ?.optString("browseId")?.takeIf { it.startsWith("UC") }?.let { if (channelId == null) channelId = it }
            }
        }
        return VideoAccountState(like, subscribed, channelId, bell)
    }

    /**
     * A subscribe button's bell (`subscriptionNotificationToggleButtonRenderer`): true = "All",
     * false = "Personalized" or "None", null = can't tell. Read from the current state's icon
     * (NOTIFICATIONS_ACTIVE = All), else its id (2 All, 3 Personalized, 0 None).
     */
    internal fun parseBell(toggle: JSONObject): Boolean? {
        val current = toggle.optInt("currentStateId", -1)
        val states = toggle.optJSONArray("states")
        for (i in 0 until (states?.length() ?: 0)) {
            val s = states?.optJSONObject(i) ?: continue
            if (s.optInt("stateId", -2) != current) continue
            when (s.collectStrings("iconType").firstOrNull()) {
                "NOTIFICATIONS_ACTIVE" -> return true
                "NOTIFICATIONS_NONE", "NOTIFICATIONS_OFF" -> return false
            }
        }
        return when (current) {
            2 -> true
            0, 3 -> false
            else -> null
        }
    }

    /**
     * Every channel the account follows with its bell, from the subscriptions page (FEchannels),
     * all its pages. Null if a page failed (a partial list mustn't turn bells off).
     */
    suspend fun subscriptions(): List<SubscribedChannel>? = withContext(Dispatchers.IO) {
        val out = LinkedHashMap<String, SubscribedChannel>()
        var page: JSONObject? = post("browse", JSONObject().put("browseId", "FEchannels"))
        var pages = 0
        while (page != null) {
            val (channels, next) = parseSubscriptions(page)
            channels.forEach { out.putIfAbsent(it.ref.id, it) }
            if (next == null) break
            if (++pages >= 50) return@withContext null
            page = runCatching { post("browse", JSONObject().put("continuation", next)) }.getOrElse {
                Log.w("Yuno", "bells: subscriptions page ${pages + 1} failed (${it.message})")
                return@withContext null
            }
        }
        out.values.toList()
    }

    internal fun parseSubscriptions(root: JSONObject): Pair<List<SubscribedChannel>, String?> {
        val out = LinkedHashMap<String, SubscribedChannel>()
        var next: String? = null
        root.walk { key, obj ->
            when (key) {
                "channelRenderer", "gridChannelRenderer" -> {
                    val id = obj.optString("channelId").ifBlank { return@walk }
                    out.putIfAbsent(id, SubscribedChannel(
                        ChannelRef(id, obj.text("title") ?: "", obj.thumbnails()?.lastOrNull()?.let(::absoluteUrl)),
                        obj.findObject("subscriptionNotificationToggleButtonRenderer")?.let(::parseBell),
                    ))
                }
                "continuationItemRenderer", "continuationItemViewModel" -> obj.collectStrings("token").firstOrNull()?.let { next = it }
            }
        }
        return out.values.toList() to next
    }

    // ── Shorts ─────────────────────────────────────────────────────────────────

    /**
     * One page of the Shorts feed; [token] null for the first. YouTube's Shorts feed is no browse
     * page but the "reel sequence" that follows one short (reel/reel_watch_sequence, as on
     * youtube.com/shorts). The first page starts from a seed: signed in, the first short on your
     * Home (so the sequence is yours); else, or with none there, one from a public "shorts"
     * search — the sequence then works anonymously (checked 2026-10-28). The seed plays first.
     */
    suspend fun shorts(token: String? = null): FeedPage = withContext(Dispatchers.IO) {
        if (token != null) return@withContext parseShorts(postAny("reel/reel_watch_sequence", JSONObject().put("sequenceParams", token)))
        val seed = shortsSeed() ?: throw IOException("YouTube didn't offer any Shorts right now.")
        val page = parseShorts(postAny("reel/reel_watch_sequence", JSONObject().put("sequenceParams", reelSequenceParams(seed))))
        page.copy(videos = listOf(shortItem(seed, null)) + page.videos.filter { it.id != seed })
    }

    private fun shortsSeed(): String? {
        if (Account.signedIn) {
            runCatching { reelIds(post("browse", JSONObject().put("browseId", "FEwhat_to_watch"))).firstOrNull() }
                .getOrNull()?.let { return it }
        }
        // A different public short each time, so the generic feed doesn't always start the same way.
        return reelIds(postAny("search", JSONObject().put("query", "shorts"))).take(10).randomOrNull()
    }

    /** Every short a response links to (Home's Shorts shelf, search results), in order. */
    private fun reelIds(root: JSONObject): List<String> {
        val ids = LinkedHashSet<String>()
        root.walk { key, obj -> if (key == "reelWatchEndpoint") obj.optString("videoId").takeIf { it.length == 11 }?.let(ids::add) }
        return ids.toList()
    }

    /**
     * The sequence's start, as youtube.com encodes it (the ReelSequence protobuf, per YouTube.js):
     * 1 = the seed's id, 5 = params { 3 = 5 }, 10 = 25. Written by hand; no protobuf library.
     */
    internal fun reelSequenceParams(shortId: String): String {
        val id = shortId.toByteArray()
        val bytes = byteArrayOf(0x0A, id.size.toByte()) + id + byteArrayOf(0x2A, 0x02, 0x18, 0x05, 0x50, 25)
        return java.util.Base64.getEncoder().encodeToString(bytes)
    }

    /**
     * A reel sequence: each `entries[]` item's command carries a reelWatchEndpoint (the short's
     * id and its 9:16 first frame); the next page is `continuationEndpoint`'s token. Titles and
     * channels aren't in it; they come with the streams (YouTube.details).
     */
    internal fun parseShorts(root: JSONObject): FeedPage {
        val videos = LinkedHashMap<String, VideoItem>()
        val entries = root.optJSONArray("entries")
        for (i in 0 until (entries?.length() ?: 0)) {
            val reel = entries?.optJSONObject(i)?.optJSONObject("command")?.optJSONObject("reelWatchEndpoint") ?: continue
            val id = reel.optString("videoId").takeIf { it.length == 11 } ?: continue
            val frame = reel.optJSONObject("thumbnail")?.collectStrings("url")?.firstOrNull()
            videos.putIfAbsent(id, shortItem(id, frame))
        }
        val next = root.optJSONObject("continuationEndpoint")?.optJSONObject("continuationCommand")?.optString("token")?.ifBlank { null }
        return FeedPage(videos.values.toList(), next)
    }

    /** A short before its details load: just its id and its first frame (9:16). */
    private fun shortItem(id: String, frame: String?) = VideoItem(
        id = id, title = "", channel = "", channelUrl = null,
        thumbnail = frame ?: "https://i.ytimg.com/vi/$id/oar2.jpg",
        avatar = null, durationSec = 0, views = 0, uploaded = null,
    )

    // ── Writes ─────────────────────────────────────────────────────────────────

    suspend fun setLike(videoId: String, status: LikeStatus) = withContext(Dispatchers.IO) {
        val endpoint = when (status) {
            LikeStatus.Like -> "like/like"
            LikeStatus.Dislike -> "like/dislike"
            LikeStatus.None -> "like/removelike"
        }
        post(endpoint, JSONObject().put("target", JSONObject().put("videoId", videoId)))
        Unit
    }

    suspend fun setSubscribed(channelId: String, subscribed: Boolean) = withContext(Dispatchers.IO) {
        post(
            if (subscribed) "subscription/subscribe" else "subscription/unsubscribe",
            JSONObject().put("channelIds", JSONArray().put(channelId)),
        )
        Unit
    }

    /** The channel's bell: [all] = "All" (every upload), else "Personalized", YouTube's default. */
    suspend fun setBell(channelId: String, all: Boolean) = withContext(Dispatchers.IO) {
        post("notification/modify_channel_preference", JSONObject().put("params", bellParams(channelId, if (all) BELL_ALL else BELL_PERSONALIZED)))
        Unit
    }

    private const val BELL_PERSONALIZED = 1
    private const val BELL_ALL = 2

    /**
     * What the bell menu's items carry (modifyChannelNotificationPreferenceEndpoint.params, a
     * protobuf): 1 = channel id, 2 = { 1 = preference }, 3 = 0, 4 = 4, URL-encoded base64 as in the
     * answer. Preferences per YouTube.js: 1 Personalized, 2 All, 3 None. youtube.com's own items
     * add 10 = the watch page's video; the request works without (YouTube.js leaves it out).
     * Built here rather than taken from the menu: the menu isn't at hand everywhere (the
     * subscriptions list, Shorts), and not every menu lists "All" (next.json's, for a channel not
     * subscribed, has only Personalized / None). Written by hand; no protobuf library.
     */
    internal fun bellParams(channelId: String, preference: Int): String {
        val id = channelId.toByteArray()
        val bytes = byteArrayOf(0x0A, id.size.toByte()) + id +
            byteArrayOf(0x12, 0x02, 0x08, preference.toByte(), 0x18, 0x00, 0x20, 0x04)
        return java.net.URLEncoder.encode(java.util.Base64.getEncoder().encodeToString(bytes), "UTF-8")
    }

    suspend fun setInWatchLater(videoId: String, add: Boolean) = setInPlaylist("WL", videoId, add)

    suspend fun setInPlaylist(playlistId: String, videoId: String, add: Boolean) = withContext(Dispatchers.IO) {
        val action = if (add) JSONObject().put("action", "ACTION_ADD_VIDEO").put("addedVideoId", videoId)
        else JSONObject().put("action", "ACTION_REMOVE_VIDEO_BY_VIDEO_ID").put("removedVideoId", videoId)
        post("browse/edit_playlist", JSONObject().put("playlistId", playlistId).put("actions", JSONArray().put(action)))
        Unit
    }

    /**
     * The account's playlists for [videoId], Watch later first, each saying whether the video is
     * in it: what youtube.com's "Save to…" dialog lists (GitHub issue #12). If that answer can't
     * be read, the Library's playlists stand in, without knowing which hold the video.
     */
    suspend fun saveChoices(videoId: String): List<PlaylistChoice> = withContext(Dispatchers.IO) {
        val answer = post(
            "playlist/get_add_to_playlist",
            JSONObject().put("videoIds", JSONArray().put(videoId)).put("excludeWatchLater", false),
        )
        parseSaveChoices(answer).ifEmpty {
            Log.w("Yuno", "playlists: no choices in the Save dialog's answer, using the Library's list")
            playlists().map { PlaylistChoice(it.id, it.title, contains = null, privacy = null) }
        }
    }

    /** A new playlist holding [videoId]; returns its id. [privacy]: PRIVATE, UNLISTED or PUBLIC. */
    suspend fun createPlaylist(title: String, privacy: String, videoId: String): String = withContext(Dispatchers.IO) {
        val answer = post(
            "playlist/create",
            JSONObject().put("title", title).put("privacyStatus", privacy).put("videoIds", JSONArray().put(videoId)),
        )
        answer.optString("playlistId").ifBlank { throw IOException("YouTube didn't create the playlist") }
    }

    object WatchHistorySyncStatus {
        data class Snapshot(val ok: Boolean?, val detail: String, val updatedAtMs: Long)

        private val _state = MutableStateFlow(Snapshot(null, "Waiting for playback", 0L))
        val state: StateFlow<Snapshot> = _state.asStateFlow()

        fun recordSuccess(httpCode: Int, sourceTag: String) {
            _state.value = Snapshot(true, "Active (HTTP $httpCode via $sourceTag)", System.currentTimeMillis())
        }

        fun recordFailure(reason: String) {
            _state.value = Snapshot(false, "Failed ($reason)", System.currentTimeMillis())
        }

        fun reset() {
            _state.value = Snapshot(null, "Waiting for playback", 0L)
        }
    }

    private data class TrackingUrls(
        val playbackUrl: String?,
        val watchtimeUrl: String,
        val clientName: String,
        val clientNameId: String,
        val clientVersion: String,
        val origin: String,
        val sourceTag: String,
        val cachedAtMs: Long = System.currentTimeMillis(),
    )

    private val trackingCache = ConcurrentHashMap<String, TrackingUrls>()
    private const val TRACKING_CACHE_TTL_MS = 20 * 60_000L

    /** One video being watched: the tracking URLs for playback & watch-time pings. */
    class WatchSession(
        val videoId: String,
        val watchtimeUrl: String,
        val cpn: String,
        val playbackUrl: String? = null,
        val isMusic: Boolean = false,
        val clientVersion: String = Account.clientVersion(),
        val clientName: String = "WEB",
        val clientNameId: String = "1",
        val origin: String = Account.ORIGIN,
        val sourceTag: String = "WEB",
    )

    internal fun newCpn(): String =
        (1..16).map { CPN_ALPHABET[Random.nextInt(CPN_ALPHABET.length)] }.joinToString("")

    private fun cleanTrackingUrl(raw: String?): String? =
        raw?.trim()?.replace("\\u0026", "&")?.replace("\\/", "/")?.ifBlank { null }

    private fun extractTrackingFromJson(
        root: JSONObject,
        videoId: String,
        clientName: String,
        clientNameId: String,
        clientVersion: String,
        origin: String,
        sourceTag: String,
    ): TrackingUrls? {
        val startSec = root.optJSONObject("playerConfig")
            ?.optJSONObject("playbackStartConfig")
            ?.optLong("startSeconds", 0L)
            ?.takeIf { it >= 5L }
        val durSec = root.optJSONObject("videoDetails")?.optString("lengthSeconds")?.toLongOrNull() ?: 0L
        if (startSec != null) {
            CloudResumeStore.put(videoId, startTimeSec = startSec, percentWatched = null, durationSec = durSec)
        }
        val tracking = root.optJSONObject("playbackTracking") ?: return null
        val watchtime = cleanTrackingUrl(tracking.optJSONObject("videostatsWatchtimeUrl")?.optString("baseUrl"))
            ?: return null
        val playback = cleanTrackingUrl(tracking.optJSONObject("videostatsPlaybackUrl")?.optString("baseUrl"))
        return TrackingUrls(
            playbackUrl = playback,
            watchtimeUrl = watchtime,
            clientName = clientName,
            clientNameId = clientNameId,
            clientVersion = clientVersion,
            origin = origin,
            sourceTag = sourceTag,
        )
    }

    private fun extractJsonObjectAfterKey(source: String, key: String): JSONObject? {
        val marker = "\"$key\""
        var idx = source.indexOf(marker)
        while (idx >= 0) {
            var p = idx + marker.length
            while (p < source.length && source[p].isWhitespace()) p++
            if (p < source.length && source[p] == ':') {
                p++
                while (p < source.length && source[p].isWhitespace()) p++
                if (p < source.length && source[p] == '{') {
                    val start = p
                    var depth = 0
                    var inStr = false
                    var esc = false
                    while (p < source.length) {
                        val ch = source[p]
                        when {
                            esc -> esc = false
                            inStr && ch == '\\' -> esc = true
                            ch == '"' -> inStr = !inStr
                            !inStr && ch == '{' -> depth++
                            !inStr && ch == '}' -> {
                                depth--
                                if (depth == 0) {
                                    return runCatching { JSONObject(source.substring(start, p + 1)) }.getOrNull()
                                }
                            }
                        }
                        p++
                    }
                }
            }
            idx = source.indexOf(marker, idx + marker.length)
        }
        return null
    }

    private fun callPlayerForTracking(
        url: String,
        videoId: String,
        clientName: String,
        clientNameId: String,
        clientVersion: String,
        origin: String,
        userAgent: String,
    ): Pair<Int, JSONObject?> {
        val auth = Account.authorization(origin) ?: throw NotSignedInException()
        val body = JSONObject()
            .put("context", buildClientContext(clientName, clientVersion))
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)
        val request = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody(JSON_TYPE))
            .applyAccountHeaders(
                auth = auth,
                clientNameId = clientNameId,
                clientVer = clientVersion,
                origin = origin,
                userAgent = userAgent,
            )
            .build()
        historyHttpClient.newCall(request).execute().use { r ->
            Account.absorbSetCookies(r.headers("Set-Cookie"))
            val text = r.body?.string().orEmpty()
            if (!r.isSuccessful) return r.code to null
            val json = runCatching { JSONObject(text) }.getOrNull()
            json?.optJSONObject("responseContext")?.optString("visitorData")?.ifBlank { null }?.let {
                Account.updateVisitorData(it)
            }
            return r.code to json
        }
    }

    private fun fetchPlaybackTracking(videoId: String, isMusic: Boolean): TrackingUrls? {
        val cacheKey = "${if (isMusic) "M" else "V"}:$videoId"
        val now = System.currentTimeMillis()
        trackingCache[cacheKey]?.takeIf { now - it.cachedAtMs < TRACKING_CACHE_TTL_MS }?.let { return it }

        // Tier 1: Signed-in WEB (or WEB_REMIX in Music Mode) /youtubei/v1/player
        val t1Client = if (isMusic) "WEB_REMIX" else "WEB"
        val t1ClientId = if (isMusic) "67" else "1"
        val t1Version = if (isMusic) com.yuno.music.YouTubeMusicApi.currentWebRemixVersion() else Account.clientVersion()
        val t1Origin = if (isMusic) MUSIC_ORIGIN else Account.ORIGIN
        val t1Endpoint = if (isMusic) "${MUSIC_BASE}player?prettyPrint=false" else "${BASE}player?prettyPrint=false"
        val t1Status: String = try {
            val (code, json) = callPlayerForTracking(
                url = t1Endpoint,
                videoId = videoId,
                clientName = t1Client,
                clientNameId = t1ClientId,
                clientVersion = t1Version,
                origin = t1Origin,
                userAgent = CHROME_UA,
            )
            val parsed = json?.let {
                extractTrackingFromJson(it, videoId, t1Client, t1ClientId, t1Version, t1Origin, t1Client)
            }
            if (parsed != null) {
                trackingCache[cacheKey] = parsed
                return parsed
            }
            if (code !in 200..299) code.toString() else "no-track"
        } catch (t: Throwable) {
            t.message?.take(12) ?: "err"
        }

        // Tier 2: Signed-in TVHTML5 /youtubei/v1/player (no Web BotGuard required)
        val t2Status: String = try {
            val (code, json) = callPlayerForTracking(
                url = "${BASE}player?prettyPrint=false",
                videoId = videoId,
                clientName = TV_CLIENT_NAME,
                clientNameId = TV_CLIENT_ID,
                clientVersion = TV_CLIENT_VERSION,
                origin = Account.ORIGIN,
                userAgent = TV_UA,
            )
            val parsed = json?.let {
                extractTrackingFromJson(it, videoId, TV_CLIENT_NAME, TV_CLIENT_ID, TV_CLIENT_VERSION, Account.ORIGIN, "TVHTML5")
            }
            if (parsed != null) {
                trackingCache[cacheKey] = parsed
                return parsed
            }
            if (code !in 200..299) code.toString() else "no-track"
        } catch (t: Throwable) {
            t.message?.take(12) ?: "err"
        }

        // Tier 3: Authenticated Watch Page HTML -> extract playbackTracking from ytInitialPlayerResponse
        val t3Status: String = try {
            val watchReq = Request.Builder()
                .url("${Account.ORIGIN}/watch?v=$videoId&bpctr=9999999999&has_verified=1")
                .header("User-Agent", CHROME_UA)
                .header("Accept-Language", "en-US,en;q=0.9")
                .header("Cookie", Account.cookieHeader())
                .header("X-Goog-AuthUser", "0")
                .apply { Account.pageId()?.let { header("X-Goog-PageId", it) } }
                .build()
            historyHttpClient.newCall(watchReq).execute().use { r ->
                Account.absorbSetCookies(r.headers("Set-Cookie"))
                val html = r.body?.string().orEmpty()
                if (!r.isSuccessful) {
                    r.code.toString()
                } else {
                    val trackingObj = extractJsonObjectAfterKey(html, "playbackTracking")
                    if (trackingObj == null) {
                        "no-json"
                    } else {
                        val syntheticRoot = JSONObject().put("playbackTracking", trackingObj)
                        extractJsonObjectAfterKey(html, "playerConfig")?.let { syntheticRoot.put("playerConfig", it) }
                        extractJsonObjectAfterKey(html, "videoDetails")?.let { syntheticRoot.put("videoDetails", it) }
                        val parsed = extractTrackingFromJson(
                            syntheticRoot,
                            videoId,
                            clientName = "WEB",
                            clientNameId = "1",
                            clientVersion = Account.clientVersion(),
                            origin = Account.ORIGIN,
                            sourceTag = "WatchPage",
                        )
                        if (parsed != null) {
                            trackingCache[cacheKey] = parsed
                            return parsed
                        }
                        "no-track"
                    }
                }
            }
        } catch (t: Throwable) {
            t.message?.take(12) ?: "err"
        }

        WatchHistorySyncStatus.recordFailure("T1:$t1Status/T2:$t2Status/T3:$t3Status")
        return null
    }

    /**
     * Resolves signed-in `playbackTracking` (`videostatsPlaybackUrl` + `videostatsWatchtimeUrl`)
     * via the 3-tier authenticated resolver (`WEB`/`WEB_REMIX` -> `TVHTML5` -> WatchPage HTML)
     * without blocking or altering [Net].
     */
    fun resolveWatchSession(videoId: String, isMusic: Boolean = false): WatchSession? {
        if (!Account.signedIn || videoId.isBlank()) return null
        val urls = fetchPlaybackTracking(videoId, isMusic = isMusic) ?: return null
        return WatchSession(
            videoId = videoId,
            watchtimeUrl = urls.watchtimeUrl,
            cpn = newCpn(),
            playbackUrl = urls.playbackUrl,
            isMusic = isMusic,
            clientVersion = urls.clientVersion,
            clientName = urls.clientName,
            clientNameId = urls.clientNameId,
            origin = urls.origin,
            sourceTag = urls.sourceTag,
        )
    }

    /** Fires `stats/playback` once actual playback passes the >2s start threshold. */
    fun pingPlaybackStart(
        session: WatchSession,
        elapsedSec: Double = 2.0,
        durationSec: Double = 0.0,
    ) {
        val base = session.playbackUrl ?: return
        val locale = Locale.getDefault()
        val hl = "${locale.language.ifBlank { "en" }}_${locale.country.ifBlank { "IN" }}"
        val cr = locale.country.ifBlank { "IN" }
        fun f(x: Double) = String.format(Locale.US, "%.3f", x.coerceAtLeast(0.0))
        val query = buildMissingQueryParams(
            baseUrl = base,
            params = buildList {
                add("ver" to "2")
                add("c" to session.clientName)
                add("cver" to session.clientVersion)
                add("cpn" to session.cpn)
                add("el" to "detailpage")
                add("ns" to "yt")
                add("docid" to session.videoId)
                if (durationSec > 0.0) add("len" to f(durationSec))
                add("rt" to f(elapsedSec))
                add("hl" to hl)
                add("cr" to cr)
                add("muted" to "0")
                add("volume" to "100")
            },
        )
        ping(base, query, session, endpointLabel = "playback")
    }

    /** Convenience wrapper for legacy callers: resolves and immediately fires `stats/playback`. */
    fun startWatch(videoId: String): WatchSession? {
        val s = resolveWatchSession(videoId) ?: return null
        pingPlaybackStart(s)
        return s
    }

    /**
     * Reports what was played since the last ping: the stretches of the video ([starts] →
     * [ends], seconds), where playback is now ([positionSec]), total duration ([durationSec])
     * and how long the session has run ([elapsedSec]).
     */
    fun pingWatchtime(
        session: WatchSession,
        positionSec: Double,
        starts: List<Double>,
        ends: List<Double>,
        playing: Boolean,
        elapsedSec: Double,
        final: Boolean,
        durationSec: Double = 0.0,
        ended: Boolean = false,
    ) {
        fun f(x: Double) = String.format(Locale.US, "%.3f", x.coerceAtLeast(0.0))
        val rt = f(elapsedSec)
        val locale = Locale.getDefault()
        val hl = "${locale.language.ifBlank { "en" }}_${locale.country.ifBlank { "IN" }}"
        val cr = locale.country.ifBlank { "IN" }
        val stateStr = when {
            ended -> "ended"
            playing -> "playing"
            else -> "paused"
        }
        val query = buildMissingQueryParams(
            baseUrl = session.watchtimeUrl,
            params = buildList {
                add("ver" to "2")
                add("cpn" to session.cpn)
                add("docid" to session.videoId)
                add("cmt" to f(positionSec))
                if (durationSec > 0.0) add("len" to f(durationSec))
                add("st" to starts.joinToString(",") { f(it) })
                add("et" to ends.joinToString(",") { f(it) })
                add("state" to stateStr)
                add("rt" to rt)
                add("rtn" to rt)
                add("rti" to elapsedSec.toInt().toString())
                add("lact" to Random.nextInt(800, 4000).toString())
                add("volume" to "100")
                add("muted" to "0")
                add("fs" to "0")
                add("hl" to hl)
                add("cr" to cr)
                add("c" to session.clientName)
                add("cver" to session.clientVersion)
                add("el" to "detailpage")
                add("ns" to "yt")
                if (final) add("final" to "1")
            },
        )
        ping(session.watchtimeUrl, query, session, endpointLabel = "watchtime")
    }

    private fun buildMissingQueryParams(baseUrl: String, params: List<Pair<String, String>>): String {
        val existingQuery = baseUrl.substringAfter('?', "")
        val existingKeys = existingQuery
            .split('&')
            .mapNotNull { it.substringBefore('=').takeIf { k -> k.isNotBlank() } }
            .toHashSet()
        return params
            .filter { (k, _) -> k !in existingKeys }
            .joinToString("&") { (k, v) -> "$k=${java.net.URLEncoder.encode(v, "UTF-8")}" }
    }

    private fun normalizeStatsUrl(rawBase: String, extraQuery: String, origin: String): String {
        val normalizedBase = rawBase.replaceFirst(
            Regex("^https?://s\\.youtube\\.com", RegexOption.IGNORE_CASE),
            origin,
        )
        if (extraQuery.isBlank()) return normalizedBase
        return normalizedBase + (if ('?' in normalizedBase) "&" else "?") + extraQuery
    }

    private fun ping(base: String, query: String, session: WatchSession, endpointLabel: String) {
        val origin = session.origin
        val auth = Account.authorization(origin)
        val ua = if (session.clientName == TV_CLIENT_NAME) TV_UA else CHROME_UA
        val finalUrl = normalizeStatsUrl(base, query, origin)
        val request = Request.Builder().url(finalUrl)
            .applyAccountHeaders(
                auth = auth,
                clientNameId = session.clientNameId,
                clientVer = session.clientVersion,
                origin = origin,
                userAgent = ua,
            )
            .build()
        try {
            historyHttpClient.newCall(request).execute().use { r ->
                Account.absorbSetCookies(r.headers("Set-Cookie"))
                if (r.isSuccessful) {
                    WatchHistorySyncStatus.recordSuccess(r.code, session.sourceTag)
                } else {
                    WatchHistorySyncStatus.recordFailure("HTTP ${r.code} on $endpointLabel")
                    throw IOException("stats ping ${r.code}")
                }
            }
        } catch (t: Throwable) {
            if (t !is IOException || !t.message.orEmpty().startsWith("stats ping ")) {
                WatchHistorySyncStatus.recordFailure("${t.message ?: "net error"} on $endpointLabel")
            }
            throw t
        }
    }

    private const val CPN_ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-_"

    // ── Parsing ────────────────────────────────────────────────────────────────

    /**
     * Pulls every video out of a browse response, whichever renderer YouTube used:
     * the classic videoRenderer family or the newer lockupViewModel. Shorts are skipped.
     */
    internal fun parseFeed(root: JSONObject, includeLive: Boolean = false): FeedPage {
        val videos = LinkedHashMap<String, VideoItem>()
        var next: String? = null
        root.walk { key, obj ->
            when (key) {
                // Members-only videos can't be played (anonymous extraction) and full movies/TV
                // aren't wanted (Derek). Live streams stay out of every feed except a channel's
                // Live tab, which is the list of them.
                "videoRenderer", "gridVideoRenderer", "compactVideoRenderer", "playlistVideoRenderer" ->
                    if (!isMembersOnly(obj) && (includeLive || !isLive(obj)) && !isMovie(obj)) parseVideoRenderer(obj)?.let { videos.putIfAbsent(it.id, it) }
                "radioRenderer", "compactRadioRenderer" ->
                    if (!isAdRenderer(obj)) parseMixCard(obj)?.let { videos.putIfAbsent(it.id, it) }
                "lockupViewModel" -> {
                    val ct = obj.optString("contentType")
                    val contentId = obj.optString("contentId")
                    val isVideoLockup = ct == "LOCKUP_CONTENT_TYPE_VIDEO" || (ct.isEmpty() && contentId.length == 11)
                    if (isVideoLockup && !isMembersOnly(obj) && (includeLive || !isLive(obj)) && !isMovie(obj)) {
                        parseLockup(obj)?.let { videos.putIfAbsent(it.id, it) }
                    } else if (!includeLive && !isAdRenderer(obj) && (ct.contains("PLAYLIST") || contentId.startsWith("RD"))) {
                        parseMixLockup(obj)?.let { videos.putIfAbsent(it.id, it) }
                    }
                }
                // Only the feed's own "load more" item (old and new names); chip filters
                // carry tokens too and must not be mistaken for the next page.
                "continuationItemRenderer", "continuationItemViewModel" ->
                    obj.collectStrings("token").firstOrNull()?.let { next = it }
            }
        }
        return FeedPage(videos.values.toList(), next)
    }

    /**
     * Subscriptions in upload order, newest first (Derek; GitHub #50). YouTube's web feed opens with a
     * "Most relevant" shelf of its own picks (out of date order) before the uploads; that shelf is left
     * out. Each page is then kept newest first by its ages ("3 hours ago"; stable, so videos of the same
     * age keep YouTube's order, and one without an age keeps its place after the one before it).
     */
    internal fun parseSubscriptionsFeed(root: JSONObject): FeedPage {
        root.walk { key, shelf ->
            if (key != "richShelfRenderer" && key != "shelfRenderer") return@walk
            val title = shelf.text("title") ?: shelf.optJSONObject("header")?.collectStrings("content")?.firstOrNull()
            // Emptied in place: walk() goes into it next and finds nothing.
            if (title?.trim().equals(MOST_RELEVANT, ignoreCase = true)) shelf.keys().asSequence().toList().forEach(shelf::remove)
        }
        val page = parseFeed(root)
        var last = 0L
        val ages = page.videos.associate { v -> v.id to (NewVideos.ageMs(v.uploaded) ?: last).also { last = it } }
        return page.copy(videos = page.videos.sortedBy { ages[it.id] })
    }

    private const val MOST_RELEVANT = "Most relevant"

    /**
     * Home's category chips: `feedFilterChipBarRenderer` (the grid's header) → `chipCloudChipRenderer`
     * {text, isSelected, navigationEndpoint.continuationCommand.token}, as captured 2026-11-02;
     * the view-model form (`chipBarViewModel` → `chipViewModel` {text, selected,
     * tapCommand.innertubeCommand.continuationCommand.token}) is read too in case Home moves to it.
     * The selected chip is the feed already shown ("All"), so its token is null. Chips that load
     * nothing by continuation (a drop-down, a link elsewhere) are left out, and so are
     * [SKIPPED_CHIPS]. YouTube is always asked in English, so the titles are stable keys.
     */
    internal fun parseHomeChips(root: JSONObject): List<FeedChip> {
        val out = mutableListOf<FeedChip>()
        fun add(title: String?, selected: Boolean, token: String?) {
            val name = title?.trim()?.ifBlank { null } ?: return
            if (SKIPPED_CHIPS.any { it.equals(name, ignoreCase = true) }) return
            if (out.any { it.title == name }) return
            when {
                selected -> out += FeedChip(name, null)
                token != null -> out += FeedChip(name, token)
            }
        }
        fun tokenOf(command: JSONObject?): String? {
            if (command == null) return null
            command.optJSONObject("continuationCommand")?.optString("token")?.ifBlank { null }?.let { return it }
            val browse = command.optJSONObject("browseEndpoint") ?: return null
            val bid = browse.optString("browseId").ifBlank { return null }
            val params = browse.optString("params").orEmpty()
            return "$BROWSE_CHIP_PREFIX$bid|$params"
        }
        val bar = root.findObject("feedFilterChipBarRenderer")
        if (bar != null) {
            bar.walk { key, chip ->
                if (key == "chipCloudChipRenderer") add(chip.text("text"), chip.optBoolean("isSelected"), tokenOf(chip.optJSONObject("navigationEndpoint")))
            }
            return out
        }
        val grid = root.findObject("richGridRenderer")?.optJSONObject("header")?.optJSONObject("chipBarViewModel") ?: return out
        grid.walk { key, chip ->
            if (key != "chipViewModel" || chip.optString("displayType").endsWith("DROP_DOWN")) return@walk
            val cmd = chip.optJSONObject("tapCommand")?.optJSONObject("innertubeCommand")
                ?: chip.optJSONObject("onTap")?.optJSONObject("innertubeCommand")
            add(chip.optString("text"), chip.optBoolean("selected"), tokenOf(cmd))
        }
        return out
    }

    /**
     * A channel tab's filters, as Flow's `channelFilterGroups`. A chip whose tap opens a sheet
     * (`showSheetCommand` → `listItemViewModel`) is one dropdown — Latest, Popular, Oldest — even
     * when Members only and Public sit beside it. A parser that only reads the chip's own
     * continuation sees no options and drops the menu. Plain chips stay a second group. The
     * playlists sort menu (`sortFilterSubMenuRenderer`) is another dropdown, carried as browse params.
     */
    internal fun parseChannelFilters(root: JSONObject): List<ChannelFilterGroup> {
        val groups = mutableListOf<ChannelFilterGroup>()
        val chips = mutableListOf<ChannelFilterOption>()
        val bar = root.findObject("chipBarViewModel")
        val arr = bar?.optJSONArray("chips")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val chip = arr.optJSONObject(i)?.optJSONObject("chipViewModel") ?: continue
                val dropdown = chip.dropdownOptions()
                if (dropdown.isNotEmpty()) {
                    groups += ChannelFilterGroup(dropdown = true, options = dropdown)
                    continue
                }
                chip.asFilterChip()?.let(chips::add)
            }
        }
        if (chips.isNotEmpty()) groups += ChannelFilterGroup(dropdown = false, options = chips)
        root.findObject("sortFilterSubMenuRenderer")?.let { menu ->
            val items = menu.optJSONArray("subMenuItems") ?: return@let
            val options = buildList {
                for (i in 0 until items.length()) {
                    val value = items.optJSONObject(i) ?: continue
                    val label = value.text("title")?.trim()?.takeIf { it.isNotBlank() } ?: continue
                    val selected = value.flag("selected")
                    val params = value.optJSONObject("navigationEndpoint")?.browseParams()
                    add(ChannelFilterOption(label, if (selected) null else params?.let { BROWSE_PARAMS + it }, selected))
                }
            }
            if (options.isNotEmpty()) groups += ChannelFilterGroup(dropdown = true, options = options)
        }
        if (groups.none { it.dropdown }) {
            val plain = groups.firstOrNull { !it.dropdown } ?: return groups
            val sorts = plain.options.filter { it.label.lowercase() in SORT_NAMES }
            if (sorts.size >= 2) {
                val rest = plain.options.filter { it.label.lowercase() !in SORT_NAMES }
                groups.clear()
                groups += ChannelFilterGroup(dropdown = true, options = sorts)
                if (rest.isNotEmpty()) groups += ChannelFilterGroup(dropdown = false, options = rest)
            }
        }
        return groups
    }

    /** Latest / Popular / Oldest, the titles YouTube sends while the client asks in English. */
    private val SORT_NAMES = setOf("latest", "popular", "oldest")

    /** A sheet chip's rows. Empty when the chip is not a dropdown. */
    private fun JSONObject.dropdownOptions(): List<ChannelFilterOption> {
        val list = optJSONObject("tapCommand")
            ?.optJSONObject("innertubeCommand")
            ?.optJSONObject("showSheetCommand")
            ?.optJSONObject("panelLoadingStrategy")
            ?.optJSONObject("inlineContent")
            ?.optJSONObject("sheetViewModel")
            ?.optJSONObject("content")
            ?.optJSONObject("listViewModel")
            ?.optJSONArray("listItems") ?: return emptyList()
        return buildList {
            for (i in 0 until list.length()) {
                val item = list.optJSONObject(i)?.optJSONObject("listItemViewModel") ?: continue
                val label = item.text("title")?.trim()?.takeIf { it.isNotBlank() } ?: continue
                val selected = item.flag("isSelected")
                val token = item.optJSONObject("rendererContext")?.firstContinuationToken()
                add(ChannelFilterOption(label, if (selected) null else token, selected))
            }
        }
    }

    /** An ordinary filter chip. A dropdown chip with no inline sheet is left out, not shown as one option. */
    private fun JSONObject.asFilterChip(): ChannelFilterOption? {
        if (optString("displayType").endsWith("DROP_DOWN")) return null
        val label = text("text")?.trim()?.takeIf { it.isNotBlank() } ?: return null
        if (SKIPPED_CHIPS.any { it.equals(label, ignoreCase = true) }) return null
        val token = optJSONObject("tapCommand")?.firstContinuationToken() ?: return null
        val selected = flag("selected")
        return ChannelFilterOption(label, if (selected) null else token, selected)
    }

    private fun JSONObject.flag(key: String): Boolean = when (val v = opt(key)) {
        is Boolean -> v
        is String -> v == "true"
        else -> false
    }

    private fun JSONObject.browseParams(): String? {
        optJSONObject("browseEndpoint")?.optString("params")?.ifBlank { null }?.let { return it }
        var params: String? = null
        walk { key, obj -> if (params == null && key == "browseEndpoint") params = obj.optString("params").ifBlank { null } }
        return params
    }

    /**
     * Home chips Yuno shouldn't show as filter chips: "Custom feed" / "Your custom feed"
     * are AI prompt boxes with no continuation videos. Real category chips (Live, Music,
     * Podcasts, Gaming, Mixes, etc.) stay intact.
     */
    private val SKIPPED_CHIPS = listOf("Your custom feed", "Custom feed", "Customise", "Customize")

    /**
     * A channel page (its Home tab selected): `twoColumnBrowseResultsRenderer.tabs[].tabRenderer`
     * {title, endpoint.browseEndpoint.params} for each tab, and the Home tab's sections:
     * `channelVideoPlayerRenderer` (the featured video), `shelfRenderer` (title, items in
     * `content`, "See all" in `endpoint`) and `reelShelfRenderer` (Shorts). Captured anonymously
     * 2026-11-04. Shelves with nothing playable (Posts) are left out.
     */
    internal fun parseChannelHome(root: JSONObject, channelId: String): ChannelHome {
        val tabs = LinkedHashMap<ChannelTab, String>()
        var homeContent: JSONObject? = null
        val list = root.optJSONObject("contents")?.optJSONObject("twoColumnBrowseResultsRenderer")?.optJSONArray("tabs")
        for (i in 0 until (list?.length() ?: 0)) {
            val node = list?.optJSONObject(i) ?: continue
            val tab = node.optJSONObject("tabRenderer") ?: node.optJSONObject("expandableTabRenderer") ?: continue
            // Flow reads the tab from its URL, not its title, so a translated "Shows" still lands.
            val kind = tab.toChannelTab(isFirst = i == 0) ?: continue
            val params = tab.optJSONObject("endpoint")?.optJSONObject("browseEndpoint")?.optString("params")?.ifBlank { null } ?: continue
            tabs.putIfAbsent(kind, params)
            if (kind == ChannelTab.Home && homeContent == null) homeContent = tab.optJSONObject("content")
        }
        var featured: VideoItem? = null
        val shelves = mutableListOf<ChannelShelf>()
        homeContent?.walk { key, obj ->
            when (key) {
                "channelVideoPlayerRenderer" -> if (featured == null) featured = parseFeatured(obj)
                "shelfRenderer", "reelShelfRenderer" -> parseShelf(obj, key == "reelShelfRenderer", channelId, tabs.keys)?.let(shelves::add)
            }
        }
        return ChannelHome(tabs, featured, shelves, handle = channelHandle(root))
    }

    /** `@name` from `channelMetadataRenderer.vanityChannelUrl` (`http://www.youtube.com/@name`). */
    internal fun channelHandle(root: JSONObject): String? {
        val vanity = root.findObject("channelMetadataRenderer")?.optString("vanityChannelUrl").orEmpty()
        return vanity.substringAfterLast('/').substringBefore('?').takeIf { it.startsWith("@") && it.length > 1 }
    }

    private fun parseFeatured(o: JSONObject): VideoItem? {
        val id = o.optString("videoId").takeIf { it.length == 11 } ?: return null
        return VideoItem(
            id = id,
            title = o.text("title") ?: return null,
            channel = "", channelUrl = null,
            thumbnail = sharpenFeedThumbnail("https://i.ytimg.com/vi/$id/hqdefault.jpg", id),
            avatar = null, durationSec = 0,
            views = parseViews(o.text("viewCountText")),
            uploaded = o.text("publishedTimeText"),
            live = isOnAir(o),
        )
    }

    private fun parseShelf(o: JSONObject, reel: Boolean, channelId: String, tabs: Set<ChannelTab>): ChannelShelf? {
        val title = o.text("title")?.trim()?.ifBlank { null } ?: return null
        val videos = LinkedHashMap<String, VideoItem>()
        val shorts = LinkedHashMap<String, VideoItem>()
        val playlists = LinkedHashMap<String, PlaylistRef>()
        val channels = LinkedHashMap<String, ChannelRef>()
        (o.optJSONObject("content") ?: o).walk { key, obj ->
            when (key) {
                "videoRenderer", "gridVideoRenderer" ->
                    if (!isMembersOnly(obj) && !isLive(obj) && !isMovie(obj)) parseVideoRenderer(obj)?.let { videos.putIfAbsent(it.id, it) }
                "lockupViewModel" -> {
                    val ct = obj.optString("contentType")
                    when {
                        ct == "LOCKUP_CONTENT_TYPE_VIDEO" || (ct.isEmpty() && obj.optString("contentId").length == 11) ->
                            if (!isMembersOnly(obj) && !isLive(obj) && !isMovie(obj)) parseLockup(obj)?.let { videos[it.id] = it }
                        else -> playlistOf(key, obj)?.let { playlists.putIfAbsent(it.id, it) }
                    }
                }
                "shortsLockupViewModel", "reelItemRenderer" -> parseShortLockup(obj)?.let { shorts.putIfAbsent(it.id, it) }
                "gridPlaylistRenderer", "playlistRenderer" -> playlistOf(key, obj)?.let { playlists.putIfAbsent(it.id, it) }
                "gridChannelRenderer", "channelRenderer" -> obj.optString("channelId").takeIf { it.startsWith("UC") }?.let { id ->
                    channels.putIfAbsent(id, ChannelRef(id, obj.text("title") ?: "", obj.thumbnails()?.lastOrNull()?.let(::absoluteUrl)))
                }
            }
        }
        if (videos.isEmpty() && shorts.isEmpty() && playlists.isEmpty() && channels.isEmpty()) return null
        val browse = o.optJSONObject("endpoint")?.optJSONObject("browseEndpoint")
        val target = browse?.optString("browseId").orEmpty()
        val link = when {
            target.startsWith("VL") -> ShelfLink.Playlist(PlaylistRef(target.removePrefix("VL"), title, videos.values.firstOrNull()?.thumbnail, null))
            target == channelId -> tabOfParams(browse?.optString("params"))?.takeIf { it in tabs }?.let { ShelfLink.Tab(it) }
            reel && ChannelTab.Shorts in tabs -> ShelfLink.Tab(ChannelTab.Shorts)
            else -> null
        }
        return ChannelShelf(title, videos.values.toList(), shorts.values.toList(), playlists.values.toList(), channels.values.toList(), link)
    }

    /**
     * Which tab a channel browse's params open: they're a protobuf whose field 2 is the tab's
     * name ("videos", "shorts", "playlists"…), base64 (sometimes URL-safe, sometimes %-escaped).
     */
    internal fun tabOfParams(params: String?): ChannelTab? {
        val raw = params?.let { java.net.URLDecoder.decode(it, "UTF-8") }?.ifBlank { null } ?: return null
        val bytes = runCatching { java.util.Base64.getDecoder().decode(raw.replace('-', '+').replace('_', '/').trimEnd('=').let { it + "=".repeat((4 - it.length % 4) % 4) }) }
            .getOrNull() ?: return null
        if (bytes.size < 2 || bytes[0] != 0x12.toByte() || bytes[1] + 2 > bytes.size) return null
        return when (String(bytes, 2, bytes[1].toInt())) {
            "videos" -> ChannelTab.Videos
            "shorts" -> ChannelTab.Shorts
            "streams", "live" -> ChannelTab.Live
            "shows" -> ChannelTab.Shows
            "podcasts" -> ChannelTab.Podcasts
            "playlists" -> ChannelTab.Playlists
            "posts", "community" -> ChannelTab.Posts
            "featured" -> ChannelTab.Home
            else -> null
        }
    }

    /**
     * Flow's `toChannelTabKind`: the last segment of the tab URL. The channel root is Home.
     * A title is only the fallback, and only the landing tab with no URL is Home.
     */
    private fun JSONObject.toChannelTab(isFirst: Boolean): ChannelTab? {
        val endpoint = optJSONObject("endpoint")
        // The tab path lives on the web command (`/@name/videos`). canonicalBaseUrl is the channel root on every tab.
        val url = endpoint?.optJSONObject("commandMetadata")?.optJSONObject("webCommandMetadata")?.optString("url")?.ifBlank { null }
            ?: endpoint?.optJSONObject("browseEndpoint")?.optString("canonicalBaseUrl")?.ifBlank { null }
        url.toChannelTab()?.let { return it }
        val title = optString("title").trim()
        val fromTitle = when (title.lowercase()) {
            "posts", "community" -> ChannelTab.Posts
            "live", "streams" -> ChannelTab.Live
            else -> ChannelTab.entries.firstOrNull { it != ChannelTab.About && it.title.equals(title, ignoreCase = true) }
        }
        return fromTitle ?: if (isFirst) ChannelTab.Home else null
    }

    internal fun String?.toChannelTab(): ChannelTab? {
        val segment = this?.substringBefore('?')?.trimEnd('/')?.substringAfterLast('/')?.lowercase() ?: return null
        if (segment.startsWith("@") || segment.startsWith("uc")) return ChannelTab.Home
        return when (segment) {
            "featured", "home" -> ChannelTab.Home
            "videos" -> ChannelTab.Videos
            "shorts" -> ChannelTab.Shorts
            "streams", "live" -> ChannelTab.Live
            "shows" -> ChannelTab.Shows
            "podcasts" -> ChannelTab.Podcasts
            "playlists" -> ChannelTab.Playlists
            "community", "posts" -> ChannelTab.Posts
            else -> null
        }
    }

    /** A channel's Shorts tab page: its `shortsLockupViewModel`s and the next page's token. */
    internal fun parseChannelShorts(root: JSONObject): FeedPage {
        val shorts = LinkedHashMap<String, VideoItem>()
        root.walk { key, obj -> if (key == "shortsLockupViewModel" || key == "reelItemRenderer") parseShortLockup(obj)?.let { shorts.putIfAbsent(it.id, it) } }
        return FeedPage(shorts.values.toList(), parseFeed(root).next)
    }

    /**
     * A short's tile: `shortsLockupViewModel` {onTap…reelWatchEndpoint.videoId, overlayMetadata
     * {primaryText = title, secondaryText = "739K views"}, thumbnailViewModel (9:16)}; or the older
     * `reelItemRenderer` {videoId, headline, viewCountText, thumbnail}.
     */
    private fun parseShortLockup(o: JSONObject): VideoItem? {
        val reel = o.optJSONObject("onTap")?.optJSONObject("innertubeCommand")?.optJSONObject("reelWatchEndpoint")
        val id = (reel?.optString("videoId") ?: o.optString("videoId")).takeIf { it.length == 11 } ?: return null
        val meta = o.optJSONObject("overlayMetadata")
        val title = meta?.optJSONObject("primaryText")?.optString("content")?.ifBlank { null } ?: o.text("headline") ?: return null
        val views = meta?.optJSONObject("secondaryText")?.optString("content")?.ifBlank { null } ?: o.text("viewCountText")
        val frame = (o.optJSONObject("thumbnailViewModel") ?: o.optJSONObject("thumbnail"))?.collectStrings("url")?.firstOrNull()
        return VideoItem(
            id = id, title = title, channel = "", channelUrl = null,
            thumbnail = frame?.let(::absoluteUrl) ?: "https://i.ytimg.com/vi/$id/oar2.jpg",
            avatar = null, durationSec = 0, views = parseViews(views), uploaded = null,
        )
    }

    /**
     * A live or upcoming stream (Skipii plays neither, as search already drops them). Lockups: a
     * LIVE badge on the THUMBNAIL ("LIVE" / "Now playing"); an avatar's `liveData` only means the
     * channel is live now and its other videos play fine. Older renderers: BADGE_STYLE_TYPE_LIVE_NOW,
     * the time overlay styled LIVE / UPCOMING, or `upcomingEventData` (the markers NewPipe reads).
     */
    /** On air right now, as opposed to a premiere that has not started. The thumbnail badge reads this. */
    internal fun isOnAir(o: JSONObject): Boolean {
        if (o.collectStrings("style").any { it == "BADGE_STYLE_TYPE_LIVE_NOW" || it == "LIVE" }) return true
        if (o.text("lengthText")?.equals("LIVE", ignoreCase = true) == true) return true
        val overlays = o.optJSONArray("thumbnailOverlays")
        if (overlays != null) {
            for (i in 0 until overlays.length()) {
                val status = overlays.optJSONObject(i)?.optJSONObject("thumbnailOverlayTimeStatusRenderer") ?: continue
                if (status.optString("style") == "LIVE" || status.text("text")?.equals("LIVE", ignoreCase = true) == true) return true
            }
        }
        val image = o.optJSONObject("contentImage") ?: return false
        return image.collectStrings("badgeStyle").any { it == "THUMBNAIL_OVERLAY_BADGE_STYLE_LIVE" }
    }

    internal fun isLive(o: JSONObject): Boolean {
        if (o.has("upcomingEventData")) return true
        if (o.collectStrings("style").any { it == "BADGE_STYLE_TYPE_LIVE_NOW" || it == "LIVE" || it == "UPCOMING" }) return true
        val image = o.optJSONObject("contentImage") ?: return false
        return image.collectStrings("badgeStyle").any { it == "THUMBNAIL_OVERLAY_BADGE_STYLE_LIVE" } ||
            image.collectStrings("text").any { it.equals("UPCOMING", ignoreCase = true) }
    }

    /** YouTube's "Members only" badge: BADGE_MEMBERS_ONLY (lockups) / BADGE_STYLE_TYPE_MEMBERS_ONLY (older renderers). */
    internal fun isMembersOnly(o: JSONObject): Boolean =
        o.collectStrings("badgeStyle").any { it.contains("MEMBERS_ONLY") } ||
            o.collectStrings("style").any { it == "BADGE_STYLE_TYPE_MEMBERS_ONLY" }

    /**
     * Full movies and TV (Primetime Channels like HBO Max / Shudder, YouTube Movies): a paid-offer
     * badge ("Try now", "Buy or rent") or a content rating (R, PG-13, TV-MA), which ordinary
     * uploads never carry. Older renderers: BADGE_STYLE_TYPE_YPC / BADGE_STYLE_TYPE_MEDIA;
     * lockups: a BADGE_DEFAULT whose text is the rating (not every movie has one) or a
     * BADGE_COMMERCE offer — ordinary uploads use that style only for "Fundraiser".
     */
    internal fun isMovie(o: JSONObject): Boolean {
        if (o.collectStrings("style").any { it == "BADGE_STYLE_TYPE_YPC" || it == "BADGE_STYLE_TYPE_MEDIA" }) return true
        var movie = false
        o.walk { key, badge ->
            if (key != "badgeViewModel") return@walk
            val text = badge.optString("badgeText")
            if (CONTENT_RATING.matches(text) ||
                (badge.optString("badgeStyle") == "BADGE_COMMERCE" && !text.equals("Fundraiser", ignoreCase = true))
            ) movie = true
        }
        return movie
    }

    private val CONTENT_RATING = Regex("^(G|PG|PG-13|R|NC-17|NR|TV-(Y|Y7|G|PG|14|MA))$")

    private fun parseVideoRenderer(o: JSONObject): VideoItem? {
        val id = o.optString("videoId").ifBlank { return null }
        val byline = o.optJSONObject("ownerText") ?: o.optJSONObject("shortBylineText") ?: o.optJSONObject("longBylineText")
        val channelRun = byline?.optJSONArray("runs")?.optJSONObject(0)
        val channelId = channelRun?.optJSONObject("navigationEndpoint")?.optJSONObject("browseEndpoint")?.optString("browseId")
        val duration = o.text("lengthText")
            ?: o.optString("lengthSeconds").toLongOrNull()?.let { formatDuration(it * 1000) }
            ?: o.optJSONArray("thumbnailOverlays")?.let { arr ->
                (0 until arr.length()).firstNotNullOfOrNull { arr.optJSONObject(it)?.optJSONObject("thumbnailOverlayTimeStatusRenderer")?.let { r -> r.text("text") } }
            }
        // playlistVideoRenderer packs "views • age" into videoInfo runs.
        val infoRuns = o.optJSONObject("videoInfo")?.optJSONArray("runs")?.let { runs ->
            (0 until runs.length()).map { runs.optJSONObject(it).optString("text") }.filter { it.isNotBlank() && it.trim() != "•" }
        }.orEmpty()
        val avatar = o.optJSONObject("channelThumbnailSupportedRenderers")
            ?.optJSONObject("channelThumbnailWithLinkRenderer")?.thumbnails()?.lastOrNull()
            ?: o.optJSONObject("channelThumbnail")?.thumbnails()?.lastOrNull()
        val durSec = parseDuration(duration)
        val cloudStartSec = extractStartTimeSeconds(o)
        val cloudPct = extractLegacyResumePercent(o)
        CloudResumeStore.put(id, cloudStartSec, cloudPct, durSec)
        return VideoItem(
            id = id,
            title = o.text("title") ?: return null,
            channel = channelRun?.optString("text").orEmpty(),
            channelUrl = channelId?.takeIf { it.startsWith("UC") }?.let { "https://www.youtube.com/channel/$it" },
            thumbnail = sharpenFeedThumbnail("https://i.ytimg.com/vi/$id/hqdefault.jpg", id),
            avatar = avatar?.let(::absoluteUrl),
            durationSec = durSec,
            views = parseViews(o.text("viewCountText") ?: o.text("shortViewCountText") ?: infoRuns.firstOrNull { it.contains("view") }),
            uploaded = o.text("publishedTimeText") ?: infoRuns.firstOrNull { it.contains("ago") },
            feedback = feedbackOf(o),
            live = isOnAir(o),
        )
    }

    private fun parseMixCard(o: JSONObject): VideoItem? {
        val watchEp = o.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
        val videoId = watchEp?.optString("videoId")?.takeIf { it.length == 11 }
            ?: o.collectStrings("videoId").firstOrNull { it.length == 11 }
            ?: return null
        val title = o.text("title")?.takeIf { it.isNotBlank() } ?: return null
        val sub = o.text("longBylineText") ?: o.text("shortBylineText") ?: "Mix"
        val thumb = o.thumbnails()?.lastOrNull()?.let(::absoluteUrl)
            ?: sharpenFeedThumbnail("https://i.ytimg.com/vi/$videoId/hqdefault.jpg", videoId)
        return VideoItem(
            id = videoId,
            title = title,
            channel = sub,
            channelUrl = null,
            thumbnail = thumb,
            avatar = null,
            durationSec = 0L,
            views = -1L,
            uploaded = "Mix",
            feedback = feedbackOf(o),
            live = false,
        )
    }

    private fun parseMixLockup(o: JSONObject): VideoItem? {
        val meta = o.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel") ?: return null
        val title = meta.optJSONObject("title")?.optString("content")?.ifBlank { null } ?: return null
        val watchVid = o.optJSONObject("rendererContext")
            ?.optJSONObject("commandContext")
            ?.optJSONObject("onTap")
            ?.optJSONObject("innertubeCommand")
            ?.optJSONObject("watchEndpoint")
            ?.optString("videoId")
            ?.takeIf { it.length == 11 }
            ?: o.collectStrings("videoId").firstOrNull { it.length == 11 }
            ?: return null
        val parts = mutableListOf<String>()
        meta.optJSONObject("metadata")?.optJSONObject("contentMetadataViewModel")?.optJSONArray("metadataRows")?.let { rows ->
            for (r in 0 until rows.length()) {
                val ps = rows.optJSONObject(r)?.optJSONArray("metadataParts") ?: continue
                for (p in 0 until ps.length()) ps.optJSONObject(p)?.optJSONObject("text")?.optString("content")?.ifBlank { null }?.let(parts::add)
            }
        }
        val sub = parts.joinToString(" · ").ifBlank { "Mix" }
        val thumb = o.optJSONObject("contentImage")?.collectStrings("url")?.lastOrNull()?.let(::absoluteUrl)
            ?: sharpenFeedThumbnail("https://i.ytimg.com/vi/$watchVid/hqdefault.jpg", watchVid)
        return VideoItem(
            id = watchVid,
            title = title,
            channel = sub,
            channelUrl = null,
            thumbnail = thumb,
            avatar = null,
            durationSec = 0L,
            views = -1L,
            uploaded = "Mix",
            feedback = feedbackOf(o),
            live = false,
        )
    }

    private fun parseLockup(o: JSONObject): VideoItem? {
        val id = o.optString("contentId").ifBlank { return null }
        val meta = o.optJSONObject("metadata")?.optJSONObject("lockupMetadataViewModel") ?: return null
        val title = meta.optJSONObject("title")?.optString("content")?.ifBlank { null } ?: return null
        // metadataRows: [ [channel], [views, age] ] as text parts.
        val parts = mutableListOf<String>()
        meta.optJSONObject("metadata")?.optJSONObject("contentMetadataViewModel")?.optJSONArray("metadataRows")?.let { rows ->
            for (r in 0 until rows.length()) {
                val ps = rows.optJSONObject(r)?.optJSONArray("metadataParts") ?: continue
                for (p in 0 until ps.length()) ps.optJSONObject(p)?.optJSONObject("text")?.optString("content")?.ifBlank { null }?.let(parts::add)
            }
        }
        val avatar = meta.optJSONObject("image")?.collectStrings("url")?.firstOrNull()
        val channelBrowseId = meta.optJSONObject("image")?.collectStrings("browseId")?.firstOrNull { it.startsWith("UC") }
            ?: meta.optJSONObject("metadata")?.collectStrings("browseId")?.firstOrNull { it.startsWith("UC") }
            ?: o.collectStrings("browseId").firstOrNull { it.startsWith("UC") }
        val duration = o.optJSONObject("contentImage")?.collectStrings("text")?.firstOrNull { DURATION.matches(it) }
        val durSec = parseDuration(duration)
        val cloudStartSec = extractStartTimeSeconds(o)
        val cloudPct = extractLockupResumePercent(o) ?: extractLegacyResumePercent(o)
        CloudResumeStore.put(id, cloudStartSec, cloudPct, durSec)
        return VideoItem(
            id = id,
            title = title,
            channel = parts.firstOrNull { !it.contains("view") && !it.contains("ago") }.orEmpty(),
            channelUrl = channelBrowseId?.let { "https://www.youtube.com/channel/$it" },
            thumbnail = sharpenFeedThumbnail("https://i.ytimg.com/vi/$id/hqdefault.jpg", id),
            avatar = avatar?.let(::absoluteUrl),
            durationSec = durSec,
            views = parseViews(parts.firstOrNull { it.contains("view") }),
            uploaded = parts.firstOrNull { it.contains("ago") },
            feedback = feedbackOf(o),
            live = isOnAir(o),
        )
    }

    private val feedbackUndoTokens = ConcurrentHashMap<String, String>()

    internal fun undoTokenFor(feedbackToken: String): String? = feedbackUndoTokens[feedbackToken]

    /**
     * A card's "Not interested" and "Don't recommend channel" (#16): items of its ⋮ menu that carry a
     * feedbackEndpoint — a lockup's sheet (listItemViewModel) or an older renderer's menuServiceItemRenderer.
     * Known by YouTube's icon (NOT_INTERESTED / REMOVE), else by the English label (hl=en). Signed out, the
     * menu holds only Add to queue and Share, so cards have none.
     */
    internal fun feedbackOf(o: JSONObject): CardFeedback? {
        var notInterested: String? = null
        var dontRecommend: String? = null
        o.walk { key, item ->
            val label: String?
            val icon: String?
            val endpoint: JSONObject?
            val actionsContainer: JSONObject?
            when (key) {
                "listItemViewModel" -> {
                    label = item.optJSONObject("title")?.optString("content")
                    icon = item.optJSONObject("leadingImage")?.collectStrings("imageName")?.firstOrNull()
                    val cmd = item.optJSONObject("rendererContext")?.optJSONObject("commandContext")?.optJSONObject("onTap")
                        ?.optJSONObject("innertubeCommand")
                    endpoint = cmd?.optJSONObject("feedbackEndpoint")
                    actionsContainer = endpoint ?: cmd
                }
                "menuServiceItemRenderer" -> {
                    label = item.text("text")
                    icon = item.optJSONObject("icon")?.optString("iconType")
                    val ep = item.optJSONObject("serviceEndpoint")
                    endpoint = ep?.optJSONObject("feedbackEndpoint")
                    actionsContainer = endpoint ?: ep
                }
                else -> return@walk
            }
            val token = endpoint?.optString("feedbackToken")?.ifBlank { null } ?: return@walk
            val undoToken = actionsContainer?.collectStrings("feedbackToken")
                ?.firstOrNull { it.isNotBlank() && it != token }
            if (!undoToken.isNullOrBlank()) feedbackUndoTokens[token] = undoToken
            val words = label.orEmpty().replace('\u2019', '\'')
            when {
                icon == "NOT_INTERESTED" || words.equals("Not interested", ignoreCase = true) -> if (notInterested == null) notInterested = token
                icon == "REMOVE" || words.startsWith("Don't recommend", ignoreCase = true) -> if (dontRecommend == null) dontRecommend = token
            }
        }
        return if (notInterested == null && dontRecommend == null) null else CardFeedback(notInterested, dontRecommend)
    }

    /** Sends a card's feedback token (Not interested / Don't recommend channel) to the account. */
    suspend fun sendFeedback(token: String) = withContext(Dispatchers.IO) {
        val answer = post(
            "feedback",
            JSONObject()
                .put("feedbackTokens", JSONArray().put(token))
                .put("isFeedbackTokenUnencrypted", false)
                .put("shouldMerge", false),
        )
        val processed = answer.optJSONArray("feedbackResponses")?.optJSONObject(0)?.optBoolean("isProcessed", true) ?: true
        check(processed) { "feedback not processed" }
    }

    private val DURATION = Regex("^\\d{1,2}(:\\d{2}){1,2}$")

    private fun parseDuration(text: String?): Long {
        val t = text?.trim() ?: return 0
        if (!DURATION.matches(t)) return 0
        return t.split(':').fold(0L) { acc, part -> acc * 60 + (part.toLongOrNull() ?: 0) }
    }

    /** "1,234,567 views", "1.2M views", "No views" → count, or -1 when unknown. */
    internal fun parseViews(text: String?): Long {
        val t = text?.lowercase()?.replace(",", "")?.trim() ?: return -1
        if (t.startsWith("no ")) return 0
        val m = Regex("([\\d.]+)\\s*([kmb]?)").find(t) ?: return -1
        val n = m.groupValues[1].toDoubleOrNull() ?: return -1
        val mult = when (m.groupValues[2]) { "k" -> 1e3; "m" -> 1e6; "b" -> 1e9; else -> 1.0 }
        return (n * mult).toLong()
    }

    private fun absoluteUrl(url: String) = if (url.startsWith("//")) "https:$url" else url

    /**
     * The landing page has a one-line description and no links. The token for the About panel is on
     * the "and N more links" suffix, or, when the channel has only one link, on the description's
     * "…more". Flow reads the same two places (`channelAboutContinuation`).
     */
    internal fun JSONObject.channelAboutContinuation(): String? {
        var suffix: String? = null
        var description: String? = null
        walk { key, obj ->
            if (suffix == null && key == "attributionViewModel") suffix = obj.optJSONObject("suffix")?.firstContinuationToken()
            if (description == null && key == "pageHeaderViewModel") description = obj.optJSONObject("description")?.firstContinuationToken()
        }
        return suffix ?: description
    }

    /** `aboutChannelViewModel` from the About continuation: description, counts, and external links. */
    internal fun parseChannelAbout(root: JSONObject): ChannelAboutInfo? {
        val model = root.findObject("aboutChannelViewModel") ?: return null
        return ChannelAboutInfo(
            description = model.text("description")?.trim()?.ifBlank { null },
            country = model.text("country"),
            joined = model.text("joinedDateText"),
            views = model.text("viewCountText"),
            videos = model.text("videoCountText"),
            subscribers = model.text("subscriberCountText"),
            canonical = model.optString("canonicalChannelUrl").ifBlank { null },
            links = model.aboutLinks(),
        )
    }

    private fun JSONObject.aboutLinks(): List<ChannelLink> {
        val arr = optJSONArray("links") ?: return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val link = arr.optJSONObject(i)?.optJSONObject("channelExternalLinkViewModel") ?: continue
                val title = link.text("title")?.takeIf { it.isNotBlank() } ?: continue
                val display = link.text("link")?.takeIf { it.isNotBlank() }
                val target = link.linkTarget() ?: display ?: continue
                val icon = link.optJSONObject("favicon")?.collectStrings("url")?.lastOrNull()?.let(::absoluteUrl)
                add(ChannelLink(title, display ?: title, target, icon))
            }
        }
    }

    /** The `urlEndpoint` under a link, with YouTube's redirect wrapper taken off. */
    private fun JSONObject.linkTarget(): String? {
        var url: String? = null
        walk { _, obj ->
            if (url == null) url = obj.optJSONObject("urlEndpoint")?.optString("url")?.ifBlank { null }?.let(::unwrapYouTubeRedirect)
        }
        return url
    }

    private fun unwrapYouTubeRedirect(url: String): String {
        val q = Regex("[?&]q=([^&]+)").find(url)?.groupValues?.getOrNull(1) ?: return url
        return runCatching { java.net.URLDecoder.decode(q, "UTF-8") }.getOrDefault(url)
    }

    private fun JSONObject.firstContinuationToken(): String? {
        optJSONObject("continuationCommand")?.optString("token")?.ifBlank { null }?.let { return it }
        var token: String? = null
        walk { key, obj -> if (token == null && key == "continuationCommand") token = obj.optString("token").ifBlank { null } }
        return token
    }

    // ── Watch History (FEhistory) parser ──────────────────────────────────────

    internal fun parseHistoryPage(root: JSONObject): HistoryPage {
        val sections = mutableListOf<HistorySection>()
        val seenIds = HashSet<String>()
        var nextToken: String? = null

        val sectionContainers = mutableListOf<JSONObject>()
        val contents = root.optJSONObject("contents")
        val twoColTabs = contents?.optJSONObject("twoColumnBrowseResultsRenderer")?.optJSONArray("tabs")
        val singleColTabs = contents?.optJSONObject("singleColumnBrowseResultsRenderer")?.optJSONArray("tabs")
        val tabs = twoColTabs ?: singleColTabs
        if (tabs != null) {
            var activeTabContent: JSONObject? = null
            for (i in 0 until tabs.length()) {
                val tab = tabs.optJSONObject(i)?.optJSONObject("tabRenderer") ?: continue
                if (tab.optBoolean("selected", false)) {
                    activeTabContent = tab.optJSONObject("content")
                    break
                }
                if (activeTabContent == null && tab.has("content")) {
                    activeTabContent = tab.optJSONObject("content")
                }
            }
            activeTabContent?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(sectionContainers::add)
            }
        }
        if (sectionContainers.isEmpty()) {
            contents?.optJSONObject("sectionListRenderer")?.optJSONArray("contents")?.let { arr ->
                for (i in 0 until arr.length()) arr.optJSONObject(i)?.let(sectionContainers::add)
            }
        }
        val received = root.optJSONArray("onResponseReceivedActions")
            ?: root.optJSONArray("onResponseReceivedEndpoints")
        if (received != null) {
            for (i in 0 until received.length()) {
                val action = received.optJSONObject(i) ?: continue
                val items = action.optJSONObject("appendContinuationItemsAction")?.optJSONArray("continuationItems")
                    ?: action.optJSONObject("reloadContinuationItemsCommand")?.optJSONArray("continuationItems")
                    ?: continue
                for (j in 0 until items.length()) items.optJSONObject(j)?.let(sectionContainers::add)
            }
        }

        val pendingNoHeaderEntries = mutableListOf<HistoryEntry>()
        sectionContainers.forEach { container ->
            container.historyContinuationToken()?.let { if (nextToken == null) nextToken = it }
            val sectionObj = container.optJSONObject("itemSectionRenderer")
            if (sectionObj == null) {
                parseHistoryNode(container, seenIds, onToken = { if (nextToken == null) nextToken = it })
                    .takeIf { it.isNotEmpty() }
                    ?.let(pendingNoHeaderEntries::addAll)
                return@forEach
            }
            val rawHeader = sectionObj.optJSONObject("header")
                ?.optJSONObject("itemSectionHeaderRenderer")
                ?.let { h -> h.text("title") ?: h.optJSONObject("title")?.collectStrings("text")?.firstOrNull() }
                ?.trim()
                .orEmpty()
            val arr = sectionObj.optJSONArray("contents") ?: return@forEach
            val parsedEntries = mutableListOf<HistoryEntry>()
            for (i in 0 until arr.length()) {
                val node = arr.optJSONObject(i) ?: continue
                runCatching {
                    parsedEntries += parseHistoryNode(node, seenIds) { tok ->
                        if (nextToken == null) nextToken = tok
                    }
                }
            }
            if (parsedEntries.isNotEmpty()) {
                if (rawHeader.isBlank() && sections.isNotEmpty()) {
                    val last = sections.removeAt(sections.lastIndex)
                    sections += last.copy(entries = last.entries + parsedEntries)
                } else {
                    sections += HistorySection(
                        dateHeader = rawHeader.ifBlank { "Recent" },
                        entries = parsedEntries,
                    )
                }
            }
        }

        if (pendingNoHeaderEntries.isNotEmpty()) {
            if (sections.isNotEmpty()) {
                val last = sections.removeAt(sections.lastIndex)
                sections += last.copy(entries = last.entries + pendingNoHeaderEntries)
            } else {
                sections += HistorySection(dateHeader = "", entries = pendingNoHeaderEntries)
            }
        }

        // Clean fallback continuation scan if sections omitted outer continuation wrapper
        if (nextToken == null) {
            root.walk { key, obj ->
                if (nextToken == null && (key == "continuationItemRenderer" || key == "continuationItemViewModel")) {
                    nextToken = obj.optJSONObject("continuationEndpoint")
                        ?.optJSONObject("continuationCommand")
                        ?.optString("token")
                        ?.ifBlank { null }
                        ?: obj.collectStrings("token").firstOrNull()
                }
            }
        }
        return HistoryPage(sections = sections, continuation = nextToken)
    }

    private fun JSONObject.historyContinuationToken(): String? =
        optJSONObject("continuationItemRenderer")
            ?.optJSONObject("continuationEndpoint")
            ?.optJSONObject("continuationCommand")
            ?.optString("token")
            ?.ifBlank { null }
            ?: optJSONObject("continuationItemViewModel")?.collectStrings("token")?.firstOrNull()

    private fun parseHistoryNode(
        node: JSONObject,
        seenIds: MutableSet<String>,
        onToken: (String) -> Unit,
    ): List<HistoryEntry> {
        node.historyContinuationToken()?.let { onToken(it); return emptyList() }
        val out = mutableListOf<HistoryEntry>()

        fun addUnique(entry: HistoryEntry?) {
            if (entry != null && seenIds.add(entry.video.id)) out += entry
        }

        node.optJSONObject("reelShelfRenderer")?.let { shelf ->
            val items = shelf.optJSONArray("items") ?: shelf.optJSONArray("contents")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val sObj = items.optJSONObject(i) ?: continue
                    val target = sObj.optJSONObject("shortsLockupViewModel")
                        ?: sObj.optJSONObject("reelItemRenderer")
                        ?: sObj
                    parseHistoryShort(target)?.let(::addUnique)
                }
            }
            return out
        }

        (node.optJSONObject("gridShelfViewModel") ?: node.optJSONObject("richShelfRenderer"))?.let { shelf ->
            shelf.walk { key, obj ->
                when (key) {
                    "shortsLockupViewModel", "reelItemRenderer" -> parseHistoryShort(obj)?.let(::addUnique)
                    "lockupViewModel" -> parseHistoryLockup(obj)?.let(::addUnique)
                    "videoRenderer", "compactVideoRenderer", "gridVideoRenderer" -> parseHistoryLegacyVideo(obj)?.let(::addUnique)
                }
            }
            return out
        }

        (node.optJSONObject("shortsLockupViewModel") ?: node.optJSONObject("reelItemRenderer"))?.let { sObj ->
            parseHistoryShort(sObj)?.let(::addUnique)
            return out
        }

        (node.optJSONObject("videoRenderer")
            ?: node.optJSONObject("compactVideoRenderer")
            ?: node.optJSONObject("gridVideoRenderer"))?.let { vObj ->
            parseHistoryLegacyVideo(vObj)?.let(::addUnique)
            return out
        }

        node.optJSONObject("lockupViewModel")?.let { lObj ->
            parseHistoryLockup(lObj)?.let(::addUnique)
            return out
        }

        // Handle wrapper nodes such as richItemRenderer / elementRenderer safely.
        val nestedContent = node.optJSONObject("richItemRenderer")?.optJSONObject("content") ?: node
        nestedContent.walk { key, obj ->
            when (key) {
                "shortsLockupViewModel", "reelItemRenderer" -> parseHistoryShort(obj)?.let(::addUnique)
                "lockupViewModel" -> parseHistoryLockup(obj)?.let(::addUnique)
                "videoRenderer", "compactVideoRenderer", "gridVideoRenderer" -> parseHistoryLegacyVideo(obj)?.let(::addUnique)
            }
        }
        return out
    }

    private fun parseHistoryLegacyVideo(obj: JSONObject): HistoryEntry? {
        if (isMembersOnly(obj) || isMovie(obj)) return null
        val item = parseVideoRenderer(obj) ?: return null
        val pct = extractLegacyResumePercent(obj)
        val removeToken = extractHistoryRemoveToken(obj)
        val url = obj.optJSONObject("navigationEndpoint")
            ?.optJSONObject("commandMetadata")
            ?.optJSONObject("webCommandMetadata")
            ?.optString("url")
            .orEmpty()
        val isShort = obj.optJSONObject("navigationEndpoint")?.has("reelWatchEndpoint") == true ||
            url.contains("/shorts/")
        val isMusic = item.channel.endsWith(" - Topic")
        val type = when {
            isShort -> HistoryEntryType.SHORT
            isMusic -> HistoryEntryType.MUSIC
            else -> HistoryEntryType.VIDEO
        }
        return HistoryEntry(video = item, watchedPercent = pct, removeToken = removeToken, type = type)
    }

    private fun parseHistoryLockup(obj: JSONObject): HistoryEntry? {
        val ct = obj.optString("contentType")
        val id = obj.optString("contentId")
        val isVideoOrShort = ct == "LOCKUP_CONTENT_TYPE_VIDEO" ||
            ct == "LOCKUP_CONTENT_TYPE_SHORT" ||
            (ct.isEmpty() && id.length == 11)
        if (!isVideoOrShort || isMembersOnly(obj) || isMovie(obj)) return null
        val base = parseLockup(obj) ?: return null
        val thumbFromModel = obj.optJSONObject("contentImage")
            ?.optJSONObject("thumbnailViewModel")
            ?.optJSONObject("image")
            ?.optJSONArray("sources")
            ?.widestSourceUrl()
            ?.let(::absoluteUrl)
        val item = if (!thumbFromModel.isNullOrBlank() && base.thumbnail.isNullOrBlank()) {
            base.copy(thumbnail = thumbFromModel)
        } else {
            base
        }
        val pct = extractLockupResumePercent(obj) ?: extractLegacyResumePercent(obj)
        val removeToken = extractHistoryRemoveToken(obj)
        val hasReelTap = obj.findObject("reelWatchEndpoint") != null ||
            obj.collectStrings("url").any { it.contains("/shorts/") }
        val isShort = ct == "LOCKUP_CONTENT_TYPE_SHORT" || hasReelTap
        val isMusic = item.channel.endsWith(" - Topic")
        val type = when {
            isShort -> HistoryEntryType.SHORT
            isMusic -> HistoryEntryType.MUSIC
            else -> HistoryEntryType.VIDEO
        }
        return HistoryEntry(video = item, watchedPercent = pct, removeToken = removeToken, type = type)
    }

    private fun parseHistoryShort(obj: JSONObject): HistoryEntry? {
        val item = parseShortLockup(obj) ?: return null
        val removeToken = extractHistoryRemoveToken(obj)
        return HistoryEntry(
            video = item,
            watchedPercent = null,
            removeToken = removeToken,
            type = HistoryEntryType.SHORT,
        )
    }

    private fun extractStartTimeSeconds(obj: JSONObject): Long? {
        val navStart = obj.optJSONObject("navigationEndpoint")
            ?.optJSONObject("watchEndpoint")
            ?.optLong("startTimeSeconds", -1L)
            ?.takeIf { it >= 5L }
        if (navStart != null) return navStart
        val tapStart = obj.optJSONObject("rendererContext")
            ?.optJSONObject("commandContext")
            ?.optJSONObject("onTap")
            ?.optJSONObject("innertubeCommand")
            ?.optJSONObject("watchEndpoint")
            ?.optLong("startTimeSeconds", -1L)
            ?.takeIf { it >= 5L }
        if (tapStart != null) return tapStart
        var found: Long? = null
        obj.walk { key, node ->
            if (found == null && key == "watchEndpoint") {
                val sec = node.optLong("startTimeSeconds", -1L)
                if (sec >= 5L) found = sec
            }
        }
        return found
    }

    private fun extractLegacyResumePercent(obj: JSONObject): Float? {
        val overlays = obj.optJSONArray("thumbnailOverlays") ?: return null
        for (i in 0 until overlays.length()) {
            val resume = overlays.optJSONObject(i)?.optJSONObject("thumbnailOverlayResumePlaybackRenderer") ?: continue
            val pct = resume.optDouble("percentDurationWatched", -1.0)
            if (pct >= 0.0) return (pct / 100.0).toFloat().coerceIn(0f, 1f)
        }
        return null
    }

    private fun extractLockupResumePercent(obj: JSONObject): Float? {
        var found: Float? = null
        (obj.optJSONObject("contentImage") ?: obj).walk { key, node ->
            if (found == null && key == "thumbnailOverlayProgressBarViewModel") {
                val pct = node.optDouble("startPercent", -1.0)
                if (pct >= 0.0) found = (pct / 100.0).toFloat().coerceIn(0f, 1f)
            }
        }
        return found
    }

    /** Finds `removeFromWatchHistory` feedbackToken from topLevelButtons, overflow menus, or buttonViewModels. */
    private fun extractHistoryRemoveToken(obj: JSONObject): String? {
        var token: String? = null
        obj.walk { key, item ->
            if (token != null) return@walk
            when (key) {
                "buttonRenderer" -> {
                    val icon = item.optJSONObject("icon")?.optString("iconType").orEmpty()
                    val tooltip = item.optString("tooltip").ifBlank {
                        item.optJSONObject("accessibility")?.optString("label").orEmpty()
                    }
                    val fb = item.optJSONObject("serviceEndpoint")?.optJSONObject("feedbackEndpoint")?.optString("feedbackToken")?.ifBlank { null }
                    if (fb != null && (icon in HISTORY_DELETE_ICONS || tooltip.contains("history", ignoreCase = true) || tooltip.contains("remove", ignoreCase = true))) {
                        token = fb
                    }
                }
                "buttonViewModel" -> {
                    val icon = item.optString("iconName")
                    val acc = item.optString("accessibilityText").ifBlank { item.optString("title") }
                    val fb = item.optJSONObject("onTap")?.findObject("feedbackEndpoint")?.optString("feedbackToken")?.ifBlank { null }
                    if (fb != null && (icon in HISTORY_DELETE_ICONS || acc.contains("history", ignoreCase = true) || acc.contains("remove", ignoreCase = true))) {
                        token = fb
                    }
                }
                "menuServiceItemRenderer" -> {
                    val label = item.text("text").orEmpty()
                    val icon = item.optJSONObject("icon")?.optString("iconType").orEmpty()
                    val fb = item.optJSONObject("serviceEndpoint")?.optJSONObject("feedbackEndpoint")?.optString("feedbackToken")?.ifBlank { null }
                    if (fb != null && (icon in HISTORY_DELETE_ICONS || label.contains("watch history", ignoreCase = true) || label.contains("remove from history", ignoreCase = true))) {
                        token = fb
                    }
                }
                "listItemViewModel" -> {
                    val label = item.optJSONObject("title")?.optString("content").orEmpty()
                    val icon = item.optJSONObject("leadingImage")?.collectStrings("imageName")?.firstOrNull().orEmpty()
                    val fb = item.optJSONObject("rendererContext")?.findObject("feedbackEndpoint")?.optString("feedbackToken")?.ifBlank { null }
                    if (fb != null && (icon in HISTORY_DELETE_ICONS || label.contains("watch history", ignoreCase = true) || label.contains("remove from history", ignoreCase = true))) {
                        token = fb
                    }
                }
            }
        }
        return token
    }

    private val HISTORY_DELETE_ICONS = setOf("DELETE", "TRASH", "CLOSE", "REMOVE_FROM_HISTORY")
}

// ── JSON helpers ───────────────────────────────────────────────────────────────

/** Depth-first visit of every object-valued key in the tree. */
internal fun JSONObject.walk(visit: (key: String, obj: JSONObject) -> Unit) {
    val keys = keys()
    while (keys.hasNext()) {
        val k = keys.next()
        when (val v = opt(k)) {
            is JSONObject -> { visit(k, v); v.walk(visit) }
            is JSONArray -> v.walkArray(visit)
        }
    }
}

private fun JSONArray.walkArray(visit: (key: String, obj: JSONObject) -> Unit) {
    for (i in 0 until length()) {
        when (val v = opt(i)) {
            is JSONObject -> v.walk(visit)
            is JSONArray -> v.walkArray(visit)
        }
    }
}

/** Every JSONObject in the tree, including objects that sit directly in arrays (which [walk] skips). */
internal fun JSONObject.forEachObject(visit: (JSONObject) -> Unit) {
    visit(this)
    val keys = keys()
    while (keys.hasNext()) {
        when (val v = opt(keys.next())) {
            is JSONObject -> v.forEachObject(visit)
            is JSONArray -> v.forEachObjectInArray(visit)
        }
    }
}

private fun JSONArray.forEachObjectInArray(visit: (JSONObject) -> Unit) {
    for (i in 0 until length()) {
        when (val v = opt(i)) {
            is JSONObject -> v.forEachObject(visit)
            is JSONArray -> v.forEachObjectInArray(visit)
        }
    }
}

/** The first object stored under [key] anywhere below this one (depth first, as [walk] visits). */
internal fun JSONObject.findObject(key: String): JSONObject? {
    var found: JSONObject? = null
    walk { k, o -> if (found == null && k == key) found = o }
    return found
}

/** YouTube text: {"simpleText": "..."} or {"runs": [{"text": "..."}]}. */
internal fun JSONObject.text(key: String): String? {
    val o = optJSONObject(key) ?: return optString(key).ifBlank { null }
    o.optString("simpleText").ifBlank { null }?.let { return it }
    o.optString("content").ifBlank { null }?.let { return it }
    val runs = o.optJSONArray("runs") ?: return null
    return (0 until runs.length()).joinToString("") { runs.optJSONObject(it)?.optString("text").orEmpty() }.ifBlank { null }
}

/** URLs from {"thumbnail": {"thumbnails": [...]}} or {"thumbnails": [...]}, smallest first. */
internal fun JSONObject.thumbnails(): List<String>? {
    val arr = optJSONObject("thumbnail")?.optJSONArray("thumbnails") ?: optJSONArray("thumbnails") ?: return null
    return (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.optString("url")?.ifBlank { null } }
}

private fun JSONObject.firstImageSource(): String? = collectStrings("url").firstOrNull { it.contains("ytimg") || it.contains("ggpht") }

/** Every string value stored under [field] anywhere below this object. */
internal fun JSONObject.collectStrings(field: String): List<String> {
    val out = mutableListOf<String>()
    fun visitObj(o: JSONObject) {
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            when (val v = o.opt(k)) {
                is String -> if (k == field && v.isNotBlank()) out += v
                is JSONObject -> visitObj(v)
                is JSONArray -> for (i in 0 until v.length()) (v.opt(i) as? JSONObject)?.let(::visitObj)
            }
        }
    }
    visitObj(this)
    return out
}

/** The Save dialog's playlists (`playlistAddToOptionRenderer`s, Watch later among them). */
internal fun parseSaveChoices(answer: JSONObject): List<PlaylistChoice> {
    val out = LinkedHashMap<String, PlaylistChoice>()
    answer.walk { key, obj ->
        if (key != "playlistAddToOptionRenderer") return@walk
        val id = obj.optString("playlistId").ifBlank { return@walk }
        out.getOrPut(id) {
            PlaylistChoice(
                id = id,
                title = obj.text("title") ?: "",
                contains = when (obj.optString("containsSelectedVideos")) {
                    "ALL" -> true
                    "NONE" -> false
                    else -> null
                },
                privacy = obj.optString("privacy").ifBlank { null },
            )
        }
    }
    return out.values.toList()
}

internal fun JSONArray.widestSourceUrl(): String? {
    var best: String? = null
    var bestW = -1
    for (i in 0 until length()) {
        val entry = optJSONObject(i) ?: continue
        val url = entry.optString("url").ifBlank { continue }
        val w = entry.optInt("width", channelAvatarEdgePx(url).takeIf { it > 0 } ?: ytimgThumbnailWidth(url))
        if (w > bestW) {
            bestW = w
            best = url
        }
    }
    return best ?: optJSONObject(length() - 1)?.optString("url")?.ifBlank { null }
}