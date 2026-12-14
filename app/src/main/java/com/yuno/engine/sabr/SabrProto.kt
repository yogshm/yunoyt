package com.yuno.engine.sabr

import com.google.protobuf.ByteString
import com.google.protobuf.CodedInputStream
import com.google.protobuf.CodedOutputStream
import com.google.protobuf.WireFormat
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.Locale

private inline fun encodeMessage(block: (CodedOutputStream) -> Unit): ByteArray {
    val out = ByteArrayOutputStream()
    val coded = CodedOutputStream.newInstance(out)
    block(coded)
    coded.flush()
    return out.toByteArray()
}

private fun CodedOutputStream.writeSubMessage(fieldNumber: Int, payload: ByteArray) {
    writeTag(fieldNumber, WireFormat.WIRETYPE_LENGTH_DELIMITED)
    writeUInt32NoTag(payload.size)
    writeRawBytes(payload)
}

private fun CodedInputStream.readEmbeddedBytes(): ByteString {
    val size = readRawVarint32()
    return readBytes(size)
}

private fun CodedInputStream.readBytes(size: Int): ByteString =
    if (size <= 0) ByteString.EMPTY else ByteString.copyFrom(readRawBytes(size))

private fun CodedInputStream.readPackedOrSingleInt32(tag: Int, target: MutableList<Int>) {
    if (WireFormat.getTagWireType(tag) == WireFormat.WIRETYPE_LENGTH_DELIMITED) {
        val len = readRawVarint32()
        val limit = pushLimit(len)
        while (bytesUntilLimit > 0) target.add(readInt32())
        popLimit(limit)
    } else {
        target.add(readInt32())
    }
}

internal data class FormatId(
    val itag: Int = 0,
    val lastModified: Long = 0L,
    val xtags: String? = null,
) {
    fun encode(): ByteArray = encodeMessage { out ->
        if (itag != 0) out.writeInt32(1, itag)
        if (lastModified != 0L) out.writeUInt64(2, lastModified)
        if (!xtags.isNullOrEmpty()) out.writeString(3, xtags)
    }

    companion object {
        fun parseFrom(input: CodedInputStream): FormatId {
            var itag = 0
            var lastModified = 0L
            var xtags: String? = null
            while (true) {
                val tag = input.readTag()
                if (tag == 0) break
                when (WireFormat.getTagFieldNumber(tag)) {
                    1 -> itag = input.readInt32()
                    2 -> lastModified = input.readUInt64()
                    3 -> xtags = input.readString().takeIf { it.isNotEmpty() }
                    else -> input.skipField(tag)
                }
            }
            return FormatId(itag, lastModified, xtags)
        }
    }
}

internal data class TimeRange(
    val startTicks: Long = 0L,
    val durationTicks: Long = 0L,
    val timescale: Int = 0,
) {
    fun encode(): ByteArray = encodeMessage { out ->
        if (startTicks != 0L) out.writeInt64(1, startTicks)
        if (durationTicks != 0L) out.writeInt64(2, durationTicks)
        if (timescale != 0) out.writeInt32(3, timescale)
    }

    companion object {
        fun parseFrom(input: CodedInputStream): TimeRange {
            var startTicks = 0L
            var durationTicks = 0L
            var timescale = 0
            while (true) {
                val tag = input.readTag()
                if (tag == 0) break
                when (WireFormat.getTagFieldNumber(tag)) {
                    1 -> startTicks = input.readInt64()
                    2 -> durationTicks = input.readInt64()
                    3 -> timescale = input.readInt32()
                    else -> input.skipField(tag)
                }
            }
            return TimeRange(startTicks, durationTicks, timescale)
        }
    }
}

internal data class BufferedRange(
    val formatId: FormatId? = null,
    val startTimeMs: Long = 0L,
    val durationMs: Long = 0L,
    val startSegmentIndex: Int = 0,
    val endSegmentIndex: Int = 0,
    val timeRange: TimeRange? = null,
) {
    fun encode(): ByteArray = encodeMessage { out ->
        formatId?.let { out.writeSubMessage(1, it.encode()) }
        if (startTimeMs != 0L) out.writeInt64(2, startTimeMs)
        if (durationMs != 0L) out.writeInt64(3, durationMs)
        if (startSegmentIndex != 0) out.writeInt32(4, startSegmentIndex)
        if (endSegmentIndex != 0) out.writeInt32(5, endSegmentIndex)
        timeRange?.let { out.writeSubMessage(6, it.encode()) }
    }
}

