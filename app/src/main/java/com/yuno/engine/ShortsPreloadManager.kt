package com.yuno.engine

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection
import coil.imageLoader
import coil.request.ImageRequest
import com.yuno.BotCheck
import com.yuno.Net
import com.yuno.StreamCache
import com.yuno.StreamSelection
import com.yuno.VideoCodecPreference
import com.yuno.VideoItem
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.Protocol
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Stream
import org.schabi.newpipe.extractor.stream.StreamInfo

/**
 * Sliding-window Shorts preload engine (`[current - 1 .. current + 2]`) sharing GYTube's
 * [MediaCacheManager] (`SimpleCache`), [FastDns] (`System` for `*.googlevideo.com`), and
 * hardware-preferred codec selector (`1080p` max HW VP9/H.264 — never software AV1 or 4K).
 */
@OptIn(UnstableApi::class)
object ShortsPreloadManager {
    private const val TAG = "ShortsPreload"
    private const val MAX_SHORTS_HEIGHT = 1080
    private const val WINDOW_BEHIND = 1
    private const val WINDOW_AHEAD = 2
    private const val MAX_WINDOW_ENTRIES = WINDOW_BEHIND + 1 + WINDOW_AHEAD // 4
    private const val SHORT_BUFFER_BYTES = 16 * 1024 * 1024
    private const val SHORT_MIN_BUFFER_MS = 6_000
    private const val SHORT_MAX_BUFFER_MS = 15_000
    private const val SHORT_PLAYBACK_MS = 250
    private const val SHORT_REBUFFER_MS = 1_000
    private const val NEXT_VIDEO_PRECACHE_BYTES = 1_310_720L // ~1.25 MB
    private const val NEXT_AUDIO_PRECACHE_BYTES = 262_144L   // ~256 KB

    data class PreloadedTrack(
        val url: String,
        val manifestXml: String,
        val contentLength: Long,
    )

