package com.vocalstack;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

public final class Connect {
    private final Transport t;

    Connect(Transport t) {
        this.t = t;
    }

    public CompletableFuture<Map<String, Object>> tokenAsync(String code, String codeVerifier, String redirectUri) {
        Map<String, String> form = new LinkedHashMap<>();
        form.put("grant_type", "authorization_code");
        form.put("code", code);
        form.put("code_verifier", codeVerifier);
        form.put("redirect_uri", redirectUri);
        Req r = Req.post("/v1/connect/token").anon();
        r.form = form;
        r.noRetry = true;
        r.oauthErrors = true;
        return Futures.map(t.json(r), Json::map);
    }

    public Map<String, Object> token(String code, String codeVerifier, String redirectUri) {
        return Futures.await(tokenAsync(code, codeVerifier, redirectUri));
    }

    public CompletableFuture<Void> revokeAsync() {
        Req r = Req.post("/v1/connect/revoke");
        r.noRetry = true;
        return t.none(r);
    }

    public void revoke() {
        Futures.await(revokeAsync());
    }
}
