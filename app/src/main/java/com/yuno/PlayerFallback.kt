package com.yuno

import android.util.Log
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Targeted player fallback when NewPipeExtractor v0.27.1 hits a bot check / LOGIN_REQUIRED error.
 * Lets NewPipeExtractor's native 2026 extraction run untouched first; only intervenes on refusal.
 */
object PlayerFallback {
    private data class ClientSpec(
        val name: String,
        val id: String,
        val version: String,
        val userAgent: String,
        val screen: String,
        val platform: String,
        val deviceMake: String? = null,
        val deviceModel: String? = null,
        val osName: String? = null,
        val osVersion: String? = null,
        val signedPlayer: Boolean = false,
    )

    private val VISIONOS = ClientSpec(
        name = "VISIONOS",
        id = "101",
        version = "1.04",
        userAgent = "com.google.ios.youtube/1.04 (RealityDevice17,1; U; CPU visionOS 26_6_0 like Mac OS X)",
        screen = "WATCH",
        platform = "MOBILE",
        deviceMake = "Apple",
        deviceModel = "RealityDevice17,1",
        osName = "visionOS",
        osVersion = "26.6.0.23O770",
    )

    private val TVHTML5 = ClientSpec(
        name = "TVHTML5",
        id = "7",
        version = "7.20260901.10.00",
        userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version",
        screen = "WATCH",
        platform = "TV",
    )

    private val MWEB = ClientSpec(
        name = "MWEB",
        id = "2",
        version = "2.20260901.00.00",
        userAgent = "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Mobile Safari/537.36",
        screen = "WATCH",
        platform = "MOBILE",
    )

    private val WEB = ClientSpec(
        name = "WEB",
        id = "1",
        version = Account.clientVersion(),
        userAgent = Net.USER_AGENT,
        screen = "WATCH",
        platform = "DESKTOP",
        signedPlayer = true,
    )

    private val FALLBACK_CHAIN by lazy { listOf(VISIONOS, TVHTML5, MWEB, WEB) }

    private fun isReel(url: String) = "/youtubei/v1/reel/reel_item_watch" in url

    private fun isPlayer(url: String) = "youtubei.googleapis.com/youtubei/v1/player" in url ||
        "www.youtube.com/youtubei/v1/player" in url

    fun handles(url: String) = isReel(url) || isPlayer(url)

    fun substitute(url: String, requestBody: ByteArray?, responseBody: String?): String? =
        if (isReel(url)) substituteReel(requestBody, responseBody)
        else noteOrSubstitutePlayer(url, requestBody, responseBody)

    private fun noteOrSubstitutePlayer(url: String, requestBody: ByteArray?, responseBody: String?): String? {
        val status = runCatching { JSONObject(responseBody.orEmpty()) }.getOrNull()?.optJSONObject("playabilityStatus")
        if (!isBotOrLoginRefusal(status)) return responseBody
        val videoId = url.toHttpUrlOrNull()?.queryParameter("id")
            ?: runCatching { requestBody?.let { JSONObject(String(it)).optString("videoId").ifBlank { null } } }.getOrNull()
        if (videoId != null) {
            Log.w("Yuno", "Player client refused for $videoId; trying VISIONOS/TVHTML5 fallback")
            val originalClient = runCatching {
                requestBody?.let { JSONObject(String(it)).optJSONObject("context")?.optJSONObject("client") }
            }.getOrNull()
            val playerStub = JSONObject().put("videoId", videoId)
            val recovered = tryFallbackClients(playerStub, originalClient, keepUrls = true)
            if (recovered != null) return recovered.toString()
            // Only mark as refused when fallback clients ALSO fail.
            BotCheck.noteRefused(videoId)
        }
        return responseBody
    }

    private fun substituteReel(requestBody: ByteArray?, responseBody: String?): String? {
        val reelStatus = runCatching { JSONObject(responseBody.orEmpty()) }.getOrNull()
            ?.optJSONObject("playerResponse")?.optJSONObject("playabilityStatus")
        if (requestBody == null || responseBody == null || !isBotOrLoginRefusal(reelStatus)) return responseBody
        val request = runCatching { JSONObject(String(requestBody)) }.getOrNull() ?: return responseBody
        val player = request.optJSONObject("playerRequest") ?: return responseBody
        val originalClient = request.optJSONObject("context")?.optJSONObject("client")
        val answer = tryFallbackClients(player, originalClient, keepUrls = false) ?: return responseBody
        answer.optJSONObject("streamingData")?.let { data ->
            listOf("formats", "adaptiveFormats").forEach { key -> data.optJSONArray(key)?.let(::dropUrls) }
        }
        return JSONObject().put("playerResponse", answer).toString()
    }

