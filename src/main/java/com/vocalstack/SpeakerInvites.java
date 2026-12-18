package com.vocalstack;

import com.vocalstack.model.OpenSpeakerInvite;
import com.vocalstack.model.SpeakerConsentWithdrawal;
import com.vocalstack.model.SubmitSpeakerInvite;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

public final class SpeakerInvites {
    private final Transport t;

    SpeakerInvites(Transport t) {
        this.t = t;
    }

    public CompletableFuture<OpenSpeakerInvite> getAsync(String token) {
        return t.json(Req.get("/v1/speaker-invites/" + Req.seg(token)).anon(), OpenSpeakerInvite.class);
    }

    public OpenSpeakerInvite get(String token) {
        return Futures.await(getAsync(token));
    }

    public CompletableFuture<Map<String, Object>> submitAsync(String token, Upload sample, boolean consent, @Nullable String email) {
        return CompletableFuture.supplyAsync(() -> {
            Req r = Req.post("/v1/speaker-invites/" + Req.seg(token)).anon();
            String meta = Json.write(new SubmitSpeakerInvite(consent, email));
            r.parts = List.of(
                    new Req.Part("meta", null, "application/json", meta.getBytes(StandardCharsets.UTF_8)),
                    new Req.Part("sample", sample.name("sample.webm"), "application/octet-stream", sample.read()));
            return r;
        }).thenCompose(r -> Futures.map(t.json(r), Json::map));
    }

    public Map<String, Object> submit(String token, Upload sample, boolean consent, @Nullable String email) {
        return Futures.await(submitAsync(token, sample, consent, email));
    }

    public CompletableFuture<SpeakerConsentWithdrawal> withdrawalAsync(String token) {
        return t.json(Req.get("/v1/speaker-invites/withdraw/" + Req.seg(token)).anon(), SpeakerConsentWithdrawal.class);
    }

    public SpeakerConsentWithdrawal withdrawal(String token) {
        return Futures.await(withdrawalAsync(token));
    }

    public CompletableFuture<SpeakerConsentWithdrawal> withdrawAsync(String token) {
        return t.json(Req.post("/v1/speaker-invites/withdraw/" + Req.seg(token)).anon(), SpeakerConsentWithdrawal.class);
    }

    public SpeakerConsentWithdrawal withdraw(String token) {
        return Futures.await(withdrawAsync(token));
    }
}
