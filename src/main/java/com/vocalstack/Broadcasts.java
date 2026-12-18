package com.vocalstack;

import com.vocalstack.model.AudioSourceCheck;
import com.vocalstack.model.Broadcast;
import com.vocalstack.model.CreateAudioSource;
import com.vocalstack.model.CreateBroadcast;
import com.vocalstack.model.PublishGrant;
import com.vocalstack.model.StartLiveTranscription;
import com.vocalstack.model.UpdateBroadcast;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

public final class Broadcasts extends ParentResource<Broadcast, UpdateBroadcast> {
    Broadcasts(Transport t) {
        super(t, "/v1/broadcasts", "broadcasts", Broadcast.class);
    }

    public CompletableFuture<Broadcast> createAsync(CreateBroadcast broadcast, @Nullable RequestOptions request) {
        return t.json(Req.post(base()).body(broadcast).idem(request), Broadcast.class);
    }

    public Broadcast create(CreateBroadcast broadcast, @Nullable RequestOptions request) {
        return Futures.await(createAsync(broadcast, request));
    }

    public Broadcast create(CreateBroadcast broadcast) {
        return create(broadcast, null);
    }

    public CompletableFuture<PublishGrant> recordAsync(String id, @Nullable StartLiveTranscription options, @Nullable RequestOptions request) {
        Object body = options == null ? StartLiveTranscription.builder().build() : options;
        return t.json(Req.post(path(id, "/record")).body(body).idem(request), PublishGrant.class);
    }

    public PublishGrant record(String id, @Nullable StartLiveTranscription options, @Nullable RequestOptions request) {
        return Futures.await(recordAsync(id, options, request));
    }

    public PublishGrant record(String id) {
        return record(id, null, null);
    }

    public CompletableFuture<Broadcast> addAudioSourceAsync(String id, CreateAudioSource source) {
        return t.json(Req.post(path(id, "/audio-sources")).body(source), Broadcast.class);
    }

    public Broadcast addAudioSource(String id, CreateAudioSource source) {
        return Futures.await(addAudioSourceAsync(id, source));
    }

    public CompletableFuture<Broadcast> removeAudioSourceAsync(String id, String sourceId) {
        return t.json(Req.delete(path(id, "/audio-sources/" + Req.seg(sourceId))), Broadcast.class);
    }

    public Broadcast removeAudioSource(String id, String sourceId) {
        return Futures.await(removeAudioSourceAsync(id, sourceId));
    }

    public CompletableFuture<AudioSourceCheck> checkAudioSourceAsync(String id, String sourceId, boolean fresh) {
        return t.json(Req.get(path(id, "/audio-sources/" + Req.seg(sourceId) + "/check")).q("fresh", fresh ? Boolean.TRUE : null), AudioSourceCheck.class);
    }

    public AudioSourceCheck checkAudioSource(String id, String sourceId, boolean fresh) {
        return Futures.await(checkAudioSourceAsync(id, sourceId, fresh));
    }

    public AudioSourceCheck checkAudioSource(String id, String sourceId) {
        return checkAudioSource(id, sourceId, false);
    }
}
