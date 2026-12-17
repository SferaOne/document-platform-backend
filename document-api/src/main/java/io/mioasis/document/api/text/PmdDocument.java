package io.mioasis.document.api.text;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.docx.DocxOverlays;
import io.mioasis.document.docx.DocxTableGeometry;
import org.apache.poi.ss.util.CellRangeAddress;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.regex.Pattern;

/** Adapts the official PMD parser's JSON output to reflowable HTML and spreadsheets. */
final class PmdDocument {
    private static final Pattern SECTION = Pattern.compile("(?m)^%PMD:[^\n]*\n");
    private static final Pattern IMAGE = Pattern.compile("%PMD:asset ([a-z0-9._-]+) (image/(?:png|jpeg|svg\\+xml)) (base64|utf8)");
    private static final Pattern PAGE_BREAK = Pattern.compile("\\.([a-z0-9-]+) \\{[^}]*break-before: page;");
    private static final Pattern LINK = Pattern.compile("(?i)(?:https?://|mailto:|#).*");
    private final JsonNode document;
    private final boolean docx;
    private TextWordGeometry.Pmd geometry;
    private final List<DocxTableGeometry.Table> wordTables = new ArrayList<>();
    private final Map<String, String> images = new HashMap<>();
    private final java.util.Set<String> pageBreakClasses = new java.util.HashSet<>();

    PmdDocument(JsonNode document, String source, boolean docx) {
        if (document == null || !"0.1".equals(document.path("pmd").asText()) || !document.path("body").isArray()) {
            throw new IllegalArgumentException("PMD_EXPORT_VERSION_UNSUPPORTED");
        }
        this.document = document;
        this.docx = docx;
        var sections = SECTION.matcher(source);
        String previous = "";
        int start = 0;
        while (sections.find()) {
            var image = IMAGE.matcher(previous);
            if (docx && "%PMD:style".equals(previous)) {
                String style = source.substring(start, sections.start());
                geometry = new TextWordGeometry.Pmd(style);
                var rules = PAGE_BREAK.matcher(style);
                while (rules.find()) pageBreakClasses.add(rules.group(1));
            }
            if (image.matches()) {
                String text = source.substring(start, sections.start());
                String encoded = image.group(3).equals("base64") ? text.replaceAll("\\s", "")
                    : Base64.getEncoder().encodeToString(text.getBytes(StandardCharsets.UTF_8));
                images.put("asset:" + image.group(1), "data:" + image.group(2) + ";base64," + encoded);
            }
            previous = sections.group().stripTrailing();
            start = sections.end();
        }
    }

    String html() {
        String title = "Portable Markdown";
        String lang = "";
        for (JsonNode entry : document.path("meta")) {
            if ("title".equals(entry.path(0).asText())) title = entry.path(1).asText();
            if ("lang".equals(entry.path(0).asText())) lang = entry.path(1).asText();
        }
        StringBuilder html = new StringBuilder("<!doctype html><html lang=\"").append(escape(lang))
            .append("\"><head><meta charset=\"utf-8\">");
        if (!docx) html.append("<title>").append(escape(title)).append("</title>");
        html.append("</head><body>");
        renderBlocks(html, document.path("body"));
        return html.append("</body></html>").toString();
    }

    List<DocxTableGeometry.Table> wordTables() { return List.copyOf(wordTables); }

    List<WorkbookExport.Sheet> sheets() {
        List<WorkbookExport.Sheet> sheets = new ArrayList<>();
        collectSheets(document.path("body"), sheets);
        return sheets;
    }

    private void collectSheets(JsonNode nodes, List<WorkbookExport.Sheet> sheets) {
        for (JsonNode node : nodes) {
            switch (node.path("type").asText()) {
                case "table" -> sheets.add(table(node, List.of(), null, false, false).sheet(sheets.size() + 1));
                case "directive" -> {
                    if ("table".equals(node.path("name").asText())) {
                        sheets.add(tableDirective(node).sheet(sheets.size() + 1));
                    } else collectSheets(node.path("children"), sheets);
                }
                case "quote" -> collectSheets(node.path("children"), sheets);
                case "list" -> node.path("items").forEach(items -> collectSheets(items, sheets));
                default -> { }
            }
        }
    }

