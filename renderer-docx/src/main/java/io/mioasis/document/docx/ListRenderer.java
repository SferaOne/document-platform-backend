package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;

import java.util.Set;

/**
 * {@code list}: marker paragraph per item with a hanging indent.
 * Native Word numbering is not implemented yet; markers are produced from the DM semantics.
 */
final class ListRenderer implements BlockRenderer {
    private static final int MARKER_INDENT_TWIPS = 400;
    private static final int HANGING_INDENT_TWIPS = 250;

    @Override
    public Set<String> types() {
        return Set.of("list");
    }

    @Override
    public void render(BlockContext context, JsonNode list) {
        int index = list.path("start").asInt(1);
        boolean ordered = list.path("ordered").asBoolean();
        for (JsonNode item : list.path("items")) {
            XWPFParagraph paragraph = context.addParagraph();
            paragraph.setIndentationLeft(MARKER_INDENT_TWIPS);
            paragraph.setIndentationHanging(HANGING_INDENT_TWIPS);
            paragraph.createRun().setText(ordered ? (index++) + ". " : "• ");
            for (JsonNode child : item.path("children")) {
                if ("paragraph".equals(Json.str(child, "type", ""))) RunWriter.write(paragraph, child);
                else context.render(child);
            }
        }
    }
}
