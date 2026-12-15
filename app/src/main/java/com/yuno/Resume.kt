package com.yuno

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

/**
 * Where each video was left off. Written by the playback service (so it keeps saving in
 * the background and survives the app being killed), read when a video opens and by the
 * thumbnails' progress bars. Finished videos are forgotten, so they restart from 0.
 */
object ResumeStore {
    private const val MAX_ENTRIES = 500
    /** Closer than this to start/end edge. */
    private const val START_EDGE_MS = 5_000L
    private const val END_EDGE_MS = 10_000L

    private var prefs: SharedPreferences? = null
    /** id → (positionMs, durationMs), also observable by the UI. */
    val positions = mutableStateMapOf<String, Pair<Long, Long>>()
    private val updatedTimes = ConcurrentHashMap<String, Long>()

    fun init(context: Context) {
        val p = context.getSharedPreferences("resume", Context.MODE_PRIVATE).also { prefs = it }
        p.all.forEach { (id, value) ->
            val parts = (value as? String)?.split(',') ?: return@forEach
            val pos = parts.getOrNull(0)?.toLongOrNull() ?: return@forEach
            val dur = parts.getOrNull(1)?.toLongOrNull() ?: 0L
            val ts = parts.getOrNull(2)?.toLongOrNull() ?: 0L
            positions[id] = pos to dur
            if (ts > 0L) updatedTimes[id] = ts
        }
    }

    fun updatedAt(id: String): Long = updatedTimes[id] ?: 0L

    /** Where to start [id], or 0 if not started or >95% watched. */
    fun startPosition(id: String): Long {
        val (pos, dur) = positions[id] ?: return 0L
        if (pos < START_EDGE_MS) return 0L
        if (dur > 0 && (pos >= (dur * 0.95f).toLong() || pos >= dur - END_EDGE_MS)) return 0L
        return pos
    }

    /** 0..1 watched, or null if never started. For thumbnail progress bars. */
    fun progress(id: String): Float? {
        val (pos, dur) = positions[id] ?: return null
        return if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else null
    }

    fun save(id: String, positionMs: Long, durationMs: Long) {
        if (id.isBlank() || durationMs <= 0 || durationMs == C.TIME_UNSET) return
        val now = System.currentTimeMillis()
        if (positionMs < START_EDGE_MS) {
            if (positions.remove(id) != null) prefs?.edit()?.remove(id)?.apply()
            updatedTimes[id] = now
            return
        }
        val storedPos = if (positionMs == Long.MAX_VALUE ||
            positionMs >= (durationMs * 0.95f).toLong() ||
            positionMs > durationMs - END_EDGE_MS
        ) {
            durationMs
        } else {
            positionMs
        }
        positions[id] = storedPos to durationMs
        updatedTimes[id] = now
        prefs?.edit()?.putString(id, "$storedPos,$durationMs,$now")?.apply()
        if (positions.size > MAX_ENTRIES) trim()
    }

    fun saveFromCloud(id: String, positionMs: Long, durationMs: Long, cloudFetchedAtMs: Long) {
        if (id.isBlank() || positionMs < START_EDGE_MS) return
        val existingTs = updatedTimes[id] ?: 0L
        if (existingTs > cloudFetchedAtMs) return
        val storedDur = if (durationMs > 0L && durationMs != C.TIME_UNSET) durationMs else (positions[id]?.second ?: 0L)
        positions[id] = positionMs to storedDur
        updatedTimes[id] = cloudFetchedAtMs
        prefs?.edit()?.putString(id, "$positionMs,$storedDur,$cloudFetchedAtMs")?.apply()
        if (positions.size > MAX_ENTRIES) trim()
    }

    fun remove(id: String) {
        updatedTimes.remove(id)
        if (positions.remove(id) != null) prefs?.edit()?.remove(id)?.apply()
    }

    fun clear() {
        positions.clear()
        updatedTimes.clear()
        prefs?.edit()?.clear()?.apply()
    }

    private fun trim() {
        // Oldest-first isn't tracked; dropping arbitrary extras is fine at this size.
        val extra = positions.keys.take(positions.size - MAX_ENTRIES)
        val edit = prefs?.edit()
        extra.forEach { positions.remove(it); updatedTimes.remove(it); edit?.remove(it) }
        edit?.apply()
    }
}

