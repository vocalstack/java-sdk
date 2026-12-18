package com.vocalstack;

import org.jspecify.annotations.Nullable;

public record RequestOptions(@Nullable String idempotencyKey) {
    public static RequestOptions idempotencyKey(String key) {
        return new RequestOptions(key);
    }
}