internal data class ClientAbrState(
    val stickyResolution: Int? = null,
    val clientViewportIsFlexible: Boolean? = null,
    val bandwidthEstimate: Long? = null,
    val playerTimeMs: Long? = null,
    val playbackRate: Float? = null,
    val enabledTrackTypesBitfield: Int? = null,
    val drcEnabled: Boolean? = null,
    val audioTrackId: String? = null,
) {
    fun encode(): ByteArray = encodeMessage { out ->
        stickyResolution?.let { out.writeInt32(21, it) }
        clientViewportIsFlexible?.let { out.writeBool(22, it) }
        bandwidthEstimate?.let { out.writeInt64(23, it) }
        playerTimeMs?.let { out.writeInt64(28, it) }
        playbackRate?.let { out.writeFloat(35, it) }
        enabledTrackTypesBitfield?.let { out.writeInt32(40, it) }
        drcEnabled?.let { out.writeBool(46, it) }
        audioTrackId?.let { out.writeString(69, it) }
    }
}

internal object SabrClientName {
    private val CODES = mapOf(
        "WEB" to 1,
        "MWEB" to 2,
        "ANDROID" to 3,
        "IOS" to 5,
        "TVHTML5" to 7,
        "TVLITE" to 8,
        "TVANDROID" to 10,
        "XBOX" to 11,
        "CLIENTX" to 12,
        "XBOXONEGUIDE" to 13,
        "ANDROID_TV" to 23,
        "IOS_MUSIC" to 26,
        "MWEB_TIER_2" to 27,
        "ANDROID_VR" to 28,
        "ANDROID_UNPLUGGED" to 29,
        "IOS_UNPLUGGED" to 33,
        "ANDROID_LITE" to 38,
        "IOS_EMBEDDED_PLAYER" to 39,
        "WEB_EMBEDDED_PLAYER" to 56,
        "TVHTML5_AUDIO" to 57,
        "WEB_REMIX" to 67,
        "TVHTML5_SIMPLY" to 75,
        "WEB_KIDS" to 76,
        "TVHTML5_SIMPLY_EMBEDDED_PLAYER" to 85,
        "VISIONOS" to 101,
    )

    @JvmStatic
    fun parseCode(name: String): Int =
        CODES[name.uppercase(Locale.ROOT)]
            ?: throw IllegalArgumentException("Unsupported SABR client")
}

internal data class SabrClientInfo(
    val clientNameCode: Int,
    val clientVersion: String,
    val osName: String? = null,
    val osVersion: String? = null,
) {
    fun encode(): ByteArray = encodeMessage { out ->
        out.writeEnum(16, clientNameCode)
        out.writeString(17, clientVersion)
        osName?.takeIf { it.isNotEmpty() }?.let { out.writeString(18, it) }
        osVersion?.takeIf { it.isNotEmpty() }?.let { out.writeString(19, it) }
    }
}

internal data class StreamerContextProto(
    val clientInfo: SabrClientInfo,
    val playbackCookie: ByteString = ByteString.EMPTY,
    val sabrContexts: List<Pair<Int, ByteString>> = emptyList(),
    val unsentSabrContexts: List<Int> = emptyList(),
) {
    fun encode(): ByteArray = encodeMessage { out ->
        out.writeSubMessage(1, clientInfo.encode())
        if (!playbackCookie.isEmpty) out.writeBytes(3, playbackCookie)
        for ((type, value) in sabrContexts) {
            val sub = encodeMessage { s ->
                s.writeInt32(1, type)
                s.writeBytes(2, value)
            }
            out.writeSubMessage(5, sub)
        }
        for (type in unsentSabrContexts) {
            out.writeInt32(6, type)
        }
    }
}

