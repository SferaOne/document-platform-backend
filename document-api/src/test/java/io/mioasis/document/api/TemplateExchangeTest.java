package io.mioasis.document.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.mioasis.document.api.templates.TemplateFormat;
import io.mioasis.document.api.templates.TemplateService;
import io.mioasis.document.api.templates.TemplateStore;
import io.mioasis.document.model.Json;
import org.apache.poi.util.Units;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STJcTable;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class TemplateExchangeTest {
    private final TemplateExchange exchange = new TemplateExchange(null, null);

    @Test
    void importsWordTableAndResolvesEmbeddedImageUsingLayoutAssets() throws Exception {
        byte[] png = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a0yQAAAAASUVORK5CYII=");
        var output = new ByteArrayOutputStream();
        try (var word = new XWPFDocument()) {
            word.createParagraph().createRun().addPicture(
                new ByteArrayInputStream(png), Document.PICTURE_TYPE_PNG, "logo.png", Units.toEMU(24), Units.toEMU(12));
            var table = word.createTable(1, 2);
            table.getCTTbl().getTblPr().addNewJc().setVal(STJcTable.START);
            table.getRow(0).getCell(0).setText("Invoice");
            word.write(output);
        }

        var imported = exchange.importFile("invoice.DOCX", output.toByteArray(), TemplateFormat.JSON);
        var layout = imported.payload().path("layout");
        assertEquals("Invoice", layout.at("/children/1/rows/0/cells/0/children/0/content/0/value").asText());
        var resolved = new ImageSourceResolver().resolveTree(layout, imported.payload().path("assets"));
        assertTrue(resolved.at("/children/0/src").asText().startsWith("data:image/png;base64,"));
    }

    @Test
    void importsMergedWorkbookCellsAndFormattedCachedFormulaValues() throws Exception {
        var output = new ByteArrayOutputStream();
        try (var book = new XSSFWorkbook()) {
            var sheet = book.createSheet("Budget");
            sheet.createRow(0).createCell(0).setCellValue("Amount");
            sheet.addMergedRegion(new org.apache.poi.ss.util.CellRangeAddress(0, 1, 0, 1));
            var cell = sheet.createRow(2).createCell(1);
            cell.setCellFormula("2+3");
            cell.setCellValue(5);
            var style = book.createCellStyle();
            style.setDataFormat(book.createDataFormat().getFormat("0.00"));
            cell.setCellStyle(style);
            book.write(output);
        }

        var imported = exchange.importFile("budget.xlsx", output.toByteArray(), TemplateFormat.JSON);
        var table = imported.payload().at("/layout/children/1");
        assertEquals(2, table.at("/rows/0/cells/0/rowSpan").asInt());
        assertEquals(2, table.at("/rows/0/cells/0/colSpan").asInt());
        assertEquals("5.00", table.at("/rows/2/cells/1/children/0/content/0/value").asText());
        assertTrue(table.at("/rows/1/cells").isEmpty());
    }

    @Test
    void switchesFromPersistedPmdToTypstUsingTheOriginalJsonModel() throws Exception {
        var original = Json.M.readTree("""
            {"format":"json","layout":{"type":"section","children":[
              {"type":"include","ref":"part.json"},
              {"type":"table","columnWidthsMm":[35,60],"rows":[{"cells":[
                {"children":[{"type":"table","rows":[{"cells":[{"children":[
                  {"type":"paragraph","content":[{"value":"nested"}]}
                ]}]}]}]},
                {"children":[{"type":"paragraph","content":[{"value":"{{ data.title }}"}]}]}
              ]}]}
            ]},"canvas":{"size":"A4","orientation":"landscape"},
            "resources":{"part.json":{"type":"paragraph","content":[{"value":"included"}]}},
            "style":{"defaultFontSizePt":11},"data":{"title":"Before"}}
            """);

        var pmd = exchange.convert(original, TemplateFormat.PMD);
        var saved = (ObjectNode) Json.M.readTree(pmd.payload().toString());
        saved.putObject("data").put("title", "After");
        var restored = exchange.convert(saved, TemplateFormat.JSON);
        assertEquals(original.path("layout"), restored.payload().path("layout"));
        assertEquals(original.path("resources"), restored.payload().path("resources"));
        assertEquals(original.path("canvas"), restored.payload().path("canvas"));
        assertEquals(original.path("style"), restored.payload().path("style"));
        assertEquals("After", restored.payload().at("/data/title").asText());
        assertTrue(restored.warnings().isEmpty());

        var direct = exchange.convert(restored.payload(), TemplateFormat.TYPST);
        var throughPmd = exchange.convert(saved, TemplateFormat.TYPST);
        assertEquals(direct, throughPmd);
        assertTrue(throughPmd.payload().path("source").asText().contains("{{ data.title"));
        assertEquals(restored, exchange.convert(throughPmd.payload(), TemplateFormat.JSON));
    }

    @Test
    void reportsWhenFormatSwitchUsesTheCanonicalModelInPlaceOfHandEdits() throws Exception {
        var canonical = Json.M.readTree("""
            {"layout":{"type":"paragraph","content":[{"value":"Canonical {{ data.title }}"}]}}
            """);
        var generated = exchange.convert(canonical, TemplateFormat.TYPST).payload();
        var edited = (ObjectNode) generated.deepCopy();
        edited.put("source", "Manually edited Typst output");
        edited.putObject("resources").put("part.j2", "Text fragment");

        var converted = exchange.convert(edited, TemplateFormat.PMD);
        assertEquals("TEXT_SOURCE_DIFFERS_FROM_JSON", converted.warnings().getFirst().code());
        assertTrue(converted.payload().path("source").asText().contains("Canonical"));
        assertFalse(converted.payload().path("source").asText().contains("Manually edited"));
        assertEquals("Manually edited Typst output", edited.path("source").asText());
        assertEquals(canonical.path("layout"), exchange.convert(converted.payload(), TemplateFormat.JSON).payload().path("layout"));
    }

    @Test
    void legacyTextDraftUsesPublishedCanonicalLayoutBeforeTryingTextImport() throws Exception {
        var oldPmd = Json.M.readTree("""
            {"format":"pmd","source":"Old projection","data":{"title":"Current"},"assets":{"current":"new"}}
            """);
        var original = Json.M.readTree("""
            {"format":"json","layout":{"type":"paragraph","content":[{"value":"{{ data.title }}"}]},
             "data":{"title":"Published"},"assets":{"original":"stored"}}
            """);
        var publishedText = exchange.convert(original, TemplateFormat.TYPST).payload();
        var id = UUID.randomUUID();
        var store = new TemplateStore(null) {
            @Override public Draft draft(UUID templateId) {
                assertEquals(id, templateId);
                return new Draft(oldPmd, 3);
            }

            @Override public Optional<JsonNode> latestCanonicalVersion(UUID templateId) {
                assertEquals(id, templateId);
                return Optional.of(publishedText);
            }
        };
        var controller = new EditorPreviewController(null, exchange, new TemplateService(store));

        var restored = controller.convert("json", id, oldPmd);
        assertEquals(original.path("layout"), restored.payload().path("layout"));
        assertEquals("Current", restored.payload().at("/data/title").asText());
        assertEquals("stored", restored.payload().at("/assets/original").asText());
        assertEquals("new", restored.payload().at("/assets/current").asText());
        assertEquals("JSON_ORIGIN_FROM_HISTORY", restored.warnings().getFirst().code());

        var switched = controller.convert("typst", id, oldPmd);
        assertTrue(switched.payload().path("source").asText().contains("{{ data.title"));
        assertEquals(original.path("layout"), switched.payload().at("/jsonOrigin/model/layout"));
    }

    @Test
    void embeddedJsonHasPriorityOverStoredDraftOrPublishedVersion() throws Exception {
        var original = Json.M.readTree("""
            {"layout":{"type":"paragraph","content":[{"value":"Original"}]}}
            """);
        var pmd = exchange.convert(original, TemplateFormat.PMD).payload();
        var result = exchange.convert(pmd, TemplateFormat.JSON, () -> fail("Stored fallback should not be read"));
        assertEquals(original.path("layout"), result.payload().path("layout"));
        assertTrue(result.warnings().isEmpty());
    }

    @Test
    void acceptsBareLayoutAndRoundTripsExportedTemplateWithItsData() throws Exception {
        String layout = """
            {"type":"section","children":[]}
            """;
        var bare = exchange.importFile("layout.json", layout.getBytes(StandardCharsets.UTF_8), TemplateFormat.JSON);
        assertEquals("section", bare.payload().at("/layout/type").asText());

        var snapshot = Json.M.readTree("""
            {"format":"typst","source":"#text({{ data.label | typst_string }})","data":{"label":"A"},
             "resources":{"head.j2":"header"}}
            """);
        var restored = exchange.importFile("report.template.json", Json.M.writeValueAsBytes(snapshot), TemplateFormat.TYPST);
        assertEquals(snapshot, restored.payload());
        assertTrue(restored.warnings().isEmpty());
    }
}
