package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.UnderlinePatterns;

/** Writes DM runs (text plus local font style) into a paragraph. */
final class RunWriter {
    private RunWriter() {
    }

    static void write(XWPFParagraph paragraph, JsonNode block) {
        for (JsonNode run : block.path("runs")) {
            XWPFRun target = paragraph.createRun();
            target.setText(Json.str(run, "value", ""));
            JsonNode style = run.path("style");
            if (style.path("bold").asBoolean()) target.setBold(true);
            if (style.path("italic").asBoolean()) target.setItalic(true);
            if (style.path("underline").asBoolean()) target.setUnderline(UnderlinePatterns.SINGLE);
            if (style.path("strikeThrough").asBoolean()) target.setStrikeThrough(true);
            if (style.has("fontFamily")) target.setFontFamily(style.path("fontFamily").asText());
            if (style.has("fontSizePt")) {
                // POI converts points to OOXML half-points itself and keeps 7.5pt as 15.
                double points = style.path("fontSizePt").asDouble();
                if (points > 0 && points <= 400) {
                    target.setFontSize(points);
                    target.setComplexScriptFontSize(points);
                }
            }
            if (style.has("color")) target.setColor(style.path("color").asText().replace("#", ""));
        }
    }
}
