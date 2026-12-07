package io.mioasis.document.model;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;

public final class Json {
    public static final ObjectMapper M = new ObjectMapper();

    private Json() {
    }

    public static ObjectNode object() {
        return M.createObjectNode();
    }

    public static JsonNode get(JsonNode n, String k) {
        return n == null ? MissingNode.getInstance() : n.path(k);
    }

    public static String str(JsonNode n, String key, String fallback) {
        JsonNode x = get(n, key);
        return x.isMissingNode() || x.isNull() ? fallback : x.asText();
    }

    public static String text(JsonNode n) {
        return n == null || n.isNull() ? "" : n.asText();
    }
}
