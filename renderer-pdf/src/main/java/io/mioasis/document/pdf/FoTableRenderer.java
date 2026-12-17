package io.mioasis.document.pdf;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import io.mioasis.document.model.TableColumnSizing;
import java.util.Set;

/** Table geometry, border-collapse and pagination are encoded as XSL-FO, not as PDF drawing commands. */
final class FoTableRenderer implements FoBlockRenderer {
    @Override public Set<String> types() { return Set.of("table"); }

    @Override public void render(FoContext context, JsonNode table) {
        JsonNode fmt = table.path("format");
        ArrayNode widths = TableColumnSizing.resolve(table, context.availableWidthMm(), TableColumnSizing.count(table));
        double totalWidth = 0;
        if (widths.isArray()) for (JsonNode w : widths) totalWidth += w.asDouble();
        context.append("<fo:table table-layout=\"fixed\" width=\"");
        if (totalWidth > 0) context.append(totalWidth).append("mm");
        else context.append("100%");
        context.append("\" border-collapse=\"collapse\"");
        String alignment = fmt.path("align").asText("left");
        if (!Set.of("left","center","right").contains(alignment))
            throw new IllegalArgumentException("TABLE_ALIGN_INVALID: " + alignment);
        // In FOP start-indent positions a fixed-width table within the current
        // reference area. Never shift a table wider than its available region.
        double remainder = context.availableWidthMm() - totalWidth;
        if (remainder > 0.05 && !alignment.equals("left")) {
            double indent = alignment.equals("center") ? remainder / 2 : remainder;
            context.append(" start-indent=\"").append(indent).append("mm\"");
        }
        if (fmt.path("keepTogether").asBoolean(false)) context.append(" keep-together.within-page=\"always\"");
        context.append(">");
        for (JsonNode width : widths) {
            context.append("<fo:table-column column-width=\"").append(width.asDouble()).append("mm\"/>");
        }
        JsonNode rows = table.path("rows");
        // A row entirely covered by earlier row spans still needs a cell in FOP.
        // Reserve a zero-width column so that cell does not overlap the merged grid.
        for (JsonNode row : rows) {
            if (row.path("cells").isEmpty()) {
                context.append("<fo:table-column column-width=\"0mm\"/>");
                break;
            }
        }
        int headers = table.path("headerRows").asInt(0);
        // FOP requires a nonempty table body. If every row is a header,
        // render those rows once as the body; there is nothing to repeat.
        if (headers == rows.size()) headers = 0;
        boolean[][] occupied = new boolean[rows.size()][widths.size()];
        if (headers > 0) {
            context.append("<fo:table-header>");
            for (int i = 0; i < headers && i < rows.size(); i++) renderRow(context, rows.get(i), fmt, widths, occupied, i);
            context.append("</fo:table-header>");
        }
        context.append("<fo:table-body>");
        for (int i = headers; i < rows.size(); i++) renderRow(context, rows.get(i), fmt, widths, occupied, i);
        context.append("</fo:table-body></fo:table>");
    }

    private static void renderRow(FoContext context, JsonNode row, JsonNode tableFormat, ArrayNode widths, boolean[][] occupied, int rowNumber) {
        context.append("<fo:table-row");
        double heightMm = row.path("heightMm").asDouble(0);
        if (heightMm > 0) context.append(" height=\"").append(heightMm).append("mm\"");
        if (row.path("keepTogether").asBoolean(false)) context.append(" keep-together.within-page=\"always\"");
        context.append(">");
        if (row.path("cells").isEmpty()) {
            context.append("<fo:table-cell column-number=\"").append(Integer.toString(widths.size() + 1))
                .append("\"><fo:block/></fo:table-cell>");
        }
        int column = 0;
        for (JsonNode cell : row.path("cells")) {
            while (column < widths.size() && occupied[rowNumber][column]) column++;
            int colSpan = cell.path("colSpan").asInt(1), rowSpan = cell.path("rowSpan").asInt(1);
            double cellWidth = 0;
            for (int c=column; c<column+colSpan; c++) cellWidth+=widths.get(c).asDouble();
            for (int r=rowNumber; r<rowNumber+rowSpan; r++)
                for (int c=column; c<column+colSpan; c++) occupied[r][c]=true;
            renderCell(context, cell, tableFormat, cellWidth);
            column+=colSpan;
        }
        context.append("</fo:table-row>");
    }

    private static void renderCell(FoContext context, JsonNode cell, JsonNode tableFormat, double cellWidthMm) {
        int cs = cell.path("colSpan").asInt(1), rs = cell.path("rowSpan").asInt(1);
        JsonNode fmt = cell.path("format");
        double padding = fmt.path("paddingMm").asDouble(tableFormat.path("paddingMm").asDouble(1.5));
        double border = fmt.path("borderWidthPt").asDouble(tableFormat.path("borderWidthPt").asDouble(0.5));
        String color = fmt.path("borderColor").asText(tableFormat.path("borderColor").asText("#444444"));
        context.append("<fo:table-cell padding=\"").append(padding).append("mm\"");
        // Border is set once per cell. Collapsing adjacent borders prevents doubled internal lines.
        if (border > 0) context.append(" border=\"").append(border).append("pt solid ").append(FoEscape.escape(color)).append("\"");
        if (cs > 1) context.append(" number-columns-spanned=\"").append(Integer.toString(cs)).append("\"");
        if (rs > 1) context.append(" number-rows-spanned=\"").append(Integer.toString(rs)).append("\"");
        String bg = fmt.path("backgroundColor").asText(tableFormat.path("backgroundColor").asText(""));
        if (!bg.isBlank()) context.append(" background-color=\"").append(FoEscape.escape(bg)).append("\"");
        String align = fmt.path("verticalAlign").asText("before");
        if (align.equals("middle")) align = "center";
        if (align.equals("top")) align = "before";
        if (align.equals("bottom")) align = "after";
        context.append(" display-align=\"").append(FoEscape.escape(align)).append("\">");
        // XSL-FO requires at least one block in every table cell, even for intentionally blank cells.
        JsonNode children = cell.path("children");
        if (!children.isArray() || children.isEmpty()) {
            context.append("<fo:block/>");
        } else {
            context.intoWidth(Math.max(1, cellWidthMm - padding * 2)).renderSequence(children);
        }
        context.append("</fo:table-cell>");
    }
}
