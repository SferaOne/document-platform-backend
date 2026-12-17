package io.mioasis.document.api.text;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.docx.DocxTableGeometry.Cell;
import io.mioasis.document.docx.DocxTableGeometry.Row;
import io.mioasis.document.docx.DocxTableGeometry.Table;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Reads the layout conventions emitted by the JSON-to-text converters. */
final class TextWordGeometry {
    private static final String NUMBER = "([0-9]+(?:\\.[0-9]+)?)";
    private static final Pattern CSS = Pattern.compile("(?m)^([^{}@\\n][^{}\\n]*)\\{([^{}]*)}");
    private static final Pattern BORDER = Pattern.compile(NUMBER + "pt solid #(\\p{XDigit}{6})");
    private static final Pattern RGB = Pattern.compile("rgb\\(\"#(\\p{XDigit}{6})\"\\)");
    private static final Pattern TYPST_TABLE = Pattern.compile("^#table\\(columns: \\(([^)]*)\\), inset: " + NUMBER + "mm, stroke: ([^\\n]+),$");
    private static final Pattern TYPST_CELL = Pattern.compile("^table\\.cell\\((.*)\\)\\[$");
    private static final Pattern MM = Pattern.compile(NUMBER + "mm");
    private static final Pattern PT = Pattern.compile(NUMBER + "pt");
    private static final Pattern SPAN = Pattern.compile("colspan: ([0-9]+)");
    private static final Pattern INSET = Pattern.compile("inset: " + NUMBER + "mm");
    private static final Pattern STROKE = Pattern.compile("stroke: (" + NUMBER + "pt \\+ rgb\\(\"#\\p{XDigit}{6}\"\\)|none)");
    private static final Pattern FILL = Pattern.compile("fill: rgb\\(\"#(\\p{XDigit}{6})\"\\)");
    private static final Pattern MIN = Pattern.compile("^#dp-row-min\\(" + NUMBER + "mm\\)\\[$");
    private static final Pattern SIZE = Pattern.compile("size: " + NUMBER + "pt");
    private static final Pattern PAR_ALIGN = Pattern.compile("^#set align\\((left|center|right)\\)$");

    private TextWordGeometry() {}

    static final class Pmd {
        private final Map<String, Map<String, String>> rules = new HashMap<>();

        Pmd(String style) {
            var matcher = CSS.matcher(style);
            while (matcher.find()) {
                for (String selector : matcher.group(1).split(",")) {
                    var properties = rules.computeIfAbsent(selector.strip(), ignored -> new HashMap<>());
                    for (String declaration : matcher.group(2).split(";")) {
                        int split = declaration.indexOf(':');
                        if (split > 0) properties.put(declaration.substring(0, split).strip(), declaration.substring(split + 1).strip());
                    }
                }
            }
        }

        boolean technicalHeader(String name) {
            return "0.1pt".equals(rule("table." + name + " th").get("font-size"));
        }

        Table table(String name, JsonNode table, List<String> columns, boolean skipHeader) {
            if (!name.matches("dp-[0-9]+")) return Table.EMPTY;
            String selector = "table." + name;
            var base = rule(selector + " td");
            if (base.isEmpty()) return Table.EMPTY;
            var widths = new ArrayList<Double>();
            for (String column : columns) {
                double width = length(rule(selector + " th." + column).get("padding-inline-start"), PT, 0);
                if (width <= 0) { widths.clear(); break; }
                widths.add(width * 25.4 / 72);
            }
            var body = new ArrayList<JsonNode>();
            if (!skipHeader) table.path("head").forEach(body::add);
            table.path("rows").forEach(body::add);
            var rows = new ArrayList<Row>();
            for (JsonNode row : body) {
                String rowSelector = "tr." + row.path("classes").path(0).asText();
                var cells = new ArrayList<Cell>();
                double insets = 0;
                for (int c = 0; c < columns.size(); c++) {
                    var cell = row.path("cells").path(c);
                    if ("before".equals(cell.path("join").asText())) continue;
                    int span = 1;
                    while (c + span < columns.size() && "before".equals(row.path("cells").path(c + span).path("join").asText())) span++;
                    var style = new HashMap<>(base);
                    style.putAll(rule(rowSelector + " ." + columns.get(c)));
                    double padding = length(style.get("padding"), MM, 0);
                    var border = BORDER.matcher(style.getOrDefault("border", style.getOrDefault("border-top", "")));
                    double stroke = border.find() ? Double.parseDouble(border.group(1)) : 0;
                    String color = stroke > 0 ? border.group(2) : "444444";
                    var run = runStyle(cell.isArray() ? cell : cell.path("content"));
                    cells.add(new Cell(span, padding, stroke, color, rgb(style.get("background-color")),
                        style.getOrDefault("text-align", "left"), length(run.get("font-size"), PT, 0),
                        "700".equals(run.get("font-weight"))));
                    if (!"above".equals(cell.path("join").asText()))
                        insets = Math.max(insets, 2 * padding + stroke * 25.4 / 72);
                }
                double height = length(rule(rowSelector + " ." + DocumentLayoutTextConverter.PMD_ROW_GUIDE)
                    .get("padding-bottom"), MM, 0);
                rows.add(new Row(Math.max(0, height - insets), cells));
            }
            return new Table(widths, rows);
        }

