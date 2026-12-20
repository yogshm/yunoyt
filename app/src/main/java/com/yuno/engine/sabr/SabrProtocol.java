package com.yuno.engine.sabr;

import androidx.annotation.Nullable;
import androidx.media3.common.C;
import androidx.media3.common.util.UnstableApi;

import com.google.protobuf.ByteString;
import com.yuno.engine.sabr.ump.UMPDecoder;
import com.yuno.engine.sabr.ump.UMPPart;
import com.yuno.engine.sabr.ump.UMPPartId;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Stateful VOD SABR framing adapted from NewTube sabr-media3 (MIT/Apache-2.0). */
@UnstableApi
final class SabrProtocol {
    static final int MAX_RESPONSE_BYTES = 32 * 1024 * 1024;
    static final int MAX_CONTROL_BYTES = 64 * 1024;

    private SabrProtocol() { }

    static final class State {
        boolean declared;
        boolean initialized;
        boolean bound;
        long endUs;
        long knownDurationUs;
        int backoffMs;
        ByteString cookie = ByteString.EMPTY;
        final List<BufferedRange> buffered = new ArrayList<>();
        final Map<Integer, SabrContextUpdateProto> contexts = new HashMap<>();
        final Set<Integer> sendContexts = new HashSet<>();

        State(long positionUs, long durationUs) {
            this.endUs = positionUs;
            this.knownDurationUs = durationUs;
        }

        State copy() {
            State result = new State(endUs, knownDurationUs);
            result.declared = declared;
            result.initialized = initialized;
            result.bound = bound;
            result.backoffMs = backoffMs;
            result.cookie = cookie;
            result.buffered.addAll(buffered);
            result.contexts.putAll(contexts);
            result.sendContexts.addAll(sendContexts);
            return result;
        }
    }

    private static final int TRACK_TYPES_AUDIO_ONLY = 1;
    private static final int TRACK_TYPES_AUDIO_AND_VIDEO = 0;

    static byte[] request(
            SabrStreamInfo info,
            SabrStreamInfo.Track track,
            @Nullable SabrStreamInfo.Track companionAudio,
            State state,
            long playbackPositionUs,
            long bandwidth,
            float speed
    ) {
        boolean isVideo = track.type == C.TRACK_TYPE_VIDEO;
        Integer stickyRes = (track.type == C.TRACK_TYPE_VIDEO && track.format.height > 0)
                ? track.format.height : null;
        Boolean flexibleViewport = (stickyRes != null) ? Boolean.FALSE : null;
        ClientAbrState abr = new ClientAbrState(
                stickyRes,
                flexibleViewport,
                Math.max(0L, bandwidth),
                Math.max(0L, playbackPositionUs) / 1000L,
                Float.isFinite(speed) && speed > 0 ? speed : 1f,
                isVideo ? TRACK_TYPES_AUDIO_AND_VIDEO : TRACK_TYPES_AUDIO_ONLY,
                track.drc,
                (track.audioTrackId != null && !track.audioTrackId.isEmpty()) ? track.audioTrackId : null
        );
        List<kotlin.Pair<Integer, ByteString>> ctxList = new ArrayList<>();
        List<Integer> unsentList = new ArrayList<>();
        for (int type : state.sendContexts) {
            SabrContextUpdateProto value = state.contexts.get(type);
            if (value != null && value.getValue() != null) {
                ctxList.add(new kotlin.Pair<>(type, value.getValue()));
            } else {
                unsentList.add(type);
            }
        }
        StreamerContextProto context = new StreamerContextProto(
                info.client,
                state.cookie,
                ctxList,
                unsentList
        );
        List<FormatId> selected = new ArrayList<>();
        List<BufferedRange> buffered = new ArrayList<>();
        List<FormatId> preferredAudio = new ArrayList<>();
        List<FormatId> preferredVideo = new ArrayList<>();
        if (!isVideo) {
            preferredAudio.add(track.identity);
        } else {
            preferredVideo.add(track.identity);
            if (companionAudio != null) {
                suppressCompanionAudio(preferredAudio, buffered, selected, info, companionAudio, state);
            }
        }
        if (state.declared) selected.add(track.identity);
        long playheadMs = playbackPositionUs / 1000L;
        for (BufferedRange range : state.buffered) {
            if (range.getStartTimeMs() + range.getDurationMs() > playheadMs) {
                buffered.add(range);
            }
        }
        return new VideoPlaybackAbrRequestProto(
                abr,
                selected,
                buffered,
                info.config,
                preferredAudio,
                preferredVideo,
                context
        ).encode();
    }

