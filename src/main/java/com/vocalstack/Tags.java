package com.vocalstack;

import com.vocalstack.model.CreateTag;
import com.vocalstack.model.Tag;
import com.vocalstack.model.TagTranscriptions;
import com.vocalstack.model.UpdateTag;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

public final class Tags {
    private final Transport t;

    Tags(Transport t) {
        this.t = t;
    }

    public CompletableFuture<List<Tag>> listAsync() {
        return Pages.all(t, c -> Req.get("/v1/tags").q("cursor", c), "tags", Tag.class);
    }

    public List<Tag> list() {
        return Futures.await(listAsync());
    }

    public CompletableFuture<Tag> createAsync(CreateTag tag) {
        return t.json(Req.post("/v1/tags").body(tag), Tag.class);
    }

    public Tag create(CreateTag tag) {
        return Futures.await(createAsync(tag));
    }

    public Tag create(String name) {
        return create(CreateTag.builder().name(name).build());
    }

    public CompletableFuture<Tag> updateAsync(String id, UpdateTag fields) {
        return t.json(Req.patch("/v1/tags/" + Req.seg(id)).body(fields), Tag.class);
    }

    public Tag update(String id, UpdateTag fields) {
        return Futures.await(updateAsync(id, fields));
    }

    public CompletableFuture<Void> deleteAsync(String id) {
        return t.none(Req.delete("/v1/tags/" + Req.seg(id)));
    }

    public void delete(String id) {
        Futures.await(deleteAsync(id));
    }

    public CompletableFuture<Tag> tagTranscriptionsAsync(String id, @Nullable List<String> add, @Nullable List<String> remove) {
        TagTranscriptions body = new TagTranscriptions(add == null ? List.of() : add, remove == null ? List.of() : remove);
        return t.json(Req.post("/v1/tags/" + Req.seg(id) + "/transcriptions").body(body), Tag.class);
    }

    public Tag tagTranscriptions(String id, @Nullable List<String> add, @Nullable List<String> remove) {
        return Futures.await(tagTranscriptionsAsync(id, add, remove));
    }
}
