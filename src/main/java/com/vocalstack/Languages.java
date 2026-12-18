package com.vocalstack;

import com.vocalstack.model.LanguageLists;
import java.util.concurrent.CompletableFuture;

public final class Languages {
    private final Transport t;

    Languages(Transport t) {
        this.t = t;
    }

    public CompletableFuture<LanguageLists> listAsync() {
        return t.json(Req.get("/v1/languages"), LanguageLists.class);
    }

    public LanguageLists list() {
        return Futures.await(listAsync());
    }
}