    private static void suppressCompanionAudio(
            List<FormatId> preferredAudio,
            List<BufferedRange> buffered,
            List<FormatId> selected,
            SabrStreamInfo info,
            SabrStreamInfo.Track companionAudio,
            State state
    ) {
        long durationMs = info.durationUs / 1000L;
        int coveringSegments = (int) Math.min(Integer.MAX_VALUE, durationMs / 1000L + 1L);
        preferredAudio.add(companionAudio.identity);
        buffered.add(new BufferedRange(
                companionAudio.identity,
                0L,
                durationMs,
                1,
                coveringSegments,
                new TimeRange(0L, durationMs, 1000)
        ));
        if (state.declared) selected.add(companionAudio.identity);
    }

    static final class ResponseInput extends InputStream {
        final State result;
        long wireBytes;
        long mediaBytes;
        int completedSegments;
        int completedInitializations;
        boolean cleanEof;
        private final InputStream raw;
        private final SabrStreamInfo info;
        private final SabrStreamInfo.Track track;
        private final UMPDecoder decoder = new UMPDecoder(MAX_RESPONSE_BYTES);
        private final Map<Long, Header> headers = new HashMap<>();
        private final byte[] singleByte = new byte[1];
        private int parts;
        private InputStream payload;
        private Header current;

        ResponseInput(InputStream input, SabrStreamInfo info, SabrStreamInfo.Track track, State state) {
            this.info = info;
            this.track = track;
            this.result = state.copy();
            this.result.backoffMs = 0;
            this.result.contexts.entrySet().removeIf(
                    entry -> entry.getValue().getScope() == SabrContextUpdateProto.SCOPE_REQUEST);
            this.raw = new InputStream() {
                @Override
                public int read() throws IOException {
                    int value = input.read();
                    if (value != -1) count(1);
                    return value;
                }

                @Override
                public int read(byte[] data, int offset, int length) throws IOException {
                    if (length == 0) return 0;
                    int count = input.read(data, offset, (int) Math.min(length, MAX_RESPONSE_BYTES - wireBytes + 1));
                    if (count > 0) count(count);
                    return count;
                }

                private void count(int length) throws SabrException {
                    wireBytes += length;
                    if (wireBytes > MAX_RESPONSE_BYTES) throw new SabrException("response_limit");
                }
            };
        }

        @Override
        public int read() throws IOException {
            return read(singleByte, 0, 1) == -1 ? -1 : singleByte[0] & 255;
        }

        @Override
        public int read(byte[] data, int offset, int length) throws IOException {
            if (data == null) throw new NullPointerException();
            if (offset < 0 || length < 0 || offset > data.length - length) {
                throw new IndexOutOfBoundsException();
            }
            if (length == 0) return 0;
            while (!cleanEof) {
                if (payload != null) {
                    int count = payload.read(data, offset, length);
                    if (count != -1) {
                        current.received += count;
                        mediaBytes += count;
                        if (current.received > MAX_RESPONSE_BYTES
                                || (current.length >= 0 && current.received > current.length)) {
                            throw new SabrException("media_length");
                        }
                        return count;
                    }
                    payload = null;
                    current = null;
                }
                nextPart();
            }
            return -1;
        }

