package com.vocalstack;

import com.vocalstack.model.NotionDestination;
import com.vocalstack.model.NotionSend;
import com.vocalstack.model.NotionSendOptions;
import com.vocalstack.model.NotionSendRequest;
import com.vocalstack.model.NotionSendStatus;
import com.vocalstack.model.NotionStatus;
import com.vocalstack.model.NotionTarget;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

public final class Notion {
    private final Transport t;

    Notion(Transport t) {
        this.t = t;
    }

    public CompletableFuture<NotionStatus> statusAsync() {
        return t.json(Req.get("/v1/notion"), NotionStatus.class);
    }

    public NotionStatus status() {
        return Futures.await(statusAsync());
    }

    public CompletableFuture<List<NotionDestination>> destinationsAsync(@Nullable String q) {
        return Futures.map(t.json(Req.get("/v1/notion/destinations").q("q", q)), n -> Pages.many(n, "destinations", NotionDestination.class));
    }

    public List<NotionDestination> destinations(@Nullable String q) {
        return Futures.await(destinationsAsync(q));
    }

    public List<NotionDestination> destinations() {
        return destinations(null);
    }

    public CompletableFuture<NotionSend> sendAsync(String transcriptionId, NotionTarget target, @Nullable NotionSendOptions options) {
        NotionSendRequest body = new NotionSendRequest(options, target);
        return t.json(Req.post("/v1/transcriptions/" + Req.seg(transcriptionId) + "/notion").body(body), NotionSend.class);
    }

    public NotionSend send(String transcriptionId, NotionTarget target, @Nullable NotionSendOptions options) {
        return Futures.await(sendAsync(transcriptionId, target, options));
    }

    public NotionSend send(String transcriptionId, NotionTarget target) {
        return send(transcriptionId, target, null);
    }

    public CompletableFuture<NotionSendStatus> sendStatusAsync(String transcriptionId) {
        return t.json(Req.get("/v1/transcriptions/" + Req.seg(transcriptionId) + "/notion"), NotionSendStatus.class);
    }

    public NotionSendStatus sendStatus(String transcriptionId) {
        return Futures.await(sendStatusAsync(transcriptionId));
    }
}
