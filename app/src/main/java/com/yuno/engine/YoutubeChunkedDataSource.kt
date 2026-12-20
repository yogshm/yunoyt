package com.yuno.engine

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.util.Locale
import java.util.concurrent.atomic.AtomicLong

/**
 * Lightweight anti-throttle wrapper for direct non-SABR `googlevideo.com` URLs.
 *
 * Splits open-ended or large reads into ~9.5 MB (`9_961_472` bytes) ranged chunks using
 * `&range=<start>-<end>&rn=<requestNumber>` (stripping any existing `range`/`rn` parameters and
 * keeping `clen` intact), eliminating YouTube's post-8-second ~350 KB/s throttling on 4K streams.
 */
@OptIn(UnstableApi::class)
class YoutubeChunkedDataSource(
    private val upstream: DataSource,
    private val chunkSizeBytes: Long = CHUNK_SIZE_BYTES,
) : DataSource {

    class Factory(
        private val upstreamFactory: DataSource.Factory,
        private val chunkSizeBytes: Long = CHUNK_SIZE_BYTES,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            YoutubeChunkedDataSource(upstreamFactory.createDataSource(), chunkSizeBytes)
    }

    private var passthrough = false
    private var originalSpec: DataSpec? = null
    private var baseQueryUri: Uri? = null
    private var nextStart = 0L
    private var totalEndExclusive: Long = C.LENGTH_UNSET.toLong()
    private var currentChunkTargetLen = 0L
    private var currentChunkBytesRead = 0L
    private var chunkOpen = false
    private val requestCounter = AtomicLong(0L)

    override fun addTransferListener(transferListener: TransferListener) {
        upstream.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        originalSpec = dataSpec
        val uri = dataSpec.uri
        val host = uri.host?.lowercase(Locale.ROOT)
        val isGoogleVideo = host != null && (host == "googlevideo.com" || host.endsWith(".googlevideo.com"))
        if (!isGoogleVideo) {
            passthrough = true
            return upstream.open(dataSpec)
        }

        passthrough = false
        baseQueryUri = stripRangeAndRn(uri)
        val clen = uri.getQueryParameter("clen")?.toLongOrNull()?.takeIf { it > 0L }
        nextStart = dataSpec.position.coerceAtLeast(0L)
        totalEndExclusive = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() && dataSpec.length >= 0L -> {
                val end = nextStart + dataSpec.length
                if (clen != null) minOf(end, clen) else end
            }
            clen != null -> clen
            else -> C.LENGTH_UNSET.toLong()
        }

        if (totalEndExclusive != C.LENGTH_UNSET.toLong() && nextStart >= totalEndExclusive) {
            return 0L
        }

        openNextChunk()
        return if (totalEndExclusive != C.LENGTH_UNSET.toLong()) {
            (totalEndExclusive - nextStart).coerceAtLeast(0L)
        } else {
            C.LENGTH_UNSET.toLong()
        }
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (passthrough) return upstream.read(buffer, offset, length)

        while (true) {
            if (!chunkOpen) {
                if (totalEndExclusive != C.LENGTH_UNSET.toLong() && nextStart >= totalEndExclusive) {
                    return C.RESULT_END_OF_INPUT
                }
                openNextChunk()
            }
            val read = upstream.read(buffer, offset, length)
            if (read != C.RESULT_END_OF_INPUT) {
                currentChunkBytesRead += read
                nextStart += read
                return read
            }
            closeCurrentChunk()
            // EOF if nothing was returned or the server ended before filling the requested chunk.
            if (currentChunkBytesRead <= 0L || currentChunkBytesRead < currentChunkTargetLen) {
                return C.RESULT_END_OF_INPUT
            }
            if (totalEndExclusive != C.LENGTH_UNSET.toLong() && nextStart >= totalEndExclusive) {
                return C.RESULT_END_OF_INPUT
            }
        }
    }

    override fun getUri(): Uri? = if (passthrough) upstream.uri else originalSpec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    @Throws(IOException::class)
    override fun close() {
        if (passthrough) {
            upstream.close()
        } else {
            closeCurrentChunk()
        }
        originalSpec = null
        baseQueryUri = null
        passthrough = false
    }

    @Throws(IOException::class)
    private fun openNextChunk() {
        val base = baseQueryUri ?: throw IOException("Chunked URI missing")
        val spec = originalSpec ?: throw IOException("Chunked DataSpec missing")
        val remaining = if (totalEndExclusive != C.LENGTH_UNSET.toLong()) {
            (totalEndExclusive - nextStart).coerceAtLeast(0L)
        } else {
            chunkSizeBytes
        }
        val targetLen = minOf(chunkSizeBytes, remaining)
        if (targetLen <= 0L) {
            chunkOpen = false
            currentChunkTargetLen = 0L
            currentChunkBytesRead = 0L
            return
        }
        val endInclusive = nextStart + targetLen - 1L
        val rn = requestCounter.incrementAndGet()
        val chunkUri = appendRangeAndRn(base, nextStart, endInclusive, rn)

        // Remove any Range header so OkHttp sends a clean query-ranged GET without triggering throttling.
        val headers = if (spec.httpRequestHeaders.keys.any { it.equals("Range", ignoreCase = true) }) {
            spec.httpRequestHeaders.filterKeys { !it.equals("Range", ignoreCase = true) }
        } else {
            spec.httpRequestHeaders
        }
        val chunkSpec = spec.buildUpon()
            .setUri(chunkUri)
            .setPosition(0L)
            .setLength(C.LENGTH_UNSET.toLong())
            .setHttpRequestHeaders(headers)
            .build()

        currentChunkTargetLen = targetLen
        currentChunkBytesRead = 0L
        upstream.open(chunkSpec)
        chunkOpen = true
    }

    private fun closeCurrentChunk() {
        if (chunkOpen) {
            chunkOpen = false
            runCatching { upstream.close() }
        }
    }

    private fun stripRangeAndRn(uri: Uri): Uri {
        val encoded = uri.encodedQuery ?: return uri
        if (encoded.isEmpty()) return uri
        val kept = StringBuilder()
        for (part in encoded.split('&')) {
            if (part.isEmpty()) continue
            val key = Uri.decode(part.substringBefore('='))
            if (key.equals("range", ignoreCase = true) || key.equals("rn", ignoreCase = true)) continue
            if (kept.isNotEmpty()) kept.append('&')
            kept.append(part)
        }
        return uri.buildUpon().encodedQuery(kept.toString()).build()
    }

    private fun appendRangeAndRn(base: Uri, start: Long, endInclusive: Long, rn: Long): Uri {
        val encoded = base.encodedQuery.orEmpty()
        val sb = StringBuilder(encoded)
        if (sb.isNotEmpty()) sb.append('&')
        sb.append("range=").append(start).append('-').append(endInclusive)
            .append("&rn=").append(rn)
        return base.buildUpon().encodedQuery(sb.toString()).build()
    }

    companion object {
        /** ~9.5 MB ranged chunk size used by NewPipe/SmartTube to avoid post-8s throttling. */
        const val CHUNK_SIZE_BYTES: Long = 9_961_472L
    }
}
