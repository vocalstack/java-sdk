package com.vocalstack;

import com.vocalstack.model.AudioFormat;
import com.vocalstack.model.Capabilities;
import com.vocalstack.model.ClientKind;
import com.vocalstack.model.CommittedSegment;
import com.vocalstack.model.CreateSessionResponse;
import com.vocalstack.model.InputKind;
import com.vocalstack.model.InputOptions;
import com.vocalstack.model.ServerFrame;
import com.vocalstack.model.SessionOptions;
import com.vocalstack.model.WarmRequest;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;

public final class Realtime {
    private final Transport t;
    private final Duration readyDeadline;

    Realtime(Transport t, Duration readyDeadline) {
        this.t = t;
        this.readyDeadline = readyDeadline;
    }

    public CompletableFuture<CreateSessionResponse> createSessionAsync(SessionOptions options, @Nullable RequestOptions request) {
        return t.json(Req.post("/v1/realtime/sessions").body(options).idem(request), CreateSessionResponse.class);
    }

    public CompletableFuture<CreateSessionResponse> createSessionAsync(SessionOptions options) {
        return createSessionAsync(options, null);
    }

    public CreateSessionResponse createSession(SessionOptions options, @Nullable RequestOptions request) {
        return Futures.await(createSessionAsync(options, request));
    }

    public CreateSessionResponse createSession(SessionOptions options) {
        return createSession(options, null);
    }

    public CompletableFuture<Capabilities> capabilitiesAsync() {
        return t.json(Req.get("/v1/realtime/capabilities"), Capabilities.class);
    }

    public Capabilities capabilities() {
        return Futures.await(capabilitiesAsync());
    }

    public CompletableFuture<Void> warmAsync(String clientKind, boolean canStart, @Nullable String spokenLanguage) {
        WarmRequest body = new WarmRequest(canStart, ClientKind.of(clientKind), spokenLanguage);
        return t.none(Req.post("/v1/realtime/warm").body(body));
    }

    public void warm(String clientKind, boolean canStart, @Nullable String spokenLanguage) {
        Futures.await(warmAsync(clientKind, canStart, spokenLanguage));
    }

    public RealtimeSession connect() {
        return connect(SessionOptions.builder().build(), RealtimeOptions.defaults());
    }

    public RealtimeSession connect(SessionOptions options) {
        return connect(options, RealtimeOptions.defaults());
    }

    public CompletableFuture<RealtimeSession> connectAsync(SessionOptions options, RealtimeOptions realtime) {
        return CompletableFuture.supplyAsync(() -> connect(options, realtime));
    }

    public RealtimeSession connect(SessionOptions options, RealtimeOptions realtime) {
        boolean wantsOpus = options.audio() != null && options.audio().encoding() != null && "opus".equals(options.audio().encoding().value());
        CreateSessionResponse created;
        try {
            created = createSession(options);
        } catch (VocalStackException e) {
            if (!wantsOpus || !"invalid_options".equals(e.code())) {
                throw e;
            }
            options = options.toBuilder().audio(null).build();
            wantsOpus = false;
            created = createSession(options);
        }
        Map<String, Object> raw = Json.map(Json.tree(options));
        RealtimeOptions o = realtime.toBuilder()
                .readyDeadline(realtime.readyDeadline() != null ? realtime.readyDeadline() : readyDeadline)
                .resendBufferBytes(realtime.resendBufferBytes() != null ? realtime.resendBufferBytes() : (Long) RealtimeSession.resendBytes(raw, realtime.resendBufferS()))
                .bytesPerSecond(RealtimeSession.bytesPerSecond(raw))
                .inputKind(options.input() != null && options.input().kind() != null ? options.input().kind().value() : null)
                .opus(wantsOpus)
                .build();
        return RealtimeSession.connect(t.http, created.sessionId(), created.streamUrl(), o);
    }

    public RealtimeTranscript transcribeFile(Path file, SessionOptions options) {
        return transcribeFile(file, null, null, options, null);
    }

