package com.yuno

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import org.schabi.newpipe.extractor.services.youtube.PoTokenProvider
import org.schabi.newpipe.extractor.services.youtube.PoTokenResult
import java.util.concurrent.ConcurrentHashMap

/**
 * On-device YouTube Proof-of-Origin (PO) Token provider backed by a single lazily initialized
 * offscreen WebView. Runs BotGuard attestation once per session, reuses the integrity token until
 * shortly before expiry, and caches both the session-bound GVS token and per-video tokens.
 *
 * Security: never logs cookies, PO tokens, visitorData, dataSyncId, or signed URLs.
 */
object PoTokenManager : PoTokenProvider {
    private const val TAG = "YunoPoToken"
    private const val SEED_VIDEO_ID = "jNQXAC9IVRw"
    private const val DEFAULT_TTL_MS = 4 * 60 * 60 * 1000L
    private const val REFRESH_MARGIN_MS = 5 * 60 * 1000L
    private const val ATTESTATION_TIMEOUT_MS = 12_000L

    private data class SessionState(
        val identityKey: String,
        val visitorData: String,
        val integrityToken: String?,
        val gvsPoToken: String,
        val expiresAtElapsedMs: Long,
    ) {
        fun needsRefresh(nowElapsedMs: Long, currentIdentity: String): Boolean =
            identityKey != currentIdentity || nowElapsedMs >= expiresAtElapsedMs - REFRESH_MARGIN_MS
    }

    private data class CachedContentToken(
        val identityKey: String,
        val token: String,
        val expiresAtElapsedMs: Long,
    )

    @Volatile private var appContext: Context? = null
    @Volatile private var session: SessionState? = null
    @Volatile private var webView: WebView? = null
    @Volatile private var activeWaiter: CompletableDeferred<SessionCapture?>? = null
    private val attMutex = Mutex()
    private val contentCache = ConcurrentHashMap<String, CachedContentToken>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private data class SessionCapture(
        val visitorData: String?,
        val integrityToken: String?,
        val ttlSec: Long?,
        val poToken: String?,
    )

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    /** Clears session and content caches (e.g. on HTTP 403, LOGIN_REQUIRED, or account switch). */
    fun invalidate(videoId: String? = null) {
        if (videoId != null) {
            contentCache.remove(videoId)
        } else {
            contentCache.clear()
        }
    }

    fun refreshSession(videoId: String? = null) {
        if (videoId != null) contentCache.remove(videoId) else contentCache.clear()
        session = null
    }

    override fun getWebClientPoToken(videoId: String): PoTokenResult? {
        if (appContext == null) return null
        return runCatching {
            runBlocking {
                resolveTokens(videoId)
            }
        }.onFailure {
            Log.w(TAG, "PO token resolution failed cleanly: ${it.javaClass.simpleName}")
        }.getOrNull()
    }

    private fun currentIdentity(): String {
        val syncId = if (Account.signedIn) Account.dataSyncId() else null
        return syncId?.takeIf { it.isNotBlank() }
            ?: Account.visitorData()?.takeIf { it.isNotBlank() }
            ?: "guest"
    }

    private suspend fun resolveTokens(videoId: String): PoTokenResult? {
        if (Account.visitorData().isNullOrBlank()) {
            withContext(Dispatchers.IO) { Account.ensureVisitor() }
        }
        val now = SystemClock.elapsedRealtime()
        val identity = currentIdentity()
        var current = session
        if (current == null || current.needsRefresh(now, identity)) {
            current = attMutex.withLock {
                val again = session
                val idNow = currentIdentity()
                val elapsed = SystemClock.elapsedRealtime()
                if (again != null && !again.needsRefresh(elapsed, idNow)) {
                    again
                } else {
                    runSessionAttestation(idNow)
                }
            }
        }
        val active = current ?: return null
        val contentToken = getOrMintContentToken(videoId, active)
        return PoTokenResult(active.visitorData, contentToken, active.gvsPoToken)
    }

    private suspend fun getOrMintContentToken(videoId: String, active: SessionState): String {
        val now = SystemClock.elapsedRealtime()
        contentCache[videoId]?.let { cached ->
            if (cached.identityKey == active.identityKey && now < cached.expiresAtElapsedMs - REFRESH_MARGIN_MS) {
                return cached.token
            }
        }
        // Try minting via the already-loaded BotGuard context without re-running full attestation.
        val minted = if (active.integrityToken != null) mintViaWebView(videoId, active) else null
        val resolved = minted ?: active.gvsPoToken
        contentCache[videoId] = CachedContentToken(active.identityKey, resolved, active.expiresAtElapsedMs)
        return resolved
    }

