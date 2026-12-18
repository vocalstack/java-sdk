package com.vocalstack;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

final class Transport {
    static final double UNAVAILABLE_WAIT_S = 2.0;

    final String baseUrl;
    final HttpClient http;
    final boolean ownHttp;
    final @Nullable String apiKey;
    final @Nullable Supplier<@Nullable String> token;
    final @Nullable String actingPrincipal;
    final @Nullable String deviceId;
    final int maxRetries;
    final Duration timeout;

    Transport(
            @Nullable String baseUrl,
            @Nullable String apiKey,
            @Nullable Supplier<@Nullable String> token,
            @Nullable HttpClient http,
            @Nullable String actingPrincipal,
            @Nullable String deviceId,
            int maxRetries,
            Duration timeout) {
        String b = baseUrl == null || baseUrl.isBlank() ? VocalStack.DEFAULT_BASE_URL : baseUrl;
        while (b.endsWith("/")) {
            b = b.substring(0, b.length() - 1);
        }
        this.baseUrl = b;
        this.apiKey = apiKey;
        this.token = token;
        this.ownHttp = http == null;
        this.http = http != null ? http : HttpClient.newBuilder()
                .version(b.startsWith("https:") ? HttpClient.Version.HTTP_2 : HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(30))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        this.actingPrincipal = actingPrincipal;
        this.deviceId = deviceId;
        this.maxRetries = maxRetries;
        this.timeout = timeout;
    }

    @Nullable String bearer() {
        if (apiKey != null && !apiKey.isEmpty()) {
            return apiKey;
        }
        if (token == null) {
            return null;
        }
        String t = token.get();
        return t == null || t.isEmpty() ? null : t;
    }

    Map<String, String> authHeaders() {
        String key = bearer();
        Map<String, String> h = new LinkedHashMap<>();
        if (key != null) {
            h.put("Authorization", "Bearer " + key);
        }
        return h;
    }

    String url(String path) {
        return baseUrl + path;
    }

    String wsUrl(String path, @Nullable Map<String, @Nullable Object> query) {
        String base = baseUrl.startsWith("http") ? "ws" + baseUrl.substring(4) : baseUrl;
        String q = query == null ? "" : Req.encode(query);
        return base + path + (q.isEmpty() ? "" : "?" + q);
    }

    static boolean retries(int status, String code, String method, @Nullable String idempotencyKey) {
        if (status == 429) {
            return true;
        }
        if (status != 503 || !"unavailable".equals(code)) {
            return false;
        }
        String m = method.toUpperCase(java.util.Locale.ROOT);
        return m.equals("GET") || m.equals("HEAD") || m.equals("DELETE") || (idempotencyKey != null && !idempotencyKey.isEmpty());
    }

