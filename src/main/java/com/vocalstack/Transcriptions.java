package com.vocalstack;

import com.vocalstack.model.Correction;
import com.vocalstack.model.CorrectionBatch;
import com.vocalstack.model.CorrectionPage;
import com.vocalstack.model.CreateLiveTranscription;
import com.vocalstack.model.CreateTranscription;
import com.vocalstack.model.HistoryEvent;
import com.vocalstack.model.LinkProbe;
import com.vocalstack.model.NameSpeaker;
import com.vocalstack.model.PublishGrant;
import com.vocalstack.model.RetranscribeLine;
import com.vocalstack.model.StartJob;
import com.vocalstack.model.StartLiveTranscription;
import com.vocalstack.model.StopRequest;
import com.vocalstack.model.SummaryStatus;
import com.vocalstack.model.Transcription;
import com.vocalstack.model.TranscriptionHistory;
import com.vocalstack.model.TranscriptionJob;
import com.vocalstack.model.TranscriptionLookup;
import com.vocalstack.model.TranscriptionPage;
import com.vocalstack.model.TranscriptSnapshot;
import com.vocalstack.model.UpdateTranscription;
import com.vocalstack.model.VoiceTrack;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

public final class Transcriptions extends ParentResource<Transcription, UpdateTranscription> {
    static final Set<String> TERMINAL = Set.of("done", "failed", "stopped", "cropping");
    private final Duration readyDeadline;

    Transcriptions(Transport t, Duration readyDeadline) {
        super(t, "/v1/transcriptions", "transcriptions", Transcription.class);
        this.readyDeadline = readyDeadline;
    }

    public CompletableFuture<Transcription> getAsync(String id, @Nullable ListenerAccess access) {
        return t.json(Req.get(path(id)).listener(access), Transcription.class);
    }

    public Transcription get(String id, @Nullable ListenerAccess access) {
        return Futures.await(getAsync(id, access));
    }

    public CompletableFuture<List<Transcription>> listAsync(String lifecycle, @Nullable TranscriptionFilters filters) {
        Map<String, @Nullable Object> q = filters == null ? Map.of() : filters.query(true);
        return Pages.all(t, c -> Req.get(base()).q("lifecycle", lifecycle).q("cursor", c).q(q), "transcriptions", Transcription.class);
    }

    public List<Transcription> list(String lifecycle, @Nullable TranscriptionFilters filters) {
        return Futures.await(listAsync(lifecycle, filters));
    }

    public CompletableFuture<TranscriptionPage> listPageAsync(@Nullable String lifecycle, @Nullable String cursor, @Nullable Integer limit, @Nullable TranscriptionFilters filters) {
        Req r = Req.get(base()).q("lifecycle", lifecycle == null ? "active" : lifecycle).q("cursor", cursor).q("limit", limit);
        if (filters != null) {
            r.q(filters.query(true));
        }
        return t.json(r, TranscriptionPage.class);
    }

    public TranscriptionPage listPage(@Nullable String lifecycle, @Nullable String cursor, @Nullable Integer limit, @Nullable TranscriptionFilters filters) {
        return Futures.await(listPageAsync(lifecycle, cursor, limit, filters));
    }

    public TranscriptionPage listPage(@Nullable String cursor) {
        return listPage(null, cursor, null, null);
    }

    public CompletableFuture<Transcription> createAsync(CreateTranscription options, @Nullable Upload file, @Nullable RequestOptions request) {
        if (file == null) {
            return t.json(Req.post(base()).body(options).idem(request), Transcription.class);
        }
        return CompletableFuture.supplyAsync(() -> {
            Req r = Req.post(base()).idem(request);
            r.parts = List.of(
                    new Req.Part("options", null, "text/plain; charset=utf-8", Json.write(options).getBytes(StandardCharsets.UTF_8)),
                    new Req.Part("file", file.name("upload"), "application/octet-stream", file.read()));
            return r;
        }).thenCompose(r -> t.json(r, Transcription.class));
    }

    public Transcription create(CreateTranscription options, @Nullable Upload file, @Nullable RequestOptions request) {
        return Futures.await(createAsync(options, file, request));
    }

