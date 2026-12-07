package io.mioasis.document.model;

import com.fasterxml.jackson.databind.JsonNode;

public record DocumentModel(String schemaVersion, JsonNode canvas, JsonNode root, JsonNode assets) {
    public DocumentModel {
        if (!"0.3".equals(schemaVersion))
            throw new IllegalArgumentException("DM_VERSION_UNSUPPORTED: " + schemaVersion);
    }
}
