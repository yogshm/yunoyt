package com.yuno.engine

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.ConnectionPool
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

enum class DnsResolverMode(val label: String, val dohIp: String?, val dohHost: String?) {
    SYSTEM("System Default", null, null),
    CLOUDFLARE("Cloudflare (1.1.1.1)", "1.1.1.1", "cloudflare-dns.com"),
    QUAD9("Quad9 (9.9.9.9)", "9.9.9.9", "dns.quad9.net"),
}

/**
 * Lightweight RFC 8484 DNS-over-HTTPS [Dns] implementation (Cloudflare 1.1.1.1 / Quad9 9.9.9.9)
 * with in-memory TTL caching and a strict 1.5s fail-safe fallback to [Dns.SYSTEM].
 * Zero extra dependencies (uses bundled OkHttp only) and never touches Net.kt.
 */
object FastDns : Dns {
    private const val TAG = "YunoDns"
    private const val PREF_KEY = "dns_resolver"
    private val DNS_MESSAGE_MEDIA = "application/dns-message".toMediaType()
    private val LITERAL_IPV4 = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    private data class CacheEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long,
    )

    private var prefs: SharedPreferences? = null
    private val cache = ConcurrentHashMap<String, CacheEntry>()
    private val inFlight = ConcurrentHashMap<String, Any>()
    private val warmupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var modeState by mutableStateOf(DnsResolverMode.SYSTEM)
    val mode: DnsResolverMode
        get() = modeState

    @Volatile
    private var lastCdnBypassedDoh = false

    fun activeDnsStatusLabel(): String = when {
        mode == DnsResolverMode.SYSTEM -> "System"
        lastCdnBypassedDoh -> "DoH bypassed (${mode.label.substringBefore(' ')})"
        else -> "DoH bypassed"
    }

    // Bootstrap DoH client uses SYSTEM DNS strictly for dohHost/dohIp (or raw IP HTTPS directly).
    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectionPool(ConnectionPool(2, 5, TimeUnit.MINUTES))
            .connectTimeout(1200, TimeUnit.MILLISECONDS)
            .readTimeout(1500, TimeUnit.MILLISECONDS)
            .writeTimeout(1200, TimeUnit.MILLISECONDS)
            .callTimeout(1500, TimeUnit.MILLISECONDS)
            .build()
    }

    fun init(context: Context) {
        val sp = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
        prefs = sp
        val raw = sp.getString(PREF_KEY, DnsResolverMode.SYSTEM.name)
        modeState = DnsResolverMode.entries.firstOrNull { it.name == raw } ?: DnsResolverMode.SYSTEM
    }

    fun setMode(next: DnsResolverMode) {
        modeState = next
        cache.clear()
        prefs?.edit()?.putString(PREF_KEY, next.name)?.apply()
    }

    /** Clears only the in-memory DNS TTL cache without altering the selected resolver mode. */
    fun clearCache() {
        cache.clear()
    }

    /** Lazily warms DNS & TLS connection pools on [Dispatchers.IO] to avoid cold-start handshake latency. */
    fun warmUpOnStartup() {
        warmupScope.launch {
            val probeHosts = listOf("www.youtube.com", "music.youtube.com", "i.ytimg.com")
            for (host in probeHosts) {
                runCatching {
                    val req = Request.Builder()
                        .url("https://$host/generate_204")
                        .head()
                        .build()
                    val warmClient = dohClient.newBuilder()
                        .dns(this@FastDns)
                        .callTimeout(3, TimeUnit.SECONDS)
                        .build()
                    warmClient.newCall(req).execute().close()
                }
            }
        }
    }

    /** Warms playback TCP/TLS sockets for an active playback [OkHttpClient]. */
    fun warmPlaybackPool(playbackClient: OkHttpClient) {
        warmupScope.launch {
            val targets = listOf(
                "https://www.youtube.com/generate_204",
                "https://music.youtube.com/generate_204",
                "https://redirector.googlevideo.com/generate_204",
            )
            for (url in targets) {
                runCatching {
                    val req = Request.Builder().url(url).head().build()
                    playbackClient.newCall(req).execute().close()
                }
            }
        }
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val currentMode = mode
        val lowerHost = hostname.lowercase(java.util.Locale.ROOT)
        // Always route Google media/image CDNs via System DNS so EDNS Client Subnet stays intact
        // and ISP Google Global Cache (GGC) peering nodes are used instead of distant servers.
        if (lowerHost == "googlevideo.com" ||
            lowerHost.endsWith(".googlevideo.com") ||
            lowerHost == "ggpht.com" ||
            lowerHost.endsWith(".ggpht.com")
        ) {
            if (currentMode != DnsResolverMode.SYSTEM) {
                lastCdnBypassedDoh = true
            }
            return Dns.SYSTEM.lookup(hostname)
        }
        if (currentMode == DnsResolverMode.SYSTEM ||
            lowerHost.isBlank() ||
            LITERAL_IPV4.matches(lowerHost) ||
            lowerHost.contains(':') ||
            !lowerHost.contains('.') ||
            lowerHost.endsWith(".local") ||
            lowerHost == currentMode.dohIp ||
            lowerHost == currentMode.dohHost
        ) {
            return Dns.SYSTEM.lookup(hostname)
        }

        val key = "${currentMode.name}:$hostname"
        val now = System.currentTimeMillis()
        cache[key]?.takeIf { it.expiresAtMs > now }?.let { return it.addresses }

        val guard = inFlight.getOrPut(key) { Any() }
        synchronized(guard) {
            cache[key]?.takeIf { it.expiresAtMs > System.currentTimeMillis() }?.let { return it.addresses }
            val endpointIp = currentMode.dohIp ?: return Dns.SYSTEM.lookup(hostname)
            val resolved = runCatching { queryDoh(endpointIp, hostname) }.getOrNull()
            if (resolved != null && resolved.first.isNotEmpty()) {
                val addrs = resolved.first
                val ttlSec = resolved.second
                val clampedTtlMs = ttlSec.coerceIn(30L, 600L) * 1000L
                cache[key] = CacheEntry(addrs, System.currentTimeMillis() + clampedTtlMs)
                return addrs
            }
        }
        return Dns.SYSTEM.lookup(hostname)
    }

    private fun queryDoh(dohIp: String, hostname: String): Pair<List<InetAddress>, Long>? {
        val aQuery = buildDnsQueryPacket(hostname, type = 1)
        val req = Request.Builder()
            .url("https://$dohIp/dns-query")
            .header("Accept", "application/dns-message")
            .header("Content-Type", "application/dns-message")
            .post(aQuery.toRequestBody(DNS_MESSAGE_MEDIA))
            .build()
        val parsed = dohClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val bytes = resp.body?.bytes() ?: return null
            parseDnsResponsePacket(bytes)
        }
        if (parsed == null || parsed.first.isEmpty()) {
            Log.d(TAG, "DoH empty for $hostname via $dohIp, falling back to SYSTEM")
            return null
        }
        return parsed
    }

    private fun buildDnsQueryPacket(hostname: String, type: Int): ByteArray {
        val baos = ByteArrayOutputStream(64)
        val dos = DataOutputStream(baos)
        dos.writeShort(0x1337) // Transaction ID
        dos.writeShort(0x0100) // Standard query, Recursion Desired
        dos.writeShort(1)      // QDCOUNT = 1
        dos.writeShort(0)      // ANCOUNT = 0
        dos.writeShort(0)      // NSCOUNT = 0
        dos.writeShort(0)      // ARCOUNT = 0
        for (label in hostname.trimEnd('.').split('.')) {
            val bytes = label.toByteArray(Charsets.UTF_8)
            if (bytes.isEmpty() || bytes.size > 63) continue
            dos.writeByte(bytes.size)
            dos.write(bytes)
        }
        dos.writeByte(0)       // Root label
        dos.writeShort(type)   // QTYPE (1 = A)
        dos.writeShort(1)      // QCLASS (1 = IN)
        dos.flush()
        return baos.toByteArray()
    }

    private fun parseDnsResponsePacket(packet: ByteArray): Pair<List<InetAddress>, Long>? {
        if (packet.size < 12) return null
        val qdCount = ((packet[4].toInt() and 0xFF) shl 8) or (packet[5].toInt() and 0xFF)
        val anCount = ((packet[6].toInt() and 0xFF) shl 8) or (packet[7].toInt() and 0xFF)
        if (anCount <= 0) return null

        var pos = 12
        repeat(qdCount) {
            pos = skipDnsName(packet, pos)
            if (pos < 0 || pos + 4 > packet.size) return null
            pos += 4 // QTYPE + QCLASS
        }

        val addresses = mutableListOf<InetAddress>()
        var minTtl = 300L
        repeat(anCount) {
            pos = skipDnsName(packet, pos)
            if (pos < 0 || pos + 10 > packet.size) return@repeat
            val type = ((packet[pos].toInt() and 0xFF) shl 8) or (packet[pos + 1].toInt() and 0xFF)
            val ttl = ((packet[pos + 4].toLong() and 0xFF) shl 24) or
                ((packet[pos + 5].toLong() and 0xFF) shl 16) or
                ((packet[pos + 6].toLong() and 0xFF) shl 8) or
                (packet[pos + 7].toLong() and 0xFF)
            val rdLength = ((packet[pos + 8].toInt() and 0xFF) shl 8) or (packet[pos + 9].toInt() and 0xFF)
            pos += 10
            if (pos + rdLength > packet.size) return@repeat
            if (type == 1 && rdLength == 4) {
                val ipBytes = packet.copyOfRange(pos, pos + 4)
                runCatching { InetAddress.getByAddress(ipBytes) }.getOrNull()?.let { addr ->
                    addresses += addr
                    if (ttl > 0L) minTtl = minOf(minTtl, ttl)
                }
            } else if (type == 28 && rdLength == 16) {
                val ipBytes = packet.copyOfRange(pos, pos + 16)
                runCatching { InetAddress.getByAddress(ipBytes) }.getOrNull()?.let { addr ->
                    addresses += addr
                    if (ttl > 0L) minTtl = minOf(minTtl, ttl)
                }
            }
            pos += rdLength
        }
        return if (addresses.isEmpty()) null else addresses to minTtl
    }

    private fun skipDnsName(packet: ByteArray, start: Int): Int {
        var pos = start
        while (pos < packet.size) {
            val len = packet[pos].toInt() and 0xFF
            if (len == 0) return pos + 1
            if ((len and 0xC0) == 0xC0) {
                return if (pos + 2 <= packet.size) pos + 2 else -1
            }
            pos += 1 + len
        }
        return -1
    }
}
