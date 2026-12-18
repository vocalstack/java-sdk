package com.vocalstack;

import com.fasterxml.jackson.databind.JsonNode;
import com.vocalstack.model.ServerFrame;
import com.vocalstack.model.SubscriberFrame;
import java.io.IOException;
import java.util.Map;
import org.jspecify.annotations.Nullable;

public final class Frames {
    private Frames() {
    }

    public static @Nullable ServerFrame parseServerFrame(String text) {
        JsonNode raw = tree(text);
        if (raw == null) {
            return null;
        }
        String type = raw.get("type").asText();
        if (!ServerFrame.TAGS.contains(type)) {
            return null;
        }
        try {
            return Json.MAPPER.treeToValue(raw, ServerFrame.class);
        } catch (IOException | RuntimeException e) {
            return new ServerFrame.Other(type, Json.map(raw));
        }
    }

    public static @Nullable SubscriberFrame parseSubscriberFrame(String text) {
        JsonNode raw = tree(text);
        if (raw == null) {
            return null;
        }
        String type = raw.get("type").asText();
        if (!SubscriberFrame.TAGS.contains(type)) {
            return null;
        }
        try {
            return Json.MAPPER.treeToValue(raw, SubscriberFrame.class);
        } catch (IOException | RuntimeException e) {
            return new SubscriberFrame.Other(type, Json.map(raw));
        }
    }

    public static Map<String, Object> parseJson(String text) {
        JsonNode raw;
        try {
            raw = Json.MAPPER.readTree(text);
        } catch (IOException e) {
            throw new VocalStackException("internal", "a frame that is not JSON: " + e.getMessage());
        }
        return Json.map(raw);
    }

    public static String toJson(Object value) {
        return Json.write(value);
    }

    static @Nullable JsonNode tree(String text) {
        JsonNode raw;
        try {
            raw = Json.MAPPER.readTree(text);
        } catch (IOException e) {
            return null;
        }
        if (raw == null || !raw.isObject() || !raw.path("type").isTextual()) {
            return null;
        }
        return raw;
    }
}
