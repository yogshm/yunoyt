package com.yuno.engine

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import com.yuno.AudioTrackPreference
import com.yuno.AudioTrackOption
import com.yuno.CaptionTrack
import com.yuno.Chapter
import com.yuno.HighQualityAudio
import com.yuno.OriginalAudioLock
import com.yuno.QualityPreference
import com.yuno.VideoDetails
import com.yuno.VideoItem
import com.yuno.engine.sabr.SabrStreamInfo
import com.yuno.qualityTier
import com.yuno.sharpenFeedThumbnail
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern
import kotlin.math.abs

/**
 * Isolated SABR metadata resolver modeled after NewTube (`aleixrodriala/newtube`).
 * Uses a private OkHttpClient with zero dependencies on `Net.kt` or `Account.kt` cookies.
 */
@OptIn(UnstableApi::class)
object NewTubeSabrResolver {
    const val RESOLVE_TIMEOUT_MS = 3_500L
    private const val CACHE_TTL_MS = 4 * 60 * 60 * 1000L
    private const val PREFER_MAX_AUTO_HEIGHT = 2160
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val CODECS_PATTERN = Pattern.compile("codecs=\"([^\"]+)\"")
    private val VIDEO_ID_REGEX = Regex("[A-Za-z0-9_-]{11}")

    internal data class ClientProfile(
        val name: String,
        val clientId: String,
        val version: String,
        val osName: String,
        val osVersion: String,
        val deviceMake: String,
        val deviceModel: String,
        val userAgent: String,
        val androidSdkVersion: Int? = null,
    )

