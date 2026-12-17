package io.mioasis.document.api.text;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.mioasis.document.api.LayoutValidator.Issue;
import io.mioasis.document.api.templates.TemplateFormat;
import io.mioasis.document.api.templates.TemplateService;
import io.mioasis.document.layout.TextTemplateProcessor;
import io.mioasis.document.model.CanvasGeometry;
import io.mioasis.document.model.DocumentFonts;
import io.mioasis.document.model.ImagePlacement;
import io.mioasis.document.model.Json;
import io.mioasis.document.model.TableColumnSizing;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.regex.Pattern;

/** Serializes the source layout before Jinja evaluates any of its control blocks. */
public final class DocumentLayoutTextConverter {
    public record Conversion(JsonNode payload, List<Issue> warnings) {}

    private static final Pattern JINJA = Pattern.compile("\\{\\{(.*?)}}|(\\{%.*?%}|\\{#.*?#})", Pattern.DOTALL);
    private static final String PMD_LINE_BREAK = "\u2028";
    private static final double PMD_UNITS_PER_MM = 360_000.0 / 127;
    private static final Pattern IDENTIFIER = Pattern.compile("[a-zA-Z_][a-zA-Z0-9_]*");
    private static final Pattern COLOR = Pattern.compile("#?[0-9a-fA-F]{6}");

    private final JsonNode payload;
    private final boolean typst;
    private final CanvasGeometry page;
    private final StringBuilder styles = new StringBuilder();
    private final StringBuilder definitions = new StringBuilder();
    static final String TYPST_CONVERTED_MARKER = "// Document Platform: converted JSON Layout\n";
    static final String TYPST_IMAGE_DECODER = """
        #let dp-image(encoded, ..args) = {
          let alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".clusters()
          let raw = encoded.clusters().chunks(4).map(group => {
            let digits = group.map(ch => if ch == "=" { 0 } else { alphabet.position(x => x == ch) })
            let first = digits.at(0) * 4 + calc.floor(digits.at(1) / 16)
            let second = calc.rem(digits.at(1), 16) * 16 + calc.floor(digits.at(2) / 4)
            let third = calc.rem(digits.at(2), 4) * 64 + digits.at(3)
            (first, second, third).slice(0, 3 - group.filter(ch => ch == "=").len())
          }).flatten()
          image(bytes(raw), ..args)
        }
        """;
    static final String TYPST_OVERLAY_DECLARATIONS = """
        #let dp-overlay(body, anchor, layer, h, v, dx, dy, z, width, spec) = metadata(
          (body: body, anchor: anchor, layer: layer, h: h, v: v, dx: dx, dy: dy, z: z, width: width),
        )
        #let dp-overlay-layer(layer) = context {
          let n = here().page()
          let marks = query(<dp-overlay-marker>).filter(it => it.value.layer == layer and it.location().page() == n)
          for mark in marks.sorted(key: it => it.value.z) {
            let item = mark.value
            let pos = mark.location().position()
            if item.anchor == "page" {
              place(item.h + item.v, dx: item.dx, dy: item.dy, item.body)
            } else {
              let size = measure(item.body)
              let width = item.width - size.width
              let x = pos.x + item.dx + if item.h == center { width / 2 } else if item.h == right { width } else { 0pt }
              let y = pos.y + item.dy - if item.v == horizon { size.height / 2 } else if item.v == bottom { size.height } else { 0pt }
              place(top + left, dx: x, dy: y, item.body)
            }
          }
        }
        """;
    static final String TYPST_OVERLAY_SETUP = "#set page(background: dp-overlay-layer(\"behind\"), foreground: dp-overlay-layer(\"front\"))\n";
    static final String PMD_ROW_GUIDE = "dp-row-guide";
    static final String TYPST_ROW_MINIMUM = """
        #let dp-row-min(minimum, body) = layout(size => {
          let natural = measure(body, width: size.width)
          block(width: 100%, height: calc.max(minimum, natural.height), body)
        })
        """;
    private final Map<String, String> embeddedImages = new LinkedHashMap<>();
    private final Map<String, String> runRules = new LinkedHashMap<>();
    private final Map<String, String> imageIds = new LinkedHashMap<>();
    private final Map<String, Issue> warnings = new LinkedHashMap<>();
    private int sequence;
    private boolean usesTypstImages;
    private boolean usesTypstOverlays;
    private boolean usesTypstRowMinimum;
    private boolean usesDynamicPmdImages;

    private DocumentLayoutTextConverter(JsonNode payload, TemplateFormat target) {
        this.payload = payload;
        this.typst = target == TemplateFormat.TYPST;
        this.page = CanvasGeometry.from(payload.path("canvas"));
    }

    public static Conversion convert(JsonNode payload, TemplateFormat target) {
        TemplateService.validatePayload(payload);
        if (TemplateFormat.from(payload) != TemplateFormat.JSON || target == TemplateFormat.JSON) {
            throw new IllegalArgumentException("FORMAT_CONVERSION_UNSUPPORTED: JSON Layout → PMD / Typst");
        }
        var converter = new DocumentLayoutTextConverter(payload, target);
        String source = converter.source();
        if (source.length() > 4 * 1024 * 1024) {
            throw new IllegalArgumentException("TEXT_TEMPLATE_TOO_LARGE: converted source exceeds 4 Mi characters");
        }
        ObjectNode result = Json.object();
        result.put("format", target.id());
        result.put("source", source);
        result.set("data", payload.has("data") ? payload.get("data") : Json.object());
        result.set("meta", payload.has("meta") ? payload.get("meta") : Json.object());
        if (payload.has("assets")) result.set("assets", payload.get("assets"));
        return new Conversion(result, List.copyOf(converter.warnings.values()));
    }