internal data class VideoPlaybackAbrRequestProto(
    val clientAbrState: ClientAbrState,
    val selectedFormatIds: List<FormatId> = emptyList(),
    val bufferedRanges: List<BufferedRange> = emptyList(),
    val videoPlaybackUstreamerConfig: ByteString,
    val preferredAudioFormatIds: List<FormatId> = emptyList(),
    val preferredVideoFormatIds: List<FormatId> = emptyList(),
    val streamerContext: StreamerContextProto,
) {
    fun encode(): ByteArray = encodeMessage { out ->
        out.writeSubMessage(1, clientAbrState.encode())
        for (fmt in selectedFormatIds) out.writeSubMessage(2, fmt.encode())
        for (br in bufferedRanges) out.writeSubMessage(3, br.encode())
        if (!videoPlaybackUstreamerConfig.isEmpty) out.writeBytes(5, videoPlaybackUstreamerConfig)
        for (fmt in preferredAudioFormatIds) out.writeSubMessage(16, fmt.encode())
        for (fmt in preferredVideoFormatIds) out.writeSubMessage(17, fmt.encode())
        out.writeSubMessage(19, streamerContext.encode())
    }
}

internal data class FormatInitializationMetadata(
    val videoId: String? = null,
    val formatId: FormatId = FormatId(),
    val endTimeMs: Long? = null,
    val mimeType: String? = null,
) {
    companion object {
        @JvmStatic
        fun parseFrom(input: InputStream): FormatInitializationMetadata {
            val stream = CodedInputStream.newInstance(input)
            var videoId: String? = null
            var formatId = FormatId()
            var endTimeMs: Long? = null
            var mimeType: String? = null
            while (true) {
                val tag = stream.readTag()
                if (tag == 0) break
                when (WireFormat.getTagFieldNumber(tag)) {
                    1 -> videoId = stream.readString()
                    2 -> {
                        val len = stream.readRawVarint32()
                        val limit = stream.pushLimit(len)
                        formatId = FormatId.parseFrom(stream)
                        stream.popLimit(limit)
                    }
                    3 -> endTimeMs = stream.readInt64()
                    5 -> mimeType = stream.readString()
                    else -> stream.skipField(tag)
                }
            }
            return FormatInitializationMetadata(videoId, formatId, endTimeMs, mimeType)
        }
    }
}

internal data class MediaHeaderProto(
    val headerId: Int? = null,
    val videoId: String? = null,
    val hasCompressionAlgorithm: Boolean = false,
    val isInitSeg: Boolean = false,
    val sequenceNumber: Int? = null,
    val startMs: Long = 0L,
    val durationMs: Long = 0L,
    val formatId: FormatId = FormatId(),
    val contentLength: Long? = null,
    val timeRange: TimeRange? = null,
) {
    companion object {
        @JvmStatic
        fun parseFrom(input: InputStream): MediaHeaderProto {
            val stream = CodedInputStream.newInstance(input)
            var headerId: Int? = null
            var videoId: String? = null
            var hasCompression = false
            var isInitSeg = false
            var seq: Int? = null
            var startMs = 0L
            var durationMs = 0L
            var formatId = FormatId()
            var contentLength: Long? = null
            var timeRange: TimeRange? = null
            while (true) {
                val tag = stream.readTag()
                if (tag == 0) break
                when (WireFormat.getTagFieldNumber(tag)) {
                    1 -> headerId = stream.readUInt32()
                    2 -> videoId = stream.readString()
                    7 -> {
                        stream.readEnum()
                        hasCompression = true
                    }
                    8 -> isInitSeg = stream.readBool()
                    9 -> seq = stream.readInt32()
                    11 -> startMs = stream.readInt64()
                    12 -> durationMs = stream.readInt64()
                    13 -> {
                        val len = stream.readRawVarint32()
                        val limit = stream.pushLimit(len)
                        formatId = FormatId.parseFrom(stream)
                        stream.popLimit(limit)
                    }
                    14 -> contentLength = stream.readInt64()
                    15 -> {
                        val len = stream.readRawVarint32()
                        val limit = stream.pushLimit(len)
                        timeRange = TimeRange.parseFrom(stream)
                        stream.popLimit(limit)
                    }
                    else -> stream.skipField(tag)
                }
            }
            return MediaHeaderProto(
                headerId = headerId,
                videoId = videoId,
                hasCompressionAlgorithm = hasCompression,
                isInitSeg = isInitSeg,
                sequenceNumber = seq,
                startMs = startMs,
                durationMs = durationMs,
                formatId = formatId,
                contentLength = contentLength,
                timeRange = timeRange,
            )
        }
    }
}