        private void nextPart() throws IOException {
            UMPPart part = decoder.decode(raw);
            if (part == null) {
                if (!headers.isEmpty()) throw new EOFException("Incomplete SABR media segment");
                cleanEof = true;
                return;
            }
            if (++parts > 8192) throw new SabrException("part_limit");
            if (part.partId != UMPPartId.MEDIA && part.size > MAX_CONTROL_BYTES) {
                throw new SabrException("control_limit");
            }
            switch (part.partId) {
                case UMPPartId.FORMAT_INITIALIZATION_METADATA: {
                    FormatInitializationMetadata metadata = FormatInitializationMetadata.parseFrom(part.toStream());
                    checkVideo(metadata.getVideoId());
                    if (metadata.getVideoId() != null) result.bound = true;
                    if (!result.bound) throw new SabrException("unbound_initialization");
                    if (!isOwn(metadata.getFormatId())) break;
                    result.declared = true;
                    Long endTimeMs = metadata.getEndTimeMs();
                    if (endTimeMs != null && endTimeMs > 0 && endTimeMs <= info.durationUs / 1000L + 2000L) {
                        result.knownDurationUs = Math.min(info.durationUs, endTimeMs * 1000L);
                    }
                    break;
                }
                case UMPPartId.MEDIA_HEADER: {
                    MediaHeaderProto header = MediaHeaderProto.parseFrom(part.toStream());
                    checkVideo(header.getVideoId());
                    if (header.getVideoId() != null) result.bound = true;
                    Long contentLen = header.getContentLength();
                    if (!result.bound || header.getHeaderId() == null || header.getHasCompressionAlgorithm()
                            || (contentLen != null && (contentLen < 0 || contentLen > MAX_RESPONSE_BYTES))) {
                        throw new SabrException("invalid_media_header");
                    }
                    long id = Integer.toUnsignedLong(header.getHeaderId());
                    if (headers.size() >= 16 || headers.containsKey(id)) {
                        throw new SabrException("duplicate_or_excessive_headers");
                    }
                    headers.put(id, new Header(header, isOwn(header.getFormatId())));
                    break;
                }
                case UMPPartId.MEDIA: {
                    long id = decoder.readVarInt(part.toStream());
                    Header header = headers.get(id);
                    if (header == null) throw new SabrException("unknown_media_header");
                    if (!header.own) {
                        header.received += part.toStream().available();
                        if (header.length >= 0 && header.received > header.length) {
                            throw new SabrException("media_length");
                        }
                        part.skip();
                        break;
                    }
                    current = header;
                    payload = part.toStream();
                    break;
                }
                case UMPPartId.MEDIA_END: {
                    long id = decoder.readVarInt(part.toStream());
                    Header header = headers.remove(id);
                    if (header == null || part.toStream().read() != -1 || header.received == 0
                            || (header.length >= 0 && header.length != header.received)) {
                        throw new SabrException("incomplete_media");
                    }
                    if (!header.own) break;
                    if (header.metadata.isInitSeg()) {
                        result.initialized = true;
                        result.declared = true;
                        completedInitializations++;
                    } else {
                        if (!result.initialized) throw new SabrException("media_before_initialization");
                        addCompletedRange(header.metadata);
                        completedSegments++;
                    }
                    break;
                }
                case UMPPartId.STREAM_PROTECTION_STATUS: {
                    StreamProtectionStatusProto status = StreamProtectionStatusProto.parseFrom(part.toStream());
                    if (status.getStatusValue() == StreamProtectionStatusProto.ATTESTATION_REQUIRED_VALUE) {
                        throw new SabrException("stream_protection");
                    }
                    break;
                }
                case UMPPartId.SABR_ERROR:
                    throw new SabrException("server_error");
                case UMPPartId.SABR_REDIRECT:
                    throw new SabrException("server_redirect");
                case UMPPartId.RELOAD_PLAYER_RESPONSE:
                    throw new SabrException("response_reload_required");
                case UMPPartId.NEXT_REQUEST_POLICY: {
                    NextRequestPolicyProto policy = NextRequestPolicyProto.parseFrom(part.toStream());
                    if (policy.getVideoId() != null && !info.videoId.equals(policy.getVideoId())) {
                        throw new SabrException("unexpected_policy_video");
                    }
                    if (policy.getBackoffTimeMs() < 0 || policy.getBackoffTimeMs() > 60_000) {
                        result.backoffMs = Math.max(0, Math.min(policy.getBackoffTimeMs(), 15_000));
                    } else {
                        result.backoffMs = Math.min(policy.getBackoffTimeMs(), 15_000);
                    }
                    if (policy.getPlaybackCookie() != null) {
                        result.cookie = policy.getPlaybackCookie();
                    }
                    break;
                }
                case UMPPartId.SABR_CONTEXT_UPDATE: {
                    SabrContextUpdateProto update = SabrContextUpdateProto.parseFrom(part.toStream());
                    if (update.getType() == null || update.getValue() == null || update.getWritePolicy() == null
                            || update.getValue().size() > 16 * 1024) {
                        throw new SabrException("invalid_context");
                    }
                    if (update.getWritePolicy() != SabrContextUpdateProto.WRITE_POLICY_KEEP_EXISTING
                            || !result.contexts.containsKey(update.getType())) {
                        result.contexts.put(update.getType(), update);
                    }
                    if (update.getSendByDefault()) result.sendContexts.add(update.getType());
                    checkContextBounds();
                    break;
                }
                case UMPPartId.SABR_CONTEXT_SENDING_POLICY: {
                    SabrContextSendingPolicyProto policy = SabrContextSendingPolicyProto.parseFrom(part.toStream());
                    result.sendContexts.addAll(policy.getStartPolicy());
                    result.sendContexts.removeAll(policy.getStopPolicy());
                    for (int type : policy.getDiscardPolicy()) {
                        result.contexts.remove(type);
                        result.sendContexts.remove(type);
                    }
                    checkContextBounds();
                    break;
                }
                case UMPPartId.END_OF_TRACK:
                case UMPPartId.PLAYBACK_START_POLICY:
                case UMPPartId.ALLOWED_CACHED_FORMATS:
                case UMPPartId.START_BW_SAMPLING_HINT:
                case UMPPartId.PAUSE_BW_SAMPLING_HINT:
                case UMPPartId.SELECTABLE_FORMATS:
                case UMPPartId.REQUEST_IDENTIFIER:
                case UMPPartId.REQUEST_CANCELLATION_POLICY:
                case UMPPartId.REQUEST_PIPELINING:
                case UMPPartId.PREWARM_CONNECTION:
                    part.skip();
                    break;
                default:
                    throw new SabrException("unsupported_part");
            }
        }