    private String source() {
        String body = layoutBlocks(payload.path("layout"), "/layout");
        if (typst) {
            return definitions + TYPST_CONVERTED_MARKER + "#set page(width: " + mm(page.pageWidthMm()) + ", height: " + mm(page.pageHeightMm())
                + ", margin: (top: " + mm(page.topMm()) + ", right: " + mm(page.rightMm())
                + ", bottom: " + mm(page.bottomMm()) + ", left: " + mm(page.leftMm()) + "))\n"
                + "#set text(size: 11pt, top-edge: 9.5pt, bottom-edge: -3.7pt)\n"
                + "#set par(leading: 0pt)\n\n"
                + (usesTypstRowMinimum ? TYPST_ROW_MINIMUM : "")
                + (usesTypstImages ? TYPST_IMAGE_DECODER : "")
                + (usesTypstOverlays ? TYPST_OVERLAY_DECLARATIONS + TYPST_OVERLAY_SETUP : "")
                + String.join("", embeddedImages.values()) + body;
        }
        if (usesDynamicPmdImages) {
            for (var entry : payload.path("assets").properties()) {
                var image = TextTemplateProcessor.embeddedImage(entry.getValue().asText());
                if (image.matches()) embedPmdImage(TextTemplateProcessor.pmdAssetId(entry.getKey()), image.group(1), image.group(2));
            }
        }
        return "%PMD-0.1\n" + definitions + "%PMD:meta\n%PMD:body\n" + body
            + "%PMD:style\n@page { size: " + mm(page.pageWidthMm()) + " " + mm(page.pageHeightMm())
            + "; margin: " + mm(page.topMm()) + " " + mm(page.rightMm()) + " " + mm(page.bottomMm()) + " "
            + mm(page.leftMm()) + "; }\n" + PmdFonts.LAYOUT_BODY + "\n" + styles + String.join("", embeddedImages.values()) + "%PMD:end\n";
    }

    private String blocks(JsonNode nodes, String path, BiFunction<JsonNode, String, String> writer) {
        if (nodes.isMissingNode() || nodes.isNull()) return "";
        if (!nodes.isArray()) return writer.apply(nodes, path);
        var out = new StringBuilder();
        for (int i = 0; i < nodes.size(); i++) out.append(writer.apply(nodes.get(i), path + "/" + i));
        return out.toString();
    }

    private String layoutBlocks(JsonNode nodes, String path) {
        if (!nodes.isArray()) return blocks(nodes, path, this::block);
        var out = new StringBuilder();
        for (int i = 0; i < nodes.size(); i++) {
            if (ImagePlacement.anchorsToScope(nodes.get(i))) out.append(block(nodes.get(i), path + "/" + i));
        }
        for (int i = 0; i < nodes.size(); i++) {
            int target = i;
            JsonNode block = nodes.get(target);
            if (ImagePlacement.anchorsToScope(block)) continue;
            if (!ImagePlacement.isOverlay(block) && !block.path("format").path("pageBreakBefore").asBoolean()) {
                while (i + 1 < nodes.size() && ImagePlacement.isOverlay(nodes.get(i + 1))) {
                    i++;
                    if (!ImagePlacement.anchorsToScope(nodes.get(i))) out.append(block(nodes.get(i), path + "/" + i));
                }
            }
            out.append(block(block, path + "/" + target));
        }
        return out.toString();
    }

    private String block(JsonNode n, String path) {
        var format = n.path("format");
        if (n.has("geometry") && !n.path("geometry").isEmpty())
            warn("GEOMETRY", path, "Уточните специальные геометрические ограничения.");
        return switch (n.path("type").asText()) {
            case "section" -> layoutBlocks(n.path("children"), path + "/children");
            case "container" -> container(n, path);
            case "paragraph" -> paragraph(n, path);
            case "list" -> list(n, path);
            case "table" -> typst ? typstTable(n, path) : pmdTable(n, path);
            case "image" -> image(n, path) + "\n\n";
            case "if", "for", "include" -> control(n, path, this::block, "\n");
            default -> throw new IllegalArgumentException("FORMAT_CONVERSION_UNKNOWN_NODE: " + path);
        };
    }

    private String control(JsonNode n, String path, BiFunction<JsonNode, String, String> writer, String sep) {
        return switch (n.path("type").asText()) {
            case "for" -> "{% for " + n.path("as").asText() + " in " + n.path("each").asText() + " %}" + sep
                + blocks(n.path("body"), path + "/body", writer) + "{% endfor %}" + sep;
            case "if" -> {
                var out = new StringBuilder();
                List<JsonNode> branches = new ArrayList<>();
                n.path("branches").forEach(branches::add);
                if (branches.isEmpty()) {
                    branches.add(Json.object().set("children", n.path("then")));
                    ((ObjectNode) branches.getFirst()).set("test", n.path("test"));
                }
                for (int i = 0; i < branches.size(); i++) {
                    var arm = branches.get(i);
                    out.append(i == 0 ? "{% if " : "{% elif ").append(arm.path("test").asText()).append(" %}").append(sep)
                        .append(blocks(arm.path("children"), path + "/branches/" + i, writer));
                }
                if (!n.path("else").isEmpty())
                    out.append("{% else %}").append(sep).append(blocks(n.path("else"), path + "/else", writer));
                yield out.append("{% endif %}").append(sep).toString();
            }
            case "include" -> {
                String ref = n.path("ref").asText();
                var fragment = payload.path("resources").path(ref);
                var parameters = new ArrayList<String>();
                var arguments = new ArrayList<String>();
                for (var entry : n.path("with").properties()) {
                    if (!IDENTIFIER.matcher(entry.getKey()).matches())
                        throw new IllegalArgumentException("FORMAT_CONVERSION_INVALID_INCLUDE_ARGUMENT: " + entry.getKey());
                    parameters.add(entry.getKey());
                    var value = entry.getValue();
                    arguments.add(value.isObject() && value.has("path") ? value.path("path").asText() : value.toString());
                }
                if (parameters.isEmpty()) yield blocks(fragment, path + "/include", writer);
                String macro = "dp_fragment_" + ++sequence;
                String body = blocks(fragment, path + "/include", writer);
                definitions.append("{% macro ").append(macro).append('(').append(String.join(", ", parameters))
                    .append(") %}").append(body).append("{% endmacro %}\n");
                yield "{{ " + macro + "(" + String.join(", ", arguments) + ") }}" + sep;
            }
            default -> throw new IllegalArgumentException("FORMAT_CONVERSION_INVALID_CONTROL: " + path);
        };
    }