    private val PROFILES = listOf(
        ClientProfile(
            name = "VISIONOS",
            clientId = "101",
            version = "1.02",
            osName = "visionOS",
            osVersion = "25.6.0.23O471",
            deviceMake = "Apple",
            deviceModel = "RealityDevice14,1",
            userAgent = "com.google.ios.youtube/1.02 (RealityDevice14,1; U; CPU visionOS 25_6_0 like Mac OS X)",
        ),
        ClientProfile(
            name = "TVHTML5",
            clientId = "7",
            version = "7.20260901.00.00",
            osName = "Tizen",
            osVersion = "7.0",
            deviceMake = "Samsung",
            deviceModel = "SmartTV",
            userAgent = "Mozilla/5.0 (SMART-TV; LINUX; Tizen 7.0) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/116.0.0.0 TV Safari/537.36",
        ),
        ClientProfile(
            name = "IOS",
            clientId = "5",
            version = "20.10.4",
            osName = "iOS",
            osVersion = "18.3.2.22D82",
            deviceMake = "Apple",
            deviceModel = "iPhone16,2",
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X)",
        ),
        ClientProfile(
            name = "ANDROID_VR",
            clientId = "28",
            version = "1.61.48",
            osName = "Android",
            osVersion = "14",
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 14; eureka-user Build/SQ3A.220605.009.A1) gzip",
            androidSdkVersion = 34,
        ),
    )

    // Private OkHttpClient strictly isolated from Net.kt and Account.kt cookies.
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(FastDns)
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(RESOLVE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .writeTimeout(3, TimeUnit.SECONDS)
            .callTimeout(RESOLVE_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
            .protocols(listOf(Protocol.HTTP_2, Protocol.HTTP_1_1))
            .build()
    }

    data class TrackMeta(
        val track: SabrStreamInfo.Track,
        val height: Int,
        val width: Int,
        val bitrate: Int,
        val fps: Float,
        val codecs: String,
        val sampleMime: String,
        val isAudio: Boolean,
        val audioTrackId: String?,
        val audioDisplayName: String?,
        val languageTag: String?,
        val isOriginal: Boolean,
        val isAutoDubbed: Boolean,
    ) {
        val audioKey: String
            get() = "${audioTrackId.orEmpty()}|${languageTag.orEmpty()}|${audioDisplayName.orEmpty()}"
    }

    data class ResolvedVideo(
        val videoId: String,
        val title: String,
        val channel: String,
        val channelId: String?,
        val thumbnail: String,
        val durationSec: Long,
        val views: Long,
        val description: String,
        val category: String?,
        val isLive: Boolean,
        val endpointUrl: String,
        val ustreamerConfig: String,
        val clientName: String,
        val clientVersion: String,
        val osName: String?,
        val osVersion: String?,
        val mediaUserAgent: String,
        val tracks: List<TrackMeta>,
        val captions: List<CaptionTrack>,
        val resolvedAtMs: Long = System.currentTimeMillis(),
    ) {
        val isMusic: Boolean
            get() = category.equals("Music", ignoreCase = true) || channel.endsWith(" - Topic")

        fun toVideoItem(fallback: VideoItem? = null): VideoItem = VideoItem(
            id = videoId,
            title = title.ifBlank { fallback?.title.orEmpty() },
            channel = channel.ifBlank { fallback?.channel.orEmpty() },
            channelUrl = channelId?.takeIf { it.startsWith("UC") }?.let { "https://www.youtube.com/channel/$it" }
                ?: fallback?.channelUrl,
            thumbnail = thumbnail.ifBlank { fallback?.thumbnail ?: sharpenFeedThumbnail(null, videoId) },
            avatar = fallback?.avatar,
            durationSec = if (durationSec > 0) durationSec else fallback?.durationSec ?: 0L,
            views = if (views >= 0) views else fallback?.views ?: -1L,
            uploaded = fallback?.uploaded,
            live = isLive,
            feedback = fallback?.feedback,
        )

        fun audioTrackOptions(): List<AudioTrackOption> = tracks
            .filter { it.isAudio }
            .groupBy { it.audioKey }
            .values
            .map { group ->
                val rep = group.first()
                val display = rep.audioDisplayName?.takeIf { it.isNotBlank() }
                    ?: rep.languageTag?.let { Locale.forLanguageTag(it).displayName.takeIf { d -> d.isNotBlank() } }
                    ?: "Original"
                val label = if (rep.isOriginal && !display.contains("original", ignoreCase = true)) {
                    "$display (Original)"
                } else {
                    display
                }
                AudioTrackOption(
                    key = rep.audioKey,
                    label = label,
                    language = rep.languageTag,
                    original = rep.isOriginal,
                    autoDubbed = rep.isAutoDubbed,
                )
            }
            .sortedWith(compareBy<AudioTrackOption> { !it.original }.thenBy { it.autoDubbed }.thenBy { it.label })

        fun heights(): List<Int> = tracks
            .filter { !it.isAudio && it.height > 0 }
            .map { qualityTier(it.width, it.height) }
            .distinct()
            .sortedDescending()

        fun buildStreamInfo(
            qualityHeight: Int?,
            preferredAudioKey: String?,
            originalAudioLock: Boolean,
            highQualityAudio: Boolean,
        ): SabrStreamInfo {
            val allVideo = tracks.filter { !it.isAudio && it.height > 0 }
            val chosenVideo = if (qualityHeight != null) {
                val capped = allVideo.filter { qualityTier(it.width, it.height) <= qualityHeight }.ifEmpty { allVideo }
                val targetTier = capped.maxOfOrNull { qualityTier(it.width, it.height) }
                val tierMatches = if (targetTier != null) {
                    capped.filter { qualityTier(it.width, it.height) == targetTier }
                } else {
                    capped
                }
                // Block software AV1 at >= 1080p/4K when the phone lacks verified hardware 4K AV1 decoding.
                val hwSafe = tierMatches.filter { t ->
                    val tier = qualityTier(t.width, t.height)
                    !(t.codecs.startsWith("av01") && !com.yuno.VideoCodecPreference.allowsAv1ForHeight(tier))
                }.ifEmpty { tierMatches }
                // Keep one best codec family for that chosen rung so adaptive switches don't jump codec unexpectedly.
                val best = hwSafe.sortedWith(
                    compareBy<TrackMeta> { videoCodecRank(it.codecs, qualityTier(it.width, it.height)) }
                        .thenByDescending { it.fps }
                        .thenByDescending { it.bitrate },
                )
                listOfNotNull(best.firstOrNull())
            } else {
                // Auto quality up to 4K60; keep one clean codec family (VP9 if >= 1440p exists, else H.264/VP9).
                val hasHighResVp9 = allVideo.any {
                    qualityTier(it.width, it.height) > 1080 &&
                        (it.codecs.startsWith("vp9") || it.codecs.startsWith("vp09"))
                }
                val h264 = allVideo.filter { it.codecs.startsWith("avc") }
                val vp9 = allVideo.filter { it.codecs.startsWith("vp9") || it.codecs.startsWith("vp09") }
                val family = when {
                    hasHighResVp9 && vp9.isNotEmpty() -> vp9
                    h264.isNotEmpty() -> h264
                    vp9.isNotEmpty() -> vp9
                    else -> allVideo
                }
                family
                    .filter { qualityTier(it.width, it.height) in 1..PREFER_MAX_AUTO_HEIGHT }
                    .ifEmpty { family }
                    .groupBy { qualityTier(it.width, it.height) }
                    .values
                    .map { sameHeight ->
                        sameHeight.maxBy { (it.fps * 100_000f).toLong() + it.bitrate }
                    }
                    .sortedBy { it.height }
            }

            val allAudio = tracks.filter { it.isAudio }
            val scopedAudio = when {
                !preferredAudioKey.isNullOrBlank() ->
                    allAudio.filter { it.audioKey == preferredAudioKey }.ifEmpty { allAudio }
                originalAudioLock ->
                    allAudio.filter { it.isOriginal }.ifEmpty {
                        allAudio.filter { !it.isAutoDubbed }.ifEmpty { allAudio }
                    }
                else -> allAudio
            }
            val selectedAudio = scopedAudio
                .sortedWith(
                    compareBy<TrackMeta> { if (it.isOriginal) 0 else 1 }
                        .thenBy { if (it.isAutoDubbed) 1 else 0 }
                        .thenBy {
                            if (highQualityAudio) {
                                if (it.codecs.contains("opus", ignoreCase = true)) 0 else 1
                            } else {
                                if (it.sampleMime == MimeTypes.AUDIO_AAC) 0 else 1
                            }
                        }
                        .thenByDescending { it.bitrate },
                )
                .firstOrNull()
                ?.let { listOf(it) }
                ?: emptyList()

            val selected = (chosenVideo + selectedAudio).map { it.track }
            return SabrStreamInfo(
                videoId,
                durationSec * 1_000_000L,
                endpointUrl,
                ustreamerConfig,
                clientName,
                clientVersion,
                osName,
                osVersion,
                selected,
            )
        }

        fun toVideoDetails(
            fallback: VideoItem? = null,
            qualityHeight: Int? = QualityPreference.height,
            preferredAudioKey: String? = AudioTrackPreference.selectedTrackKey,
        ): VideoDetails {
            val pickedStream = runCatching {
                buildStreamInfo(
                    qualityHeight = qualityHeight,
                    preferredAudioKey = preferredAudioKey,
                    originalAudioLock = OriginalAudioLock.on,
                    highQualityAudio = HighQualityAudio.on,
                )
            }.getOrNull()
            val pickedVideo = pickedStream?.tracks?.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
            val pickedAudio = pickedStream?.tracks?.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }
            val pickedQuality = pickedVideo?.format?.let { fmt ->
                if (fmt.height > 0) "${qualityTier(fmt.width, fmt.height)}p" else null
            }
            val aspect = pickedVideo?.format?.let { fmt ->
                if (fmt.width > 0 && fmt.height > 0) fmt.width.toFloat() / fmt.height else null
            }
            val audioOpts = audioTrackOptions()
            val selectedAudioMeta = tracks.firstOrNull {
                it.isAudio && pickedAudio != null && it.track.format.id == pickedAudio.format.id
            }
            return VideoDetails(
                item = toVideoItem(fallback),
                description = description,
                likes = -1L,
                subscribers = -1L,
                related = emptyList(),
                playable = pickedStream != null && !isLive,
                quality = pickedQuality,
                qualities = heights(),
                aspect = aspect,
                chapters = emptyList<Chapter>(),
                storyboards = emptyList(),
                captions = captions,
                audioTracks = audioOpts,
                selectedAudioTrackKey = selectedAudioMeta?.audioKey,
                live = isLive,
            )
        }
    }

    class SabrResolveException(
        val code: String,
        message: String,
        val isHardFailure: Boolean = true,
        val isLiveStream: Boolean = false,
    ) : IOException(message)

    /** Resolves SABR metadata cleanly within [RESOLVE_TIMEOUT_MS] for one YouTube video ID. */
    @Throws(SabrResolveException::class, IOException::class)
    fun resolve(videoId: String): ResolvedVideo {
        if (!VIDEO_ID_REGEX.matches(videoId)) {
            throw SabrResolveException("INVALID_ID", "Invalid YouTube video ID")
        }
        SabrCache.get(videoId)?.let { return it }

        val startedMs = System.nanoTime() / 1_000_000L
        var lastError: Exception? = null
        for ((index, profile) in PROFILES.withIndex()) {
            val elapsed = System.nanoTime() / 1_000_000L - startedMs
            val remaining = RESOLVE_TIMEOUT_MS - elapsed
            if (index > 0 && remaining < 750L) break
            val timeoutMs = remaining.coerceIn(750L, RESOLVE_TIMEOUT_MS)
            try {
                val resolved = fetchWithProfile(videoId, profile, timeoutMs)
                SabrCache.put(resolved)
                return resolved
            } catch (e: SabrResolveException) {
                if (e.isLiveStream) throw e
                lastError = e
                // On explicit login/unplayable/age/geo restrictions try next client if budget allows;
                // invalid video ID or timeout fails right away when budget expires.
            } catch (e: Exception) {
                lastError = e
            }
        }
        when (val err = lastError) {
            is SabrResolveException -> throw err
            is IOException -> throw SabrResolveException("NETWORK", err.message ?: "SABR timeout", isHardFailure = true)
            else -> throw SabrResolveException("UNKNOWN", err?.message ?: "SABR resolve failed", isHardFailure = true).apply {
                if (err != null) initCause(err)
            }
        }
    }

    private fun fetchWithProfile(videoId: String, profile: ClientProfile, timeoutMs: Long): ResolvedVideo {
        val clientJson = JSONObject()
            .put("clientName", profile.name)
            .put("clientVersion", profile.version)
            .put("clientScreen", "WATCH")
            .put("deviceMake", profile.deviceMake)
            .put("deviceModel", profile.deviceModel)
            .put("osName", profile.osName)
            .put("osVersion", profile.osVersion)
            .put("hl", "en")
            .put("gl", "US")
            .apply {
                profile.androidSdkVersion?.let { put("androidSdkVersion", it) }
            }
        val bodyJson = JSONObject()
            .put("context", JSONObject().put("client", clientJson))
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)
            .toString()

        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(bodyJson.toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", profile.userAgent)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("X-YouTube-Client-Name", profile.clientId)
            .header("X-YouTube-Client-Version", profile.version)
            .build()

        val perCallClient = if (timeoutMs < RESOLVE_TIMEOUT_MS) {
            client.newBuilder()
                .callTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
                .build()
        } else {
            client
        }

        perCallClient.newCall(req).execute().use { resp ->
            if (resp.code == 403 || resp.code == 429) {
                throw SabrResolveException("HTTP_${resp.code}", "HTTP ${resp.code}", isHardFailure = true)
            }
            if (!resp.isSuccessful) {
                throw SabrResolveException("HTTP_${resp.code}", "HTTP ${resp.code}", isHardFailure = true)
            }
            val raw = resp.body?.string().orEmpty()
            if (raw.isBlank()) throw SabrResolveException("EMPTY", "Empty player response", isHardFailure = true)
            return parsePlayerJson(videoId, raw, profile)
        }
    }

    internal fun parsePlayerJson(videoId: String, raw: String, profile: ClientProfile): ResolvedVideo {
        val root = JSONObject(raw)
        val statusObj = root.optJSONObject("playabilityStatus")
        val status = statusObj?.optString("status").orEmpty()
        val reason = statusObj?.optString("reason").orEmpty()
        if (!status.equals("OK", ignoreCase = true)) {
            throw SabrResolveException(
                code = status.ifBlank { "UNPLAYABLE" },
                message = reason.ifBlank { status.ifBlank { "UNPLAYABLE" } },
                isHardFailure = true,
            )
        }

        val details = root.optJSONObject("videoDetails")
            ?: throw SabrResolveException("NO_DETAILS", "Missing videoDetails", isHardFailure = true)
        val isLive = details.optBoolean("isLive", false) || details.optBoolean("isLiveContent", false)
        if (isLive) {
            throw SabrResolveException("LIVE", "Live stream uses DASH/HLS", isHardFailure = false, isLiveStream = true)
        }
        val durationSec = details.optString("lengthSeconds").toLongOrNull() ?: 0L
        if (durationSec <= 0L) {
            throw SabrResolveException("NO_DURATION", "Missing lengthSeconds", isHardFailure = true)
        }

        val streamingData = root.optJSONObject("streamingData")
            ?: throw SabrResolveException("NO_STREAMING_DATA", "Missing streamingData", isHardFailure = true)
        val sabrUrl = streamingData.optString("serverAbrStreamingUrl").takeIf { it.startsWith("https://") }
            ?: throw SabrResolveException("NO_SABR_URL", "Missing serverAbrStreamingUrl", isHardFailure = true)

        val ustreamerConfig = root.optJSONObject("playerConfig")
            ?.optJSONObject("mediaCommonConfig")
            ?.optJSONObject("mediaUstreamerRequestConfig")
            ?.optString("videoPlaybackUstreamerConfig")
            ?.takeIf { it.isNotBlank() }
            ?: throw SabrResolveException("NO_USTREAMER_CONFIG", "Missing videoPlaybackUstreamerConfig", isHardFailure = true)

        val adaptive = streamingData.optJSONArray("adaptiveFormats") ?: JSONArray()
        val tracks = parseTracks(adaptive)
        val hasAudio = tracks.any { it.isAudio }
        val hasVideo = tracks.any { !it.isAudio }
        if (!hasAudio || !hasVideo) {
            throw SabrResolveException("INCOMPLETE_TRACKS", "Incomplete SABR A/V tracks", isHardFailure = true)
        }

        val resolvedId = details.optString("videoId").takeIf { it.matches(VIDEO_ID_REGEX) } ?: videoId
        val title = details.optString("title")
        val author = details.optString("author")
        val channelId = details.optString("channelId").ifBlank { null }
        val views = details.optString("viewCount").toLongOrNull() ?: -1L
        val description = details.optString("shortDescription")
        val category = root.optJSONObject("microformat")
            ?.optJSONObject("playerMicroformatRenderer")
            ?.optString("category")
            ?.ifBlank { null }
        val thumbs = details.optJSONObject("thumbnail")?.optJSONArray("thumbnails")
        val thumbUrl = pickBestThumb(thumbs) ?: "https://i.ytimg.com/vi/$resolvedId/hq720.jpg"
        val captions = parseCaptions(root.optJSONObject("captions"))

        val resolved = ResolvedVideo(
            videoId = resolvedId,
            title = title,
            channel = author,
            channelId = channelId,
            thumbnail = thumbUrl,
            durationSec = durationSec,
            views = views,
            description = description,
            category = category,
            isLive = false,
            endpointUrl = sabrUrl,
            ustreamerConfig = ustreamerConfig,
            clientName = profile.name,
            clientVersion = profile.version,
            osName = profile.osName,
            osVersion = profile.osVersion,
            mediaUserAgent = profile.userAgent,
            tracks = tracks,
            captions = captions,
        )
        // Validate against SabrStreamInfo invariants upfront so invalid payloads fail fast here.
        resolved.buildStreamInfo(
            qualityHeight = null,
            preferredAudioKey = null,
            originalAudioLock = false,
            highQualityAudio = true,
        )
        return resolved
    }

    private fun parseTracks(adaptive: JSONArray): List<TrackMeta> {
        val out = ArrayList<TrackMeta>(adaptive.length())
        val seenKeys = HashSet<String>()
        for (i in 0 until adaptive.length()) {
            val fmt = adaptive.optJSONObject(i) ?: continue
            if (fmt.optString("type").equals("FORMAT_STREAM_TYPE_OTF", ignoreCase = true)) continue
            val itag = fmt.optInt("itag", -1)
            val lmt = fmt.optString("lastModified").toLongOrNull() ?: -1L
            if (itag <= 0 || lmt <= 0L) continue
            val mime = fmt.optString("mimeType")
            val container = mime.substringBefore(';').trim()
            if (container != MimeTypes.AUDIO_MP4 && container != MimeTypes.VIDEO_MP4 &&
                container != MimeTypes.AUDIO_WEBM && container != MimeTypes.VIDEO_WEBM
            ) {
                continue
            }
            val matcher = CODECS_PATTERN.matcher(mime)
            if (!matcher.find()) continue
            val codecs = matcher.group(1)?.takeIf { it.isNotBlank() } ?: continue
            val isAudio = container.startsWith("audio/")
            val sampleMime = sampleMimeFor(isAudio, codecs) ?: continue
            val xtags = fmt.optString("xtags").ifBlank { null }
            val identityKey = "$itag|$lmt|${xtags.orEmpty()}"
            if (!seenKeys.add(identityKey)) continue

            val bitrate = fmt.optInt("averageBitrate", fmt.optInt("bitrate", Format.NO_VALUE))
            val audioTrackObj = fmt.optJSONObject("audioTrack")
            val audioTrackId = audioTrackObj?.optString("id")?.ifBlank { null }
            val audioDisplayName = audioTrackObj?.optString("displayName")?.ifBlank { null }
            val isDefaultAudio = audioTrackObj?.optBoolean("audioIsDefault", false) == true
            val isDrc = fmt.optBoolean("isDrc", false) || (xtags?.contains("drc=1", ignoreCase = true) == true)
            val lang = audioTrackId?.substringBefore('.')?.ifBlank { null }
            val isAutoDubbed = (xtags?.contains("acont=dubbed", ignoreCase = true) == true) ||
                (audioDisplayName?.contains("auto-dubbed", ignoreCase = true) == true)
            val isOriginal = isDefaultAudio ||
                (xtags?.contains("acont=original", ignoreCase = true) == true) ||
                (audioTrackObj == null && !isAutoDubbed) ||
                (audioDisplayName?.contains("original", ignoreCase = true) == true)

            val builder = Format.Builder()
                .setId(itag.toString())
                .setContainerMimeType(container)
                .setSampleMimeType(sampleMime)
                .setCodecs(codecs)
                .setAverageBitrate(bitrate)
                .setLanguage(lang)
                .setLabel(audioDisplayName ?: lang)

            val width = fmt.optInt("width", Format.NO_VALUE)
            val height = fmt.optInt("height", Format.NO_VALUE)
            val fps = fmt.optDouble("fps", Format.NO_VALUE.toDouble()).toFloat()
            if (isAudio) {
                val sr = fmt.optString("audioSampleRate").toIntOrNull() ?: Format.NO_VALUE
                if (sr > 0) builder.setSampleRate(sr)
            } else {
                if (width <= 0 || height <= 0) continue
                builder.setWidth(width).setHeight(height)
                if (fps > 0f) builder.setFrameRate(fps)
            }

            val sabrTrack = runCatching {
                SabrStreamInfo.Track(builder.build(), lmt, xtags, audioTrackId, isDrc)
            }.getOrNull() ?: continue

            out += TrackMeta(
                track = sabrTrack,
                height = if (height > 0) height else 0,
                width = if (width > 0) width else 0,
                bitrate = if (bitrate > 0) bitrate else 0,
                fps = if (fps > 0f) fps else 30f,
                codecs = codecs,
                sampleMime = sampleMime,
                isAudio = isAudio,
                audioTrackId = audioTrackId,
                audioDisplayName = audioDisplayName,
                languageTag = lang,
                isOriginal = isOriginal,
                isAutoDubbed = isAutoDubbed,
            )
        }
        return out
    }

    private fun parseCaptions(captionsObj: JSONObject?): List<CaptionTrack> {
        val list = captionsObj
            ?.optJSONObject("playerCaptionsTracklistRenderer")
            ?.optJSONArray("captionTracks")
            ?: return emptyList()
        val out = ArrayList<CaptionTrack>(list.length())
        val seen = HashSet<Pair<String, Boolean>>()
        for (i in 0 until list.length()) {
            val tr = list.optJSONObject(i) ?: continue
            val baseUrl = tr.optString("baseUrl").takeIf { it.startsWith("https://") } ?: continue
            val lang = tr.optString("languageCode").ifBlank { continue }
            val auto = tr.optString("kind").equals("asr", ignoreCase = true)
            if (!seen.add(lang to auto)) continue
            val name = tr.optJSONObject("name")?.let { n ->
                n.optString("simpleText").ifBlank {
                    n.optJSONArray("runs")?.optJSONObject(0)?.optString("text").orEmpty()
                }
            }?.ifBlank { null }
            val srv3Url = if ("fmt=" in baseUrl) {
                baseUrl.replace(Regex("([?&])fmt=[^&]*"), "$1fmt=srv3")
            } else {
                baseUrl + (if ('?' in baseUrl) '&' else '?') + "fmt=srv3"
            }
            out += CaptionTrack(language = lang, auto = auto, url = srv3Url, name = name)
        }
        return out
    }

    private fun pickBestThumb(arr: JSONArray?): String? {
        if (arr == null || arr.length() == 0) return null
        var bestUrl: String? = null
        var bestScore = Int.MAX_VALUE
        for (i in 0 until arr.length()) {
            val t = arr.optJSONObject(i) ?: continue
            val url = t.optString("url").takeIf { it.startsWith("https://") } ?: continue
            val w = t.optInt("width", 0)
            val diff = if (w > 0) abs(w - 720) else 5000
            if (diff < bestScore) {
                bestScore = diff
                bestUrl = url
            }
        }
        return bestUrl
    }

    private fun videoCodecRank(codecs: String, heightTier: Int = 0): Int = when {
        heightTier >= 1440 && (codecs.startsWith("vp9") || codecs.startsWith("vp09")) -> 0
        codecs.startsWith("avc") -> 0
        codecs.startsWith("vp9") || codecs.startsWith("vp09") -> 1
        codecs.startsWith("av01") -> if (com.yuno.VideoCodecPreference.allowsAv1ForHeight(heightTier)) 1 else 3
        else -> 4
    }

    private fun sampleMimeFor(isAudio: Boolean, codecs: String): String? {
        val c = codecs.trim().lowercase(Locale.ROOT)
        return if (isAudio) {
            when {
                c.startsWith("mp4a") -> MimeTypes.AUDIO_AAC
                c.startsWith("opus") -> MimeTypes.AUDIO_OPUS
                c.startsWith("vorbis") -> MimeTypes.AUDIO_VORBIS
                c.startsWith("ec-3") || c.startsWith("ac-3") -> MimeTypes.AUDIO_E_AC3
                c.startsWith("flac") -> MimeTypes.AUDIO_FLAC
                else -> runCatching { MimeTypes.getAudioMediaMimeType(codecs) }.getOrNull()
            }
        } else {
            when {
                c.startsWith("avc1") || c.startsWith("avc3") -> MimeTypes.VIDEO_H264
                c.startsWith("vp9") || c.startsWith("vp09") -> MimeTypes.VIDEO_VP9
                c.startsWith("av01") -> MimeTypes.VIDEO_AV1
                c.startsWith("hev1") || c.startsWith("hvc1") -> MimeTypes.VIDEO_H265
                else -> runCatching { MimeTypes.getVideoMediaMimeType(codecs) }.getOrNull()
            }
        }
    }

    fun isFresh(video: ResolvedVideo): Boolean =
        System.currentTimeMillis() - video.resolvedAtMs < CACHE_TTL_MS
}

