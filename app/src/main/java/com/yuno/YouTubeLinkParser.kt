package com.yuno

import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Parsed destination for an incoming YouTube URL. */
sealed interface YouTubeLink {
    data class Video(
        val videoId: String,
        val startMs: Long? = null,
        val playlistId: String? = null,
    ) : YouTubeLink

    data class Short(val videoId: String) : YouTubeLink
    data class Playlist(val playlistId: String) : YouTubeLink
    data class Channel(val url: String) : YouTubeLink
}

/** Holds an incoming deep-link destination until the Compose shell consumes it. */
object DeepLinks {
    var pending by mutableStateOf<YouTubeLink?>(null)

    fun takeFrom(intent: Intent?): Boolean {
        val parsed = YouTubeLinkParser.parse(intent) ?: return false
        pending = parsed
        return true
    }
}

/** Parses YouTube and youtu.be URLs into strongly typed app routes. */
object YouTubeLinkParser {
    private val YOUTUBE_HOSTS = setOf(
        "youtube.com",
        "www.youtube.com",
        "m.youtube.com",
        "music.youtube.com",
    )
    private val VIDEO_ID_REGEX = Regex("^[A-Za-z0-9_-]{11}$")
    private val TIMESTAMP_REGEX = Regex("^(?:(\\d+)h)?(?:(\\d+)m)?(?:(\\d+)s?)?$", RegexOption.IGNORE_CASE)

    fun parse(intent: Intent?): YouTubeLink? {
        if (intent?.action != Intent.ACTION_VIEW) return null
        return parse(intent.data)
    }

    fun parse(uri: Uri?): YouTubeLink? {
        uri ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.lowercase() ?: return null
        val segments = uri.pathSegments.filter { it.isNotBlank() }

        if (host == "youtu.be") {
            val first = segments.firstOrNull() ?: return null
            if (first.equals("playlist", ignoreCase = true)) {
                val listId = uri.getQueryParameter("list")?.ifBlank { null } ?: return null
                return YouTubeLink.Playlist(listId)
            }
            val id = first.takeIf(::isValidVideoId) ?: return null
            val startMs = parseTimestampMs(uri.getQueryParameter("t") ?: uri.getQueryParameter("start"))
            val listId = uri.getQueryParameter("list")?.ifBlank { null }
            return YouTubeLink.Video(id, startMs = startMs, playlistId = listId)
        }

        if (host !in YOUTUBE_HOSTS) return null

        val first = segments.firstOrNull()?.lowercase() ?: return null
        val listParam = uri.getQueryParameter("list")?.ifBlank { null }
        val startMs = parseTimestampMs(uri.getQueryParameter("t") ?: uri.getQueryParameter("start"))

        return when {
            first == "watch" -> {
                val videoId = uri.getQueryParameter("v")?.ifBlank { null }?.takeIf(::isValidVideoId)
                when {
                    videoId != null -> YouTubeLink.Video(videoId, startMs = startMs, playlistId = listParam)
                    listParam != null -> YouTubeLink.Playlist(listParam)
                    else -> null
                }
            }
            first == "live" || first == "embed" -> {
                val videoId = segments.getOrNull(1)?.takeIf(::isValidVideoId) ?: return null
                YouTubeLink.Video(videoId, startMs = startMs, playlistId = listParam)
            }
            first == "shorts" -> {
                val videoId = segments.getOrNull(1)?.takeIf(::isValidVideoId) ?: return null
                YouTubeLink.Short(videoId)
            }
            first == "playlist" -> {
                val listId = listParam ?: return null
                YouTubeLink.Playlist(listId)
            }
            segments.first().startsWith("@") && segments.first().length > 1 -> {
                YouTubeLink.Channel("https://www.youtube.com/${segments.first()}")
            }
            first == "channel" || first == "c" || first == "user" -> {
                val identifier = segments.getOrNull(1)?.ifBlank { null } ?: return null
                YouTubeLink.Channel("https://www.youtube.com/$first/$identifier")
            }
            else -> null
        }
    }

    /** Parses `t=` / `start=` values such as `90`, `90s`, `1m30s`, or `1h2m3s` into milliseconds. */
    fun parseTimestampMs(raw: String?): Long? {
        val text = raw?.trim()?.ifBlank { null } ?: return null
        text.toLongOrNull()?.let { secs ->
            return if (secs >= 0L) secs * 1000L else null
        }
        val match = TIMESTAMP_REGEX.matchEntire(text) ?: return null
        val hours = match.groupValues[1].toLongOrNull() ?: 0L
        val minutes = match.groupValues[2].toLongOrNull() ?: 0L
        val seconds = match.groupValues[3].toLongOrNull() ?: 0L
        if (match.groupValues[1].isEmpty() && match.groupValues[2].isEmpty() && match.groupValues[3].isEmpty()) {
            return null
        }
        val total = hours * 3600L + minutes * 60L + seconds
        return if (total >= 0L) total * 1000L else null
    }

    private fun isValidVideoId(id: String): Boolean = VIDEO_ID_REGEX.matches(id)
}