    private String container(JsonNode n, String path) {
        var f = n.path("format");
        if (!"horizontal".equals(f.path("direction").asText())) {
            String content = layoutBlocks(n.path("children"), path + "/children");
            if (typst && (f.has("widthMm") || f.has("heightMm"))) {
                String width = f.has("widthMm") ? "width: " + mm(f.path("widthMm").asDouble()) + ", " : "";
                String height = f.has("heightMm") ? "height: " + mm(f.path("heightMm").asDouble()) + ", " : "";
                return "#block(" + width + height + ")[\n" + content + "]\n\n";
            }
            if (!typst && f.has("heightMm")) warn("CONTAINER_HEIGHT", path, "Для фиксированной высоты контейнера нужна ручная правка PMD.");
            if (!typst && f.has("widthMm")) return "::: group {." + rule("width: " + mm(f.path("widthMm").asDouble()) + ";")
                + "}\n" + content + ":::\n\n";
            return content;
        }
        if (!typst) {
            warn("HORIZONTAL_CONTAINER", path, "PMD размещает блоки горизонтального контейнера последовательно.");
            return layoutBlocks(n.path("children"), path + "/children");
        }
        var content = new StringBuilder();
        for (int i = 0; i < n.path("children").size(); i++) {
            content.append("[\n").append(block(n.path("children").get(i), path + "/children/" + i)).append("],\n");
        }
        return "#stack(dir: ltr, spacing: " + mm(f.path("gapMm").asDouble()) + ",\n" + content + ")\n\n";
    }

    private String paragraph(JsonNode n, String path) {
        String body = runs(n, path);
        var f = n.path("format");
        String align = f.path("align").asText("left");
        String before = mm(f.path("spaceBeforeMm").asDouble());
        String after = mm(f.path("spaceAfterMm").asDouble(3));
        String indent = mm(f.path("firstLineIndentMm").asDouble());
        if (typst) {
            String setup = "#set align(" + align(align) + ")\n#par(first-line-indent: (amount: " + indent
                + ", all: true), justify: " + align.equals("justify") + ")[";
            return (f.path("pageBreakBefore").asBoolean() ? "#pagebreak(weak: true)\n" : "")
                + "#block(width: 100%, above: " + before + ", below: " + after + ", sticky: " + f.path("keepWithNext").asBoolean()
                + ")[\n" + setup + body + "]\n]\n\n";
        }
        String css = "text-align: " + switch (align) { case "right" -> "end"; case "center", "justify" -> align; default -> "start"; }
            + "; margin-top: " + before + "; margin-bottom: " + after + "; text-indent: " + indent + ";"
            + (f.path("pageBreakBefore").asBoolean() ? " break-before: page;" : "")
            + (f.path("keepWithNext").asBoolean() ? " break-after: avoid;" : "");
        return "::: para {." + rule(css) + "}\n" + body + "\n:::\n\n";
    }

    private String runs(JsonNode n, String path) {
        var out = new StringBuilder();
        for (JsonNode run : n.has("content") ? n.path("content") : n.path("runs")) {
            if (run.has("field") && !run.has("value")) {
                String type = run.path("field").asText();
                if (typst && ("page".equals(type) || "pages".equals(type))) {
                    out.append(type.equals("page") ? "#context counter(page).display()" : "#context counter(page).final().first()");
                } else {
                    warn("PAGE_FIELD", path, "Проверьте поля номера страницы в целевом формате.");
                    out.append(typst ? "#text(\"[page]\")" : "\\[page\\]");
                }
                continue;
            }
            String body = markup(run.path("value").asText(""));
            var style = run.path("style");
            if (body.isEmpty() || style.isEmpty()) { out.append(body); continue; }
            if (typst) {
                var args = new ArrayList<String>();
                if (style.has("fontFamily")) args.add("font: " + quote(style.path("fontFamily").asText()));
                if (style.has("fontSizePt")) args.add("size: " + pt(style.path("fontSizePt").asDouble()));
                if (style.path("bold").asBoolean()) args.add("weight: \"bold\"");
                if (style.path("italic").asBoolean()) args.add("style: \"italic\"");
                if (style.has("color")) args.add("fill: rgb(" + quote(color(style.path("color"))) + ")");
                if (!args.isEmpty()) body = "#text(" + String.join(", ", args) + ")[" + body + "]";
                if (style.path("underline").asBoolean()) body = "#underline[" + body + "]";
                if (style.path("strikeThrough").asBoolean()) body = "#strike[" + body + "]";
            } else {
                var css = new StringBuilder();
                if (style.has("fontSizePt")) css.append("font-size: ").append(pt(style.path("fontSizePt").asDouble())).append(';');
                if (style.path("bold").asBoolean()) css.append("font-weight: 700;");
                if (style.path("italic").asBoolean()) css.append("font-style: italic;");
                if (style.path("underline").asBoolean()) css.append("text-decoration: underline;");
                if (style.has("color")) css.append("color: ").append(color(style.path("color"))).append(';');
                if (style.has("fontFamily") && !DocumentFonts.defaultFamily().name().equalsIgnoreCase(style.path("fontFamily").asText()))
                    warn("PMD_FONT", path, "Для переопределения шрифта в PMD подключите нужный файл шрифта и задайте его в стиле.");
                if (style.path("strikeThrough").asBoolean()) warn("PMD_STRIKE", path, "PMD сохраняет текст без зачёркивания.");
                if (!css.isEmpty()) body = ":run[" + body + "]{." + runRules.computeIfAbsent(css.toString(), this::rule) + "}";
            }
            out.append(body);
        }
        return out.toString();
    }

