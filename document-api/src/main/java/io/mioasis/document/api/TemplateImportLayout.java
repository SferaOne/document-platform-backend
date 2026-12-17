package io.mioasis.document.api;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.mioasis.document.model.Json;

final class TemplateImportLayout {
    private TemplateImportLayout() {}

    static ObjectNode payload() {
        ObjectNode payload = Json.object().put("format", "json");
        payload.putObject("layout").put("type", "section").putArray("children");
        return payload;
    }

    static ArrayNode children(ObjectNode payload) {
        return (ArrayNode) payload.path("layout").path("children");
    }

    static ObjectNode paragraph(String value) {
        ObjectNode paragraph = Json.object().put("type", "paragraph");
        paragraph.putArray("content").addObject().put("value", value);
        return paragraph;
    }

    static ObjectNode table(ArrayNode blocks) {
        ObjectNode table = blocks.addObject().put("type", "table");
        table.putObject("format").put("widthMode", "fill");
        return table;
    }

    static IllegalArgumentException tooManyBlocks() {
        return new IllegalArgumentException("IMPORT_LAYOUT_TOO_LARGE: Сократите число строк, ячеек или блоков файла.");
    }
}
