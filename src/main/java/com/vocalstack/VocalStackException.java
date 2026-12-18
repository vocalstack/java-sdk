package com.vocalstack;

import java.time.Duration;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;

public class VocalStackException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final String code;
    private final boolean retryable;
    private final @Nullable Integer status;
    private final transient @Nullable Object details;
    private final Map<String, List<String>> headers;
    private final @Nullable String body;

    public VocalStackException(String code, String message) {
        this(code, message, false, null, null, null, null, null);
    }

    public VocalStackException(String code, String message, boolean retryable) {
        this(code, message, retryable, null, null, null, null, null);
    }

    public VocalStackException(
            String code,
            String message,
            boolean retryable,
            @Nullable Integer status,
            @Nullable Object details,
            @Nullable Map<String, List<String>> headers,
            @Nullable String body,
            @Nullable Throwable cause) {
        super(message, cause);
        this.code = code;
        this.retryable = retryable;
        this.status = status;
        this.details = details;
        TreeMap<String, List<String>> h = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        if (headers != null) {
            h.putAll(headers);
        }
        this.headers = java.util.Collections.unmodifiableMap(h);
        this.body = body;
    }

    public String code() {
        return code;
    }

    public boolean retryable() {
        return retryable;
    }

    public @Nullable Integer status() {
        return status;
    }

    public @Nullable Object details() {
        return details;
    }

    public Map<String, List<String>> headers() {
        return headers;
    }

    public @Nullable String header(String name) {
        List<String> v = headers.get(name);
        return v == null || v.isEmpty() ? null : v.get(0);
    }

    public @Nullable String body() {
        return body;
    }

    public @Nullable Duration retryAfter() {
        Double s = retryAfterSeconds();
        return s == null ? null : Duration.ofMillis(Math.round(s * 1000));
    }

    public @Nullable Double retryAfterSeconds() {
        String v = header("retry-after");
        if (v == null || v.isBlank()) {
            return null;
        }
        try {
            double d = Double.parseDouble(v.trim());
            if (Double.isFinite(d)) {
                return d;
            }
            return null;
        } catch (NumberFormatException ignored) {
        }
        try {
            ZonedDateTime at = ZonedDateTime.parse(v.trim(), DateTimeFormatter.RFC_1123_DATE_TIME);
            double s = (at.toInstant().toEpochMilli() - System.currentTimeMillis()) / 1000.0;
            return Math.max(0.0, s);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    @Override
    public String toString() {
        return String.format(
                Locale.ROOT,
                "VocalStackException(code=%s, message=%s, retryable=%s, status=%s, details=%s)",
                code,
                getMessage(),
                retryable,
                status,
                details);
    }
}