    private String list(JsonNode n, String path) {
        boolean ordered = n.path("ordered").asBoolean() || "ordered".equals(n.path("kind").asText()) || "ordered".equals(n.path("listType").asText());
        int start = n.path("start").asInt(1);
        var items = new StringBuilder();
        for (int i = 0; i < n.path("items").size(); i++) {
            var children = n.path("items").get(i).path("children");
            String itemPath = path + "/items/" + i;
            if (typst) {
                items.append("[\n").append(blocks(children, itemPath, this::block)).append("],\n");
            } else {
                String prefix = ordered ? (start + i) + ". " : "- ";
                String content = blocks(children, itemPath, this::block).stripTrailing();
                items.append(prefix).append(content.replace("\n", "\n" + " ".repeat(prefix.length()))).append('\n');
            }
        }
        if (typst) return (ordered ? "#enum(start: " + start + ",\n" : "#list(\n") + items + ")\n\n";
        return items + "\n";
    }

    private String typstTable(JsonNode table, String path) {
        int columns = columns(table);
        if (columns == 0) return "";
        var widths = table.path("columnWidthsMm");
        String sizes = "(" + String.join(", ", Collections.nCopies(columns, "1fr")) + ",)";
        if (widths.isArray() && widths.size() == columns) {
            boolean fixed = "fixed".equals(TableColumnSizing.mode(table));
            var lengths = new ArrayList<String>();
            double total = 0;
            for (JsonNode width : widths) total += width.asDouble();
            if (!fixed && "last".equals(table.path("format").path("fillStrategy").asText())) {
                for (int i = 0; i < columns - 1; i++) lengths.add(mm(widths.get(i).asDouble()));
                lengths.add("1fr");
            } else {
                for (JsonNode width : widths)
                    lengths.add(fixed ? mm(width.asDouble()) : decimal(width.asDouble() / total * 100) + "fr");
            }
            sizes = "(" + String.join(", ", lengths) + ",)";
        }
        var f = table.path("format");
        String inset = mm(f.path("paddingMm").asDouble(1.5));
        String stroke = stroke(f, "0.5pt + rgb(\"#444444\")");
        var rows = table.path("rows");
        int header = Math.clamp(table.path("headerRows").asInt(), 0, rows.size());
        var out = new StringBuilder("#block(width: 100%, above: 0pt, below: 0pt)[\n#align("
            + align(f.path("align").asText()) + ")[\n#table(columns: "
            + sizes + ", inset: " + inset + ", stroke: " + stroke + ",\n");
        if (f.has("backgroundColor")) out.append("fill: rgb(").append(quote(color(f.path("backgroundColor")))).append("),\n");
        if (header > 0) out.append("table.header(\n");
        for (int i = 0; i < rows.size(); i++) {
            if (header > 0 && i == header) out.append("),\n");
            out.append(typstRow(rows.get(i), path + "/rows/" + i, f));
        }
        if (header > 0 && rows.size() == header) out.append("),\n");
        out.append(")\n]\n]\n\n");
        if (!"layout".equals(table.path("role").asText())) {
            String name = quote("Таблица " + ++sequence);
            out.append("#metadata((name: ").append(name).append(", rows: (\n")
                .append(blocks(rows, path + "/rows", this::sheetRow)).append("))) <xlsx>\n\n");
        }
        return out.toString();
    }

    private String sheetRow(JsonNode row, String path) {
        if (row.has("type")) return control(row, path, this::sheetRow, "\n");
        var out = new StringBuilder("(");
        for (JsonNode cell : row.path("cells")) {
            if (cell.has("type")) {
                warn("XLSX_DYNAMIC_CELLS", path, "Проверьте выгрузку XLSX с динамическими столбцами.");
                continue;
            }
            String text = plain(cell.path("children")).strip();
            var value = JINJA.matcher(text);
            // matches() can extend the capture across multiple adjacent Jinja tags.
            if (value.find() && value.start() == 0 && value.end() == text.length() && value.group(1) != null) {
                out.append("{{ ").append(value.group(1).strip()).append(" | typst_value }}");
            } else {
                var parts = new ArrayList<String>();
                int start = 0;
                value.reset();
                while (value.find()) {
                    if (value.start() > start) parts.add(quote(text.substring(start, value.start())));
                    if (value.group(1) != null) parts.add("{{ " + value.group(1).strip() + " | typst_string }}");
                    start = value.end();
                }
                if (start < text.length() || parts.isEmpty()) parts.add(quote(text.substring(start)));
                out.append(String.join(" + ", parts));
            }
            out.append(", ");
        }
        return out.append("),\n").toString();
    }

