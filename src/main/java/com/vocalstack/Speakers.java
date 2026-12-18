package com.vocalstack;

import com.vocalstack.model.AppearanceSamples;
import com.vocalstack.model.Consent;
import com.vocalstack.model.CreateSpeaker;
import com.vocalstack.model.CreateSpeakerFromAppearance;
import com.vocalstack.model.CreateSpeakerInvite;
import com.vocalstack.model.ManyIds;
import com.vocalstack.model.ManyResult;
import com.vocalstack.model.PatchSpeaker;
import com.vocalstack.model.SampleSpan;
import com.vocalstack.model.SetConsent;
import com.vocalstack.model.Speaker;
import com.vocalstack.model.SpeakerInvite;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

public final class Speakers {
    private final Transport t;

    Speakers(Transport t) {
        this.t = t;
    }

    public CompletableFuture<List<Speaker>> listAsync(@Nullable String lifecycle) {
        return Pages.all(t, c -> Req.get("/v1/speakers").q("lifecycle", lifecycle).q("cursor", c), "speakers", Speaker.class);
    }

    public List<Speaker> list(@Nullable String lifecycle) {
        return Futures.await(listAsync(lifecycle));
    }

    public List<Speaker> list() {
        return list(null);
    }

    public CompletableFuture<Speaker> getAsync(String id) {
        return t.json(Req.get("/v1/speakers/" + Req.seg(id)), Speaker.class);
    }

    public Speaker get(String id) {
        return Futures.await(getAsync(id));
    }

    public CompletableFuture<Speaker> archiveAsync(String id) {
        return t.json(Req.post("/v1/speakers/" + Req.seg(id) + "/archive"), Speaker.class);
    }

    public Speaker archive(String id) {
        return Futures.await(archiveAsync(id));
    }

    public CompletableFuture<Speaker> restoreAsync(String id) {
        return t.json(Req.post("/v1/speakers/" + Req.seg(id) + "/restore"), Speaker.class);
    }

    public Speaker restore(String id) {
        return Futures.await(restoreAsync(id));
    }

    public CompletableFuture<ManyResult> archiveManyAsync(List<String> ids) {
        return t.json(Req.post("/v1/speakers/archive").body(new ManyIds(ids)), ManyResult.class);
    }

    public ManyResult archiveMany(List<String> ids) {
        return Futures.await(archiveManyAsync(ids));
    }

    public CompletableFuture<ManyResult> restoreManyAsync(List<String> ids) {
        return t.json(Req.post("/v1/speakers/restore").body(new ManyIds(ids)), ManyResult.class);
    }

    public ManyResult restoreMany(List<String> ids) {
        return Futures.await(restoreManyAsync(ids));
    }

    public CompletableFuture<ManyResult> deleteManyAsync(List<String> ids) {
        return t.json(Req.post("/v1/speakers/delete").body(new ManyIds(ids)), ManyResult.class);
    }

    public ManyResult deleteMany(List<String> ids) {
        return Futures.await(deleteManyAsync(ids));
    }

    public CompletableFuture<Speaker> createAsync(CreateSpeaker speaker, @Nullable Upload sample, @Nullable RequestOptions request) {
        return CompletableFuture.supplyAsync(() -> {
            Req r = Req.post("/v1/speakers").idem(request);
            List<Req.Part> parts = new ArrayList<>();
            parts.add(new Req.Part("meta", null, "application/json", Json.write(speaker).getBytes(StandardCharsets.UTF_8)));
            if (sample != null) {
                parts.add(new Req.Part("sample", sample.name("sample.webm"), "application/octet-stream", sample.read()));
            }
            r.parts = parts;
            return r;
        }).thenCompose(r -> t.json(r, Speaker.class));
    }

    public Speaker create(CreateSpeaker speaker, @Nullable Upload sample, @Nullable RequestOptions request) {
        return Futures.await(createAsync(speaker, sample, request));
    }

    public Speaker create(CreateSpeaker speaker, @Nullable Upload sample) {
        return create(speaker, sample, null);
    }

    public CompletableFuture<Speaker> createFromAppearanceAsync(CreateSpeakerFromAppearance body, @Nullable RequestOptions request) {
        return t.json(Req.post("/v1/speakers/from-appearance").body(body).idem(request), Speaker.class);
    }

    public Speaker createFromAppearance(CreateSpeakerFromAppearance body, @Nullable RequestOptions request) {
        return Futures.await(createFromAppearanceAsync(body, request));
    }

    public Speaker createFromAppearance(CreateSpeakerFromAppearance body) {
        return createFromAppearance(body, null);
    }

