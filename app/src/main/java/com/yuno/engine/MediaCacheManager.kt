package com.yuno.engine

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.StatFs
import android.util.Log
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import coil.Coil
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * Thread-safe adaptive Media3 [SimpleCache] manager inside `cacheDir/media_cache`.
 * - User-configurable limit (50 / 100 / 250 / 500 MB; default 250 MB).
 * - Automatic low-storage safety clamp down to 50 MB if free space < 1 GB.
 * - Uses 2 MB cache fragments with `FLAG_IGNORE_CACHE_ON_ERROR` so disk errors never stall playback.
 */
@OptIn(UnstableApi::class)
object MediaCacheManager {
    private const val TAG = "YunoCache"
    private const val PREF_KEY = "media_cache_limit_mb"
    private const val DEFAULT_LIMIT_MB = 250
    private const val LOW_STORAGE_THRESHOLD_BYTES = 1_073_741_824L // 1 GB
    private const val LOW_STORAGE_CLAMP_MB = 50
    private const val FRAGMENT_SIZE_BYTES = 2L * 1024L * 1024L // 2 MB

    val LIMIT_OPTIONS_MB = listOf(50, 100, 250, 500)

    private val lock = Any()
    private var prefs: SharedPreferences? = null
    @Volatile
    private var simpleCache: SimpleCache? = null

    var limitMb by mutableIntStateOf(DEFAULT_LIMIT_MB)
        private set

    fun init(context: Context) {
        val sp = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        prefs = sp
        val stored = sp.getInt(PREF_KEY, DEFAULT_LIMIT_MB)
        limitMb = if (stored in LIMIT_OPTIONS_MB) stored else DEFAULT_LIMIT_MB
    }

    fun setLimitMb(context: Context, mb: Int) {
        val valid = if (mb in LIMIT_OPTIONS_MB) mb else DEFAULT_LIMIT_MB
        limitMb = valid
        prefs?.edit()?.putInt(PREF_KEY, valid)?.apply()
        val effectiveBytes = computeEffectiveLimitBytes(context.applicationContext, valid)
        synchronized(lock) {
            simpleCache?.let { cache ->
                val keys = cache.keys.toList()
                var currentSpace = cache.cacheSpace
                for (key in keys) {
                    if (currentSpace <= effectiveBytes) break
                    runCatching {
                        cache.removeResource(key)
                        currentSpace = cache.cacheSpace
                    }
                }
            }
        }
    }

    fun isLowStorage(context: Context): Boolean {
        val avail = runCatching { StatFs(context.cacheDir.absolutePath).availableBytes }.getOrDefault(Long.MAX_VALUE)
        return avail < LOW_STORAGE_THRESHOLD_BYTES
    }

    private fun computeEffectiveLimitBytes(context: Context, configuredMb: Int): Long {
        val effectiveMb = if (isLowStorage(context)) minOf(configuredMb, LOW_STORAGE_CLAMP_MB) else configuredMb
        return effectiveMb.toLong() * 1024L * 1024L
    }

    fun getCache(context: Context): SimpleCache {
        simpleCache?.let { return it }
        val appContext = context.applicationContext
        return synchronized(lock) {
            simpleCache?.let { return it }
            if (prefs == null) init(appContext)
            val dir = File(appContext.cacheDir, "media_cache").apply { mkdirs() }
            val maxBytes = computeEffectiveLimitBytes(appContext, limitMb)
            val db = StandaloneDatabaseProvider(appContext)
            SimpleCache(dir, LeastRecentlyUsedCacheEvictor(maxBytes), db).also {
                simpleCache = it
                Log.i(TAG, "media_cache ready (${maxBytes / (1024 * 1024)} MB cap)")
            }
        }
    }

    /** Wraps an HTTP/1.1 [upstream] factory in a safe, 2 MB fragmented [CacheDataSource.Factory]. */
    fun wrapFactory(context: Context, upstream: DataSource.Factory): DataSource.Factory {
        val cache = runCatching { getCache(context) }.getOrNull() ?: return upstream
        val sinkFactory = CacheDataSink.Factory()
            .setCache(cache)
            .setFragmentSize(FRAGMENT_SIZE_BYTES)
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheWriteDataSinkFactory(sinkFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /**
     * Pre-caches the initial prefix (up to ~1.5 MB total across video & audio) of the next 1 Short
     * into [SimpleCache], canceling immediately if the user swipes away.
     */
    suspend fun precachePrefix(
        context: Context,
        upstream: DataSource.Factory,
        videoUrl: String?,
        audioUrl: String?,
        videoPrefixBytes: Long = 1_310_720L, // ~1.25 MB
        audioPrefixBytes: Long = 262_144L,   // ~256 KB
    ) = withContext(Dispatchers.IO) {
        val cache = runCatching { getCache(context) }.getOrNull() ?: return@withContext
        val dataSource = CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheWriteDataSinkFactory(CacheDataSink.Factory().setCache(cache).setFragmentSize(FRAGMENT_SIZE_BYTES))
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
            .createDataSource()
        try {
            if (!videoUrl.isNullOrBlank()) {
                ensureActive()
                if (!cache.isCached(videoUrl, 0L, videoPrefixBytes)) {
                    val spec = DataSpec.Builder()
                        .setUri(Uri.parse(videoUrl))
                        .setPosition(0L)
                        .setLength(videoPrefixBytes)
                        .build()
                    runCatching { CacheWriter(dataSource, spec, null, null).cache() }
                }
            }
            if (!audioUrl.isNullOrBlank()) {
                ensureActive()
                if (!cache.isCached(audioUrl, 0L, audioPrefixBytes)) {
                    val spec = DataSpec.Builder()
                        .setUri(Uri.parse(audioUrl))
                        .setPosition(0L)
                        .setLength(audioPrefixBytes)
                        .build()
                    runCatching { CacheWriter(dataSource, spec, null, null).cache() }
                }
            }
        } finally {
            runCatching { dataSource.close() }
        }
    }

    fun mediaCacheUsageBytes(context: Context): Long {
        simpleCache?.let { return it.cacheSpace }
        return dirSizeBytes(File(context.cacheDir, "media_cache"))
    }

    fun imageCacheUsageBytes(context: Context): Long =
        dirSizeBytes(File(context.cacheDir, "image_cache"))

    suspend fun clearAllCaches(context: Context) = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        synchronized(lock) {
            val openCache = simpleCache
            if (openCache != null) {
                openCache.keys.toList().forEach { key ->
                    runCatching { openCache.removeResource(key) }
                }
            } else {
                File(appContext.cacheDir, "media_cache").deleteRecursively()
            }
        }
        runCatching {
            val loader = Coil.imageLoader(appContext)
            withContext(Dispatchers.Main) { loader.memoryCache?.clear() }
            loader.diskCache?.clear()
        }
        FeedDiskCache.clearSnapshots(appContext)
    }

    fun formatMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb < 0.1 && bytes > 0L) "0.1 MB" else String.format(java.util.Locale.US, "%.1f MB", mb)
    }

    private fun dirSizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        var sum = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) sum += file.length()
        }
        return sum
    }
}