    private static String plain(JsonNode n) {
        if (n.isArray()) {
            var out = new ArrayList<String>();
            for (JsonNode child : n) out.add(plain(child));
            return String.join(" ", out);
        }
        if (n.has("value")) return n.path("value").asText();
        for (String key : List.of("content", "runs", "children", "rows", "cells", "items"))
            if (n.has(key)) return plain(n.get(key));
        return "";
    }

    private String typstRow(JsonNode row, String path, JsonNode tableFormat) {
        if (row.has("type")) return control(row, path, (node, p) -> typstRow(node, p, tableFormat), "\n");
        var out = new StringBuilder();
        for (int i = 0; i < row.path("cells").size(); i++) {
            var cell = row.path("cells").get(i);
            String cp = path + "/cells/" + i;
            if (cell.has("type")) {
                out.append(control(cell, cp, (node, p) -> typstCell(node, p, row, tableFormat), "\n"));
            } else out.append(typstCell(cell, cp, row, tableFormat));
        }
        return out.toString();
    }

    private String typstCell(JsonNode cell, String path, JsonNode row, JsonNode tableFormat) {
        if (cell.has("type")) return control(cell, path, (node, p) -> typstCell(node, p, row, tableFormat), "\n");
        var f = cell.path("format");
        var options = new ArrayList<String>();
        if (cell.has("colSpan")) options.add("colspan: " + cell.path("colSpan").asInt());
        if (cell.has("rowSpan")) options.add("rowspan: " + cell.path("rowSpan").asInt());
        if (f.has("paddingMm")) options.add("inset: " + mm(f.path("paddingMm").asDouble()));
        if (f.has("borderWidthPt") || f.has("borderColor")) options.add("stroke: " + stroke(f, "auto"));
        if (f.has("backgroundColor")) options.add("fill: rgb(" + quote(color(f.path("backgroundColor"))) + ")");
        if (f.has("verticalAlign")) options.add("align: " + switch (f.path("verticalAlign").asText()) {
            case "middle", "center" -> "horizon"; case "bottom" -> "bottom"; default -> "top";
        });
        String content = layoutBlocks(cell.path("children"), path + "/children");
        double minimum = row.path("heightMm").asDouble();
        if (minimum > 0 && cell.path("rowSpan").asInt(1) == 1) {
            usesTypstRowMinimum = true;
            double border = f.path("borderWidthPt").asDouble(tableFormat.path("borderWidthPt").asDouble(0.5));
            content = "#dp-row-min(" + mm(minimum + border * 25.4 / 72) + ")[\n" + content + "]\n";
        } else if (minimum > 0) {
            warn("TYPST_ROW_HEIGHT", path, "Уточните высоту строк с объединением по вертикали.");
        }
        if (row.path("keepTogether").asBoolean()) content = "#block(breakable: false)[\n" + content + "]\n";
        return "table.cell(" + String.join(", ", options) + ")[\n" + content + "],\n";
    }

    private record PmdColumns(String tableClass, int count, boolean rowGuide, JsonNode tableFormat) {
        String cssClass(int column) { return tableClass + "-c" + column; }
    }

    private String pmdTable(JsonNode table, String path) {
        int cols = columns(table);
        if (cols == 0) return "";
        var rows = table.path("rows");
        int header = Math.clamp(table.path("headerRows").asInt(), 0, rows.size());
        var widths = table.path("columnWidthsMm");
        boolean fixed = "fixed".equals(TableColumnSizing.mode(table)) && widths.isArray() && !widths.isEmpty();
        var f = table.path("format");
        String layout = "width: 100%;";
        if (fixed) {
            double total = 0;
            for (JsonNode width : widths) total += width.asDouble();
            layout = "width: " + pt(Math.round(total * PMD_UNITS_PER_MM) / 1000.0) + ";";
        }
        if (widths.isArray() && (!fixed || header > 0))
            warn("PMD_COLUMN_WIDTHS", path, "PMD рассчитывает ширины столбцов по содержимому.");
        String align = f.path("align").asText();
        if ("center".equals(align) || "right".equals(align)) layout += " margin-inline-start: auto;";
        if ("center".equals(align)) layout += " margin-inline-end: auto;";
        String name = rule(layout);
        var cellSelector = "table." + name + " td, table." + name + " th";
        var cells = new StringBuilder("padding: ").append(mm(f.path("paddingMm").asDouble(1.5))).append(';');
        double borderWidth = f.path("borderWidthPt").asDouble(0.5);
        if (borderWidth > 0) {
            String border = pt(borderWidth) + " solid " + color(f.path("borderColor"), "#444444");
            cells.append(" border-top: ").append(border).append("; border-inline-start: ").append(border).append(';');
            styles.append("table.").append(name).append(" { border-bottom: ").append(border)
                .append("; border-inline-end: ").append(border).append("; }\n");
        }
        if (f.has("backgroundColor")) cells.append(" background-color: ").append(color(f.path("backgroundColor"))).append(';');
        styles.append(cellSelector).append(" { ").append(cells).append(" }\n");
        styles.append("table.").append(name).append(" th { font-weight: 400; }\n");
        var out = new StringBuilder("::: table {.").append(name).append("}\n");
        boolean rowGuide = rows.findParents("heightMm").stream()
            .anyMatch(row -> row.has("cells") && row.path("heightMm").asDouble() > 0);
        var pmdColumns = new PmdColumns(name, cols, rowGuide, f);
        for (int c = 0; c < cols; c++) out.append(":: column {.").append(pmdColumns.cssClass(c)).append("}\n");
        if (rowGuide) {
            // Padding on an empty, zero-width cell provides a minimum without changing the text baselines.
            out.append(":: column {.").append(PMD_ROW_GUIDE).append("}\n");
            styles.append('.').append(name).append(" .").append(PMD_ROW_GUIDE)
                .append(" { padding: 0pt; border: 0pt solid #000; font-size: 0.1pt; }\n");
        }
        int pmdColumnCount = cols + (rowGuide ? 1 : 0);
        out.append('\n');
        if (header == 0) {
            out.append("|  ".repeat(pmdColumnCount)).append("|\n");
            styles.append("table.").append(name).append(" th { font-size: 0.1pt; padding: 0pt; border: 0pt solid #000; }\n");
            if (fixed) {
                // PMD includes cell padding in the intrinsic column width. Use its empty header
                // to set the minimums without adding padding or text to the source data rows.
                for (int c = 0; c < cols; c++) {
                    double widthPt = Math.floor(widths.get(c).asDouble() * PMD_UNITS_PER_MM) / 1000.0;
                    styles.append("table.").append(name).append(" th.").append(pmdColumns.cssClass(c))
                        .append(" { padding-inline-start: ").append(pt(widthPt)).append("; }\n");
                }
            }
            warn("PMD_HEADER", path, "Для таблиц без шапки PMD добавляет пустую техническую строку.");
        }
        int[] spans = new int[cols];
        boolean staticRows = true;
        for (JsonNode row : rows) if (row.has("type")) staticRows = false;
        String delimiter = "| --- ".repeat(pmdColumnCount) + "|\n";
        for (int i = 0; i < rows.size(); i++) {
            if (i == header) out.append(delimiter);
            out.append(pmdRow(rows.get(i), path + "/rows/" + i, pmdColumns, spans, staticRows));
        }
        if (rows.size() == header) out.append(delimiter);
        return out.append(":::\n\n").toString();
    }

