package com.vocalstack;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;

final class Pages {
    private Pages() {
    }

    static <T> CompletableFuture<List<T>> all(Transport t, Function<@Nullable String, Req> page, String key, Class<T> type) {
        CompletableFuture<List<T>> out = new CompletableFuture<>();
        List<T> items = new ArrayList<>();
        next(t, page, key, type, null, items, out);
        return out;
    }

    private static <T> void next(Transport t, Function<@Nullable String, Req> page, String key, Class<T> type, @Nullable String cursor, List<T> items, CompletableFuture<List<T>> out) {
        if (out.isDone()) {
            return;
        }
        CompletableFuture<@Nullable JsonNode> f = t.json(page.apply(cursor));
        out.whenComplete((v, e) -> {
            if (out.isCancelled()) {
                f.cancel(true);
            }
        });
        f.whenComplete((node, err) -> {
            if (err != null) {
                out.completeExceptionally(Futures.unwrap(err));
                return;
            }
            try {
                JsonNode list = node == null ? null : node.get(key);
                if (list != null && list.isArray()) {
                    for (JsonNode x : list) {
                        items.add(Json.convert(x, type));
                    }
                }
                JsonNode c = node == null ? null : node.get("nextCursor");
                String nc = c != null && c.isTextual() && !c.asText().isEmpty() ? c.asText() : null;
                if (nc == null) {
                    out.complete(items);
                } else {
                    next(t, page, key, type, nc, items, out);
                }
            } catch (RuntimeException e) {
                out.completeExceptionally(e);
            }
        });
    }

    static <T> List<T> many(@Nullable JsonNode node, String key, Class<T> type) {
        List<T> out = new ArrayList<>();
        JsonNode list = node == null ? null : node.get(key);
        if (list != null && list.isArray()) {
            for (JsonNode x : list) {
                out.add(Json.convert(x, type));
            }
        }
        return out;
    }

    static <T> List<T> array(@Nullable JsonNode node, Class<T> type) {
        List<T> out = new ArrayList<>();
        if (node != null && node.isArray()) {
            for (JsonNode x : node) {
                out.add(Json.convert(x, type));
            }
        }
        return out;
    }
}