    private suspend fun mintViaWebView(videoId: String, active: SessionState): String? {
        val wv = webView ?: return null
        return withTimeoutOrNull(1_500L) {
            withContext(Dispatchers.Main) {
                val safeId = videoId.replace(Regex("[^A-Za-z0-9_-]"), "")
                if (safeId.length != 11) return@withContext null
                val resultDeferred = CompletableDeferred<String?>()
                val js = """
                    (function() {
                        try {
                            if (typeof window.__yunoMint === 'function') {
                                var p = window.__yunoMint('$safeId');
                                if (p && typeof p.then === 'function') {
                                    p.then(function(tok){ YunoPoBridge.onMinted(tok || ''); })
                                     .catch(function(){ YunoPoBridge.onMinted(''); });
                                    return;
                                }
                                YunoPoBridge.onMinted(typeof p === 'string' ? p : '');
                                return;
                            }
                        } catch (e) {}
                        YunoPoBridge.onMinted('');
                    })();
                """.trimIndent()
                pendingMint = resultDeferred
                wv.evaluateJavascript(js, null)
                resultDeferred.await()?.takeIf { it.isNotBlank() }
            }
        }
    }

    @Volatile private var pendingMint: CompletableDeferred<String?>? = null

    private suspend fun runSessionAttestation(identityKey: String): SessionState? {
        val ctx = appContext ?: return null
        val waiter = CompletableDeferred<SessionCapture?>()
        activeWaiter = waiter
        latestCapture = CaptureAccumulator()

        withContext(Dispatchers.Main) {
            val wv = ensureWebView(ctx)
            syncCookies()
            wv.loadUrl("https://www.youtube.com/embed/$SEED_VIDEO_ID?hl=en&autoplay=0&mute=1&controls=0&enablejsapi=1")
        }

        val capture = withTimeoutOrNull(ATTESTATION_TIMEOUT_MS) { waiter.await() }
            ?: latestCapture.snapshot()
        activeWaiter = null

        val poToken = capture?.poToken?.takeIf { it.isNotBlank() } ?: return null
        val visitor = capture.visitorData?.takeIf { it.isNotBlank() }
            ?: Account.visitorData()?.takeIf { it.isNotBlank() }
            ?: ""
        val ttlMs = (capture.ttlSec?.takeIf { it in 60L..86_400L }?.times(1000L)) ?: DEFAULT_TTL_MS
        val created = SessionState(
            identityKey = identityKey,
            visitorData = visitor,
            integrityToken = capture.integrityToken,
            gvsPoToken = poToken,
            expiresAtElapsedMs = SystemClock.elapsedRealtime() + ttlMs,
        )
        session = created
        return created
    }

