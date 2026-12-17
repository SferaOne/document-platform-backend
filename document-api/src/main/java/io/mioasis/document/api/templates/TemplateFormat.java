package io.mioasis.document.api.templates;

import com.fasterxml.jackson.databind.JsonNode;

public enum TemplateFormat {
    JSON("json"), PMD("pmd"), TYPST("typst");

    private final String id;

    TemplateFormat(String id) { this.id = id; }

    public String id() { return id; }

    public String extension() { return this == TYPST ? "typ" : id; }

    public static TemplateFormat from(JsonNode payload) {
        if (payload == null || !payload.has("format")) return JSON;
        return parse(payload.path("format").asText());
    }

    public static TemplateFormat parse(String value) {
        return switch (value) {
            case "json" -> JSON;
            case "pmd" -> PMD;
            case "typst" -> TYPST;
            default -> throw new IllegalArgumentException("TEMPLATE_FORMAT_UNSUPPORTED: use json, pmd or typst");
        };
    }
}