    private String pmdRow(JsonNode row, String path, PmdColumns columns, int[] spans, boolean staticRows) {
        if (row.has("type")) return control(row, path, (node, p) -> pmdRow(node, p, columns, spans, false), "\n");
        int cols = columns.count();
        var alignmentRules = new LinkedHashMap<String, String>();
        var slots = new ArrayList<>(Collections.nCopies(cols, ""));
        if (staticRows) {
            for (int i = 0; i < cols; i++) if (spans[i] > 0) { slots.set(i, "^"); spans[i]--; }
        }
        int column = 0;
        double cellInsetsMm = 0;
        for (int i = 0; i < row.path("cells").size(); i++) {
            var cell = row.path("cells").get(i);
            String cp = path + "/cells/" + i;
            while (column < cols && "^".equals(slots.get(column))) column++;
            int width = Math.max(1, cell.path("colSpan").asInt(1));
            String content = pmdCell(cell, cp);
            if (column + width > cols) throw new IllegalArgumentException("FORMAT_CONVERSION_TABLE_GRID: " + cp);
            slots.set(column, content);
            String css = pmdCellStyle(cell);
            if (!css.isEmpty()) alignmentRules.put(columns.cssClass(column), css);
            int down = cell.path("rowSpan").asInt(1) - 1;
            if (down == 0) {
                var cellFormat = cell.path("format");
                double padding = cellFormat.path("paddingMm").asDouble(columns.tableFormat().path("paddingMm").asDouble(1.5));
                double border = cellFormat.path("borderWidthPt").asDouble(columns.tableFormat().path("borderWidthPt").asDouble(0.5));
                cellInsetsMm = Math.max(cellInsetsMm, 2 * padding + border * 25.4 / 72);
            }
            if (!staticRows && down > 0) warn("PMD_DYNAMIC_ROWSPAN", cp, "Проверьте объединения по вертикали в таблице с динамическими строками.");
            for (int c = 0; c < width; c++) {
                if (c > 0) slots.set(column + c, "<");
                if (staticRows) spans[column + c] = down;
            }
            column += width;
        }
        double height = row.path("heightMm").asDouble();
        if (columns.rowGuide()) {
            slots.add("");
            if (height > 0) alignmentRules.put(PMD_ROW_GUIDE, "padding-bottom: " + mm(height + cellInsetsMm) + ";");
        } else if (height > 0) {
            warn("PMD_ROW_GEOMETRY", path, "Проверьте высоту строк из подключаемого фрагмента.");
        }
        if (row.path("keepTogether").asBoolean())
            warn("PMD_ROW_PAGINATION", path, "PMD рассчитывает разбиение таблицы по страницам.");
        String attr = "";
        if (!alignmentRules.isEmpty()) {
            String rowClass = columns.tableClass() + "-r" + ++sequence;
            alignmentRules.forEach((columnClass, css) -> styles.append("tr.").append(rowClass)
                .append(" .").append(columnClass).append(" { ").append(css).append(" }\n"));
            attr = " {." + rowClass + "}";
        }
        return "| " + String.join(" | ", slots) + " |" + attr + "\n";
    }

    private static String pmdCellStyle(JsonNode cell) {
        var css = new StringBuilder();
        var children = cell.path("children");
        if (children.size() == 1 && "paragraph".equals(children.path(0).path("type").asText())) {
            String alignment = children.path(0).path("format").path("align").asText("left");
            switch (alignment) {
                case "right" -> css.append("text-align: end;");
                case "center", "justify" -> css.append("text-align: ").append(alignment).append(';');
                default -> { }
            }
        }
        var format = cell.path("format");
        if (format.has("paddingMm")) css.append("padding: ").append(mm(format.path("paddingMm").asDouble())).append(';');
        if (format.has("backgroundColor"))
            css.append("background-color: ").append(color(format.path("backgroundColor"))).append(';');
        if (format.has("borderWidthPt")) css.append("border: ").append(pt(format.path("borderWidthPt").asDouble()))
            .append(" solid ").append(color(format.path("borderColor"), "#444444")).append(';');
        return css.toString();
    }