        private void checkVideo(@Nullable String video) throws SabrException {
            if (video != null && !info.videoId.equals(video)) throw new SabrException("unexpected_video");
        }

        private boolean isOwn(FormatId identity) {
            return identity.equals(track.identity);
        }

        private void checkContextBounds() throws SabrException {
            if (result.contexts.size() > 64 || result.sendContexts.size() > 64) {
                throw new SabrException("context_limit");
            }
        }

        private void addCompletedRange(MediaHeaderProto header) throws SabrException {
            long startMs = header.getStartMs();
            long durationMs = header.getDurationMs();
            TimeRange time = header.getTimeRange();
            if (time != null) {
                if (time.getTimescale() <= 0 || time.getStartTicks() < 0 || time.getDurationTicks() <= 0) {
                    throw new SabrException("invalid_media_time");
                }
                startMs = scaleToMs(time.getStartTicks(), time.getTimescale());
                durationMs = scaleToMs(time.getDurationTicks(), time.getTimescale());
            }
            if (startMs < 0 || durationMs <= 0 || startMs > info.durationUs / 1000L + 2000L
                    || durationMs > 120_000L || startMs + durationMs > info.durationUs / 1000L + 2000L) {
                throw new SabrException("invalid_media_time");
            }
            result.endUs = Math.max(result.endUs, Math.min(info.durationUs, (startMs + durationMs) * 1000L));
            int seq = header.getSequenceNumber() != null ? header.getSequenceNumber() : 0;
            result.buffered.add(new BufferedRange(
                    track.identity,
                    startMs,
                    durationMs,
                    seq,
                    seq,
                    new TimeRange(startMs, durationMs, 1000)
            ));
            if (result.buffered.size() > 64) result.buffered.remove(0);
        }

        private long scaleToMs(long ticks, int scale) throws SabrException {
            if (ticks > Long.MAX_VALUE / 1000L) throw new SabrException("media_time_overflow");
            return ticks * 1000L / scale;
        }
    }

    private static final class Header {
        final MediaHeaderProto metadata;
        final long length;
        final boolean own;
        long received;

        Header(MediaHeaderProto metadata, boolean own) {
            this.metadata = metadata;
            this.own = own;
            Long cl = metadata.getContentLength();
            this.length = cl != null ? cl : -1L;
        }
    }
}
