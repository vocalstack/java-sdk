package com.vocalstack;

import com.vocalstack.model.Correction;
import java.util.concurrent.CompletableFuture;

public final class Corrections {
    private final Transport t;

    Corrections(Transport t) {
        this.t = t;
    }

    public CompletableFuture<Correction> revertAsync(String correctionId) {
        return t.json(Req.post("/v1/corrections/" + Req.seg(correctionId) + "/revert"), Correction.class);
    }

    public Correction revert(String correctionId) {
        return Futures.await(revertAsync(correctionId));
    }
}
