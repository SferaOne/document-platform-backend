package io.mioasis.document.api;

import io.mioasis.document.api.templates.TemplateFormat;
import io.mioasis.document.api.text.DocumentLayoutTextConverter;
import io.mioasis.document.model.DocumentFonts;
import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DocumentLayoutTextConversionTest {
    private static final String PNG = "data:image/png;base64,"
        + "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/rQAAAABJRU5ErkJggg==";

    private final TextDocumentPipeline text = new TextDocumentPipeline(null);

    @Test
    void typstConversionKeepsNestedTablesConditionsTypedRowsAndEmbeddedAssets() throws Exception {
        var original = example();
        var result = DocumentLayoutTextConverter.convert(original, TemplateFormat.TYPST);
        assertEquals(original.path("data"), result.payload().path("data"));
        assertTrue(original.path("layout").isObject());
        var template = result.payload().path("source").asText();
        assertTrue(template.contains("{% if data.enabled %}"));
        assertTrue(template.contains("{% for item in data.rows %}"));
        assertTrue(template.contains("columns: (35mm, 75mm,)"));
        assertTrue(template.contains("colspan: 2"));
        assertTrue(template.contains("dp-image({{ data.image | typst_image_data }}"));
        assertEquals(2, template.split("#table\\(", -1).length - 1);

        var expanded = text.expand(result.payload(), null).source();
        assertTrue(expanded.contains("#text(\"Клиент \\\"А\\\"\")"), expanded.substring(0, 400));
        assertTrue(expanded.contains("(12, "), "XLSX metadata should keep the numeric type");
        assertTrue(expanded.contains(PNG.substring(PNG.indexOf(',') + 1)));
    }

    @Test
    void typstMetadataQuotesEachPlaceholderInCompositeCells() throws Exception {
        var payload = Json.M.readTree("""
            {
              "data": {
                "decision": "Решение принято 03.11.2026",
                "regress": "Регресс: нет",
                "amount": "2 500 000,00",
                "currency": "руб.",
                "deductible": 15000
              },
              "layout": {"type":"section","children":[{"type":"table","rows":[
                {"cells":[{"children":[{"type":"paragraph","content":[
                  {"value":"{{ data.decision }} \\\"{{ data.regress }}\\\"" }
                ]}]}]},
                {"cells":[{"children":[{"type":"paragraph","content":[
                  {"value":"{{ data.amount }}"},{"value":"{{ data.currency }}"}
                ]}]}]},
                {"cells":[{"children":[{"type":"paragraph","content":[
                  {"value":"{{ data.deductible }}"}
                ]}]}]}
              ]}]}
            }
            """);
        var result = DocumentLayoutTextConverter.convert(payload, TemplateFormat.TYPST);
        String expanded = text.expand(result.payload(), null).source();
        assertTrue(expanded.contains("(\"Решение принято 03.11.2026\" + \" \\\"\" + \"Регресс: нет\" + \"\\\"\", ),"), expanded);
        assertTrue(expanded.contains("(\"2 500 000,00\" + \" \" + \"руб.\", ),"), expanded);
        assertTrue(expanded.contains("(15000, ),"), expanded);
    }

    @Test
    void pmdConvertsValuesAndReportsNestedTableAndWidths() throws Exception {
        var original = example();
        var result = DocumentLayoutTextConverter.convert(original, TemplateFormat.PMD);
        var notices = result.warnings().stream().map(LayoutValidator.Issue::code).toList();
        assertTrue(notices.contains("PMD_NESTED_TABLE"));
        assertTrue(notices.contains("PMD_COLUMN_WIDTHS"));
        var expanded = text.expand(result.payload(), null).source();
        assertTrue(expanded.startsWith("%PMD-0.1\n"));
        assertTrue(expanded.contains("Клиент \\\"А\\\""));
        assertTrue(expanded.contains("| 12 |"));
        assertTrue(expanded.contains("%PMD:asset dp-asset-7374616d702e706e67 image/png base64"));
        assertTrue(expanded.contains("@font-face"));
    }

    @Test
    void pmdUsesExplicitWidthsForTablesWithoutHeaders() throws Exception {
        var original = example();
        var table = (com.fasterxml.jackson.databind.node.ObjectNode) original.path("layout").path("children").get(0);
        table.put("headerRows", 0);
        var pmd = DocumentLayoutTextConverter.convert(original, TemplateFormat.PMD);
        var source = pmd.payload().path("source").asText();

        assertTrue(source.contains("th { font-weight: 400; }"));
        assertTrue(source.contains("font-weight: 700;"));
        assertTrue(source.contains("th.dp-1-c0 { padding-inline-start: 99.212pt; }"));
        assertTrue(source.contains("th.dp-1-c1 { padding-inline-start: 212.598pt; }"));
        assertTrue(source.contains("border-top: 0.5pt solid #444444; border-inline-start: 0.5pt solid #444444;"));
        assertTrue(source.contains("border-bottom: 0.5pt solid #444444; border-inline-end: 0.5pt solid #444444;"));
    }

    @Test
    void preservesRowMinimumAndCellPaddingInTextFormats() throws Exception {
        var original = example();
        var table = (com.fasterxml.jackson.databind.node.ObjectNode) original.path("layout").path("children").get(0);
        table.putObject("format").put("paddingMm", 0.3);
        var row = (com.fasterxml.jackson.databind.node.ObjectNode) table.path("rows").get(0);
        row.put("heightMm", 26.335);
        var cell = (com.fasterxml.jackson.databind.node.ObjectNode) row.path("cells").get(0);
        cell.putObject("format").put("paddingMm", 1);

        String pmd = DocumentLayoutTextConverter.convert(original, TemplateFormat.PMD).payload().path("source").asText();
        assertTrue(pmd.contains(":: column {.dp-row-guide}"));
        assertTrue(pmd.contains(".dp-row-guide { padding-bottom: 28.511mm; }"));
        String typst = DocumentLayoutTextConverter.convert(original, TemplateFormat.TYPST).payload().path("source").asText();
        assertTrue(typst.contains("#dp-row-min(26.511mm)["));
        assertTrue(typst.contains("calc.max(minimum, natural.height)"));
    }

    @Test
    void preservesParagraphLayoutAcrossTheTargetFormats() throws Exception {
        var original = example();
        var children = (com.fasterxml.jackson.databind.node.ArrayNode) original.path("layout").path("children");
        var paragraph = children.addObject();
        paragraph.put("type", "paragraph")
            .putObject("format").put("align", "right").put("firstLineIndentMm", 5);
        paragraph.putArray("content").addObject().put("value", "First\nsecond");
        var table = (com.fasterxml.jackson.databind.node.ObjectNode) children.get(0);
        var cell = (com.fasterxml.jackson.databind.node.ObjectNode) table.path("rows").path(0).path("cells").path(0);
        ((com.fasterxml.jackson.databind.node.ObjectNode) cell.path("children").path(0)).putObject("format").put("align", "center");
        ((com.fasterxml.jackson.databind.node.ArrayNode) cell.path("children")).add(paragraph.deepCopy());

        var pmd = DocumentLayoutTextConverter.convert(original, TemplateFormat.PMD);
        String pmdSource = text.expand(pmd.payload(), null).source();
        assertTrue(pmdSource.contains("body { font-family: \"" + DocumentFonts.defaultFamily().name() + "\", \"Noto Serif\"; }"));
        assertTrue(pmdSource.contains("\u2028First second"));
        assertTrue(pmdSource.contains("text-indent: 5mm;"));

        var typst = DocumentLayoutTextConverter.convert(original, TemplateFormat.TYPST);
        String typstSource = typst.payload().path("source").asText();
        assertTrue(typstSource.contains("#par(first-line-indent: (amount: 5mm, all: true)"));
        assertTrue(typstSource.contains("#text(\"First second\")"));
        assertTrue(text.expand(typst.payload(), null).source().contains("#set text(font: \"" + DocumentFonts.defaultFamily().name() + "\")"));
        assertTrue(typstSource.contains("#set align(right)"));
        assertTrue(typstSource.contains("#align(left)[#dp-image("));
    }

    @Test
    void serializesDynamicOverlayImagesAndPreservesTheirLayer() throws Exception {
        var original = example();
        var image = (com.fasterxml.jackson.databind.node.ObjectNode) original.path("layout")
            .path("children").get(1).path("then").get(0).path("format");
        image.putObject("placement").put("mode", "overlay").put("layer", "behind").put("zIndex", 4)
            .put("anchor", "page").putObject("horizontal").put("offsetMm", 12);
        var pmd = DocumentLayoutTextConverter.convert(original, TemplateFormat.PMD);
        var typst = DocumentLayoutTextConverter.convert(original, TemplateFormat.TYPST);
        assertTrue(text.expand(pmd.payload(), null).source().contains(
            ":dp-overlay{asset=dp-asset-7374616d702e706e67 spec=\"page,behind,left,top,12,0,10,10,4\"}"));
        var resolved = text.expand(typst.payload(), null).source();
        assertTrue(resolved.contains("background: dp-overlay-layer(\"behind\")"));
        assertTrue(resolved.contains("\"page\", \"behind\", left, top, 12mm, 0mm, 4,"));
    }

    private static com.fasterxml.jackson.databind.node.ObjectNode example() throws Exception {
        var payload = (com.fasterxml.jackson.databind.node.ObjectNode) Json.M.readTree("""
            {
              "data": {"title": "Клиент \\"А\\"", "enabled": true, "rows": [12], "image": "stamp.png"},
              "canvas": {"size": "A4", "orientation": "landscape"},
              "layout": {"type": "section", "children": [
                {"type": "table", "headerRows": 1, "columnWidthsMm": [35, 75], "rows": [
                  {"cells": [{"colSpan": 2, "children": [
                    {"type":"paragraph","content":[{"value":"{{ data.title }}","style":{"bold":true}}]}
                  ]}]},
                  {"type":"for","each":"data.rows","as":"item","body":{"cells":[
                    {"children":[{"type":"paragraph","content":[{"value":"{{ item }}"}]}]},
                    {"children":[{"type":"table","headerRows":1,"rows":[{"cells":[{"children":[
                      {"type":"paragraph","content":[{"value":"Вложенная таблица"}]}
                    ]}]}]}]}
                  ]}}
                ]},
                {"type":"if","test":"data.enabled","then":[
                  {"type":"image","src":"{{ data.image }}","format":{"widthMm":10,"heightMm":10}}
                ]}
              ]}
            }
            """);
        payload.putObject("assets").put("stamp.png", PNG);
        return payload;
    }
}
