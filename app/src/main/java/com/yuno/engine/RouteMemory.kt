package com.yuno.engine

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.ConcurrentHashMap

enum class PlaybackRoute {
    NEWTUBE_SABR,
    OFFICIAL_YUNO_NEWPIPE,
}

enum class VideoEngineMode(val prefValue: String, val label: String, val subtitle: String) {
    AUTO_SABR(
        prefValue = "auto_sabr",
        label = "Auto (NewTube SABR + Official Fallback)",
        subtitle = "Streams via NewTube SABR with automatic failover to Official Yuno",
    ),
    OFFICIAL_ONLY(
        prefValue = "official_only",
        label = "Official Yuno Only (NewPipe)",
        subtitle = "Always use the built-in NewPipeExtractor engine",
    ),
}

/**
 * 1-tap Video Playback Engine switch stored in the existing `"playback"` SharedPreferences.
 */
object PlaybackEnginePreference {
    private const val KEY_MODE = "video_engine_mode"
    private var prefs: SharedPreferences? = null

    var mode by mutableStateOf(VideoEngineMode.AUTO_SABR)
        private set

    val useSabr: Boolean
        get() = mode == VideoEngineMode.AUTO_SABR

    fun init(context: Context) {
        val p = context.applicationContext.getSharedPreferences("playback", Context.MODE_PRIVATE)
        prefs = p
        val stored = p.getString(KEY_MODE, VideoEngineMode.AUTO_SABR.prefValue)
        mode = VideoEngineMode.entries.firstOrNull { it.prefValue == stored } ?: VideoEngineMode.AUTO_SABR
    }

    fun set(value: VideoEngineMode) {
        mode = value
        prefs?.edit()?.putString(KEY_MODE, value.prefValue)?.apply()
        if (value == VideoEngineMode.AUTO_SABR) {
            RouteMemory.clearCooldowns()
        }
    }
}

/**
 * NewTube-style Smart Route Memory:
 * Remembers the winning playback route per network bucket (`wifi`, `mobile`, `other`) in `"playback"`
 * SharedPreferences, demoting `NEWTUBE_SABR` for 30 minutes if resolution fails, times out (>3.5s),
 * hits HTTP 403 / UNPLAYABLE / LOGIN_REQUIRED, or stalls mid-stream (>6s at 0 KB/s).
 */
object RouteMemory {
    const val SABR_COOLDOWN_MS = 5 * 60 * 1_000L
    const val CONSECUTIVE_FAILURES_FOR_COOLDOWN = 2
    private const val KEY_WINNER_PREFIX = "route_winner_"
    private const val KEY_COOLDOWN_UNTIL_PREFIX = "route_sabr_cooldown_"

