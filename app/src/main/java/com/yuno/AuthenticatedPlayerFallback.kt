package com.yuno

import android.os.SystemClock
import android.util.Log
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.Image
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.exceptions.ContentNotAvailableException
import org.schabi.newpipe.extractor.exceptions.SignInConfirmNotBotException
import org.schabi.newpipe.extractor.services.youtube.ItagItem
import org.schabi.newpipe.extractor.services.youtube.YoutubeJavaScriptPlayerManager
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.AudioTrackType
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.Description
import org.schabi.newpipe.extractor.stream.Frameset
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.SubtitlesStream
import org.schabi.newpipe.extractor.stream.VideoStream
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

/**
 * 4-Layer BotCheck defense:
 * - Authenticated client cascade (`MWEB` -> `TVHTML5` -> `ANDROID_VR` -> `WEB`) using the user's
 *   real signed-in YouTube cookies & `SAPISIDHASH` authorization when enabled.
 * - Anonymous client cascade (`ANDROID_VR` -> `TVHTML5` -> `MWEB`) when signed out.
 * - Automatic `n`-sig and `signatureCipher` deobfuscation via NewPipe's bundled
 *   [YoutubeJavaScriptPlayerManager] so streams play at full speed without throttling.
 * - Cooldown timers to skip failing anonymous requests when an IP is flagged and pause
 *   background pre-fetching for 5 minutes after any BotCheck.
 */
object AuthenticatedPlayerFallback {
    private const val TAG = "Yuno"
    private const val PREFER_AUTHENTICATED_MS = 30 * 60 * 1000L
    private const val BOTCHECK_PREFETCH_PAUSE_MS = 5 * 60 * 1000L
    private val JSON_TYPE = "application/json".toMediaType()

    private data class ClientProfile(
        val label: String,
        val clientName: String,
        val clientId: String,
        val clientVersion: String,
        val userAgent: String,
        val supportsCookies: Boolean,
        val needsSignatureTimestamp: Boolean,
        val androidSdkVersion: Int? = null,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val platform: String = "MOBILE",
        val clientScreen: String = "WATCH",
    )

    @Volatile
    private var preferAuthenticatedPlayerUntilMs: Long = 0L

    @Volatile
    private var lastBotCheckAtMs: Long = 0L

    fun markBotCheck() {
        val now = SystemClock.elapsedRealtime()
        lastBotCheckAtMs = now
        if (Account.signedIn && AuthenticatedPlayback.on && Account.hasValidSessionCookies()) {
            preferAuthenticatedPlayerUntilMs = now + PREFER_AUTHENTICATED_MS
        }
    }

    fun recordBotCheckCooldownOnly() {
        lastBotCheckAtMs = SystemClock.elapsedRealtime()
    }

    fun onSessionChanged() {
        preferAuthenticatedPlayerUntilMs = 0L
        lastBotCheckAtMs = 0L
    }

    fun clearPreferAuthenticatedWindow() {
        preferAuthenticatedPlayerUntilMs = 0L
    }

    fun shouldPreferAuthenticatedPrimary(): Boolean {
        if (!AuthenticatedPlayback.on || !Account.signedIn || !Account.hasValidSessionCookies()) return false
        return SystemClock.elapsedRealtime() < preferAuthenticatedPlayerUntilMs
    }

    fun hadRecentBotCheck(): Boolean {
        val last = lastBotCheckAtMs
        return last > 0L && (SystemClock.elapsedRealtime() - last) < BOTCHECK_PREFETCH_PAUSE_MS
    }