    private void renderBlocks(StringBuilder html, JsonNode nodes) {
        for (JsonNode node : nodes) {
            switch (node.path("type").asText()) {
                case "paragraph" -> wrap(html, "p", node.path("content"));
                case "heading" -> {
                    int level = node.path("level").asInt(1);
                    String tag = "h" + Math.clamp(level, 1, 6);
                    html.append('<').append(tag);
                    if (node.has("id")) html.append(" id=\"").append(escape(node.path("id").asText())).append('"');
                    html.append('>');
                    renderInlines(html, node.path("content"));
                    html.append("</").append(tag).append('>');
                }
                case "code" -> html.append("<pre><code>").append(escape(node.path("text").asText())).append("</code></pre>");
                case "rule" -> html.append("<hr>");
                case "quote" -> {
                    html.append("<blockquote>");
                    renderBlocks(html, node.path("children"));
                    html.append("</blockquote>");
                }
                case "list" -> {
                    boolean ordered = node.path("ordered").asBoolean();
                    html.append(ordered ? "<ol start=\"" + node.path("start").asInt(1) + "\">" : "<ul>");
                    for (JsonNode item : node.path("items")) {
                        html.append("<li>");
                        renderBlocks(html, item);
                        html.append("</li>");
                    }
                    html.append(ordered ? "</ol>" : "</ul>");
                }
                case "table" -> {
                    if (docx) wordTables.add(DocxTableGeometry.Table.EMPTY);
                    renderTable(html, table(node, List.of(), null, false, false));
                }
                case "directive" -> {
                    if ("table".equals(node.path("name").asText())) renderTable(html, tableDirective(node));
                    else if (!node.path("children").isEmpty() || "page-break".equals(node.path("name").asText())) {
                        if (docx && needsPageBreak(node)) html.append("<p>").append(DocxOverlays.PAGE_BREAK_MARKER).append("</p>");
                        renderBlocks(html, node.path("children"));
                    }
                    else if (!List.of("para", "group").contains(node.path("name").asText()))
                        throw unsupported(node.path("name").asText());
                }
                default -> throw unsupported(node.path("type").asText());
            }
        }
    }

    private boolean needsPageBreak(JsonNode node) {
        if ("page-break".equals(node.path("name").asText())) return true;
        for (JsonNode name : node.path("classes")) if (pageBreakClasses.contains(name.asText())) return true;
        return false;
    }

    private void renderInlines(StringBuilder html, JsonNode nodes) {
        for (JsonNode node : nodes) {
            switch (node.path("type").asText()) {
                case "text" -> html.append(escape(node.path("text").asText()).replace("\u2028", "<br>"));
                case "code" -> html.append("<code>").append(escape(node.path("text").asText())).append("</code>");
                case "strong" -> wrap(html, "strong", node.path("content"));
                case "emph" -> wrap(html, "em", node.path("content"));
                case "softbreak" -> html.append(' ');
                case "hardbreak" -> html.append("<br>");
                case "image" -> {
                    String target = node.path("target").asText();
                    String image = images.get(target);
                    if (image == null) throw unsupported(target);
                    html.append("<img src=\"").append(escape(image)).append("\" alt=\"")
                        .append(escape(node.path("alt").asText())).append("\">");
                }
                case "link" -> {
                    String target = node.path("target").asText();
                    if (!LINK.matcher(target).matches()) throw unsupported(target);
                    html.append("<a href=\"").append(escape(target)).append("\">");
                    renderInlines(html, node.path("content"));
                    html.append("</a>");
                }
                case "directive" -> {
                    if ("dp-overlay".equals(node.path("name").asText())) {
                        var attrs = node.path("attrs");
                        var overlay = PmdOverlayLayers.read(attrs.path("asset").asText(), attrs.path("spec").asText());
                        String image = images.get("asset:" + overlay.asset());
                        if (image == null) throw unsupported(overlay.asset());
                        String alt = docx ? "dp-overlay:" + attrs.path("spec").asText() : "Изображение";
                        html.append("<img src=\"").append(escape(image)).append("\" alt=\"").append(escape(alt)).append("\" style=\"width:")
                            .append(overlay.width()).append("mm;height:").append(overlay.height()).append("mm\">");
                    } else {
                        if (node.path("content").isEmpty()) throw unsupported(node.path("name").asText());
                        renderInlines(html, node.path("content"));
                    }
                }
                default -> throw unsupported(node.path("type").asText());
            }
        }
    }

    private void wrap(StringBuilder html, String tag, JsonNode inlines) {
        html.append('<').append(tag).append('>');
        renderInlines(html, inlines);
        html.append("</").append(tag).append('>');
    }

    private static IllegalArgumentException unsupported(String name) {
        return new IllegalArgumentException("PMD_EXPORT_FEATURE_UNSUPPORTED: " + name);
    }

    private Table tableDirective(JsonNode node) {
        List<String> columnTypes = new ArrayList<>();
        List<String> columnClasses = new ArrayList<>();
        JsonNode table = null;
        JsonNode caption = null;
        boolean rowGuide = false;
        for (JsonNode child : node.path("children")) {
            switch (child.path("type").asText()) {
                case "directive" -> {
                    boolean guide = false;
                    for (JsonNode name : child.path("classes")) {
                        if (DocumentLayoutTextConverter.PMD_ROW_GUIDE.equals(name.asText())) guide = true;
                    }
                    if (guide) rowGuide = true;
                    else {
                        columnTypes.add(child.path("attrs").path("type").asText("text"));
                        columnClasses.add(child.path("classes").path(0).asText());
                    }
                }
                case "table" -> table = child;
                case "paragraph" -> caption = child.path("content");
                default -> throw unsupported(child.path("type").asText());
            }
        }
        if (table == null) throw unsupported("table without rows");
        String name = node.path("classes").path(0).asText();
        boolean skipHeader = docx && geometry != null && geometry.technicalHeader(name);
        if (docx) wordTables.add(geometry == null || columnClasses.size() != table.path("align").size() - (rowGuide ? 1 : 0)
            ? DocxTableGeometry.Table.EMPTY : geometry.table(name, table, columnClasses, skipHeader));
        return table(table, columnTypes, caption, rowGuide, skipHeader);
    }

