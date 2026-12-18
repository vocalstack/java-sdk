package com.vocalstack;

import com.vocalstack.model.ShareLink;
import com.vocalstack.model.SharedTranscript;
import com.vocalstack.model.UpdateShareLink;
import java.util.concurrent.CompletableFuture;

public final class ShareLinks {
    private final Transport t;

    ShareLinks(Transport t) {
        this.t = t;
    }

    public CompletableFuture<SharedTranscript> openAsync(String code) {
        return t.json(Req.get("/v1/shares/" + Req.seg(code)).anon(), SharedTranscript.class);
    }

    public SharedTranscript open(String code) {
        return Futures.await(openAsync(code));
    }

    public CompletableFuture<ShareLink> updateAsync(String id, UpdateShareLink fields) {
        return t.json(Req.patch("/v1/share-links/" + Req.seg(id)).body(fields), ShareLink.class);
    }

    public ShareLink update(String id, UpdateShareLink fields) {
        return Futures.await(updateAsync(id, fields));
    }

    public CompletableFuture<ShareLink> revokeAsync(String id) {
        return t.json(Req.delete("/v1/share-links/" + Req.seg(id)), ShareLink.class);
    }

    public ShareLink revoke(String id) {
        return Futures.await(revokeAsync(id));
    }
}
