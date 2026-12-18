package com.vocalstack;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.util.Map;
import org.jspecify.annotations.Nullable;

final class Json {
    static final ObjectMapper MAPPER = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            .disable(SerializationFeature.FAIL_ON_EMPTY_BEANS)
            .serializationInclusion(JsonInclude.Include.NON_NULL)
            .build();

    static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {};

    private Json() {
    }

    static String write(@Nullable Object value) {
        try {
            return MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("could not write JSON: " + e.getOriginalMessage(), e);
        }
    }

    static ObjectNode tree(@Nullable Object value) {
        JsonNode n = value == null ? MAPPER.createObjectNode() : MAPPER.valueToTree(value);
        if (n instanceof ObjectNode o) {
            return o;
        }
        throw new IllegalArgumentException("a request body must be a JSON object");
    }

    static JsonNode read(byte[] body) throws IOException {
        return MAPPER.readTree(body);
    }

    static <T> T convert(@Nullable JsonNode node, Class<T> type) {
        try {
            return MAPPER.treeToValue(node == null ? MAPPER.nullNode() : node, type);
        } catch (JsonProcessingException e) {
            throw new VocalStackException("internal", "the API answered with JSON this SDK cannot read: " + e.getOriginalMessage(), false, null, null, null, null, e);
        }
    }

    static Map<String, Object> map(@Nullable JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return new java.util.LinkedHashMap<>();
        }
        return MAPPER.convertValue(node, MAP);
    }
}
