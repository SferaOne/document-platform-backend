package io.mioasis.document.composition;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import io.mioasis.document.model.*;

import java.util.*;

public final class Composer {
    public DocumentModel compose(JsonNode layout, JsonNode style, JsonNode canvas, JsonNode assets) {
        if (layout == null || !layout.isObject()) throw new IllegalArgumentException("SCHEMA_INVALID: root");
        return new DocumentModel("0.3", CanvasGeometry.from(canvas).normalized(canvas), walk(layout, "/root"), assets == null ? Json.object() : assets);
    }

    private JsonNode walk(JsonNode source, String path) {
        ObjectNode out = ((ObjectNode) source).deepCopy();
        String type = Json.str(out, "type", "");
        if (!Set.of("section", "container", "paragraph", "table", "list", "image").contains(type))
            throw new IllegalArgumentException("UNKNOWN_COMPONENT_TYPE: " + type);
        if (!out.has("id")) out.put("id", path);
        if (out.has("geometry")) for (String key : List.of("absolute", "x", "y", "height", "overflow", "display"))
            if (out.path("geometry").has(key)) throw new IllegalArgumentException("UNSUPPORTED_GEOMETRY: " + key);
        if (type.equals("paragraph")) {
            JsonNode content = out.path("content");
            if (!content.isArray()) throw new IllegalArgumentException("SCHEMA_INVALID: paragraph.content");
            for (JsonNode run : content)
                if (!run.has("value") && !run.has("field")) throw new IllegalArgumentException("SCHEMA_INVALID: run");
            out.set("runs", content);
            out.remove("content");
        }
        if (out.path("children").isArray()) {
            ArrayNode children = Json.M.createArrayNode();
            int i = 0;
            for (JsonNode n : out.path("children")) children.add(walk(n, path + "/children/" + (i++)));
            out.set("children", children);
        }
        if (type.equals("list") && out.path("items").isArray()) {
            ArrayNode items = Json.M.createArrayNode();
            int i = 0;
            for (JsonNode item : out.path("items")) {
                ObjectNode copy = ((ObjectNode) item).deepCopy();
                copy.put("id", path + "/items/" + i);
                ArrayNode children = Json.M.createArrayNode();
                int j = 0;
                for (JsonNode n : item.path("children"))
                    children.add(walk(n, path + "/items/" + i + "/children/" + (j++)));
                copy.set("children", children);
                items.add(copy);
                i++;
            }
            out.set("items", items);
        }
        if (type.equals("table") && out.path("rows").isArray()) {
            TableGrid.validate(out);
            ArrayNode rows = Json.M.createArrayNode();
            int r = 0;
            for (JsonNode row : out.path("rows")) {
                ObjectNode rowOut = ((ObjectNode) row).deepCopy();
                ArrayNode cells = Json.M.createArrayNode();
                int c = 0;
                for (JsonNode cell : row.path("cells")) {
                    ObjectNode cellOut = ((ObjectNode) cell).deepCopy();
                    ArrayNode blocks = Json.M.createArrayNode();
                    int j = 0;
                    for (JsonNode n : cell.path("children"))
                        blocks.add(walk(n, path + "/rows/" + r + "/cells/" + c + "/children/" + (j++)));
                    cellOut.set("children", blocks);
                    cells.add(cellOut);
                    c++;
                }
                rowOut.set("cells", cells);
                rows.add(rowOut);
                r++;
            }
            out.set("rows", rows);
        }
        return out;
    }
}
