package com.yuno

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Isolated Return YouTube Dislike lookup (`returnyoutubedislikeapi.com`).
 * Uses its own 3-second timeout OkHttpClient so it never touches [Net.client],
 * and silently returns null on any timeout or error.
 */
object ReturnDislikeApi {
    private val cache = ConcurrentHashMap<String, Long>()
    private val inflight = ConcurrentHashMap.newKeySet<String>()

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(3, TimeUnit.SECONDS)
            .build()
    }

    fun cached(videoId: String): Long? = cache[videoId]

    suspend fun fetch(videoId: String): Long? {
        if (videoId.isBlank()) return null
        cache[videoId]?.let { return it }
        if (!inflight.add(videoId)) return null
        return try {
            withContext(Dispatchers.IO) {
                runCatching {
                    val req = Request.Builder()
                        .url("https://returnyoutubedislikeapi.com/votes?videoId=$videoId")
                        .header("Accept", "application/json")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@runCatching null
                        val body = resp.body?.string()?.takeIf { it.isNotBlank() } ?: return@runCatching null
                        val json = JSONObject(body)
                        if (!json.has("dislikes")) return@runCatching null
                        val dislikes = json.optLong("dislikes", -1L).takeIf { it >= 0L } ?: return@runCatching null
                        if (cache.size > 256) {
                            cache.keys.firstOrNull()?.let { cache.remove(it) }
                        }
                        cache[videoId] = dislikes
                        dislikes
                    }
                }.getOrNull()
            }
        } finally {
            inflight.remove(videoId)
        }
    }
}
