package com.yuno

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import java.util.concurrent.TimeUnit

/** One HTTP client for the whole app: extractor requests and media playback share it. */
object Net {
    // NewPipe uses a desktop Firefox UA; YouTube serves the web client pages it parses.
    const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:140.0) Gecko/20100101 Firefox/140.0"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .protocols(listOf(okhttp3.Protocol.HTTP_2, okhttp3.Protocol.HTTP_1_1))
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            // Keep HTTP/2 and media connections warm across videos for fast-start playback.
            .connectionPool(okhttp3.ConnectionPool(16, 5, TimeUnit.MINUTES))
            .build()
    }

    /** Dedicated short-timeout client for lightweight startup / config checks (never blocks feeds). */
    val quickClient: OkHttpClient by lazy {
        client.newBuilder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .callTimeout(3, TimeUnit.SECONDS)
            .build()
    }

    /** The video-server host YouTube last handed out; usually the same one next time. */
    @Volatile private var mediaHost: String? = null

    fun noteMediaHost(url: String?) {
        url?.toHttpUrlOrNull()?.host?.let { mediaHost = it }
    }

    /**
     * Opens (DNS + TLS) a connection to the likely video server while the stream data is
     * still being extracted, so the player's first requests skip ~0.7 s of setup. A cheap
     * request to /generate_204; if YouTube picks another host this time, nothing is lost.
     */
    fun prewarmMediaConnection() {
        val host = mediaHost ?: return
        val request = okhttp3.Request.Builder().url("https://$host/generate_204").head().header("User-Agent", USER_AGENT).build()
        client.newCall(request).enqueue(object : okhttp3.Callback {
            override fun onFailure(call: okhttp3.Call, e: java.io.IOException) {}
            override fun onResponse(call: okhttp3.Call, response: okhttp3.Response) = response.close()
        })
    }
}

/** Bridges NewPipeExtractor's HTTP abstraction onto OkHttp without corrupting v0.27.1 headers. */
class NewPipeDownloader private constructor(private val client: OkHttpClient) : Downloader() {

    override fun execute(request: Request): Response {
        val body = request.dataToSend()?.toRequestBody()
        val parsedUrl = request.url().toHttpUrlOrNull()
        val host = parsedUrl?.host.orEmpty()
        val builder = okhttp3.Request.Builder()
            .method(request.httpMethod(), body)
            .url(request.url())

        val hasUa = request.headers().keys.any { it.equals("User-Agent", ignoreCase = true) }
        if (!hasUa) {
            builder.header("User-Agent", Net.USER_AGENT)
        }
        request.headers().forEach { (name, values) ->
            builder.removeHeader(name)
            values.forEach { builder.addHeader(name, it) }
        }

        // Only attach full YouTube session cookies + SAPISIDHASH for web YouTube requests when signed in.
        // Non-browser extractor clients (VISIONOS=101, IOS=5, ANDROID=3, TVHTML5=7) stay clean anonymous.
        val clientId = request.headers().entries
            .firstOrNull { it.key.equals("X-YouTube-Client-Name", ignoreCase = true) }
            ?.value?.firstOrNull()
        val isWebClient = clientId == null || clientId == "1" || clientId == "2"
        val isYouTubeHost = host.endsWith("youtube.com") || host.endsWith("youtubei.googleapis.com")
        val hasCookie = request.headers().keys.any { it.equals("Cookie", ignoreCase = true) }
        if (isYouTubeHost && isWebClient && !hasCookie && Account.signedIn && Account.hasValidSessionCookies()) {
            val cookie = Account.cookieHeader()
            val auth = Account.authorization()
            if (cookie.isNotEmpty() && auth != null) {
                builder.header("Cookie", cookie)
                if ("youtubei" in request.url()) {
                    builder.header("Authorization", auth)
                    builder.header("Origin", Account.ORIGIN)
                    builder.header("X-Origin", Account.ORIGIN)
                }
            }
        }

        client.newCall(builder.build()).execute().use { response ->
            // YouTube answers rate-limited clients with 429 + a captcha page.
            if (response.code == 429) throw ReCaptchaException("reCaptcha challenge requested", request.url())
            val text = response.body?.string()
            val finalBody = if (response.isSuccessful && PlayerFallback.handles(request.url())) {
                PlayerFallback.substitute(request.url(), request.dataToSend(), text)
            } else {
                text
            }
            return Response(
                response.code,
                response.message,
                response.headers.toMultimap(),
                finalBody,
                response.request.url.toString(),
            )
        }
    }

    companion object {
        val instance: NewPipeDownloader by lazy { NewPipeDownloader(Net.client) }
    }
}
