package com.vocalstack;

import com.vocalstack.model.AppStreamKey;
import com.vocalstack.model.CreateAppStreamKey;
import com.vocalstack.model.CreatedAppStreamKey;
import com.vocalstack.model.RtmpStatus;
import java.util.List;
import java.util.concurrent.CompletableFuture;

public final class Rtmp {
    private final Transport t;

    Rtmp(Transport t) {
        this.t = t;
    }

    public CompletableFuture<RtmpStatus> statusAsync() {
        return t.json(Req.get("/v1/rtmp"), RtmpStatus.class);
    }

    public RtmpStatus status() {
        return Futures.await(statusAsync());
    }

    public CompletableFuture<CreatedAppStreamKey> createKeyAsync(String name) {
        return t.json(Req.post("/v1/rtmp/keys").body(new CreateAppStreamKey(name)), CreatedAppStreamKey.class);
    }

    public CreatedAppStreamKey createKey(String name) {
        return Futures.await(createKeyAsync(name));
    }

    public CompletableFuture<List<AppStreamKey>> listKeysAsync() {
        return Pages.all(t, c -> Req.get("/v1/rtmp/keys").q("cursor", c), "keys", AppStreamKey.class);
    }

    public List<AppStreamKey> listKeys() {
        return Futures.await(listKeysAsync());
    }

    public CompletableFuture<Void> deleteKeyAsync(String id) {
        return t.none(Req.delete("/v1/rtmp/keys/" + Req.seg(id)));
    }

    public void deleteKey(String id) {
        Futures.await(deleteKeyAsync(id));
    }
}