    data class ResolvedShortEntry(
        val videoId: String,
        val video: PreloadedTrack,
        val audio: PreloadedTrack,
        val height: Int,
        val codec: String,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cacheLock = Any()
    private val resolvedShortsCache = object : LinkedHashMap<String, ResolvedShortEntry>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ResolvedShortEntry>?): Boolean =
            size > MAX_WINDOW_ENTRIES
    }
    private val activeJobs = HashMap<String, Job>()

    @Volatile
    private var upstreamFactory: DataSource.Factory? = null

    private fun getUpstream(context: Context): DataSource.Factory {
        upstreamFactory?.let { return it }
        val app = context.applicationContext
        val client = Net.client.newBuilder()
            .dns(FastDns)
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
            .build()
        return DefaultDataSource.Factory(
            app,
            OkHttpDataSource.Factory(client).setUserAgent(Net.USER_AGENT),
        ).also { upstreamFactory = it }
    }

    /**
     * Fast-start Shorts [LoadControl]:
     * `250ms` start, `1000ms` rebuffer, `6s/15s` buffer bounds, `16 MB` RAM budget, plus
     * per-player lookahead cap (`capUs`) so waiting Shorts load lightly without starving the active clip.
     */
    fun createFastLoadControl(capUs: () -> Long): LoadControl {
        val inner = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                SHORT_MIN_BUFFER_MS,
                SHORT_MAX_BUFFER_MS,
                SHORT_PLAYBACK_MS,
                SHORT_REBUFFER_MS,
            )
            .setTargetBufferBytes(SHORT_BUFFER_BYTES)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        return object : LoadControl {
            override fun onPrepared(playerId: PlayerId) = inner.onPrepared(playerId)
            override fun onTracksSelected(
                parameters: LoadControl.Parameters,
                trackGroups: TrackGroupArray,
                trackSelections: Array<out ExoTrackSelection?>,
            ) = inner.onTracksSelected(parameters, trackGroups, trackSelections)
            override fun onStopped(playerId: PlayerId) = inner.onStopped(playerId)
            override fun onReleased(playerId: PlayerId) = inner.onReleased(playerId)
            override fun getAllocator(playerId: PlayerId) = inner.getAllocator(playerId)
            override fun getBackBufferDurationUs(playerId: PlayerId) = inner.getBackBufferDurationUs(playerId)
            override fun retainBackBufferFromKeyframe(playerId: PlayerId) = inner.retainBackBufferFromKeyframe(playerId)
            override fun shouldStartPlayback(parameters: LoadControl.Parameters) = inner.shouldStartPlayback(parameters)
            override fun shouldContinuePreloading(
                playerId: PlayerId,
                timeline: Timeline,
                mediaPeriodId: MediaSource.MediaPeriodId,
                bufferedDurationUs: Long,
            ) = inner.shouldContinuePreloading(playerId, timeline, mediaPeriodId, bufferedDurationUs)

            override fun shouldContinueLoading(parameters: LoadControl.Parameters): Boolean {
                if (parameters.bufferedDurationUs >= capUs()) return false
                return inner.shouldContinueLoading(parameters)
            }
        }
    }

    /**
     * Picks the best hardware-safe Short tracks capped at `1080p` (VP9/H.264, never software AV1
     * or bloated 4K for tiny vertical reels).
     */
    fun pickShortsEntry(videoId: String, info: StreamInfo): ResolvedShortEntry? {
        val durationSec = info.duration.takeIf { it > 0 } ?: return null
        val candidates = info.videoOnlyStreams.filter {
            it.isUrl &&
                it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP &&
                it.itagItem != null &&
                it.height > 0
        }
        if (candidates.isEmpty()) return null

        fun shortSide(w: Int, h: Int) = if (w > 0) minOf(w, h) else h
        val capped = candidates.filter { shortSide(it.width, it.height) <= MAX_SHORTS_HEIGHT }.ifEmpty { candidates }
        val hwSafe = capped.filter { vs ->
            val codec = vs.codec.orEmpty().lowercase(Locale.ROOT)
            !(codec.startsWith("av01") && !VideoCodecPreference.allowsAv1ForHeight(vs.height))
        }.ifEmpty { capped }

        val vp9 = hwSafe.filter {
            val c = it.codec.orEmpty().lowercase(Locale.ROOT)
            c.startsWith("vp9") || c.startsWith("vp09")
        }
        val avc = hwSafe.filter { it.codec.orEmpty().lowercase(Locale.ROOT).startsWith("avc") }
        val preferredPool = when {
            VideoCodecPreference.hasHardwareVp9 && vp9.isNotEmpty() -> vp9
            avc.isNotEmpty() -> avc
            vp9.isNotEmpty() -> vp9
            else -> hwSafe
        }
        val pickedVideo = preferredPool.maxWithOrNull(
            compareBy<Stream> { s ->
                val vs = s as? org.schabi.newpipe.extractor.stream.VideoStream
                val side = shortSide(vs?.width ?: 0, vs?.height ?: 0)
                if (side <= MAX_SHORTS_HEIGHT) side else -side
            }.thenBy { s ->
                (s as? org.schabi.newpipe.extractor.stream.VideoStream)?.fps ?: 30
            },
        ) as? org.schabi.newpipe.extractor.stream.VideoStream ?: return null

        val pickedAudio = StreamSelection.pick(info).audio?.takeIf { it.itagItem != null } ?: return null

        fun buildTrack(stream: Stream): PreloadedTrack? = runCatching {
            val itag = stream.itagItem!!
            val xml = YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(stream.content, itag, durationSec)
            val manifest = DashManifestParser().parse(Uri.parse(stream.content), xml.byteInputStream())
            val url = manifest.getPeriod(0).adaptationSets[0].representations[0].baseUrls[0].url
            PreloadedTrack(url, xml, itag.contentLength)
        }.getOrNull()

        val vTrack = buildTrack(pickedVideo) ?: return null
        val aTrack = buildTrack(pickedAudio) ?: return null
        return ResolvedShortEntry(
            videoId = videoId,
            video = vTrack,
            audio = aTrack,
            height = pickedVideo.height,
            codec = pickedVideo.codec.orEmpty(),
        )
    }

    fun getResolved(videoId: String): ResolvedShortEntry? = synchronized(cacheLock) {
        resolvedShortsCache[videoId]
    }

    /** Builds a merged DASH MediaSource backed by [MediaCacheManager] (`SimpleCache`) so pre-warmed prefixes hit immediately. */
    fun createMediaSource(
        context: Context,
        entry: ResolvedShortEntry,
        mediaItem: androidx.media3.common.MediaItem,
    ): MediaSource {
        val cachedFactory = MediaCacheManager.wrapFactory(context.applicationContext, getUpstream(context))
        val dashFactory = androidx.media3.exoplayer.dash.DashMediaSource.Factory(cachedFactory)
        fun one(track: PreloadedTrack): MediaSource {
            val manifest = DashManifestParser().parse(Uri.parse(track.url), track.manifestXml.byteInputStream())
            return dashFactory.createMediaSource(manifest, mediaItem)
        }
        return androidx.media3.exoplayer.source.MergingMediaSource(true, true, one(entry.video), one(entry.audio))
    }

    /**
     * Updates the active sliding window (`[current - 1 .. current + 2]`), evicts out-of-window
     * entries and stale download jobs, pre-fetches Coil thumbnails for `current + 1` & `current + 2`,
     * and pre-warms the opening `~1.5 MB` of `current + 1` (and `current + 2`) in [MediaCacheManager].
     */
    fun onActiveIndexChanged(context: Context, items: List<VideoItem>, currentIndex: Int) {
        if (items.isEmpty()) return
        val app = context.applicationContext
        val start = (currentIndex - WINDOW_BEHIND).coerceAtLeast(0)
        val end = (currentIndex + WINDOW_AHEAD).coerceAtMost(items.lastIndex)
        val windowIds = HashSet<String>(MAX_WINDOW_ENTRIES)
        for (i in start..end) windowIds += items[i].id

        synchronized(cacheLock) {
            val staleKeys = resolvedShortsCache.keys.filter { it !in windowIds }
            staleKeys.forEach { resolvedShortsCache.remove(it) }
            val staleJobs = activeJobs.keys.filter { it !in windowIds }
            staleJobs.forEach { key -> activeJobs.remove(key)?.cancel() }
        }

        // Pre-warm vertical thumbnails for current + 1 and current + 2 into Coil cache.
        val loader = app.imageLoader
        for (i in (currentIndex + 1)..end) {
            val thumb = items[i].thumbnail?.takeIf { it.isNotBlank() } ?: continue
            val req = ImageRequest.Builder(app)
                .data(thumb)
                .build()
            loader.enqueue(req)
        }

        // Pre-resolve & pre-cache ~1.5 MB prefix strictly for upcoming Shorts (current + 1, current + 2).
        for (offset in 1..WINDOW_AHEAD) {
            val targetIdx = currentIndex + offset
            if (targetIdx !in items.indices) continue
            val targetId = items[targetIdx].id
            val isRunning = synchronized(cacheLock) { activeJobs[targetId]?.isActive == true }
            if (isRunning) continue
            val staggerMs = if (offset == 1) 250L else 950L
            val videoBytes = if (offset == 1) NEXT_VIDEO_PRECACHE_BYTES else (NEXT_VIDEO_PRECACHE_BYTES * 3L / 5L)
            val audioBytes = if (offset == 1) NEXT_AUDIO_PRECACHE_BYTES else (NEXT_AUDIO_PRECACHE_BYTES / 2L)
            val job = scope.launch {
                delay(staggerMs)
                runCatching {
                    val info = BotCheck.withoutWaiting(targetId) { StreamCache.getOrLoad(targetId) }
                    val entry = pickShortsEntry(targetId, info) ?: return@runCatching
                    synchronized(cacheLock) {
                        resolvedShortsCache[targetId] = entry
                    }
                    MediaCacheManager.precachePrefix(
                        context = app,
                        upstream = getUpstream(app),
                        videoUrl = entry.video.url,
                        audioUrl = entry.audio.url,
                        videoPrefixBytes = videoBytes,
                        audioPrefixBytes = audioBytes,
                    )
                }.onFailure {
                    Log.d(TAG, "prewarm skipped for $targetId: ${it.message}")
                }
            }
            synchronized(cacheLock) {
                activeJobs[targetId] = job
            }
        }
    }

    /** Cancels all in-flight preload jobs (called when leaving Shorts or backgrounding). */
    fun cancelAll() {
        synchronized(cacheLock) {
            activeJobs.values.forEach { it.cancel() }
            activeJobs.clear()
        }
    }
}