    private fun tryFallbackClients(
        player: JSONObject,
        original: JSONObject?,
        keepUrls: Boolean,
    ): JSONObject? {
        val videoId = player.optString("videoId").ifEmpty { return null }
        for (spec in FALLBACK_CHAIN) {
            if (spec.signedPlayer && (!Account.signedIn || !Account.hasValidSessionCookies())) continue
            val activeSpec = if (spec.name == "WEB") spec.copy(version = Account.clientVersion()) else spec
            val answer = runCatching { ask(activeSpec, videoId, original) }
                .onFailure { Log.w("Yuno", "Fallback ${activeSpec.name} failed cleanly: ${it.javaClass.simpleName}") }
                .getOrNull() ?: continue
            val status = answer.optJSONObject("playabilityStatus")?.optString("status")
            if (status == "OK") {
                if (keepUrls && answer.optJSONObject("streamingData") == null) continue
                Log.i("Yuno", "Fallback client ${activeSpec.name} succeeded for $videoId")
                return answer
            }
        }
        return null
    }

    private fun isBotOrLoginRefusal(status: JSONObject?): Boolean {
        if (status == null) return false
        val code = status.optString("status")
        if (!code.equals("LOGIN_REQUIRED", ignoreCase = true) &&
            !code.equals("UNPLAYABLE", ignoreCase = true)
        ) {
            return false
        }
        val reason = status.optString("reason")
        return "a bot" in reason || "Sign in" in reason || code.equals("LOGIN_REQUIRED", ignoreCase = true)
    }

    private fun dropUrls(formats: JSONArray) {
        for (i in 0 until formats.length()) {
            formats.optJSONObject(i)?.run { remove("url"); remove("signatureCipher"); remove("cipher") }
        }
    }

    private fun ask(
        spec: ClientSpec,
        videoId: String,
        original: JSONObject?,
    ): JSONObject {
        val visitorData = if (spec.signedPlayer) {
            Account.visitorData()?.ifEmpty { null }
                ?: original?.optString("visitorData")?.ifEmpty { null }
        } else {
            original?.optString("visitorData")?.ifEmpty { null }
        }
        val client = JSONObject()
            .put("clientName", spec.name)
            .put("clientVersion", spec.version)
            .put("clientScreen", spec.screen)
            .put("platform", spec.platform)
            .put("hl", original?.optString("hl")?.ifEmpty { null } ?: "en")
            .put("gl", original?.optString("gl")?.ifEmpty { null } ?: "US")
            .apply {
                spec.deviceMake?.let { put("deviceMake", it) }
                spec.deviceModel?.let { put("deviceModel", it) }
                spec.osName?.let { put("osName", it) }
                spec.osVersion?.let { put("osVersion", it) }
                if (!visitorData.isNullOrBlank()) put("visitorData", visitorData)
            }
        val body = JSONObject()
            .put("context", JSONObject().put("client", client))
            .put("videoId", videoId)
            .put("contentCheckOk", true)
            .put("racyCheckOk", true)

        val auth = if (spec.signedPlayer && Account.signedIn && Account.hasValidSessionCookies()) {
            Account.authorization()
        } else {
            null
        }
        val request = okhttp3.Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .header("User-Agent", spec.userAgent)
            .header("X-Goog-Api-Format-Version", "2")
            .header("X-YouTube-Client-Name", spec.id)
            .header("X-YouTube-Client-Version", spec.version)
            .apply {
                if (!visitorData.isNullOrBlank()) header("X-Goog-Visitor-Id", visitorData)
                if (auth != null) {
                    val cookie = Account.cookieHeader()
                    if (cookie.isNotEmpty()) header("Cookie", cookie)
                    header("Authorization", auth)
                    header("Origin", Account.ORIGIN)
                    header("X-Origin", Account.ORIGIN)
                }
            }
            .build()
        Net.client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "HTTP ${response.code}" }
            return JSONObject(response.body!!.string())
        }
    }
}
