package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;

import java.util.Set;

/** {@code paragraph}: alignment, spacing and runs. */
final class ParagraphRenderer implements BlockRenderer {
    @Override
    public Set<String> types() {
        return Set.of("paragraph");
    }

    @Override
    public void render(BlockContext context, JsonNode block) {
        XWPFParagraph paragraph = context.addParagraph();
        JsonNode format = block.path("format");
        if (format.path("pageBreakBefore").asBoolean(false)) paragraph.setPageBreak(true);
        if (format.path("keepWithNext").asBoolean(false)) {
            // POI 5.4.1 setKeepNext() does not create pPr and throws NPE on a fresh paragraph
            paragraph.getCTPPr();
            paragraph.setKeepNext(true);
        }
        paragraph.setAlignment(alignment(Json.str(format, "align", "left")));
        if (format.has("spaceBeforeMm")) paragraph.setSpacingBefore(DocxUnits.twips(format.path("spaceBeforeMm").asDouble()));
        if (format.has("firstLineIndentMm")) paragraph.setIndentationFirstLine(DocxUnits.twips(format.path("firstLineIndentMm").asDouble()));
        if (format.has("spaceAfterMm")) {
            paragraph.setSpacingAfter(DocxUnits.twips(format.path("spaceAfterMm").asDouble()));
        }
        RunWriter.write(paragraph, block);
    }

    private static ParagraphAlignment alignment(String align) {
        return switch (align) {
            case "center" -> ParagraphAlignment.CENTER;
            case "right" -> ParagraphAlignment.RIGHT;
            case "justify" -> ParagraphAlignment.BOTH;
            default -> ParagraphAlignment.LEFT;
        };
    }
}