@Immutable
data class CloudResumeEntry(
    val positionMs: Long?,
    val percentWatched: Float?,
    val durationSec: Long,
    val fetchedAtMs: Long,
)

/**
 * Stores exact cloud resume timestamps (`watchEndpoint.startTimeSeconds`) and thumbnail
 * watched percentages (`percentDurationWatched`) parsed from Home, Subscriptions, History,
 * Search, and `/player`, reconciling fresher progress between GYTube and Official YouTube.
 */
object CloudResumeStore {
    private const val START_EDGE_MS = 5_000L
    private const val LOCAL_RECENCY_MS = 5 * 60_000L

    val entries = mutableStateMapOf<String, CloudResumeEntry>()

    fun put(
        videoId: String,
        startTimeSec: Long?,
        percentWatched: Float?,
        durationSec: Long = 0L,
    ) {
        val clean = videoId.trim()
        if (clean.isEmpty()) return
        val posMs = startTimeSec?.takeIf { it >= 5L }?.times(1000L)
        val pct = percentWatched?.takeIf { it >= 0f }?.coerceIn(0f, 1f)
        if (posMs == null && pct == null) return
        val now = System.currentTimeMillis()
        val prev = entries[clean]
        entries[clean] = CloudResumeEntry(
            positionMs = posMs ?: prev?.positionMs,
            percentWatched = pct ?: prev?.percentWatched,
            durationSec = maxOf(durationSec, prev?.durationSec ?: 0L),
            fetchedAtMs = now,
        )
    }

    /**
     * Picks the fresher resume position between local [ResumeStore] and [entries]:
     * - If watched in GYTube more recently than the cloud fetch (or within 5 min) -> local wins;
     * - Otherwise if cloud progress exists -> cloud wins (>= 5s and < 95% duration; >= 95% resets to 0).
     */
    fun resolveAuthoritativeStartMs(videoId: String, durationMs: Long): Long {
        val localPos = ResumeStore.startPosition(videoId)
        val localTs = ResumeStore.updatedAt(videoId)
        val cloud = entries[videoId]
        val effectiveDurMs = when {
            durationMs > 0L && durationMs != C.TIME_UNSET -> durationMs
            cloud != null && cloud.durationSec > 0L -> cloud.durationSec * 1000L
            else -> ResumeStore.positions[videoId]?.second ?: 0L
        }
        val watchedLocallyMoreRecently = localTs > 0L && (
            cloud == null ||
                localTs > cloud.fetchedAtMs ||
                (System.currentTimeMillis() - localTs <= LOCAL_RECENCY_MS && localTs >= cloud.fetchedAtMs - 10_000L)
            )
        if (watchedLocallyMoreRecently) return localPos
        if (cloud == null) return localPos

        val cloudFinished = cloud.percentWatched != null && cloud.percentWatched >= 0.95f
        val rawCloudPosMs = cloud.positionMs
            ?: cloud.percentWatched?.let { p ->
                if (effectiveDurMs > 10_000L && p in 0.01f..0.95f) (p * effectiveDurMs).toLong() else null
            }
            ?: 0L
        val validCloudPosMs = when {
            rawCloudPosMs < START_EDGE_MS -> 0L
            effectiveDurMs > 10_000L && rawCloudPosMs >= (effectiveDurMs * 0.95f).toLong() -> 0L
            else -> rawCloudPosMs
        }
        if (validCloudPosMs >= START_EDGE_MS) {
            ResumeStore.saveFromCloud(videoId, validCloudPosMs, effectiveDurMs, cloud.fetchedAtMs)
            return validCloudPosMs
        }
        return if (cloudFinished) 0L else localPos
    }

    /** Returns best 0..1 progress for thumbnail red bars, preferring fresher cloud vs local. */
    fun effectiveProgress(videoId: String): Float? {
        val localProg = ResumeStore.progress(videoId)
        val localTs = ResumeStore.updatedAt(videoId)
        val cloud = entries[videoId]
        val watchedLocallyMoreRecently = localTs > 0L && (
            cloud == null ||
                localTs > cloud.fetchedAtMs ||
                (System.currentTimeMillis() - localTs <= LOCAL_RECENCY_MS && localTs >= cloud.fetchedAtMs - 10_000L)
            )
        return if (watchedLocallyMoreRecently) {
            localProg ?: cloud?.percentWatched
        } else {
            cloud?.percentWatched ?: localProg
        }?.takeIf { it > 0.01f }
    }

