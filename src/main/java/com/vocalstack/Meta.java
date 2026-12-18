package com.vocalstack;

import com.vocalstack.model.ClientPolicy;
import com.vocalstack.model.Health;
import com.vocalstack.model.ServiceStatus;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

public final class Meta {
    private final Transport t;

    Meta(Transport t) {
        this.t = t;
    }

    public CompletableFuture<Health> healthAsync() {
        return t.json(Req.get("/v1/health"), Health.class);
    }

    public Health health() {
        return Futures.await(healthAsync());
    }

    public CompletableFuture<ServiceStatus> statusAsync() {
        return t.json(Req.get("/v1/status"), ServiceStatus.class);
    }

    public ServiceStatus status() {
        return Futures.await(statusAsync());
    }

    public CompletableFuture<Map<String, Object>> openapiAsync() {
        return Futures.map(t.json(Req.get("/v1/openapi.json")), Json::map);
    }

    public Map<String, Object> openapi() {
        return Futures.await(openapiAsync());
    }

    public CompletableFuture<ClientPolicy> clientPolicyAsync(String client) {
        return t.json(Req.get("/v1/clients/" + Req.seg(client)), ClientPolicy.class);
    }

    public ClientPolicy clientPolicy(String client) {
        return Futures.await(clientPolicyAsync(client));
    }
}