    private fun syncCookies() {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        if (!Account.signedIn) return
        val header = Account.cookieHeader()
        if (header.isBlank()) return
        header.split(';').forEach { part ->
            val trimmed = part.trim()
            if (trimmed.contains('=')) {
                cm.setCookie("https://www.youtube.com", "$trimmed; Domain=.youtube.com; Path=/; Secure")
            }
        }
        cm.flush()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun ensureWebView(ctx: Context): WebView {
        webView?.let { return it }
        return WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = true
            settings.loadsImagesAutomatically = false
            settings.userAgentString = Net.USER_AGENT
            addJavascriptInterface(JsBridge(), "YunoPoBridge")
            webViewClient = object : WebViewClient() {
                override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                    view.evaluateJavascript(HOOK_SCRIPT, null)
                }

                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = false
            }
            webView = this
        }
    }

    private class CaptureAccumulator {
        @Volatile var visitorData: String? = null
        @Volatile var integrityToken: String? = null
        @Volatile var ttlSec: Long? = null
        @Volatile var poToken: String? = null

        fun snapshot(): SessionCapture? =
            if (poToken != null || integrityToken != null) SessionCapture(visitorData, integrityToken, ttlSec, poToken)
            else null
    }

    @Volatile private var latestCapture = CaptureAccumulator()

    private class JsBridge {
        @JavascriptInterface
        fun onSignal(json: String) {
            runCatching {
                val obj = JSONObject(json)
                val acc = latestCapture
                obj.optString("visitorData").takeIf { it.isNotBlank() }?.let { acc.visitorData = it }
                obj.optString("integrityToken").takeIf { it.isNotBlank() }?.let { acc.integrityToken = it }
                if (obj.has("ttlSec")) {
                    obj.optLong("ttlSec", -1L).takeIf { it > 0 }?.let { acc.ttlSec = it }
                }
                obj.optString("poToken").takeIf { it.isNotBlank() }?.let { acc.poToken = it }
                if (!acc.poToken.isNullOrBlank()) {
                    activeWaiter?.complete(acc.snapshot())
                }
            }
        }

        @JavascriptInterface
        fun onWaaResponse(rawText: String) {
            runCatching {
                val cleaned = rawText.trim().removePrefix(")]}'")
                val arr = JSONArray(cleaned)
                val token = arr.optString(0).takeIf { it.isNotBlank() } ?: return
                val ttl = arr.optLong(1, -1L).takeIf { it > 0 }
                val acc = latestCapture
                acc.integrityToken = token
                if (ttl != null) acc.ttlSec = ttl
                if (!acc.poToken.isNullOrBlank()) {
                    activeWaiter?.complete(acc.snapshot())
                }
            }
        }

        @JavascriptInterface
        fun onMinted(token: String) {
            pendingMint?.complete(token.takeIf { it.isNotBlank() })
            pendingMint = null
        }
    }

    private val HOOK_SCRIPT = """
        (function() {
            if (window.__yunoBgHooked) return;
            window.__yunoBgHooked = true;
            function emit(payload) {
                try { YunoPoBridge.onSignal(JSON.stringify(payload)); } catch (e) {}
            }
            function readCfg() {
                try {
                    if (window.ytcfg && typeof window.ytcfg.get === 'function') {
                        var v = window.ytcfg.get('VISITOR_DATA');
                        if (v) emit({ visitorData: v });
                    }
                } catch (e) {}
            }
            setInterval(readCfg, 250);
            try {
                var origFetch = window.fetch;
                if (origFetch) {
                    window.fetch = function(input, init) {
                        var url = (typeof input === 'string') ? input : (input && input.url) || '';
                        try {
                            if (url.indexOf('/youtubei/v1/player') !== -1 && init && typeof init.body === 'string') {
                                var parsed = JSON.parse(init.body);
                                var pot = parsed && parsed.serviceIntegrityDimensions && parsed.serviceIntegrityDimensions.poToken;
                                var vd = parsed && parsed.context && parsed.context.client && parsed.context.client.visitorData;
                                if (pot || vd) emit({ poToken: pot || '', visitorData: vd || '' });
                            }
                            if (url.indexOf('pot=') !== -1) {
                                var m = /[?&]pot=([^&]+)/.exec(url);
                                if (m && m[1]) emit({ poToken: decodeURIComponent(m[1]) });
                            }
                        } catch (e) {}
                        var p = origFetch.apply(this, arguments);
                        if (url.indexOf('Waa/Create') !== -1 || url.indexOf('jnn-pa.googleapis.com') !== -1) {
                            p.then(function(resp) {
                                try {
                                    resp.clone().text().then(function(t) { YunoPoBridge.onWaaResponse(t); });
                                } catch (e) {}
                            }).catch(function(){});
                        }
                        return p;
                    };
                }
            } catch (e) {}
            try {
                var origOpen = XMLHttpRequest.prototype.open;
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = function(method, url) {
                    this.__yunoUrl = url || '';
                    return origOpen.apply(this, arguments);
                };
                XMLHttpRequest.prototype.send = function(body) {
                    var u = this.__yunoUrl || '';
                    try {
                        if (u.indexOf('/youtubei/v1/player') !== -1 && typeof body === 'string') {
                            var parsed = JSON.parse(body);
                            var pot = parsed && parsed.serviceIntegrityDimensions && parsed.serviceIntegrityDimensions.poToken;
                            var vd = parsed && parsed.context && parsed.context.client && parsed.context.client.visitorData;
                            if (pot || vd) emit({ poToken: pot || '', visitorData: vd || '' });
                        }
                        if (u.indexOf('Waa/Create') !== -1 || u.indexOf('jnn-pa.googleapis.com') !== -1) {
                            this.addEventListener('load', function() {
                                try { YunoPoBridge.onWaaResponse(this.responseText || ''); } catch (e) {}
                            });
                        }
                    } catch (e) {}
                    return origSend.apply(this, arguments);
                };
            } catch (e) {}
        })();
    """.trimIndent()
}
