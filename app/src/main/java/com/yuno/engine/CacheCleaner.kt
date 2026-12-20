package com.yuno.engine

import android.content.Context
import android.util.Log
import androidx.media3.common.util.UnstableApi
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import com.yuno.update.AppUpdater
import com.yuno.update.UpdateUiState
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CacheUsageStats(
    val mediaBytes: Long = 0L,
    val thumbnailBytes: Long = 0L,
    val feedAndTempBytes: Long = 0L,
) {
    val totalBytes: Long
        get() = mediaBytes + thumbnailBytes + feedAndTempBytes
}

/**
 * Crash-safe Storage & Cache Manager for GYTube.
 *
 * Strictly leaves user login/cookies (`Account.kt`), watch history (`Resume.kt`), playlists,
 * equalizer presets, and `"playback"` / `"updater"` user preferences untouched.
 * Never calls `File.deleteRecursively()` or `SimpleCache.release()` on an active Media3 cache.
 */
object CacheCleaner {
    private const val TAG = "GYTubeCache"
    private val TEMP_HTTP_CACHE_DIRS = listOf("http_cache", "okhttp_cache", "update")

    suspend fun measureCacheUsage(context: Context): CacheUsageStats = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val mediaBytes = measureMediaBytes(app)
        val thumbnailBytes = dirSizeBytes(File(app.cacheDir, "image_cache"))
        val feedAndTempBytes = measureFeedAndTempBytes(app)
        CacheUsageStats(
            mediaBytes = mediaBytes.coerceAtLeast(0L),
            thumbnailBytes = thumbnailBytes.coerceAtLeast(0L),
            feedAndTempBytes = feedAndTempBytes.coerceAtLeast(0L),
        )
    }

    /**
     * Evicts all cached video, audio & Shorts segments cleanly via `SimpleCache.removeResource`
     * without disturbing `StandaloneDatabaseProvider` or crashing active playback.
     */
    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun clearMediaCache(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        runCatching {
            val cache = MediaCacheManager.getCache(app)
            val keys = cache.keys.toList()
            for (key in keys) {
                runCatching { cache.removeResource(key) }
                    .onFailure { Log.w(TAG, "Failed removing media cache key", it) }
            }
        }.onFailure {
            Log.w(TAG, "Media cache clear failed", it)
        }
    }

    /** Clears Coil's thumbnail/album-art disk cache and in-memory bitmap cache. */
    @OptIn(ExperimentalCoilApi::class)
    suspend fun clearThumbnailCache(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        runCatching {
            val loader = app.imageLoader
            runCatching { loader.diskCache?.clear() }
                .onFailure { Log.w(TAG, "Coil diskCache clear failed", it) }
            withContext(Dispatchers.Main) {
                runCatching { loader.memoryCache?.clear() }
                    .onFailure { Log.w(TAG, "Coil memoryCache clear failed", it) }
            }
        }.onFailure {
            Log.w(TAG, "Thumbnail cache clear failed", it)
        }
    }

    /**
     * Clears cold-start Home/Music feed snapshots, in-memory DNS TTL cache, cached SABR route
     * penalties, stale update APKs (when not downloading), and temporary HTTP cache folders.
     */
    suspend fun clearFeedAndNetworkCache(context: Context) = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        runCatching { FeedDiskCache.clearSnapshots(app) }
        runCatching {
            app.cacheDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.startsWith("feed_snapshot_") &&
                    (file.name.endsWith(".json") || file.name.endsWith(".json.tmp"))
                ) {
                    runCatching { file.delete() }
                }
            }
        }
        runCatching { FastDns.clearCache() }
        runCatching { RouteMemory.clearCooldowns() }

        if (!isUpdateTransferActive()) {
            runCatching {
                val updatesDir = File(app.cacheDir, "updates")
                if (updatesDir.exists()) {
                    updatesDir.listFiles()?.forEach { file ->
                        if (file.isFile && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
                            runCatching { file.delete() }
                        }
                    }
                }
            }
        }

        for (dirName in TEMP_HTTP_CACHE_DIRS) {
            runCatching {
                val dir = File(app.cacheDir, dirName)
                if (dir.exists()) {
                    dir.deleteRecursively()
                }
            }
        }
    }

    /** Runs all three cache cleaners safely and returns the net bytes freed. */
    suspend fun clearAllCaches(context: Context): Long = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val beforeBytes = measureCacheUsage(app).totalBytes
        clearMediaCache(app)
        clearThumbnailCache(app)
        clearFeedAndNetworkCache(app)
        val afterBytes = measureCacheUsage(app).totalBytes
        (beforeBytes - afterBytes).coerceAtLeast(0L)
    }

    fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        if (safe == 0L) return "0.0 MB"
        val mb = safe / (1024.0 * 1024.0)
        return if (mb < 0.1) "0.1 MB" else String.format(Locale.US, "%.1f MB", mb)
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun measureMediaBytes(app: Context): Long {
        return runCatching { MediaCacheManager.getCache(app).cacheSpace }
            .getOrElse { dirSizeBytes(File(app.cacheDir, "media_cache")) }
    }

    private fun measureFeedAndTempBytes(app: Context): Long {
        var total = 0L
        runCatching {
            app.cacheDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name.startsWith("feed_snapshot_") &&
                    (file.name.endsWith(".json") || file.name.endsWith(".json.tmp"))
                ) {
                    total += file.length()
                }
            }
        }
        if (!isUpdateTransferActive()) {
            runCatching {
                val updatesDir = File(app.cacheDir, "updates")
                if (updatesDir.exists()) {
                    updatesDir.listFiles()?.forEach { file ->
                        if (file.isFile && (file.name.endsWith(".apk") || file.name.endsWith(".part"))) {
                            total += file.length()
                        }
                    }
                }
            }
        }
        for (dirName in TEMP_HTTP_CACHE_DIRS) {
            total += dirSizeBytes(File(app.cacheDir, dirName))
        }
        return total
    }

    private fun isUpdateTransferActive(): Boolean {
        val state = AppUpdater.uiState.value
        return state is UpdateUiState.Downloading ||
            state is UpdateUiState.Verifying ||
            state is UpdateUiState.Installing
    }

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        return runCatching {
            var sum = 0L
            dir.walkTopDown().forEach { file ->
                if (file.isFile) sum += file.length()
            }
            sum
        }.getOrDefault(0L)
    }
}