    fun clear() {
        entries.clear()
    }
}

/**
 * Local watch history for Library/You when signed out, recent-10-min live merge when signed in,
 * and instant date-grouped rendering. Newest first; rewatching moves an entry to the front.
 */
object WatchHistory {
    private const val MAX = 250
    private const val KEY = "items"

    private var prefs: SharedPreferences? = null
    /** Newest first; observable so Library / History updates as videos play. */
    var videos by mutableStateOf<List<VideoItem>>(emptyList())
        private set

    var entries by mutableStateOf<List<HistoryEntry>>(emptyList())
        private set

    fun init(context: Context) {
        val p = context.getSharedPreferences("watch_history", Context.MODE_PRIVATE).also { prefs = it }
        val loaded = loadEntries(p)
        entries = loaded
        videos = loaded.map { it.video }
    }

    fun recentIds(limit: Int = 15): Set<String> =
        videos.take(limit).mapTo(LinkedHashSet()) { it.id }

    fun recentWithin(windowMs: Long): List<HistoryEntry> {
        val cutoff = System.currentTimeMillis() - windowMs
        return entries.filter { it.watchedAtMs >= cutoff }
    }

    fun record(
        item: VideoItem,
        isShort: Boolean? = null,
        isMusic: Boolean? = null,
    ) {
        if (item.id.isBlank() || WatchHistorySettings.paused) return
        val existing = entries.firstOrNull { it.video.id == item.id }
        val resolvedType = when {
            isShort == true -> HistoryEntryType.SHORT
            isMusic == true -> HistoryEntryType.MUSIC
            isShort == false && isMusic == false -> HistoryEntryType.VIDEO
            existing != null -> existing.type
            else -> HistoryEntryType.VIDEO
        }
        val mergedVideo = if (existing != null) {
            item.copy(
                title = item.title.ifBlank { existing.video.title },
                channel = item.channel.ifBlank { existing.video.channel },
                channelUrl = item.channelUrl ?: existing.video.channelUrl,
                thumbnail = item.thumbnail ?: existing.video.thumbnail,
                avatar = item.avatar ?: existing.video.avatar,
                durationSec = if (item.durationSec > 0) item.durationSec else existing.video.durationSec,
                views = if (item.views >= 0) item.views else existing.video.views,
                uploaded = item.uploaded ?: existing.video.uploaded,
            )
        } else item
        val entry = HistoryEntry(
            video = mergedVideo,
            watchedPercent = ResumeStore.progress(item.id) ?: existing?.watchedPercent,
            removeToken = existing?.removeToken,
            type = resolvedType,
            watchedAtMs = System.currentTimeMillis(),
        )
        val nextEntries = buildList {
            add(entry)
            entries.filter { it.video.id != item.id }.forEach { add(it) }
        }.take(MAX)
        entries = nextEntries
        videos = nextEntries.map { it.video }
        persistEntries(nextEntries)
    }

    fun remove(videoId: String) {
        val next = entries.filter { it.video.id != videoId }
        if (next.size == entries.size) return
        entries = next
        videos = next.map { it.video }
        persistEntries(next)
    }

    fun clear() {
        entries = emptyList()
        videos = emptyList()
        prefs?.edit()?.remove(KEY)?.apply()
    }

