package io.mioasis.document.api.templates;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.mioasis.document.model.Json;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/** Canonical JSON Layout and the fingerprint of its generated text projection. */
public final class TemplateJsonOrigin {
    public static final String FIELD = "jsonOrigin";
    private static final List<String> MODEL_FIELDS = List.of("layout", "canvas", "style", "resources");
    private static final List<String> SHARED_FIELDS = List.of("data", "meta", "assets");

    private TemplateJsonOrigin() {}

    public static void attach(ObjectNode text, JsonNode canonical) {
        var origin = text.putObject(FIELD);
        var model = origin.putObject("model");
        copyFields(canonical, model, MODEL_FIELDS);
        origin.put("sourceSha256", hash(text.path("source").asText()));
    }

    public static ObjectNode restore(JsonNode text) {
        var json = Json.object().put("format", TemplateFormat.JSON.id());
        copyFields(text.path(FIELD).path("model"), json, MODEL_FIELDS);
        copyFields(text, json, SHARED_FIELDS);
        return json;
    }

    public static void validate(JsonNode text) {
        if (!text.has(FIELD)) return;
        var origin = text.path(FIELD);
        if (!origin.path("model").isObject() ||
            !origin.path("sourceSha256").asText().matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("TEMPLATE_JSON_ORIGIN_INVALID: expected a JSON model and source fingerprint");
        }
        TemplateService.validatePayload(restore(text));
    }

    public static boolean hasTextEdits(JsonNode text) {
        return !text.path("resources").isEmpty() ||
            !hash(text.path("source").asText()).equals(text.path(FIELD).path("sourceSha256").asText());
    }

    private static void copyFields(JsonNode source, ObjectNode target, List<String> fields) {
        for (String key : fields) if (source.has(key)) target.set(key, source.get(key).deepCopy());
    }

    private static String hash(String source) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(source.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException(error);
        }
    }
}