    fun isBotCheckError(t: Throwable): Boolean {
        if (t is SignInConfirmNotBotException) return true
        var cur: Throwable? = t
        while (cur != null) {
            val msg = cur.message.orEmpty()
            if ("confirm you're not a bot" in msg.lowercase(Locale.US) ||
                "not a bot" in msg.lowercase(Locale.US) ||
                "LOGIN_REQUIRED" in msg ||
                "Sign in to confirm" in msg ||
                "HTTP 403" in msg ||
                "responseCode=403" in msg
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    /**
     * Resolves a full [StreamInfo] via `/youtubei/v1/player` using our authenticated or anonymous
     * client cascade and bundles DASH/progressive formats, captions, and storyboards cleanly.
     */
    fun extractStreamInfo(videoId: String): StreamInfo {
        val useAuth = AuthenticatedPlayback.on && Account.signedIn && Account.hasValidSessionCookies()
        val webVer = Account.clientVersion()
        val visitor = Account.ensureVisitorSnapshot()
        val sigTs = runCatching { YoutubeJavaScriptPlayerManager.getSignatureTimestamp(videoId) }.getOrNull()

        val clients = if (useAuth) {
            listOf(
                ClientProfile(
                    label = "MWEB(auth)",
                    clientName = "MWEB",
                    clientId = "2",
                    clientVersion = webVer,
                    userAgent = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
                    supportsCookies = true,
                    needsSignatureTimestamp = true,
                    osName = "Android",
                    osVersion = "14",
                    platform = "MOBILE",
                ),
                ClientProfile(
                    label = "TVHTML5(auth)",
                    clientName = "TVHTML5",
                    clientId = "7",
                    clientVersion = "7.20260901.15.00",
                    userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
                    supportsCookies = true,
                    needsSignatureTimestamp = true,
                    platform = "TV",
                ),
                ClientProfile(
                    label = "ANDROID_VR",
                    clientName = "ANDROID_VR",
                    clientId = "28",
                    clientVersion = "1.61.48",
                    userAgent = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 14; Quest 3 Build/UKQ1.231003.002) gzip",
                    supportsCookies = false,
                    needsSignatureTimestamp = false,
                    androidSdkVersion = 34,
                    deviceMake = "Oculus",
                    deviceModel = "Quest 3",
                    osName = "Android",
                    osVersion = "14",
                    platform = "MOBILE",
                ),
                ClientProfile(
                    label = "WEB(auth)",
                    clientName = "WEB",
                    clientId = "1",
                    clientVersion = webVer,
                    userAgent = Net.USER_AGENT,
                    supportsCookies = true,
                    needsSignatureTimestamp = true,
                    platform = "DESKTOP",
                ),
            )
        } else {
            listOf(
                ClientProfile(
                    label = "ANDROID_VR(1.61)",
                    clientName = "ANDROID_VR",
                    clientId = "28",
                    clientVersion = "1.61.48",
                    userAgent = "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 14; Quest 3 Build/UKQ1.231003.002) gzip",
                    supportsCookies = false,
                    needsSignatureTimestamp = false,
                    androidSdkVersion = 34,
                    deviceMake = "Oculus",
                    deviceModel = "Quest 3",
                    osName = "Android",
                    osVersion = "14",
                    platform = "MOBILE",
                ),
                ClientProfile(
                    label = "ANDROID_VR(1.60)",
                    clientName = "ANDROID_VR",
                    clientId = "28",
                    clientVersion = "1.60.19",
                    userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 14; Quest 3 Build/UKQ1.231003.002) gzip",
                    supportsCookies = false,
                    needsSignatureTimestamp = false,
                    androidSdkVersion = 34,
                    deviceMake = "Oculus",
                    deviceModel = "Quest 3",
                    osName = "Android",
                    osVersion = "14",
                    platform = "MOBILE",
                ),
                ClientProfile(
                    label = "TVHTML5",
                    clientName = "TVHTML5",
                    clientId = "7",
                    clientVersion = "7.20260901.15.00",
                    userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
                    supportsCookies = false,
                    needsSignatureTimestamp = true,
                    platform = "TV",
                ),
                ClientProfile(
                    label = "MWEB",
                    clientName = "MWEB",
                    clientId = "2",
                    clientVersion = webVer,
                    userAgent = "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36",
                    supportsCookies = false,
                    needsSignatureTimestamp = true,
                    osName = "Android",
                    osVersion = "14",
                    platform = "MOBILE",
                ),
            )
        }

        var lastError: Throwable? = null
        var sawBotCheck = false
        for (client in clients) {
            try {
                val json = requestPlayer(videoId, client, visitor, sigTs, withAuth = useAuth && client.supportsCookies)
                val info = toStreamInfo(videoId, json)
                val picked = StreamSelection.pick(info)
                if (picked.isPlayable || info.liveSource() != null) {
                    Log.i(TAG, "fallback player resolved $videoId via ${client.label}")
                    return info
                }
                lastError = ContentNotAvailableException("No playable formats from ${client.label}")
            } catch (e: Throwable) {
                if (e is SignInConfirmNotBotException || isBotCheckError(e)) {
                    sawBotCheck = true
                }
                lastError = e
                Log.w(TAG, "fallback client ${client.label} failed for $videoId: ${e.javaClass.simpleName}")
            }
        }
        if (sawBotCheck) {
            recordBotCheckCooldownOnly()
            throw SignInConfirmNotBotException(lastError?.message ?: "Sign in to confirm you're not a bot")
        }
        throw (lastError ?: IOException("All player fallback clients failed"))
    }

    private fun requestPlayer(
        videoId: String,
        profile: ClientProfile,
        visitorData: String?,
        sigTs: Int?,
        withAuth: Boolean,
    ): JSONObject {
        val clientObj = JSONObject()
            .put("clientName", profile.clientName)
            .put("clientVersion", profile.clientVersion)
            .put("clientScreen", profile.clientScreen)
            .put("platform", profile.platform)
            .put("hl", "en")
            .put("gl", "US")
            .apply {
                profile.osName?.let { put("osName", it) }
                profile.osVersion?.let { put("osVersion", it) }
                profile.deviceMake?.let { put("deviceMake", it) }
                profile.deviceModel?.let { put("deviceModel", it) }
                profile.androidSdkVersion?.let { put("androidSdkVersion", it) }
                if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
            }

        val contextObj = JSONObject().put("client", clientObj)
        val body = JSONObject()
            .put("context", contextObj)
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)

        if (profile.needsSignatureTimestamp && sigTs != null) {
            body.put(
                "playbackContext",
                JSONObject().put(
                    "contentPlaybackContext",
                    JSONObject()
                        .put("signatureTimestamp", sigTs)
                        .put("html5Preference", "HTML5_PREF_WANTS"),
                ),
            )
        }

        val authHeader = if (withAuth) Account.authorization() else null
        val cookieHeader = if (withAuth && authHeader != null) Account.cookieHeader() else null

        val req = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody(JSON_TYPE))
            .header("User-Agent", profile.userAgent)
            .header("X-Goog-Api-Format-Version", "2")
            .header("X-YouTube-Client-Name", profile.clientId)
            .header("X-YouTube-Client-Version", profile.clientVersion)
            .header("Origin", Account.ORIGIN)
            .header("Referer", Account.ORIGIN + "/")
            .apply {
                if (!visitorData.isNullOrBlank()) header("X-Goog-Visitor-Id", visitorData)
                if (!cookieHeader.isNullOrBlank() && !authHeader.isNullOrBlank()) {
                    header("Cookie", cookieHeader)
                    header("Authorization", authHeader)
                    header("X-Goog-AuthUser", "0")
                }
            }
            .build()