    fun groupedSections(
        query: String? = null,
        filter: HistoryFilter = HistoryFilter.ALL,
    ): List<HistorySection> {
        val q = query?.trim()?.lowercase().orEmpty()
        val filtered = entries.filter { e ->
            val matchesFilter = when (filter) {
                HistoryFilter.ALL -> true
                HistoryFilter.VIDEOS -> e.type == HistoryEntryType.VIDEO
                HistoryFilter.SHORTS -> e.type == HistoryEntryType.SHORT
                HistoryFilter.MUSIC -> e.type == HistoryEntryType.MUSIC
            }
            val matchesQuery = q.isEmpty() ||
                e.video.title.lowercase().contains(q) ||
                e.video.channel.lowercase().contains(q)
            matchesFilter && matchesQuery
        }.map { e ->
            val localProg = ResumeStore.progress(e.video.id)
            if (localProg != null) e.copy(watchedPercent = localProg) else e
        }
        if (filtered.isEmpty()) return emptyList()

        val cal = java.util.Calendar.getInstance()
        val todayYear = cal.get(java.util.Calendar.YEAR)
        val todayDay = cal.get(java.util.Calendar.DAY_OF_YEAR)
        val yesterdayCal = (cal.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
        val yYear = yesterdayCal.get(java.util.Calendar.YEAR)
        val yDay = yesterdayCal.get(java.util.Calendar.DAY_OF_YEAR)
        val sameYearFmt = java.text.SimpleDateFormat("MMM d", java.util.Locale.US)
        val otherYearFmt = java.text.SimpleDateFormat("MMM d, yyyy", java.util.Locale.US)

        fun labelFor(ts: Long): String {
            if (ts <= 0L) return "Recent"
            val c = java.util.Calendar.getInstance().apply { timeInMillis = ts }
            val yr = c.get(java.util.Calendar.YEAR)
            val dy = c.get(java.util.Calendar.DAY_OF_YEAR)
            return when {
                yr == todayYear && dy == todayDay -> "Today"
                yr == yYear && dy == yDay -> "Yesterday"
                yr == todayYear -> sameYearFmt.format(java.util.Date(ts))
                else -> otherYearFmt.format(java.util.Date(ts))
            }
        }

        val grouped = LinkedHashMap<String, MutableList<HistoryEntry>>()
        filtered.forEach { e ->
            grouped.getOrPut(labelFor(e.watchedAtMs)) { mutableListOf() }.add(e)
        }
        return grouped.map { (header, items) -> HistorySection(dateHeader = header, entries = items) }
    }

    private fun loadEntries(p: SharedPreferences): List<HistoryEntry> {
        val raw = p.getString(KEY, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val id = o.optString("id").ifBlank { return@mapNotNull null }
                val video = VideoItem(
                    id = id,
                    title = o.optString("title"),
                    channel = o.optString("channel"),
                    channelUrl = o.optString("channelUrl").ifBlank { null },
                    thumbnail = o.optString("thumbnail").ifBlank { null },
                    avatar = o.optString("avatar").ifBlank { null },
                    durationSec = o.optLong("duration"),
                    views = o.optLong("views", -1),
                    uploaded = o.optString("uploaded").ifBlank { null },
                )
                val isShort = o.optBoolean("isShort", false)
                val isMusic = o.optBoolean("isMusic", false)
                val type = when {
                    isShort -> HistoryEntryType.SHORT
                    isMusic -> HistoryEntryType.MUSIC
                    else -> HistoryEntryType.VIDEO
                }
                HistoryEntry(
                    video = video,
                    watchedPercent = ResumeStore.progress(id),
                    removeToken = null,
                    type = type,
                    watchedAtMs = o.optLong("watchedAtMs", 0L),
                )
            }
        } catch (e: JSONException) {
            Log.w("Yuno", "watch history unreadable, dropped", e)
            p.edit().remove(KEY).apply()
            emptyList()
        }
    }

    private fun persistEntries(items: List<HistoryEntry>) {
        val edit = prefs?.edit() ?: return
        if (items.isEmpty()) { edit.remove(KEY).apply(); return }
        val array = JSONArray()
        items.forEach { e ->
            val it = e.video
            array.put(
                JSONObject()
                    .put("id", it.id)
                    .put("title", it.title)
                    .put("channel", it.channel)
                    .put("channelUrl", it.channelUrl.orEmpty())
                    .put("thumbnail", it.thumbnail.orEmpty())
                    .put("avatar", it.avatar.orEmpty())
                    .put("duration", it.durationSec)
                    .put("views", it.views)
                    .put("uploaded", it.uploaded.orEmpty())
                    .put("watchedAtMs", e.watchedAtMs)
                    .put("isShort", e.type == HistoryEntryType.SHORT)
                    .put("isMusic", e.type == HistoryEntryType.MUSIC),
            )
        }
        edit.putString(KEY, array.toString()).apply()
    }
}

/**
 * What was loaded when the app last went away: the current video and the queue behind it.
 * Written by the service on every playlist change, so a crash or a force stop leaves it in
 * place; closing the mini-player empties the playlist and so clears it. Swiping the app away
 * from Recents discards it ([discard]), so the next launch has no video. On the next launch
 * the UI puts a kept session back, paused, at the video's [ResumeStore] position.
 */
