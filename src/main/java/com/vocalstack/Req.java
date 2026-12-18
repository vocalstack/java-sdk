package com.vocalstack;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

final class Req {
    final String method;
    final String path;
    final Map<String, @Nullable Object> query = new LinkedHashMap<>();
    final Map<String, String> headers = new LinkedHashMap<>();
    @Nullable Object json;
    boolean hasJson;
    @Nullable Map<String, String> form;
    @Nullable List<Part> parts;
    @Nullable String idempotencyKey;
    boolean anonymous;
    boolean noRetry;
    boolean oauthErrors;

    record Part(String name, @Nullable String fileName, String contentType, byte[] data) {
    }

    Req(String method, String path) {
        this.method = method;
        this.path = path;
    }

    static Req get(String path) {
        return new Req("GET", path);
    }

    static Req post(String path) {
        return new Req("POST", path);
    }

    static Req put(String path) {
        return new Req("PUT", path);
    }

    static Req patch(String path) {
        return new Req("PATCH", path);
    }

    static Req delete(String path) {
        return new Req("DELETE", path);
    }

    Req q(String name, @Nullable Object value) {
        query.put(name, value);
        return this;
    }

    Req q(@Nullable Map<String, ?> values) {
        if (values != null) {
            query.putAll(values);
        }
        return this;
    }

    Req body(@Nullable Object body) {
        this.json = body;
        this.hasJson = true;
        return this;
    }

    Req header(String name, String value) {
        headers.put(name, value);
        return this;
    }

    Req idem(@Nullable RequestOptions opts) {
        if (opts != null && opts.idempotencyKey() != null) {
            this.idempotencyKey = opts.idempotencyKey();
        }
        return this;
    }

    Req anon() {
        this.anonymous = true;
        return this;
    }

    Req anon(boolean yes) {
        this.anonymous = yes;
        return this;
    }

    Req accept(String type) {
        headers.put("accept", type);
        return this;
    }

    Req listener(@Nullable ListenerAccess access) {
        if (access != null) {
            query.put("listenerToken", access.listenerToken());
            query.put("shareCode", access.shareCode());
        }
        return this;
    }

    static String seg(Object segment) {
        return URLEncoder.encode(String.valueOf(segment), StandardCharsets.UTF_8)
                .replace("+", "%20")
                .replace("*", "%2A")
                .replace("%7E", "~");
    }

    static String text(Object v) {
        if (v instanceof Boolean b) {
            return b ? "true" : "false";
        }
        if (v instanceof Double || v instanceof Float) {
            double d = ((Number) v).doubleValue();
            if (Double.isFinite(d)) {
                return BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
            }
        }
        if (v instanceof BigDecimal b) {
            return b.stripTrailingZeros().toPlainString();
        }
        return String.valueOf(v);
    }

    static String encode(Map<String, @Nullable Object> query) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, @Nullable Object> e : query.entrySet()) {
            Object v = e.getValue();
            if (v == null) {
                continue;
            }
            String s = text(v);
            if (s.isEmpty()) {
                continue;
            }
            out.add(URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "=" + URLEncoder.encode(s, StandardCharsets.UTF_8));
        }
        return String.join("&", out);
    }
}