internal data class NextRequestPolicyProto(
    val backoffTimeMs: Int = 0,
    val playbackCookie: ByteString? = null,
    val videoId: String? = null,
) {
    companion object {
        @JvmStatic
        fun parseFrom(input: InputStream): NextRequestPolicyProto {
            val stream = CodedInputStream.newInstance(input)
            var backoff = 0
            var cookie: ByteString? = null
            var videoId: String? = null
            while (true) {
                val tag = stream.readTag()
                if (tag == 0) break
                when (WireFormat.getTagFieldNumber(tag)) {
                    4 -> backoff = stream.readInt32()
                    7 -> cookie = stream.readBytes()
                    8 -> videoId = stream.readString()
                    else -> stream.skipField(tag)
                }
            }
            return NextRequestPolicyProto(backoff, cookie, videoId)
        }
    }
}

internal data class SabrContextUpdateProto(
    val type: Int? = null,
    val scope: Int = 0,
    val value: ByteString? = null,
    val sendByDefault: Boolean = false,
    val writePolicy: Int? = null,
) {
    companion object {
        const val SCOPE_REQUEST = 2
        const val WRITE_POLICY_KEEP_EXISTING = 2

        @JvmStatic
        fun parseFrom(input: InputStream): SabrContextUpdateProto {
            val stream = CodedInputStream.newInstance(input)
            var type: Int? = null
            var scope = 0
            var value: ByteString? = null
            var sendByDefault = false
            var writePolicy: Int? = null
            while (true) {
                val tag = stream.readTag()
                if (tag == 0) break
                when (WireFormat.getTagFieldNumber(tag)) {
                    1 -> type = stream.readInt32()
                    2 -> scope = stream.readEnum()
                    3 -> value = stream.readBytes()
                    4 -> sendByDefault = stream.readBool()
                    5 -> writePolicy = stream.readEnum()
                    else -> stream.skipField(tag)
                }
            }
            return SabrContextUpdateProto(type, scope, value, sendByDefault, writePolicy)
        }
    }
}

internal data class SabrContextSendingPolicyProto(
    val startPolicy: List<Int> = emptyList(),
    val stopPolicy: List<Int> = emptyList(),
    val discardPolicy: List<Int> = emptyList(),
) {
    companion object {
        @JvmStatic
        fun parseFrom(input: InputStream): SabrContextSendingPolicyProto {
            val stream = CodedInputStream.newInstance(input)
            val start = ArrayList<Int>()
            val stop = ArrayList<Int>()
            val discard = ArrayList<Int>()
            while (true) {
                val tag = stream.readTag()
                if (tag == 0) break
                when (WireFormat.getTagFieldNumber(tag)) {
                    1 -> stream.readPackedOrSingleInt32(tag, start)
                    2 -> stream.readPackedOrSingleInt32(tag, stop)
                    3 -> stream.readPackedOrSingleInt32(tag, discard)
                    else -> stream.skipField(tag)
                }
            }
            return SabrContextSendingPolicyProto(start, stop, discard)
        }
    }
}

internal data class StreamProtectionStatusProto(
    val statusValue: Int = 0,
) {
    companion object {
        const val ATTESTATION_REQUIRED_VALUE = 3

        @JvmStatic
        fun parseFrom(input: InputStream): StreamProtectionStatusProto {
            val stream = CodedInputStream.newInstance(input)
            var status = 0
            while (true) {
                val tag = stream.readTag()
                if (tag == 0) break
                when (WireFormat.getTagFieldNumber(tag)) {
                    1 -> status = stream.readEnum()
                    else -> stream.skipField(tag)
                }
            }
            return StreamProtectionStatusProto(status)
        }
    }
}