    public Transcription create(CreateTranscription options) {
        return create(options, null, null);
    }

    public Transcription create(Upload file) {
        return create(CreateTranscription.builder().build(), file, null);
    }

    public Transcription create(Upload file, CreateTranscription options) {
        return create(options, file, null);
    }

    public CompletableFuture<Transcription> createFromUrlAsync(String url, @Nullable CreateTranscription options) {
        CreateTranscription o = (options == null ? CreateTranscription.builder() : options.toBuilder()).url(url).build();
        return createAsync(o, null, null);
    }

    public Transcription createFromUrl(String url, @Nullable CreateTranscription options) {
        return Futures.await(createFromUrlAsync(url, options));
    }

    public Transcription createFromUrl(String url) {
        return createFromUrl(url, null);
    }

    public CompletableFuture<Transcription> createLiveAsync(CreateLiveTranscription options, @Nullable RequestOptions request) {
        return t.json(Req.post(base() + "/live").body(options).idem(request), Transcription.class);
    }

    public Transcription createLive(CreateLiveTranscription options, @Nullable RequestOptions request) {
        return Futures.await(createLiveAsync(options, request));
    }

    public Transcription createLive(CreateLiveTranscription options) {
        return createLive(options, null);
    }

    public CompletableFuture<@Nullable Transcription> lookupAsync(String url) {
        return Futures.map(t.json(Req.get(base() + "/lookup").q("url", url), TranscriptionLookup.class), TranscriptionLookup::transcription);
    }

    public @Nullable Transcription lookup(String url) {
        return Futures.await(lookupAsync(url));
    }

    public CompletableFuture<LinkProbe> probeAsync(String url, @Nullable String cursor) {
        return t.json(Req.get(base() + "/probe").q("url", url).q("cursor", cursor), LinkProbe.class);
    }

    public LinkProbe probe(String url, @Nullable String cursor) {
        return Futures.await(probeAsync(url, cursor));
    }

    public LinkProbe probe(String url) {
        return probe(url, null);
    }

    public CompletableFuture<Transcription> attachBroadcastAsync(String id, String broadcastId) {
        return t.json(Req.put(path(id, "/broadcasts/" + Req.seg(broadcastId))), Transcription.class);
    }

    public Transcription attachBroadcast(String id, String broadcastId) {
        return Futures.await(attachBroadcastAsync(id, broadcastId));
    }

    public CompletableFuture<Transcription> detachBroadcastAsync(String id, String broadcastId) {
        return t.json(Req.delete(path(id, "/broadcasts/" + Req.seg(broadcastId))), Transcription.class);
    }

    public Transcription detachBroadcast(String id, String broadcastId) {
        return Futures.await(detachBroadcastAsync(id, broadcastId));
    }

    public CompletableFuture<Void> nameAppearanceAsync(String id, int appearance, @Nullable String name) {
        return t.none(Req.put(path(id, "/appearances/" + appearance)).body(name == null ? Json.MAPPER.createObjectNode().putNull("name") : new NameSpeaker(name)));
    }

    public void nameAppearance(String id, int appearance, @Nullable String name) {
        Futures.await(nameAppearanceAsync(id, appearance, name));
    }

    public CompletableFuture<PublishGrant> startAsync(String id, @Nullable StartLiveTranscription options, @Nullable RequestOptions request) {
        Object body = options == null ? StartLiveTranscription.builder().build() : options;
        return t.json(Req.post(path(id, "/start")).body(body).idem(request), PublishGrant.class);
    }

    public PublishGrant start(String id, @Nullable StartLiveTranscription options, @Nullable RequestOptions request) {
        return Futures.await(startAsync(id, options, request));
    }

    public PublishGrant start(String id) {
        return start(id, null, null);
    }

    public CompletableFuture<Transcription> pauseAsync(String id) {
        return t.json(Req.post(path(id, "/pause")), Transcription.class);
    }

    public Transcription pause(String id) {
        return Futures.await(pauseAsync(id));
    }