object SavedSession {
    class Entry(val id: String, val title: String, val channel: String, val thumbnail: String?, val durationSec: Long)

    private var prefs: SharedPreferences? = null

    /**
     * Set when the user swipes the app away. Stays set if this process survives, so the
     * player's shutdown events can't write the playlist back. Cleared when a video is opened.
     */
    @Volatile
    private var discarded = false

    fun init(context: Context) {
        prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    }

    /**
     * Forget the open video. [commit] so the clear is on disk before the process can be
     * killed; it also waits out any playlist write already queued.
     */
    fun discard() {
        discarded = true
        prefs?.edit()?.remove("items")?.commit()
    }

    /** A video was opened again, so playlist changes are worth keeping. */
    fun resumeSaving() {
        discarded = false
    }

    /** Current video first, then the queue; empty when nothing was left open. */
    fun load(): List<Entry> {
        val raw = prefs?.getString("items", null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                Entry(o.getString("id"), o.optString("title"), o.optString("channel"), o.optString("thumbnail").ifBlank { null }, o.optLong("duration"))
            }
        } catch (e: JSONException) {
            // Unreadable (older format, partial write): start clean rather than fail every launch.
            Log.w("Yuno", "saved session unreadable, dropped", e)
            prefs?.edit()?.remove("items")?.apply()
            emptyList()
        }
    }

    fun save(items: List<Entry>) {
        if (discarded) return
        val edit = prefs?.edit() ?: return
        if (items.isEmpty()) { edit.remove("items").apply(); return }
        val array = JSONArray()
        items.forEach {
            array.put(
                JSONObject().put("id", it.id).put("title", it.title).put("channel", it.channel)
                    .put("thumbnail", it.thumbnail.orEmpty()).put("duration", it.durationSec),
            )
        }
        edit.putString("items", array.toString()).apply()
    }
}

/** Service-side: keeps [SavedSession] equal to the player's [current, ...queue]. */
@OptIn(UnstableApi::class)
class SessionSaver : Player.Listener {
    override fun onEvents(player: Player, events: Player.Events) {
        if (!events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_MEDIA_METADATA_CHANGED)) return
        // Without the UI connected nothing trims finished items off the front: start at the current one.
        val from = player.currentMediaItemIndex.takeIf { player.mediaItemCount > 0 } ?: 0
        SavedSession.save(
            (from until player.mediaItemCount).map { i ->
                val media = player.getMediaItemAt(i)
                val meta = media.mediaMetadata
                SavedSession.Entry(
                    id = media.mediaId,
                    title = meta.title?.toString().orEmpty(),
                    channel = meta.artist?.toString().orEmpty(),
                    thumbnail = meta.artworkUri?.toString(),
                    durationSec = (meta.durationMs ?: 0L) / 1000,
                )
            }.filter { it.id.isNotBlank() },
        )
    }
}

/**
 * Service-side saver: every 5 s while playing, and on pause, seek, item change and stop.
 * Runs on the player's (main) looper.
 */
class ResumeSaver(private val player: Player) : Player.Listener {
    private val handler = Handler(Looper.getMainLooper())
    private var lastId: String? = null
    private val tick = object : Runnable {
        override fun run() {
            saveNow()
            if (player.isPlaying) handler.postDelayed(this, 5_000)
        }
    }

    fun saveNow() {
        val id = player.currentMediaItem?.mediaId ?: return
        lastId = id
        ResumeStore.save(id, player.currentPosition, player.duration)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        handler.removeCallbacks(tick)
        if (isPlaying) handler.postDelayed(tick, 5_000) else saveNow()
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        // Leaving a video (auto-advance, skip): record where the old one ended.
        val oldId = oldPosition.mediaItem?.mediaId
        if (oldId != null && oldId != newPosition.mediaItem?.mediaId) {
            val duration = player.duration.takeIf { lastId == oldId } ?: 0L
            if (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION) ResumeStore.save(oldId, Long.MAX_VALUE, Long.MAX_VALUE)
            else if (duration > 0) ResumeStore.save(oldId, oldPosition.positionMs, duration)
        } else saveNow()
    }

    override fun onPlaybackStateChanged(state: Int) {
        if (state == Player.STATE_ENDED) player.currentMediaItem?.mediaId?.let { ResumeStore.save(it, Long.MAX_VALUE, Long.MAX_VALUE) }
    }
}