    public RealtimeTranscript transcribeFile(byte[] file, SessionOptions options) {
        return transcribeFile(null, file, null, options, null);
    }

    public RealtimeTranscript transcribeFile(InputStream file, SessionOptions options) {
        return transcribeFile(null, null, file, options, null);
    }

    public RealtimeTranscript transcribeFile(Path file, SessionOptions options, @Nullable TranscribeCallbacks callbacks) {
        return transcribeFile(file, null, null, options, callbacks);
    }

    public RealtimeTranscript transcribeFile(byte[] file, SessionOptions options, @Nullable TranscribeCallbacks callbacks) {
        return transcribeFile(null, file, null, options, callbacks);
    }

    public CompletableFuture<RealtimeTranscript> transcribeFileAsync(Path file, SessionOptions options) {
        return CompletableFuture.supplyAsync(() -> transcribeFile(file, options));
    }

    public CompletableFuture<RealtimeTranscript> transcribeFileAsync(byte[] file, SessionOptions options) {
        return CompletableFuture.supplyAsync(() -> transcribeFile(file, options));
    }

    private RealtimeTranscript transcribeFile(@Nullable Path path, byte @Nullable [] bytes, @Nullable InputStream stream, SessionOptions options, @Nullable TranscribeCallbacks callbacks) {
        boolean again = bytes != null || (path != null && java.nio.file.Files.isRegularFile(path));
        SessionOptions opts = options.toBuilder().input(InputOptions.builder().kind(InputKind.of("file")).build()).build();
        RealtimeSession session = connect(opts, RealtimeOptions.builder().refile(again).build());
        try (session) {
            if (path != null) {
                session.sendFile(path);
            } else if (bytes != null) {
                session.sendFile(bytes);
            } else if (stream != null) {
                session.sendFile(stream);
            }
            return collect(session, callbacks);
        }
    }

    public RealtimeTranscript transcribeUrl(String url, SessionOptions options) {
        return transcribeUrl(url, options, null);
    }

    public CompletableFuture<RealtimeTranscript> transcribeUrlAsync(String url, SessionOptions options) {
        return CompletableFuture.supplyAsync(() -> transcribeUrl(url, options));
    }

    public RealtimeTranscript transcribeUrl(String url, SessionOptions options, @Nullable TranscribeCallbacks callbacks) {
        SessionOptions opts = options.toBuilder().input(InputOptions.builder().kind(InputKind.of("url")).url(url).build()).build();
        RealtimeSession session = connect(opts, RealtimeOptions.builder().refile(true).build());
        try (session) {
            return collect(session, callbacks);
        }
    }

    static RealtimeTranscript collect(RealtimeSession session, @Nullable TranscribeCallbacks callbacks) {
        List<CommittedSegment> segments = new ArrayList<>();
        int run = 0;
        for (ServerFrame ev : session) {
            if (session.reruns() != run) {
                run = session.reruns();
                segments.clear();
            }
            if (ev instanceof ServerFrame.TranscriptCommitted c) {
                CommittedSegment seg = c.segment();
                int at = -1;
                for (int i = 0; i < segments.size(); i++) {
                    if (java.util.Objects.equals(segments.get(i).seq(), seg.seq())) {
                        at = i;
                        break;
                    }
                }
                if (at == -1) {
                    segments.add(seg);
                } else {
                    segments.set(at, seg);
                }
                if (callbacks != null && callbacks.onCommit() != null) {
                    callbacks.onCommit().accept(seg);
                }
            } else if (ev instanceof ServerFrame.TranscriptProgress p && callbacks != null && callbacks.onProgress() != null) {
                callbacks.onProgress().accept(p);
            }
        }
        return new RealtimeTranscript(segments, session.doneReason(), session.stats());
    }

    public record TranscribeCallbacks(@Nullable Consumer<ServerFrame.TranscriptProgress> onProgress, @Nullable Consumer<CommittedSegment> onCommit) {
    }

    static boolean isOpus(@Nullable AudioFormat audio) {
        return audio != null && audio.encoding() != null && "opus".equals(audio.encoding().value());
    }
}
