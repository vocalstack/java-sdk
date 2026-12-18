package com.vocalstack;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

public final class Me {
    private final Transport t;

    Me(Transport t) {
        this.t = t;
    }

    public CompletableFuture<Map<String, Object>> getAsync() {
        return Futures.map(t.json(Req.get("/v1/me")), Json::map);
    }

    public Map<String, Object> get() {
        return Futures.await(getAsync());
    }
}