        private Map<String, String> runStyle(JsonNode content) {
            for (JsonNode inline : content) {
                if ("run".equals(inline.path("name").asText())) {
                    var style = rule("." + inline.path("classes").path(0).asText());
                    if (!style.isEmpty()) return style;
                }
            }
            return Map.of();
        }

        private Map<String, String> rule(String key) { return rules.getOrDefault(key, Map.of()); }
    }

    static List<Table> typst(String source) {
        var tables = new ArrayList<TypstTable>();
        var stack = new ArrayDeque<TypstTable>();
        String[] lines = source.split("\\n");
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            var header = TYPST_TABLE.matcher(line);
            if (header.matches()) {
                var table = new TypstTable(header.group(1), Double.parseDouble(header.group(2)), header.group(3));
                tables.add(table);
                stack.push(table);
            } else if (!stack.isEmpty()) {
                var table = stack.peek();
                if (line.equals(")") && i + 2 < lines.length && lines[i + 1].equals("]") && lines[i + 2].equals("]")) {
                    table.finishCell();
                    stack.pop();
                } else {
                    table.read(line);
                }
            }
        }
        return tables.stream().map(TypstTable::geometry).toList();
    }

    private static final class TypstTable {
        private final List<Double> widths = new ArrayList<>();
        private final List<Row> rows = new ArrayList<>();
        private final List<Cell> cells = new ArrayList<>();
        private final int columns;
        private final double padding;
        private final String stroke;
        private String options;
        private double min;
        private double fontSize;
        private boolean bold;
        private String align;
        private int column;
        private double height;
        private boolean unsupported;

        TypstTable(String widths, double padding, String stroke) {
            String[] parts = widths.split(",");
            int count = 0;
            for (String part : parts) {
                if (part.isBlank()) continue;
                count++;
                this.widths.add(length(part.strip(), MM, 0));
            }
            this.columns = count;
            if (this.widths.stream().anyMatch(value -> value <= 0)) this.widths.clear();
            this.padding = padding;
            this.stroke = stroke;
        }

        void read(String line) {
            var cell = TYPST_CELL.matcher(line);
            if (cell.matches()) {
                finishCell();
                options = cell.group(1);
                min = fontSize = 0;
                bold = false;
                align = "left";
            } else if (options != null) {
                if (line.equals("],")) {
                    finishCell();
                } else {
                    min = length(line, MIN, min);
                    var paragraph = PAR_ALIGN.matcher(line);
                    if (paragraph.matches()) align = paragraph.group(1);
                    if (line.startsWith("#par(") && fontSize == 0) {
                        fontSize = number(line, SIZE, 0);
                        bold = line.contains("weight: \"bold\"");
                        if (line.contains("justify: true")) align = "justify";
                    }
                }
            }
        }

        void finishCell() {
            if (options == null) return;
            int span = (int) number(options, SPAN, 1);
            if (options.contains("rowspan:")) unsupported = true;
            String cellStroke = first(options, STROKE, stroke);
            double border = number(cellStroke, PT, 0);
            cells.add(new Cell(span, number(options, INSET, padding), border,
                first(cellStroke, RGB, "444444"), first(options, FILL, ""), align, fontSize, bold));
            column += span;
            height = Math.max(height, min > 0 ? min - border * 25.4 / 72 : 0);
            if (column == columns) {
                rows.add(new Row(height, List.copyOf(cells)));
                cells.clear();
                column = 0;
                height = 0;
            }
            options = null;
        }

        Table geometry() { return unsupported || column != 0 ? Table.EMPTY : new Table(widths, rows); }
    }

    private static String rgb(String css) { return css != null && css.matches("#\\p{XDigit}{6}") ? css.substring(1) : ""; }
    private static String first(String text, Pattern pattern, String fallback) {
        var matcher = pattern.matcher(text);
        return matcher.find() ? matcher.group(1) : fallback;
    }
    private static double number(String text, Pattern pattern, double fallback) {
        var matcher = pattern.matcher(text);
        return matcher.find() ? Double.parseDouble(matcher.group(1)) : fallback;
    }
    private static double length(String text, Pattern pattern, double fallback) {
        if (text == null) return fallback;
        var matcher = pattern.matcher(text);
        return matcher.matches() ? Double.parseDouble(matcher.group(1)) : fallback;
    }
}