    public CompletableFuture<Transcription> resumeAsync(String id) {
        return t.json(Req.post(path(id, "/resume")), Transcription.class);
    }

    public Transcription resume(String id) {
        return Futures.await(resumeAsync(id));
    }

    public CompletableFuture<Transcription> stopAsync(String id, @Nullable String reason) {
        return t.json(Req.post(path(id, "/stop")).body(new StopRequest(reason)), Transcription.class);
    }

    public Transcription stop(String id, @Nullable String reason) {
        return Futures.await(stopAsync(id, reason));
    }

    public Transcription stop(String id) {
        return stop(id, null);
    }

    public CompletableFuture<PublishGrant> publishTokenAsync(String id, boolean takeover) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("takeover", takeover);
        return t.json(Req.post(path(id, "/publish-token")).body(body), PublishGrant.class);
    }

    public PublishGrant publishToken(String id, boolean takeover) {
        return Futures.await(publishTokenAsync(id, takeover));
    }

    public PublishGrant publishToken(String id) {
        return publishToken(id, false);
    }

    public RealtimeSession publish(PublishGrant grant) {
        return publish(grant, RealtimeOptions.defaults());
    }

    public CompletableFuture<RealtimeSession> publishAsync(PublishGrant grant, RealtimeOptions options) {
        return CompletableFuture.supplyAsync(() -> publish(grant, options));
    }

    public RealtimeSession publish(PublishGrant grant, RealtimeOptions options) {
        if (grant.streamUrl() == null || grant.streamUrl().isEmpty()) {
            throw new VocalStackException("invalid_state", "this grant has no streamUrl");
        }
        boolean opus = options.opus() && takesOpus();
        String id = grant.sessionId() != null ? grant.sessionId() : grant.transcription() != null ? grant.transcription().id() : "";
        RealtimeOptions o = options.toBuilder()
                .readyDeadline(options.readyDeadline() != null ? options.readyDeadline() : readyDeadline)
                .opus(opus)
                .build();
        return RealtimeSession.connect(t.http, id == null ? "" : id, grant.streamUrl(), o);
    }

    private boolean takesOpus() {
        try {
            Map<String, Object> caps = Json.map(Futures.await(t.json(Req.get("/v1/realtime/capabilities"))));
            Object audio = caps.get("audio");
            if (audio instanceof Map<?, ?> a && a.get("codecs") instanceof List<?> codecs) {
                return codecs.contains("opus");
            }
            return false;
        } catch (VocalStackException e) {
            return false;
        }
    }

    public CompletableFuture<TranscriptionJob> jobAsync(String id) {
        return t.json(Req.get(path(id, "/job")), TranscriptionJob.class);
    }

    public TranscriptionJob job(String id) {
        return Futures.await(jobAsync(id));
    }

    public CompletableFuture<TranscriptionJob> startJobAsync(String id, @Nullable Double startS, @Nullable Double endS) {
        return t.json(Req.post(path(id, "/job/start")).body(new StartJob(endS, startS)), TranscriptionJob.class);
    }

    public TranscriptionJob startJob(String id, @Nullable Double startS, @Nullable Double endS) {
        return Futures.await(startJobAsync(id, startS, endS));
    }

    public CompletableFuture<TranscriptionJob> retryJobAsync(String id) {
        return t.json(Req.post(path(id, "/job/retry")), TranscriptionJob.class);
    }

    public TranscriptionJob retryJob(String id) {
        return Futures.await(retryJobAsync(id));
    }

    public CompletableFuture<byte[]> jobPreviewAsync(String id) {
        return t.bytes(Req.get(path(id, "/job/preview")));
    }

    public byte[] jobPreview(String id) {
        return Futures.await(jobPreviewAsync(id));
    }

    public static final class WaitOptions {
        private Duration interval = Duration.ofSeconds(2);
        private @Nullable Duration timeout;
        private @Nullable Consumer<TranscriptionJob> onProgress;

        public static WaitOptions create() {
            return new WaitOptions();
        }

        public WaitOptions interval(Duration interval) {
            this.interval = interval;
            return this;
        }

        public WaitOptions timeout(@Nullable Duration timeout) {
            this.timeout = timeout;
            return this;
        }

        public WaitOptions onProgress(@Nullable Consumer<TranscriptionJob> onProgress) {
            this.onProgress = onProgress;
            return this;
        }
    }

    public TranscriptionJob waitForJob(String id) {
        return waitForJob(id, null);
    }

    public CompletableFuture<TranscriptionJob> waitForJobAsync(String id, @Nullable WaitOptions options) {
        return CompletableFuture.supplyAsync(() -> waitForJob(id, options));
    }

    public TranscriptionJob waitForJob(String id, @Nullable WaitOptions options) {
        WaitOptions o = options == null ? new WaitOptions() : options;
        Long deadline = o.timeout == null ? null : System.nanoTime() + o.timeout.toNanos();
        while (true) {
            TranscriptionJob job = job(id);
            if (o.onProgress != null) {
                o.onProgress.accept(job);
            }
            String state = job.state() == null ? "" : job.state().value();
            if (TERMINAL.contains(state)) {
                return job;
            }
            if (deadline != null && System.nanoTime() + o.interval.toNanos() > deadline) {
                throw new VocalStackException("timeout", "job still " + state + " after " + o.timeout.toMillis() / 1000.0 + "s", true);
            }
            try {
                Thread.sleep(Math.max(0, o.interval.toMillis()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new java.util.concurrent.CancellationException("interrupted");
            }
        }
    }

    public CompletableFuture<TranscriptSnapshot> transcriptAsync(String id, @Nullable Long after, @Nullable String lang, @Nullable ListenerAccess access) {
        return t.json(Req.get(path(id, "/transcript")).listener(access).q("after", after).q("lang", lang), TranscriptSnapshot.class);
    }

    public TranscriptSnapshot transcript(String id, @Nullable Long after, @Nullable String lang, @Nullable ListenerAccess access) {
        return Futures.await(transcriptAsync(id, after, lang, access));
    }

    public TranscriptSnapshot transcript(String id) {
        return transcript(id, null, null, null);
    }

    public TranscriptSnapshot transcript(String id, @Nullable String lang) {
        return transcript(id, null, lang, null);
    }

    CompletableFuture<TranscriptSnapshot> listenerTranscriptAsync(String id, @Nullable Long after, @Nullable String lang, @Nullable ListenerAccess access) {
        return t.json(Req.get(path(id, "/transcript")).listener(access).q("after", after).q("lang", lang).q("role", "listener").anon(), TranscriptSnapshot.class);
    }

    public CompletableFuture<Map<String, Object>> translationAsync(String id, String lang, @Nullable List<Long> sentences, @Nullable ListenerAccess access) {
        String s = sentences == null || sentences.isEmpty() ? null : sentences.stream().map(String::valueOf).collect(Collectors.joining(","));
        return Futures.map(t.json(Req.get(path(id, "/translation")).listener(access).q("lang", lang).q("sentences", s)), Json::map);
    }

    public Map<String, Object> translation(String id, String lang, @Nullable List<Long> sentences, @Nullable ListenerAccess access) {
        return Futures.await(translationAsync(id, lang, sentences, access));
    }

    public Map<String, Object> translation(String id, String lang, @Nullable List<Long> sentences) {
        return translation(id, lang, sentences, null);
    }

    public CompletableFuture<SummaryStatus> summarizeAsync(String id, @Nullable RequestOptions request) {
        return t.json(Req.post(path(id, "/summarize")).idem(request), SummaryStatus.class);
    }

    public SummaryStatus summarize(String id, @Nullable RequestOptions request) {
        return Futures.await(summarizeAsync(id, request));
    }

    public SummaryStatus summarize(String id) {
        return summarize(id, null);
    }

    public CompletableFuture<SummaryStatus> summaryAsync(String id, @Nullable String lang, @Nullable ListenerAccess access) {
        return t.json(Req.get(path(id, "/summary")).listener(access).q("lang", lang), SummaryStatus.class);
    }

    public SummaryStatus summary(String id, @Nullable String lang, @Nullable ListenerAccess access) {
        return Futures.await(summaryAsync(id, lang, access));
    }

    public SummaryStatus summary(String id) {
        return summary(id, null, null);
    }

    public static final class ExportOptions {
        private @Nullable String lang;
        private @Nullable ListenerAccess access;
        private @Nullable String speakerLabels;
        private @Nullable String timestamps;
        private @Nullable Double startS;
        private @Nullable Double endS;
        private @Nullable Boolean summary;

        public static ExportOptions create() {
            return new ExportOptions();
        }

        public ExportOptions lang(@Nullable String lang) {
            this.lang = lang;
            return this;
        }

        public ExportOptions access(@Nullable ListenerAccess access) {
            this.access = access;
            return this;
        }

        public ExportOptions speakerLabels(@Nullable String speakerLabels) {
            this.speakerLabels = speakerLabels;
            return this;
        }

        public ExportOptions timestamps(@Nullable String timestamps) {
            this.timestamps = timestamps;
            return this;
        }

        public ExportOptions startS(@Nullable Double startS) {
            this.startS = startS;
            return this;
        }

        public ExportOptions endS(@Nullable Double endS) {
            this.endS = endS;
            return this;
        }

        public ExportOptions summary(@Nullable Boolean summary) {
            this.summary = summary;
            return this;
        }
    }

    public CompletableFuture<byte[]> exportAsync(String id, String format, @Nullable ExportOptions options) {
        ExportOptions o = options == null ? new ExportOptions() : options;
        Req r = Req.get(path(id, "/export"))
                .q("format", format)
                .q("lang", o.lang)
                .listener(o.access)
                .q("speakerLabels", o.speakerLabels)
                .q("timestamps", o.timestamps)
                .q("startS", o.startS)
                .q("endS", o.endS)
                .q("summary", Boolean.TRUE.equals(o.summary) ? "true" : null);
        return t.bytes(r);
    }

    public byte[] export(String id, String format, @Nullable ExportOptions options) {
        return Futures.await(exportAsync(id, format, options));
    }

    public byte[] export(String id, String format) {
        return export(id, format, null);
    }

    public static final class AudioOptions {
        private @Nullable String kind;
        private @Nullable String lang;
        private @Nullable String format;
        private @Nullable ListenerAccess access;

        public static AudioOptions create() {
            return new AudioOptions();
        }

        public AudioOptions kind(@Nullable String kind) {
            this.kind = kind;
            return this;
        }

        public AudioOptions lang(@Nullable String lang) {
            this.lang = lang;
            return this;
        }

        public AudioOptions format(@Nullable String format) {
            this.format = format;
            return this;
        }

        public AudioOptions access(@Nullable ListenerAccess access) {
            this.access = access;
            return this;
        }
    }

    public CompletableFuture<String> audioAsync(String id, @Nullable AudioOptions options) {
        AudioOptions o = options == null ? new AudioOptions() : options;
        Req r = Req.get(path(id, "/audio")).listener(o.access).q("kind", o.kind).q("lang", o.lang).q("format", o.format);
        return Futures.map(t.raw(r), resp -> resp.headers().firstValue("location").orElseThrow(
                () -> new VocalStackException("not_found", "no signed URL in the redirect", false, resp.statusCode(), null, null, null, null)));
    }

    public String audio(String id, @Nullable AudioOptions options) {
        return Futures.await(audioAsync(id, options));
    }

    public String audio(String id) {
        return audio(id, null);
    }

    public CompletableFuture<byte[]> audioClipAsync(String id, double startS, double endS, @Nullable ListenerAccess access) {
        return t.bytes(Req.get(path(id, "/audio/clip")).listener(access).q("startS", startS).q("endS", endS));
    }

    public byte[] audioClip(String id, double startS, double endS, @Nullable ListenerAccess access) {
        return Futures.await(audioClipAsync(id, startS, endS, access));
    }

    public byte[] audioClip(String id, double startS, double endS) {
        return audioClip(id, startS, endS, null);
    }

    public CompletableFuture<Map<String, Object>> mediaTokenAsync(String id) {
        return Futures.map(t.json(Req.get(path(id, "/media-token"))), Json::map);
    }

    public Map<String, Object> mediaToken(String id) {
        return Futures.await(mediaTokenAsync(id));
    }

    public CompletableFuture<List<VoiceTrack>> voiceAsync(String id, @Nullable String lang, @Nullable ListenerAccess access) {
        return Futures.map(t.json(Req.get(path(id, "/voice")).listener(access).q("lang", lang)), n -> Pages.array(n, VoiceTrack.class));
    }

    public List<VoiceTrack> voice(String id, @Nullable String lang, @Nullable ListenerAccess access) {
        return Futures.await(voiceAsync(id, lang, access));
    }

    public List<VoiceTrack> voice(String id, @Nullable String lang) {
        return voice(id, lang, null);
    }

    public static final class VoiceRequest {
        private @Nullable String voices;
        private @Nullable Long near;
        private @Nullable Boolean consent;
        private @Nullable Boolean whenFinished;
        private @Nullable ListenerAccess access;

        public static VoiceRequest create() {
            return new VoiceRequest();
        }

        public VoiceRequest voices(@Nullable String voices) {
            this.voices = voices;
            return this;
        }

        public VoiceRequest near(@Nullable Long near) {
            this.near = near;
            return this;
        }

        public VoiceRequest consent(@Nullable Boolean consent) {
            this.consent = consent;
            return this;
        }

        public VoiceRequest whenFinished(@Nullable Boolean whenFinished) {
            this.whenFinished = whenFinished;
            return this;
        }

        public VoiceRequest access(@Nullable ListenerAccess access) {
            this.access = access;
            return this;
        }
    }

    public CompletableFuture<List<VoiceTrack>> requestVoiceAsync(String id, List<String> langs, @Nullable VoiceRequest options, @Nullable RequestOptions request) {
        VoiceRequest o = options == null ? new VoiceRequest() : options;
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("langs", langs);
        if (o.consent != null) {
            body.put("consent", o.consent);
        }
        if (o.voices != null) {
            body.put("voices", o.voices);
        }
        if (o.near != null) {
            body.put("near", o.near);
        }
        if (o.whenFinished != null) {
            body.put("whenFinished", o.whenFinished);
        }
        Req r = Req.post(path(id, "/voice")).listener(o.access).body(body).idem(request);
        return Futures.map(t.json(r), n -> Pages.array(n, VoiceTrack.class));
    }

    public List<VoiceTrack> requestVoice(String id, List<String> langs, @Nullable VoiceRequest options, @Nullable RequestOptions request) {
        return Futures.await(requestVoiceAsync(id, langs, options, request));
    }

    public List<VoiceTrack> requestVoice(String id, List<String> langs) {
        return requestVoice(id, langs, null, null);
    }

    public static final class ClipOptions {
        private @Nullable String format;
        private @Nullable String voices;
        private @Nullable String voice;
        private @Nullable Integer part;
        private @Nullable ListenerAccess access;

        public static ClipOptions create() {
            return new ClipOptions();
        }

        public ClipOptions format(@Nullable String format) {
            this.format = format;
            return this;
        }

        public ClipOptions voices(@Nullable String voices) {
            this.voices = voices;
            return this;
        }

        public ClipOptions voice(@Nullable String voice) {
            this.voice = voice;
            return this;
        }

        public ClipOptions part(@Nullable Integer part) {
            this.part = part;
            return this;
        }

        public ClipOptions access(@Nullable ListenerAccess access) {
            this.access = access;
            return this;
        }
    }

    public CompletableFuture<byte[]> voiceClipAsync(String id, long sentence, String lang, @Nullable ClipOptions options) {
        ClipOptions o = options == null ? new ClipOptions() : options;
        Req r = Req.get(path(id, "/voice/" + sentence))
                .listener(o.access)
                .q("lang", lang)
                .q("voices", o.voices)
                .q("voice", o.voice)
                .q("format", o.format)
                .q("part", o.part == null || o.part == 0 ? null : o.part);
        return t.bytes(r);
    }

    public byte[] voiceClip(String id, long sentence, String lang, @Nullable ClipOptions options) {
        return Futures.await(voiceClipAsync(id, sentence, lang, options));
    }

    public byte[] voiceClip(String id, long sentence, String lang) {
        return voiceClip(id, sentence, lang, null);
    }

    public CompletableFuture<List<Correction>> correctionsAsync(String id) {
        return Pages.all(t, c -> Req.get(path(id, "/corrections")).q("cursor", c), "corrections", Correction.class);
    }

    public List<Correction> corrections(String id) {
        return Futures.await(correctionsAsync(id));
    }

    public CompletableFuture<CorrectionPage> correctionsPageAsync(String id, @Nullable String cursor, @Nullable Integer limit) {
        return t.json(Req.get(path(id, "/corrections")).q("cursor", cursor).q("limit", limit), CorrectionPage.class);
    }

    public CorrectionPage correctionsPage(String id, @Nullable String cursor, @Nullable Integer limit) {
        return Futures.await(correctionsPageAsync(id, cursor, limit));
    }

    public CompletableFuture<List<Correction>> applyCorrectionsAsync(String id, CorrectionBatch batch) {
        return Futures.map(t.json(Req.post(path(id, "/corrections")).body(batch)), n -> Pages.many(n, "corrections", Correction.class));
    }

    public List<Correction> applyCorrections(String id, CorrectionBatch batch) {
        return Futures.await(applyCorrectionsAsync(id, batch));
    }

    public CompletableFuture<List<Correction>> retranscribeAsync(String id, List<Long> seqs, String lang) {
        return Futures.map(t.json(Req.post(path(id, "/retranscribe")).body(new RetranscribeLine(lang, seqs))), n -> Pages.many(n, "corrections", Correction.class));
    }

    public List<Correction> retranscribe(String id, List<Long> seqs, String lang) {
        return Futures.await(retranscribeAsync(id, seqs, lang));
    }

    public CompletableFuture<List<HistoryEvent>> historyAsync(String id, @Nullable Long after, @Nullable Integer limit) {
        return Pages.all(t, c -> c != null
                ? Req.get(path(id, "/history")).q("cursor", c).q("limit", limit)
                : Req.get(path(id, "/history")).q("after", after).q("limit", limit), "events", HistoryEvent.class);
    }

    public List<HistoryEvent> history(String id, @Nullable Long after, @Nullable Integer limit) {
        return Futures.await(historyAsync(id, after, limit));
    }

    public List<HistoryEvent> history(String id) {
        return history(id, null, null);
    }

    public CompletableFuture<TranscriptionHistory> historyPageAsync(String id, @Nullable String cursor, @Nullable Long after, @Nullable Integer limit) {
        return t.json(Req.get(path(id, "/history")).q("cursor", cursor).q("after", after).q("limit", limit), TranscriptionHistory.class);
    }

    public TranscriptionHistory historyPage(String id, @Nullable String cursor, @Nullable Long after, @Nullable Integer limit) {
        return Futures.await(historyPageAsync(id, cursor, after, limit));
    }

    public Subscription subscribe(String id) {
        return subscribe(id, null);
    }

    public CompletableFuture<Subscription> subscribeAsync(String id, Subscription.@Nullable Options options) {
        return CompletableFuture.supplyAsync(() -> subscribe(id, options));
    }

    public Subscription subscribe(String id, Subscription.@Nullable Options options) {
        Subscription.Options o = options == null ? new Subscription.Options() : options;
        boolean owner = o.asOwner();
        Req q = new Req("GET", "").q("lang", o.lang()).listener(o.access()).q("role", owner ? null : "listener").q("device", t.deviceId);
        String url = t.wsUrl(path(id, "/subscribe"), q.query);
        Map<String, String> headers = owner ? t.authHeaders() : Map.of();
        return Subscription.open(t, id, url, headers, o, after -> owner
                ? transcript(id, after, o.lang(), o.access())
                : Futures.await(listenerTranscriptAsync(id, after, o.lang(), o.access())));
    }

    static List<String> ids(List<Transcription> list) {
        List<String> out = new ArrayList<>();
        for (Transcription x : list) {
            out.add(x.id());
        }
        return out;
    }
}
