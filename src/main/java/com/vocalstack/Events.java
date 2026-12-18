package com.vocalstack;

import java.util.concurrent.CompletableFuture;

public final class Events {
    private final Transport t;

    Events(Transport t) {
        this.t = t;
    }

    public CompletableFuture<LiveSocket> accountAsync() {
        return LiveSocket.open(t, t.wsUrl("/v1/events", null), t.authHeaders());
    }

    public LiveSocket account() {
        return Futures.await(accountAsync());
    }
}