    public CompletableFuture<AppearanceSamples> appearanceSamplesAsync(String transcriptionId, int appearance, @Nullable List<SampleSpan> spans) {
        String picked = null;
        if (spans != null && !spans.isEmpty()) {
            List<String> parts = new ArrayList<>();
            for (SampleSpan s : spans) {
                parts.add(Req.text(s.start()) + "-" + Req.text(s.end()));
            }
            picked = String.join(",", parts);
        }
        Req r = Req.get("/v1/speakers/from-appearance/samples").q("transcription", transcriptionId).q("appearance", appearance).q("spans", picked);
        return t.json(r, AppearanceSamples.class);
    }

    public AppearanceSamples appearanceSamples(String transcriptionId, int appearance, @Nullable List<SampleSpan> spans) {
        return Futures.await(appearanceSamplesAsync(transcriptionId, appearance, spans));
    }

    public AppearanceSamples appearanceSamples(String transcriptionId, int appearance) {
        return appearanceSamples(transcriptionId, appearance, null);
    }

    public CompletableFuture<Speaker> setConsentAsync(String id, String consent, @Nullable String name) {
        return t.json(Req.post("/v1/speakers/" + Req.seg(id) + "/consent").body(new SetConsent(Consent.of(consent), name)), Speaker.class);
    }

    public Speaker setConsent(String id, String consent, @Nullable String name) {
        return Futures.await(setConsentAsync(id, consent, name));
    }

    public Speaker setConsent(String id, String consent) {
        return setConsent(id, consent, null);
    }

    public CompletableFuture<Speaker> updateAsync(String id, PatchSpeaker fields) {
        return t.json(Req.patch("/v1/speakers/" + Req.seg(id)).body(fields), Speaker.class);
    }

    public Speaker update(String id, PatchSpeaker fields) {
        return Futures.await(updateAsync(id, fields));
    }

    public CompletableFuture<Void> deleteAsync(String id) {
        return t.none(Req.delete("/v1/speakers/" + Req.seg(id)));
    }

    public void delete(String id) {
        Futures.await(deleteAsync(id));
    }

    public static final class PreviewOptions {
        private @Nullable String lang;
        private @Nullable String format;
        private @Nullable String transcription;
        private @Nullable ListenerAccess access;
        private boolean asOwner = true;

        public static PreviewOptions create() {
            return new PreviewOptions();
        }

        public PreviewOptions lang(@Nullable String lang) {
            this.lang = lang;
            return this;
        }

        public PreviewOptions format(@Nullable String format) {
            this.format = format;
            return this;
        }

        public PreviewOptions transcription(@Nullable String transcription) {
            this.transcription = transcription;
            return this;
        }

        public PreviewOptions access(@Nullable ListenerAccess access) {
            this.access = access;
            return this;
        }

        public PreviewOptions asOwner(boolean asOwner) {
            this.asOwner = asOwner;
            return this;
        }
    }

    public CompletableFuture<byte[]> voicePreviewAsync(String id, @Nullable PreviewOptions options) {
        PreviewOptions o = options == null ? new PreviewOptions() : options;
        Req r = Req.get("/v1/speakers/" + Req.seg(id) + "/preview").listener(o.access).q("lang", o.lang).q("format", o.format).q("transcription", o.transcription).anon(!o.asOwner);
        return t.bytes(r);
    }

    public byte[] voicePreview(String id, @Nullable PreviewOptions options) {
        return Futures.await(voicePreviewAsync(id, options));
    }

    public byte[] voicePreview(String id) {
        return voicePreview(id, null);
    }

    public CompletableFuture<byte[]> sampleAsync(String id) {
        return t.bytes(Req.get("/v1/speakers/" + Req.seg(id) + "/sample"));
    }

    public byte[] sample(String id) {
        return Futures.await(sampleAsync(id));
    }

    public CompletableFuture<List<SpeakerInvite>> listInvitesAsync() {
        return Futures.map(t.json(Req.get("/v1/speakers/invites")), n -> Pages.many(n, "invites", SpeakerInvite.class));
    }

    public List<SpeakerInvite> listInvites() {
        return Futures.await(listInvitesAsync());
    }

    public CompletableFuture<SpeakerInvite> inviteAsync(CreateSpeakerInvite invite) {
        return t.json(Req.post("/v1/speakers/invites").body(invite), SpeakerInvite.class);
    }

    public SpeakerInvite invite(CreateSpeakerInvite invite) {
        return Futures.await(inviteAsync(invite));
    }

    public SpeakerInvite invite(String name) {
        return invite(CreateSpeakerInvite.builder().name(name).build());
    }

    public CompletableFuture<Void> cancelInviteAsync(String id) {
        return t.none(Req.delete("/v1/speakers/invites/" + Req.seg(id)));
    }

    public void cancelInvite(String id) {
        Futures.await(cancelInviteAsync(id));
    }

    public CompletableFuture<SpeakerInvite> renewInviteAsync(String id) {
        return t.json(Req.post("/v1/speakers/invites/" + Req.seg(id) + "/renew"), SpeakerInvite.class);
    }

    public SpeakerInvite renewInvite(String id) {
        return Futures.await(renewInviteAsync(id));
    }
}
