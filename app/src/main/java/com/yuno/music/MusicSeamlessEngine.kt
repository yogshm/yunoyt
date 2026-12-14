package com.yuno.music

import android.content.Context
import android.util.Log
import coil.imageLoader
import coil.request.ImageRequest
import com.yuno.AutoplayEnabled
import com.yuno.BotCheck
import com.yuno.MusicAudioSettings
import com.yuno.PlayerAudioEngine
import com.yuno.QueueItem
import com.yuno.QueueManager
import com.yuno.StreamCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Music-Mode lookahead engine:
 * - Waits 3s after a song begins, then pre-resolves the next 2 queued tracks into [StreamCache]
 *   (and fetches RDAMVM radio tracks if queue tail is reached with Autoplay ON).
 * - Pre-warms high-res 1080x1080 square album art into Yuno's shared Coil ImageLoader.
 * - Notifies [onLookaheadReady] so native Media3 gapless timelines can enqueue resolved items immediately.
 */
object MusicSeamlessEngine {
    private const val TAG = "YunoMusicSeamless"
    private const val LOOKAHEAD_DELAY_MS = 3_000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var lookaheadJob: Job? = null

    @Volatile
    private var activeId: String? = null

    @Volatile
    var onLookaheadReady: ((sourceVideoId: String) -> Unit)? = null

    fun scheduleLookahead(context: Context, currentVideoId: String?) {
        val app = context.applicationContext
        val vid = currentVideoId?.takeIf { it.isNotBlank() }
        lookaheadJob?.cancel()
        activeId = vid
        if (vid == null || !PlayerAudioEngine.isMusicMode) return

        lookaheadJob = scope.launch {
            try {
                if (MusicAudioSettings.normalizeVolume) {
                    val hadCached = MusicLoudnessCache.cachedDb(vid) != null
                    if (!hadCached) {
                        val db = YouTubeMusicApi.ensureTrackLoudnessDb(vid)
                        if (db != null && activeId == vid && PlayerAudioEngine.isMusicMode) {
                            withContext(Dispatchers.Main) {
                                com.yuno.PlayerAudioEngine.onMusicAudioConfigChanged?.invoke()
                            }
                        }
                    }
                }
                delay(LOOKAHEAD_DELAY_MS)
                if (!PlayerAudioEngine.isMusicMode || activeId != vid) return@launch

                var upcoming = QueueManager.peekUpcoming(2)
                if (upcoming.isEmpty() && AutoplayEnabled.on) {
                    val radio = runCatching { YouTubeMusicApi.startRadio(vid) }.getOrDefault(emptyList())
                        .filter { it.videoId != vid }
                    if (radio.isNotEmpty()) {
                        QueueManager.appendUpcoming(radio.map { it.toQueueItem() })
                        upcoming = QueueManager.peekUpcoming(2)
                    }
                }
                if (upcoming.isEmpty() || activeId != vid || !PlayerAudioEngine.isMusicMode) return@launch

                upcoming.forEach { item ->
                    if (activeId != vid || !PlayerAudioEngine.isMusicMode) return@launch
                    prewarmArtwork(app, item)
                    if (StreamCache.get(item.videoId) == null && BotCheck.waiting == null) {
                        runCatching {
                            BotCheck.withoutWaiting(item.videoId) { StreamCache.getOrLoad(item.videoId) }
                        }.onFailure { e ->
                            Log.w(TAG, "Lookahead stream pre-resolve skipped for ${item.videoId}", e)
                        }
                    }
                    withContext(Dispatchers.Main) {
                        if (activeId == vid && PlayerAudioEngine.isMusicMode) {
                            onLookaheadReady?.invoke(vid)
                        }
                    }
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                Log.w(TAG, "Lookahead failed safely for $vid", t)
            }
        }
    }

    private fun prewarmArtwork(context: Context, item: QueueItem) {
        val url = YouTubeMusicApi.upgradeArtworkUrl(item.thumbnailUrl, 1200).ifBlank { return }
        runCatching {
            val req = ImageRequest.Builder(context)
                .data(url)
                .size(coil.size.Size.ORIGINAL)
                .build()
            context.imageLoader.enqueue(req)
        }
    }

    fun cancel() {
        lookaheadJob?.cancel()
        lookaheadJob = null
        activeId = null
    }
}