    private var prefs: SharedPreferences? = null
    private val winners = ConcurrentHashMap<String, PlaybackRoute>()
    private val sabrCooldownUntil = ConcurrentHashMap<String, Long>()
    private val consecutiveFailures = ConcurrentHashMap<String, Int>()
    private var clockMs: () -> Long = {
        runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() }
    }

    fun init(context: Context) {
        val p = context.applicationContext.getSharedPreferences("playback", Context.MODE_PRIVATE)
        prefs = p
        for (bucket in listOf("wifi", "mobile", "other")) {
            val savedWinner = p.getString(KEY_WINNER_PREFIX + bucket, null)
            if (savedWinner == PlaybackRoute.OFFICIAL_YUNO_NEWPIPE.name) {
                winners[bucket] = PlaybackRoute.OFFICIAL_YUNO_NEWPIPE
            } else {
                winners[bucket] = PlaybackRoute.NEWTUBE_SABR
            }
            val savedWallUntil = p.getLong(KEY_COOLDOWN_UNTIL_PREFIX + bucket, 0L)
            val wallNow = System.currentTimeMillis()
            if (savedWallUntil > wallNow) {
                val remaining = (savedWallUntil - wallNow).coerceAtMost(SABR_COOLDOWN_MS)
                sabrCooldownUntil[bucket] = clockMs() + remaining
            }
        }
    }

    internal fun setClockForTest(clock: () -> Long) {
        clockMs = clock
    }

    fun networkBucket(context: Context?): String {
        if (context == null) return "other"
        return runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching "other"
            val active = cm.activeNetwork ?: return@runCatching "other"
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching "other"
            when {
                caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "wifi"
                caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
                else -> "other"
            }
        }.getOrDefault("other")
    }

    fun preferredRoute(context: Context? = null, bucketOverride: String? = null): PlaybackRoute {
        if (!PlaybackEnginePreference.useSabr) return PlaybackRoute.OFFICIAL_YUNO_NEWPIPE
        val bucket = bucketOverride ?: networkBucket(context)
        val cooldown = sabrCooldownUntil[bucket] ?: 0L
        if (cooldown > clockMs()) return PlaybackRoute.OFFICIAL_YUNO_NEWPIPE
        return winners[bucket] ?: PlaybackRoute.NEWTUBE_SABR
    }

    fun isSabrInCooldown(context: Context? = null, bucketOverride: String? = null): Boolean {
        val bucket = bucketOverride ?: networkBucket(context)
        return (sabrCooldownUntil[bucket] ?: 0L) > clockMs()
    }

    fun recordSuccess(route: PlaybackRoute, context: Context? = null, bucketOverride: String? = null) {
        val bucket = bucketOverride ?: networkBucket(context)
        if (route == PlaybackRoute.NEWTUBE_SABR) {
            consecutiveFailures.remove(bucket)
            sabrCooldownUntil.remove(bucket)
            prefs?.edit()
                ?.putString(KEY_WINNER_PREFIX + bucket, PlaybackRoute.NEWTUBE_SABR.name)
                ?.remove(KEY_COOLDOWN_UNTIL_PREFIX + bucket)
                ?.apply()
        } else {
            prefs?.edit()?.putString(KEY_WINNER_PREFIX + bucket, route.name)?.apply()
        }
        winners[bucket] = route
    }

    fun recordSabrFailure(reason: String, context: Context? = null, bucketOverride: String? = null) {
        val bucket = bucketOverride ?: networkBucket(context)
        val count = consecutiveFailures.merge(bucket, 1) { old, inc -> old + inc } ?: 1
        if (count < CONSECUTIVE_FAILURES_FOR_COOLDOWN) {
            runCatching { android.util.Log.w("YunoRoute", "SABR transient failure $count/$CONSECUTIVE_FAILURES_FOR_COOLDOWN on $bucket: $reason") }
            return
        }
        val elapsedUntil = clockMs() + SABR_COOLDOWN_MS
        val wallUntil = System.currentTimeMillis() + SABR_COOLDOWN_MS
        sabrCooldownUntil[bucket] = elapsedUntil
        winners[bucket] = PlaybackRoute.OFFICIAL_YUNO_NEWPIPE
        prefs?.edit()
            ?.putString(KEY_WINNER_PREFIX + bucket, PlaybackRoute.OFFICIAL_YUNO_NEWPIPE.name)
            ?.putLong(KEY_COOLDOWN_UNTIL_PREFIX + bucket, wallUntil)
            ?.apply()
        runCatching { android.util.Log.w("YunoRoute", "SABR cooldown 5m on $bucket after $count failures: $reason") }
    }

    fun clearCooldowns() {
        consecutiveFailures.clear()
        sabrCooldownUntil.clear()
        val editor = prefs?.edit()
        for (bucket in listOf("wifi", "mobile", "other")) {
            winners[bucket] = PlaybackRoute.NEWTUBE_SABR
            editor?.putString(KEY_WINNER_PREFIX + bucket, PlaybackRoute.NEWTUBE_SABR.name)
            editor?.remove(KEY_COOLDOWN_UNTIL_PREFIX + bucket)
        }
        editor?.apply()
    }

    fun resetForTest() {
        consecutiveFailures.clear()
        winners.clear()
        sabrCooldownUntil.clear()
        clockMs = { runCatching { SystemClock.elapsedRealtime() }.getOrElse { System.currentTimeMillis() } }
    }
}