    private String pmdCell(JsonNode cell, String path) {
        if (cell.has("type")) throw new IllegalArgumentException("PMD_DYNAMIC_CELLS: " + path + " — use Typst for dynamic columns");
        if (cell.path("format").has("verticalAlign"))
            warn("PMD_CELL_STYLE", path, "PMD выравнивает содержимое ячейки по верхнему краю.");
        var lines = new ArrayList<String>();
        var scope = new StringBuilder();
        for (int i = 0; i < cell.path("children").size(); i++) {
            var child = cell.path("children").get(i);
            String content = pmdInline(child, path + "/children/" + i);
            if (ImagePlacement.anchorsToScope(child)) {
                scope.append(content);
            } else if (ImagePlacement.isOverlay(child) && !lines.isEmpty()) {
                int previous = lines.size() - 1;
                lines.set(previous, content + lines.get(previous));
            } else {
                lines.add(content);
            }
        }
        return scope + String.join(PMD_LINE_BREAK, lines);
    }

    private String pmdInline(JsonNode node, String path) {
        return switch (node.path("type").asText()) {
            case "paragraph" -> runs(node, path);
            case "image" -> image(node, path);
            case "if", "for", "include" -> control(node, path, this::pmdInline, "");
            case "table" -> {
                warn("PMD_NESTED_TABLE", path, "Строки вложенной таблицы перенесены на отдельные строки ячейки.");
                String nested = blocks(node.path("rows"), path + "/rows", this::flattenPmdRow);
                yield nested.endsWith(PMD_LINE_BREAK) ? nested.substring(0, nested.length() - 1) : nested;
            }
            case "list" -> {
                warn("PMD_CELL_BLOCKS", path, "Список в ячейке перенесён как строчный текст.");
                var items = new ArrayList<String>();
                for (JsonNode item : node.path("items"))
                    items.add(blocks(item.path("children"), path + "/items", this::pmdInline));
                yield String.join(" · ", items);
            }
            default -> blocks(node.path("children"), path + "/children", this::pmdInline);
        };
    }

    private String flattenPmdRow(JsonNode row, String path) {
        if (row.has("type")) return control(row, path, this::flattenPmdRow, "");
        var cells = new ArrayList<String>();
        for (JsonNode cell : row.path("cells")) cells.add(pmdCell(cell, path + "/cells"));
        return String.join("\u00a0\u00a0", cells) + PMD_LINE_BREAK;
    }

    private int columns(JsonNode table) {
        int count = TableColumnSizing.count(table);
        if (table.path("columnWidthsMm").isArray() && count > 0) return count;
        return Math.max(count, dynamicColumns(table.path("rows")));
    }

    private int dynamicColumns(JsonNode n) {
        if (n.isMissingNode() || n.isNull()) return 0;
        if (n.isArray()) {
            int max = 0;
            for (JsonNode item : n) max = Math.max(max, dynamicColumns(item));
            return max;
        }
        if (n.path("cells").isArray()) {
            int columns = 0;
            for (JsonNode cell : n.path("cells")) columns += cell.path("colSpan").asInt(1);
            return columns;
        }
        return switch (n.path("type").asText()) {
            case "for" -> dynamicColumns(n.path("body"));
            case "if" -> Math.max(dynamicColumns(n.path("else")), Math.max(dynamicColumns(n.path("then")), dynamicColumns(n.path("branches"))));
            case "include" -> dynamicColumns(payload.path("resources").path(n.path("ref").asText()));
            default -> dynamicColumns(n.path("children"));
        };
    }