        Net.client.newCall(req).execute().use { resp ->
            if (!cookieHeader.isNullOrBlank()) Account.absorbSetCookies(resp.headers("Set-Cookie"))
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                if (resp.code == 403 || resp.code == 401) {
                    throw SignInConfirmNotBotException("HTTP ${resp.code} from ${profile.label}")
                }
                throw IOException("HTTP ${resp.code} from ${profile.label}")
            }
            return JSONObject(text)
        }
    }

    private fun toStreamInfo(videoId: String, root: JSONObject): StreamInfo {
        val playability = root.optJSONObject("playabilityStatus")
        val status = playability?.optString("status").orEmpty()
        val reason = playability?.optString("reason")
            ?.ifBlank { null }
            ?: playability?.optJSONObject("errorScreen")
                ?.optJSONObject("playerErrorMessageRenderer")
                ?.optJSONObject("reason")
                ?.optString("simpleText")
                ?.ifBlank { null }
            ?: status

        if (!status.equals("OK", ignoreCase = true)) {
            if (status.equals("LOGIN_REQUIRED", ignoreCase = true) ||
                "bot" in reason.lowercase(Locale.US) ||
                "sign in" in reason.lowercase(Locale.US)
            ) {
                throw SignInConfirmNotBotException(reason.ifBlank { "LOGIN_REQUIRED" })
            }
            throw ContentNotAvailableException(reason.ifBlank { "Unplayable ($status)" })
        }

        val details = root.optJSONObject("videoDetails") ?: JSONObject()
        val streaming = root.optJSONObject("streamingData") ?: JSONObject()
        val isLive = details.optBoolean("isLiveContent", false) &&
            streaming.optString("hlsManifestUrl").isNotBlank() &&
            streaming.optJSONArray("adaptiveFormats") == null

        val title = details.optString("title").ifBlank { videoId }
        val durationSec = details.optString("lengthSeconds").toLongOrNull() ?: 0L
        val viewCount = details.optString("viewCount").toLongOrNull() ?: -1L
        val channelName = details.optString("author").ifBlank { "" }
        val channelId = details.optString("channelId").ifBlank { null }
        val shortDescription = details.optString("shortDescription").orEmpty()

        val info = StreamInfo(
            ServiceList.YouTube.serviceId,
            YouTube.watchUrl(videoId),
            YouTube.watchUrl(videoId),
            if (isLive) StreamType.LIVE_STREAM else StreamType.VIDEO_STREAM,
            videoId,
            title,
            0,
        )
        info.duration = durationSec
        info.viewCount = viewCount
        info.uploaderName = channelName
        channelId?.let { info.uploaderUrl = "https://www.youtube.com/channel/$it" }
        if (shortDescription.isNotBlank()) {
            info.description = Description(shortDescription, Description.PLAIN_TEXT)
        }
        info.thumbnails = parseThumbnails(details.optJSONObject("thumbnail")?.optJSONArray("thumbnails"))
        streaming.optString("hlsManifestUrl").ifBlank { null }?.let { info.hlsUrl = it }
        streaming.optString("dashManifestUrl").ifBlank { null }?.let { info.dashMpdUrl = it }

        val muxed = mutableListOf<VideoStream>()
        val videoOnly = mutableListOf<VideoStream>()
        val audioOnly = mutableListOf<AudioStream>()

        parseFormatsArray(videoId, streaming.optJSONArray("formats"), adaptive = false, muxed, videoOnly, audioOnly)
        parseFormatsArray(videoId, streaming.optJSONArray("adaptiveFormats"), adaptive = true, muxed, videoOnly, audioOnly)

        info.videoStreams = muxed
        info.videoOnlyStreams = videoOnly
        info.audioStreams = audioOnly
        info.subtitles = parseSubtitles(root)
        info.previewFrames = parseStoryboards(root)

        if (muxed.isEmpty() && (videoOnly.isEmpty() || audioOnly.isEmpty()) && info.liveSource() == null) {
            throw ContentNotAvailableException("No usable stream URLs returned")
        }
        return info
    }

    private fun parseFormatsArray(
        videoId: String,
        arr: JSONArray?,
        adaptive: Boolean,
        muxedOut: MutableList<VideoStream>,
        videoOnlyOut: MutableList<VideoStream>,
        audioOut: MutableList<AudioStream>,
    ) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val fmt = arr.optJSONObject(i) ?: continue
            val itag = fmt.optInt("itag", -1)
            if (itag <= 0) continue
            val url = resolveFormatUrl(videoId, fmt) ?: continue
            val mimeRaw = fmt.optString("mimeType")
            val mimeBase = mimeRaw.substringBefore(';').trim().lowercase(Locale.US)
            val codecs = Regex("""codecs="([^"]+)"""").find(mimeRaw)?.groupValues?.getOrNull(1)
            val isAudio = mimeBase.startsWith("audio/")
            val isVideoOnly = adaptive && !isAudio
            val format = mediaFormatForMime(mimeBase) ?: continue
            val qualityLabel = fmt.optString("qualityLabel").ifBlank { fmt.optString("quality").ifBlank { "unknown" } }
            val fps = fmt.optInt("fps", ItagItem.FPS_NOT_APPLICABLE_OR_UNKNOWN)
            val itagType = when {
                isAudio -> ItagItem.ItagType.AUDIO
                isVideoOnly -> ItagItem.ItagType.VIDEO_ONLY
                else -> ItagItem.ItagType.VIDEO
            }

            val itagItem = runCatching { ItagItem(ItagItem.getItag(itag)) }
                .getOrElse { ItagItem(itag, itagType, format, qualityLabel, fps) }

            fmt.optInt("bitrate", -1).takeIf { it > 0 }?.let { itagItem.bitrate = it }
            fmt.optInt("averageBitrate", -1).takeIf { it > 0 }?.let { itagItem.avgBitrate = it }
            fmt.optInt("width", -1).takeIf { it > 0 }?.let { itagItem.width = it }
            fmt.optInt("height", -1).takeIf { it > 0 }?.let { itagItem.height = it }
            if (fps > 0) itagItem.fps = fps
            codecs?.let { itagItem.codec = it }
            fmt.optString("contentLength").toLongOrNull()?.let { itagItem.contentLength = it }
            fmt.optString("approxDurationMs").toLongOrNull()?.let { itagItem.approxDurationMs = it }
            fmt.optJSONObject("initRange")?.let { range ->
                range.optString("start").toIntOrNull()?.let { itagItem.initStart = it }
                range.optString("end").toIntOrNull()?.let { itagItem.initEnd = it }
            }
            fmt.optJSONObject("indexRange")?.let { range ->
                range.optString("start").toIntOrNull()?.let { itagItem.indexStart = it }
                range.optString("end").toIntOrNull()?.let { itagItem.indexEnd = it }
            }

            if (isAudio) {
                fmt.optString("audioSampleRate").toIntOrNull()?.let { itagItem.sampleRate = it }
                fmt.optInt("audioChannels", -1).takeIf { it > 0 }?.let { itagItem.audioChannels = it }
                val trackObj = fmt.optJSONObject("audioTrack")
                val trackId = trackObj?.optString("id")?.ifBlank { null }
                val trackName = trackObj?.optString("displayName")?.ifBlank { null }
                val isDefault = trackObj?.optBoolean("audioIsDefault", false) == true
                val trackType = when {
                    trackObj == null -> AudioTrackType.ORIGINAL
                    isDefault -> AudioTrackType.ORIGINAL
                    trackName?.contains("original", ignoreCase = true) == true -> AudioTrackType.ORIGINAL
                    else -> AudioTrackType.DUBBED
                }
                val locale = trackId?.substringBefore('.')?.takeIf { it.isNotBlank() }?.let { Locale.forLanguageTag(it) }
                trackId?.let { itagItem.audioTrackId = it }
                trackName?.let { itagItem.audioTrackName = it }
                itagItem.audioTrackType = trackType
                locale?.let { itagItem.audioLocale = it }

                val avgBitrate = fmt.optInt("averageBitrate", fmt.optInt("bitrate", 0))
                runCatching {
                    AudioStream.Builder()
                        .setId(itag.toString())
                        .setContent(url, true)
                        .setMediaFormat(format)
                        .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
                        .setAverageBitrate(avgBitrate)
                        .apply {
                            trackId?.let(::setAudioTrackId)
                            trackName?.let(::setAudioTrackName)
                            setAudioTrackType(trackType)
                            locale?.let(::setAudioLocale)
                        }
                        .setItagItem(itagItem)
                        .build()
                }.getOrNull()?.let(audioOut::add)
            } else {
                val res = fmt.optString("qualityLabel").ifBlank {
                    fmt.optInt("height", 0).takeIf { it > 0 }?.let { "${it}p" } ?: VideoStream.RESOLUTION_UNKNOWN
                }
                runCatching {
                    VideoStream.Builder()
                        .setId(itag.toString())
                        .setContent(url, true)
                        .setMediaFormat(format)
                        .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
                        .setIsVideoOnly(isVideoOnly)
                        .setResolution(res)
                        .setItagItem(itagItem)
                        .build()
                }.getOrNull()?.let { stream ->
                    if (isVideoOnly) videoOnlyOut.add(stream) else muxedOut.add(stream)
                }
            }
        }
    }

    private fun resolveFormatUrl(videoId: String, fmt: JSONObject): String? {
        var resolved = fmt.optString("url").ifBlank { null }
        if (resolved == null) {
            val cipher = fmt.optString("signatureCipher").ifBlank { fmt.optString("cipher") }.ifBlank { return null }
            val params = parseQueryParams(cipher)
            val baseUrl = params["url"] ?: return null
            val sig = params["s"]
            val sp = params["sp"] ?: "sig"
            resolved = if (!sig.isNullOrBlank()) {
                val deobf = runCatching { YoutubeJavaScriptPlayerManager.deobfuscateSignature(videoId, sig) }.getOrNull() ?: return null
                val sep = if ('?' in baseUrl) '&' else '?'
                baseUrl + sep + URLEncoder.encode(sp, "UTF-8") + "=" + URLEncoder.encode(deobf, "UTF-8")
            } else {
                baseUrl
            }
        }
        val parsed = resolved.toHttpUrlOrNull()
        if (parsed != null && !parsed.queryParameter("n").isNullOrBlank()) {
            resolved = runCatching {
                YoutubeJavaScriptPlayerManager.getUrlWithThrottlingParameterDeobfuscated(videoId, resolved)
            }.getOrDefault(resolved)
        }
        return resolved
    }

    private fun parseQueryParams(raw: String): Map<String, String> {
        val map = LinkedHashMap<String, String>()
        for (part in raw.split('&')) {
            val eq = part.indexOf('=')
            if (eq <= 0) continue
            val k = runCatching { URLDecoder.decode(part.substring(0, eq), "UTF-8") }.getOrNull() ?: continue
            val v = runCatching { URLDecoder.decode(part.substring(eq + 1), "UTF-8") }.getOrNull() ?: continue
            map[k] = v
        }
        return map
    }

    private fun mediaFormatForMime(mimeBase: String): MediaFormat? = when {
        mimeBase == "video/mp4" -> MediaFormat.MPEG_4
        mimeBase == "video/webm" -> MediaFormat.WEBM
        mimeBase == "audio/mp4" -> MediaFormat.M4A
        mimeBase == "audio/webm" -> MediaFormat.WEBMA
        else -> MediaFormat.getFromMimeType(mimeBase)
    }

    private fun parseThumbnails(arr: JSONArray?): List<Image> {
        if (arr == null) return emptyList()
        val list = ArrayList<Image>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val url = obj.optString("url").ifBlank { continue }
            val w = obj.optInt("width", Image.WIDTH_UNKNOWN)
            val h = obj.optInt("height", Image.HEIGHT_UNKNOWN)
            list += Image(url, h, w, Image.ResolutionLevel.fromHeight(h))
        }
        return list
    }

    private fun parseSubtitles(root: JSONObject): List<SubtitlesStream> {
        val tracks = root.optJSONObject("captions")
            ?.optJSONObject("playerCaptionsTracklistRenderer")
            ?.optJSONArray("captionTracks")
            ?: return emptyList()
        val list = ArrayList<SubtitlesStream>(tracks.length())
        for (i in 0 until tracks.length()) {
            val t = tracks.optJSONObject(i) ?: continue
            val rawUrl = t.optString("baseUrl").ifBlank { continue }
            val lang = t.optString("languageCode").ifBlank { continue }
            val ttmlUrl = if ("fmt=" in rawUrl) rawUrl.replace(Regex("([?&])fmt=[^&]*"), "$1fmt=ttml")
            else rawUrl + (if ('?' in rawUrl) "&" else "?") + "fmt=ttml"
            val auto = t.optString("kind") == "asr"
            runCatching {
                SubtitlesStream.Builder()
                    .setId("$lang${if (auto) "-asr" else ""}")
                    .setContent(ttmlUrl, true)
                    .setMediaFormat(MediaFormat.TTML)
                    .setDeliveryMethod(DeliveryMethod.PROGRESSIVE_HTTP)
                    .setLanguageCode(lang)
                    .setAutoGenerated(auto)
                    .build()
            }.getOrNull()?.let(list::add)
        }
        return list
    }

    private fun parseStoryboards(root: JSONObject): List<Frameset> {
        val spec = root.optJSONObject("storyboards")
            ?.optJSONObject("playerStoryboardSpecRenderer")
            ?.optString("spec")
            ?.takeIf { it.isNotBlank() }
            ?: return emptyList()
        val parts = spec.split('|')
        if (parts.size < 2) return emptyList()
        val baseTemplate = parts[0]
        val list = mutableListOf<Frameset>()
        for (level in 1 until parts.size) {
            val fields = parts[level].split('#')
            if (fields.size < 8) continue
            val w = fields[0].toIntOrNull() ?: continue
            val h = fields[1].toIntOrNull() ?: continue
            val totalCount = fields[2].toIntOrNull() ?: continue
            val cols = fields[3].toIntOrNull() ?: continue
            val rows = fields[4].toIntOrNull() ?: continue
            val msPerFrame = fields[5].toIntOrNull() ?: 0
            val name = fields[6]
            val sigh = fields[7]
            if (w <= 0 || h <= 0 || cols <= 0 || rows <= 0 || totalCount <= 0) continue
            val perSheet = cols * rows
            val sheetCount = (totalCount + perSheet - 1) / perSheet
            val urls = (0 until sheetCount).map { m ->
                baseTemplate
                    .replace("\$L", (level - 1).toString())
                    .replace("\$N", name)
                    .replace("\$M", m.toString()) +
                    (if ('?' in baseTemplate) "&sigh=" else "?sigh=") + sigh
            }
            list += Frameset(urls, w, h, totalCount, msPerFrame, cols, rows)
        }
        return list
    }
}
