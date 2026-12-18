package com.vocalstack;

import com.vocalstack.model.CreateShareLink;
import com.vocalstack.model.ManyIds;
import com.vocalstack.model.ManyResult;
import com.vocalstack.model.Script;
import com.vocalstack.model.ShareLink;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.jspecify.annotations.Nullable;

public abstract class ParentResource<T, U> {
    final Transport t;
    private final String base;
    private final String key;
    private final Class<T> model;

    ParentResource(Transport t, String base, String key, Class<T> model) {
        this.t = t;
        this.base = base;
        this.key = key;
        this.model = model;
    }

    String path(String id) {
        return base + "/" + Req.seg(id);
    }

    String path(String id, String rest) {
        return path(id) + rest;
    }

    String base() {
        return base;
    }

    public CompletableFuture<List<T>> listAsync(String lifecycle) {
        return Pages.all(t, c -> Req.get(base).q("lifecycle", lifecycle).q("cursor", c), key, model);
    }

    public List<T> list(String lifecycle) {
        return Futures.await(listAsync(lifecycle));
    }

    public List<T> list() {
        return list("active");
    }

    public CompletableFuture<T> getAsync(String id) {
        return t.json(Req.get(path(id)), model);
    }

    public T get(String id) {
        return Futures.await(getAsync(id));
    }

    public CompletableFuture<T> updateAsync(String id, U fields) {
        return t.json(Req.patch(path(id)).body(fields), model);
    }

    public T update(String id, U fields) {
        return Futures.await(updateAsync(id, fields));
    }

    public CompletableFuture<T> archiveAsync(String id) {
        return t.json(Req.post(path(id, "/archive")), model);
    }

    public T archive(String id) {
        return Futures.await(archiveAsync(id));
    }

    public CompletableFuture<T> restoreAsync(String id) {
        return t.json(Req.post(path(id, "/restore")), model);
    }

    public T restore(String id) {
        return Futures.await(restoreAsync(id));
    }

    public CompletableFuture<Void> purgeAsync(String id) {
        return t.none(Req.post(path(id, "/purge")));
    }

    public void purge(String id) {
        Futures.await(purgeAsync(id));
    }

    public CompletableFuture<ManyResult> archiveManyAsync(List<String> ids) {
        return t.json(Req.post(base + "/archive").body(new ManyIds(ids)), ManyResult.class);
    }

    public ManyResult archiveMany(List<String> ids) {
        return Futures.await(archiveManyAsync(ids));
    }

    public CompletableFuture<ManyResult> restoreManyAsync(List<String> ids) {
        return t.json(Req.post(base + "/restore").body(new ManyIds(ids)), ManyResult.class);
    }

    public ManyResult restoreMany(List<String> ids) {
        return Futures.await(restoreManyAsync(ids));
    }

    public CompletableFuture<ManyResult> purgeManyAsync(List<String> ids) {
        return t.json(Req.post(base + "/purge").body(new ManyIds(ids)), ManyResult.class);
    }

    public ManyResult purgeMany(List<String> ids) {
        return Futures.await(purgeManyAsync(ids));
    }

    public CompletableFuture<List<ShareLink>> listShareLinksAsync(String id) {
        return Pages.all(t, c -> Req.get(path(id, "/share-links")).q("cursor", c), "links", ShareLink.class);
    }

    public List<ShareLink> listShareLinks(String id) {
        return Futures.await(listShareLinksAsync(id));
    }

    public CompletableFuture<List<Script>> listScriptsAsync(String id) {
        return Futures.map(t.json(Req.get(path(id, "/scripts"))), n -> Pages.many(n, "scripts", Script.class));
    }

    public List<Script> listScripts(String id) {
        return Futures.await(listScriptsAsync(id));
    }

    public CompletableFuture<ShareLink> createShareLinkAsync(String id, CreateShareLink link) {
        return t.json(Req.post(path(id, "/share-links")).body(link), ShareLink.class);
    }

    public ShareLink createShareLink(String id, CreateShareLink link) {
        return Futures.await(createShareLinkAsync(id, link));
    }

    public CompletableFuture<LiveSocket> eventsAsync(String id, @Nullable ListenerAccess access) {
        Req q = new Req("GET", "").listener(access);
        return LiveSocket.open(t, t.wsUrl(path(id, "/events"), q.query), t.authHeaders());
    }

    public LiveSocket events(String id, @Nullable ListenerAccess access) {
        return Futures.await(eventsAsync(id, access));
    }

    public LiveSocket events(String id) {
        return events(id, null);
    }
}