    private String image(JsonNode node, String path) {
        String src = node.path("src").asText();
        var expression = JINJA.matcher(src.strip());
        boolean dynamic = expression.matches() && expression.group(1) != null;
        String argument;
        if (dynamic) {
            if (typst) {
                argument = "{{ " + expression.group(1).strip() + " | typst_image_data }}";
            } else {
                usesDynamicPmdImages = true;
                argument = "{{ " + expression.group(1).strip() + " | pmd_asset_id }}";
            }
        } else {
            if (src.startsWith("asset:")) src = src.substring(6);
            src = payload.path("assets").path(src).asText(src);
            var image = TextTemplateProcessor.embeddedImage(src);
            if (!image.matches()) {
                warn("IMAGE_SOURCE", path, "Подключите изображение вручную. Исходная ссылка есть в JSON-версии.");
                return typst ? "#text(\"[Изображение]\")" : "\\[Изображение\\]";
            }
            String id = imageIds.computeIfAbsent(src, uri -> "dp-image-" + ++sequence);
            if (typst) {
                embeddedImages.putIfAbsent(id, "#let " + id + " = " + quote(image.group(2)) + "\n");
            } else {
                embedPmdImage(id, image.group(1), image.group(2));
            }
            argument = id;
        }
        var f = node.path("format");
        var placement = ImagePlacement.read(node);
        boolean overlay = placement.mode().equals("overlay");
        if (overlay && (f.path("widthMm").asDouble() <= 0 || f.path("heightMm").asDouble() <= 0))
            throw new IllegalArgumentException("IMAGE_DIMENSIONS_REQUIRED: " + path);
        var dimensions = new ArrayList<String>();
        if (f.has("widthMm")) dimensions.add("width: " + mm(f.path("widthMm").asDouble()));
        if (f.has("heightMm")) dimensions.add("height: " + mm(f.path("heightMm").asDouble()));
        if (typst) {
            usesTypstImages = true;
            if (overlay) dimensions.add("fit: \"stretch\"");
            String content = "#dp-image(" + argument + (dimensions.isEmpty() ? "" : ", " + String.join(", ", dimensions)) + ")";
            if (placement.rotationDeg() != 0) content = "#rotate(" + decimal(placement.rotationDeg()) + "deg)[" + content + "]";
            if (overlay) {
                usesTypstOverlays = true;
                String vertical = placement.verticalAlign().equals("center") ? "horizon" : placement.verticalAlign();
                if (placement.opacity() != 1) warn("TYPST_IMAGE_OPACITY", path, "Для прозрачности наложения используйте PNG с альфа-каналом.");
                return "#dp-overlay([" + content + "], " + quote(placement.anchor()) + ", " + quote(placement.layer())
                    + ", " + align(placement.horizontalAlign()) + ", " + vertical + ", " + mm(placement.xOffsetMm())
                    + ", " + mm(placement.yOffsetMm()) + ", " + ImagePlacement.zIndex(node)
                    + ", " + mm(page.contentWidthMm()) + ", " + quote(overlaySpec(placement, f, node)) + ") <dp-overlay-marker>";
            }
            if (!"inline".equals(placement.mode())) {
                warn("TYPST_IMAGE_PLACEMENT", path, "Изображение с обтеканием перенесено в поток.");
            }
            if ("inline".equals(placement.mode())) content = "#align(left)[" + content + "]";
            return content;
        }
        if (overlay) {
            if (placement.rotationDeg() != 0 || placement.opacity() != 1)
                warn("PMD_OVERLAY_STYLE", path, "Для наложения в PMD подготовьте поворот и прозрачность в самом файле изображения.");
            return ":dp-overlay{asset=" + argument + " spec=" + quote(overlaySpec(placement, f, node)) + "}";
        }
        if (!"inline".equals(placement.mode()) || placement.rotationDeg() != 0 || placement.opacity() != 1)
            warn("PMD_IMAGE_PLACEMENT", path, "PMD размещает изображение в потоке. Проверьте наложение, поворот и прозрачность.");
        String block = "![Изображение](asset:" + argument + ")";
        if (!dimensions.isEmpty()) {
            String css = String.join("; ", dimensions) + ";";
            // PMD images have no individual class; apply dimensions from a surrounding inline directive.
            String wrapper = "image-" + ++sequence;
            styles.append('.').append(wrapper).append(" img { ").append(css).append(" }\n");
            block = ":picture[" + block + "]{." + wrapper + "}";
        }
        return block;
    }

    private static String overlaySpec(ImagePlacement placement, JsonNode format, JsonNode node) {
        return String.join(",", placement.anchor(), placement.layer(), placement.horizontalAlign(),
            placement.verticalAlign(), decimal(placement.xOffsetMm()), decimal(placement.yOffsetMm()),
            decimal(format.path("widthMm").asDouble()), decimal(format.path("heightMm").asDouble()),
            Long.toString(ImagePlacement.zIndex(node)));
    }

    private void embedPmdImage(String id, String mime, String encoded) {
        embeddedImages.putIfAbsent(id, "%PMD:asset " + id + " " + mime + " base64\n" + encoded + "\n");
    }

    private String markup(String text) {
        var out = new StringBuilder();
        var tags = JINJA.matcher(text);
        int start = 0;
        while (tags.find()) {
            out.append(literal(text.substring(start, tags.start())));
            if (tags.group(1) != null) {
                String value = tags.group(1).strip();
                String rendered = "{{ " + value + " | " + (typst ? "typst_layout_string" : "pmd_text") + " }}";
                out.append(typst ? "#text(" + rendered + ")" : rendered);
            } else out.append(tags.group(2));
            start = tags.end();
        }
        return out.append(literal(text.substring(start))).toString();
    }

    private String literal(String text) {
        if (text.isEmpty()) return "";
        String line = text.replaceAll("\\R", " ");
        if (typst) return "#text(" + quote(line) + ")";
        return line.replaceAll("([\\p{Punct}])", "\\\\$1");
    }

    private String rule(String css) {
        String name = "dp-" + ++sequence;
        styles.append('.').append(name).append(" { ").append(css).append(" }\n");
        return name;
    }

    private void warn(String code, String path, String message) {
        warnings.putIfAbsent(code, new Issue(code, path, message, "warning"));
    }

    private static String quote(String text) { return Json.M.getNodeFactory().textNode(text).toString(); }
    private static String decimal(double number) {
        return java.math.BigDecimal.valueOf(number).stripTrailingZeros().toPlainString();
    }
    private static String length(double size, String unit) {
        return java.math.BigDecimal.valueOf(size).setScale(3, java.math.RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString() + unit;
    }
    private static String mm(double size) { return length(size, "mm"); }
    private static String pt(double size) { return length(size, "pt"); }
    private static String align(String value) {
        return switch (value) { case "right", "center" -> value; default -> "left"; };
    }
    private static String color(JsonNode value) { return color(value, "#000000"); }

    private static String color(JsonNode value, String fallback) {
        String color = value.asText();
        if (!COLOR.matcher(color).matches()) return fallback;
        return (color.startsWith("#") ? color : "#" + color).toLowerCase(Locale.ROOT);
    }
    private static String stroke(JsonNode f, String fallback) {
        if (!f.has("borderWidthPt") && !f.has("borderColor")) return fallback;
        double width = f.path("borderWidthPt").asDouble(0.5);
        return width == 0 ? "none" : pt(width) + " + rgb(" + quote(color(f.path("borderColor"), "#444444")) + ")";
    }
}