    private HttpRequest build(Req r) {
        String q = Req.encode(r.query);
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(url(r.path) + (q.isEmpty() ? "" : "?" + q))).timeout(timeout);
        b.header("accept", "application/json");
        for (Map.Entry<String, String> e : r.headers.entrySet()) {
            b.setHeader(e.getKey(), e.getValue());
        }
        String key = r.anonymous ? null : bearer();
        if (key != null) {
            b.header("authorization", "Bearer " + key);
        }
        if (actingPrincipal != null && !actingPrincipal.isEmpty()) {
            b.header("x-acting-principal", actingPrincipal);
        }
        if (deviceId != null && !deviceId.isEmpty()) {
            b.header("x-device-id", deviceId);
        }
        if (r.idempotencyKey != null && !r.idempotencyKey.isEmpty()) {
            b.header("idempotency-key", r.idempotencyKey);
        }
        HttpRequest.BodyPublisher body = HttpRequest.BodyPublishers.noBody();
        if (r.hasJson && r.json != null) {
            b.header("content-type", "application/json");
            body = HttpRequest.BodyPublishers.ofString(Json.write(r.json));
        } else if (r.form != null) {
            List<String> pairs = new ArrayList<>();
            for (Map.Entry<String, String> e : r.form.entrySet()) {
                pairs.add(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8));
            }
            b.header("content-type", "application/x-www-form-urlencoded");
            body = HttpRequest.BodyPublishers.ofString(String.join("&", pairs));
        } else if (r.parts != null) {
            String boundary = "vocalstack-" + UUID.randomUUID().toString().replace("-", "");
            b.header("content-type", "multipart/form-data; boundary=" + boundary);
            body = HttpRequest.BodyPublishers.ofByteArray(multipart(boundary, r.parts));
        }
        b.method(r.method, body);
        return b.build();
    }

    private static byte[] multipart(String boundary, List<Req.Part> parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (Req.Part p : parts) {
            StringBuilder h = new StringBuilder();
            h.append("--").append(boundary).append("\r\n");
            h.append("Content-Disposition: form-data; name=\"").append(quote(p.name())).append('"');
            if (p.fileName() != null) {
                h.append("; filename=\"").append(quote(p.fileName())).append('"');
            }
            h.append("\r\nContent-Type: ").append(p.contentType()).append("\r\n\r\n");
            out.writeBytes(h.toString().getBytes(StandardCharsets.UTF_8));
            out.writeBytes(p.data());
            out.writeBytes("\r\n".getBytes(StandardCharsets.UTF_8));
        }
        out.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return out.toByteArray();
    }

    private static String quote(String s) {
        return s.replace("\\", "\\\\").replace("\"", "%22").replace("\r", "%0D").replace("\n", "%0A");
    }

    CompletableFuture<HttpResponse<byte[]>> raw(Req r) {
        CompletableFuture<HttpResponse<byte[]>> out = new CompletableFuture<>();
        HttpRequest request;
        try {
            request = build(r);
        } catch (RuntimeException e) {
            out.completeExceptionally(e);
            return out;
        }
        attempt(r, request, 0, out);
        return out;
    }

    private void attempt(Req r, HttpRequest request, int n, CompletableFuture<HttpResponse<byte[]>> out) {
        if (out.isDone()) {
            return;
        }
        CompletableFuture<HttpResponse<byte[]>> f = http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        out.whenComplete((v, e) -> {
            if (out.isCancelled()) {
                f.cancel(true);
            }
        });
        f.whenComplete((resp, err) -> {
            if (out.isDone()) {
                return;
            }
            if (err != null) {
                Throwable t = Futures.unwrap(err);
                if (t instanceof java.util.concurrent.CancellationException) {
                    out.cancel(true);
                    return;
                }
                out.completeExceptionally(new VocalStackException("unavailable", "could not reach the VocalStack API", true, null, null, null, null, t));
                return;
            }
            if (resp.statusCode() < 400) {
                out.complete(resp);
                return;
            }
            VocalStackException e = r.oauthErrors ? fromOauth(resp) : fromEnvelope(resp);
            if (!r.noRetry && n < maxRetries && retries(resp.statusCode(), e.code(), r.method, r.idempotencyKey)) {
                Double wait = e.retryAfterSeconds();
                if (wait == null && "unavailable".equals(e.code())) {
                    wait = UNAVAILABLE_WAIT_S;
                }
                if (wait != null && wait <= 60) {
                    long ms = Math.max(0, Math.round(wait * 1000));
                    CompletableFuture.delayedExecutor(ms, TimeUnit.MILLISECONDS).execute(() -> attempt(r, request, n + 1, out));
                    return;
                }
            }
            out.completeExceptionally(e);
        });
    }

    CompletableFuture<@Nullable JsonNode> json(Req r) {
        return Futures.map(raw(r), resp -> {
            if (resp.statusCode() >= 300 && resp.statusCode() < 400) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("location", resp.headers().firstValue("location").orElse(null));
                return Json.MAPPER.valueToTree(m);
            }
            byte[] body = resp.body();
            if (body == null || body.length == 0) {
                return null;
            }
            try {
                return Json.read(body);
            } catch (IOException ex) {
                throw new VocalStackException("internal", "the API answered with a body that is not JSON", false, resp.statusCode(), null, resp.headers().map(), new String(body, StandardCharsets.UTF_8), ex);
            }
        });
    }

    <T> CompletableFuture<T> json(Req r, Class<T> type) {
        return Futures.map(json(r), node -> Json.convert(node, type));
    }

    CompletableFuture<Void> none(Req r) {
        return Futures.map(json(r), node -> null);
    }

    CompletableFuture<byte[]> bytes(Req r) {
        if (!r.headers.containsKey("accept")) {
            r.accept("*/*");
        }
        return Futures.map(raw(r), HttpResponse::body);
    }

    static VocalStackException fromEnvelope(HttpResponse<byte[]> resp) {
        String text = resp.body() == null ? "" : new String(resp.body(), StandardCharsets.UTF_8);
        return fromEnvelope(text, resp.statusCode(), resp.headers().map());
    }

    static VocalStackException fromEnvelope(@Nullable String text, @Nullable Integer status, @Nullable Map<String, List<String>> headers) {
        JsonNode body = null;
        if (text != null && !text.isEmpty()) {
            try {
                body = Json.MAPPER.readTree(text);
            } catch (IOException ignored) {
            }
        }
        if (body != null && body.isObject() && body.path("code").isTextual()) {
            String code = body.get("code").asText();
            JsonNode data = body.path("data");
            boolean retryable = data.path("retryable").asBoolean(false);
            Object details = data.has("details") && !data.get("details").isNull() ? Json.MAPPER.convertValue(data.get("details"), Object.class) : null;
            String message = body.path("message").isTextual() ? body.get("message").asText() : code;
            return new VocalStackException(code, message, retryable, status, details, headers, text, null);
        }
        return new VocalStackException("internal", "unexpected error (status " + status + ")", false, status, null, headers, text, null);
    }

    static VocalStackException fromOauth(HttpResponse<byte[]> resp) {
        String text = resp.body() == null ? "" : new String(resp.body(), StandardCharsets.UTF_8);
        if (resp.statusCode() == 400) {
            try {
                JsonNode body = Json.MAPPER.readTree(text);
                if (body != null && body.path("error").isTextual()) {
                    String error = body.get("error").asText();
                    String desc = body.path("error_description").isTextual() && !body.get("error_description").asText().isEmpty() ? body.get("error_description").asText() : error;
                    return new VocalStackException(error, desc, false, 400, null, resp.headers().map(), text, null);
                }
            } catch (IOException ignored) {
            }
        }
        return fromEnvelope(text, resp.statusCode(), resp.headers().map());
    }
}