/**
 * Process-local SABR cache & per-video bypass set (after mid-stream stall failover, a video
 * swaps cleanly to Official Yuno without deleting details).
 */
object SabrCache {
    private val entries = ConcurrentHashMap<String, NewTubeSabrResolver.ResolvedVideo>()
    private val bypassedVideos = ConcurrentHashMap.newKeySet<String>()
    private val prefetcher = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun get(id: String): NewTubeSabrResolver.ResolvedVideo? =
        entries[id]?.takeIf { NewTubeSabrResolver.isFresh(it) }

    fun put(video: NewTubeSabrResolver.ResolvedVideo) {
        entries[video.videoId] = video
    }

    fun isBypassed(id: String): Boolean = bypassedVideos.contains(id)

    fun markBypassed(id: String) {
        bypassedVideos.add(id)
    }

    fun clearBypass(id: String) {
        bypassedVideos.remove(id)
    }

    fun invalidate(id: String) {
        entries.remove(id)
        bypassedVideos.remove(id)
    }

    fun invalidateAll() {
        entries.clear()
        bypassedVideos.clear()
    }

    /** Single-item bounded preload used only when the active video is near completion and healthy. */
    fun prefetch(id: String) {
        if (id.isBlank() || isBypassed(id) || get(id) != null) return
        prefetcher.execute { runCatching { NewTubeSabrResolver.resolve(id) } }
    }
}
