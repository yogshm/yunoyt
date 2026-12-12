package com.yuno.music

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.dash.DashMediaSource
import androidx.media3.exoplayer.dash.manifest.DashManifestParser
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import com.yuno.AudioTrackPreference
import com.yuno.MusicAudioSettings
import com.yuno.MusicQualityTier
import com.yuno.Net
import com.yuno.OriginalAudioLock
import com.yuno.StreamSelection
import org.schabi.newpipe.extractor.services.youtube.dashmanifestcreators.YoutubeProgressiveDashManifestCreator
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Dedicated 100 MB LRU Media3 [SimpleCache] strictly for Music Mode (`MUSIC_AUDIO_ONLY`).
 * Completely isolated from Shorts and Video mode so video buffering & extraction remain untouched.
 */
@OptIn(UnstableApi::class)
object MusicAudioCache {
    private const val TAG = "YunoMusicCache"
    private const val MAX_BYTES = 100L * 1024L * 1024L

    @Volatile
    private var cache: SimpleCache? = null

    @Volatile
    private var dbProvider: StandaloneDatabaseProvider? = null

    @Synchronized
    fun getCache(context: Context): SimpleCache {
        cache?.let { return it }
        val app = context.applicationContext
        val dir = File(app.cacheDir, "music_audio_cache").apply { mkdirs() }
        val db = dbProvider ?: StandaloneDatabaseProvider(app).also { dbProvider = it }
        return SimpleCache(dir, LeastRecentlyUsedCacheEvictor(MAX_BYTES), db).also { cache = it }
    }

    fun dataSourceFactory(context: Context): DataSource.Factory {
        val upstream = DefaultDataSource.Factory(
            context.applicationContext,
            OkHttpDataSource.Factory(Net.client).setUserAgent(Net.USER_AGENT),
        )
        return CacheDataSource.Factory()
            .setCache(getCache(context))
            .setUpstreamDataSourceFactory(upstream)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /**
     * Picks the best playable [AudioStream] strictly for Music Mode respecting Wi-Fi vs Mobile
     * [MusicQualityTier], Original Audio Lock, and any explicit track choice without altering `YouTube.kt`.
     */
    fun pickMusicAudioStream(context: Context, info: StreamInfo): AudioStream? {
        val playable = info.audioStreams.filter {
            it.isUrl && it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP
        }
        if (playable.isEmpty()) return null

        val explicitKey = AudioTrackPreference.selectedTrackKey
        val trackPool = when {
            explicitKey != null -> playable.filter { StreamSelection.trackKey(it) == explicitKey }.ifEmpty { playable }
            OriginalAudioLock.on -> {
                val orig = playable.filter { it.audioTrackType == AudioTrackType.ORIGINAL || it.audioTrackType == null }
                orig.ifEmpty { playable.filter { it.audioTrackType != AudioTrackType.DUBBED } }.ifEmpty { playable }
            }
            else -> playable
        }

        val tier = MusicAudioSettings.activeTier(context)
        val ceiling = tier.maxBitrateKbps
        val underCeiling = if (ceiling < Int.MAX_VALUE) {
            trackPool.filter { it.averageBitrate in 1..ceiling }
        } else {
            emptyList()
        }

        return when (tier) {
            MusicQualityTier.HIGH -> {
                trackPool.sortedWith(
                    compareByDescending<AudioStream> { it.averageBitrate }
                        .thenBy { if (it.format?.name?.contains("WEB") == true || it.format?.name?.contains("OPUS") == true) 0 else 1 },
                ).firstOrNull()
            }
            MusicQualityTier.MEDIUM -> {
                if (underCeiling.isNotEmpty()) {
                    underCeiling.maxByOrNull { it.averageBitrate }
                } else {
                    trackPool.minByOrNull { it.averageBitrate }
                }
            }
            MusicQualityTier.DATA_SAVER -> {
                if (underCeiling.isNotEmpty()) {
                    underCeiling.minByOrNull { it.averageBitrate }
                } else {
                    trackPool.minByOrNull { it.averageBitrate }
                }
            }
        }
    }

    /**
     * Builds an audio-only MediaSource backed by the 100 MB [music_audio_cache] for zero-wait replays & seeks.
     */
    fun createAudioMediaSource(
        context: Context,
        info: StreamInfo,
        mediaItem: MediaItem,
    ): MediaSource? {
        val stream = pickMusicAudioStream(context, info) ?: return null
        val factory = dataSourceFactory(context)
        val url = stream.content
        val itag = stream.itagItem
        val durationSec = info.duration
        if (itag != null && durationSec > 0) {
            val dash = runCatching {
                val xml = YoutubeProgressiveDashManifestCreator.fromProgressiveStreamingUrl(url, itag, durationSec)
                val manifest = DashManifestParser().parse(Uri.parse(url), ByteArrayInputStream(xml.toByteArray()))
                DashMediaSource.Factory(factory).createMediaSource(manifest, mediaItem)
            }.onFailure {
                Log.d(TAG, "DASH manifest fallback to progressive for ${mediaItem.mediaId}")
            }.getOrNull()
            if (dash != null) return dash
        }
        return ProgressiveMediaSource.Factory(factory)
            .createMediaSource(mediaItem.buildUpon().setUri(url).build())
    }
}

/**
 * Lightweight audio-only RenderersFactory enabling Float32 output when supported, with automatic safe fallback.
 */
@OptIn(UnstableApi::class)
class MusicAudioRenderersFactory(context: Context) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink {
        return runCatching {
            DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(true)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
        }.getOrElse {
            DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
        }
    }
}
