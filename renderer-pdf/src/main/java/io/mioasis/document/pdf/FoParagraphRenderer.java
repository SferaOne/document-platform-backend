package io.mioasis.document.pdf;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;

import java.util.Set;

/** {@code paragraph}: {@code fo:block} with alignment, spacing and {@code fo:inline} runs. */
final class FoParagraphRenderer implements FoBlockRenderer {
    private static final double DEFAULT_SPACE_AFTER_MM = 3;

    @Override
    public Set<String> types() {
        return Set.of("paragraph");
    }

    @Override
    public void render(FoContext context, JsonNode block) {
        JsonNode format = block.path("format");
        double spaceAfter = format.path("spaceAfterMm").asDouble(DEFAULT_SPACE_AFTER_MM);
        context.append("<fo:block");
        if (format.path("pageBreakBefore").asBoolean(false)) context.append(" break-before=\"page\"");
        if (format.path("keepWithNext").asBoolean(false)) context.append(" keep-with-next.within-page=\"always\"");
        if (format.has("spaceBeforeMm")) context.append(" space-before=\"").append(format.path("spaceBeforeMm").asDouble()).append("mm\"");
        if (format.has("firstLineIndentMm")) context.append(" text-indent=\"").append(format.path("firstLineIndentMm").asDouble()).append("mm\"");
        context.append(" text-align=\"").append(FoEscape.escape(Json.str(format, "align", "left")))
                .append("\" space-after=\"").append(spaceAfter).append("mm\">");
        runs(context, block);
        context.append("</fo:block>");
    }

    private static void runs(FoContext context, JsonNode block) {
        for (JsonNode run : block.path("runs")) {
            JsonNode style = run.path("style");
            context.append("<fo:inline");
            if (style.path("bold").asBoolean()) context.append(" font-weight=\"bold\"");
            if (style.path("italic").asBoolean()) context.append(" font-style=\"italic\"");
            if (style.path("underline").asBoolean() || style.path("strikeThrough").asBoolean()) {
                String decoration = (style.path("underline").asBoolean() ? "underline" : "")
                        + (style.path("strikeThrough").asBoolean() ? " line-through" : "");
                context.append(" text-decoration=\"").append(decoration.trim()).append("\"");
            }
            if (style.has("fontSizePt")) context.append(" font-size=\"").append(style.path("fontSizePt").asDouble()).append("pt\"");
            if (style.has("fontFamily")) context.append(" font-family=\"").append(FoEscape.escape(style.path("fontFamily").asText())).append("\"");
            if (style.has("color")) context.append(" color=\"").append(FoEscape.escape(style.path("color").asText())).append("\"");
            context.append(">").append(FoEscape.escape(Json.str(run, "value", ""))).append("</fo:inline>");
        }
    }
}