    private static Table table(JsonNode table, List<String> types, JsonNode caption, boolean rowGuide, boolean skipHeader) {
        List<JsonNode> rows = new ArrayList<>();
        if (!skipHeader) table.path("head").forEach(rows::add);
        table.path("rows").forEach(rows::add);
        GridCell[][] cells = new GridCell[rows.size()][table.path("align").size() - (rowGuide ? 1 : 0)];
        for (int r = 0; r < cells.length; r++) {
            for (int c = 0; c < cells[r].length; c++) {
                JsonNode value = rows.get(r).path("cells").path(c);
                GridCell cell = switch (value.path("join").asText()) {
                    case "before" -> cells[r][c - 1];
                    case "above" -> cells[r - 1][c];
                    default -> new GridCell(r, c, value);
                };
                cells[r][c] = cell;
                cell.lastRow = Math.max(cell.lastRow, r);
                cell.lastColumn = Math.max(cell.lastColumn, c);
            }
        }
        return new Table(cells, skipHeader ? 0 : table.path("head").size(), types, caption);
    }

    private void renderTable(StringBuilder html, Table table) {
        html.append("<table>");
        if (table.caption != null) wrap(html, "caption", table.caption);
        html.append("<thead>");
        for (int r = 0; r < table.cells.length; r++) {
            if (r == table.headers) html.append("</thead><tbody>");
            html.append("<tr>");
            String tag = r < table.headers ? "th" : "td";
            for (int c = 0; c < table.cells[r].length; c++) {
                GridCell cell = table.cells[r][c];
                if (!cell.starts(r, c)) continue;
                html.append('<').append(tag);
                if (cell.lastRow > r) html.append(" rowspan=\"").append(cell.lastRow - r + 1).append('"');
                if (cell.lastColumn > c) html.append(" colspan=\"").append(cell.lastColumn - c + 1).append('"');
                html.append('>');
                renderInlines(html, cell.content);
                html.append("</").append(tag).append('>');
            }
            html.append("</tr>");
        }
        html.append(table.cells.length > table.headers ? "</tbody>" : "</thead>").append("</table>");
    }

    private static String text(JsonNode content) {
        StringBuilder result = new StringBuilder();
        for (JsonNode inline : content) {
            if (inline.has("text")) result.append(inline.path("text").asText().replace('\u2028', '\n'));
            else if (inline.has("content")) result.append(text(inline.path("content")));
            else if (inline.has("alt")) result.append(inline.path("alt").asText());
            else if ("softbreak".equals(inline.path("type").asText())) result.append(' ');
            else if ("hardbreak".equals(inline.path("type").asText())) result.append('\n');
        }
        return result.toString();
    }

    private record Table(GridCell[][] cells, int headers, List<String> types, JsonNode caption) {
        WorkbookExport.Sheet sheet(int number) {
            List<List<Object>> rows = new ArrayList<>();
            List<CellRangeAddress> merges = new ArrayList<>();
            for (int r = 0; r < cells.length; r++) {
                List<Object> values = new ArrayList<>();
                for (int c = 0; c < cells[r].length; c++) {
                    GridCell cell = cells[r][c];
                    if (!cell.starts(r, c)) {
                        values.add(null);
                        continue;
                    }
                    String value = text(cell.content);
                    String type = r < headers || c >= types.size() ? "text" : types.get(c);
                    values.add(value.isEmpty() ? null : switch (type) {
                        case "number" -> new BigDecimal(value);
                        case "date" -> WorkbookExport.date(value);
                        default -> value;
                    });
                    if (cell.lastRow > r || cell.lastColumn > c) {
                        merges.add(new CellRangeAddress(r, cell.lastRow, c, cell.lastColumn));
                    }
                }
                rows.add(values);
            }
            return new WorkbookExport.Sheet("Table " + number, rows, merges);
        }
    }

    private static final class GridCell {
        final int row;
        final int column;
        final JsonNode content;
        int lastRow;
        int lastColumn;

        GridCell(int row, int column, JsonNode content) {
            this.row = this.lastRow = row;
            this.column = this.lastColumn = column;
            this.content = content;
        }

        boolean starts(int r, int c) { return row == r && column == c; }
    }

    private static String escape(String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
