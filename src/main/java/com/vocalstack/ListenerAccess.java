package com.vocalstack;

import org.jspecify.annotations.Nullable;

public record ListenerAccess(@Nullable String listenerToken, @Nullable String shareCode) {
    public static ListenerAccess listenerToken(String token) {
        return new ListenerAccess(token, null);
    }

    public static ListenerAccess shareCode(String code) {
        return new ListenerAccess(null, code);
    }
}
