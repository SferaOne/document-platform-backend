package io.mioasis.document.docx;

import io.mioasis.document.model.DocumentModel;
import io.mioasis.document.model.Json;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.apache.xmlbeans.XmlCursor;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.drawingml.x2006.wordprocessingDrawing.CTAnchor;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDrawing;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STJcTable;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocxRendererTest {
    private static final String PNG = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==";
    private static final String TABLE_WITH_SPANS = """
            {
              "type": "section",
              "children": [
                {"type": "paragraph", "runs": [{"value": "Заголовок"}]},
                {"type": "table",
                 "columnWidthsMm": [40, 40, 40],
                 "rows": [
                   {"cells": [{"colSpan": 3, "format": {"backgroundColor": "#DDEEFF"},
                               "children": [{"type": "paragraph", "runs": [{"value": "Общий заголовок"}]}]}]},
                   {"cells": [{"rowSpan": 2,
                               "children": [{"type": "paragraph", "runs": [{"value": "Общая категория"}]}]},
                              {"children": [{"type": "paragraph", "runs": [{"value": "Вариант А"}]}]},
                              {"children": [{"type": "paragraph", "runs": [{"value": "100"}]}]}]},
                   {"cells": [{"children": [{"type": "paragraph", "runs": [{"value": "Вариант Б"}]}]},
                              {"children": [{"type": "paragraph", "runs": [{"value": "200"}]}]}]}
                 ]}
              ]
            }
            """;

    @Test
    void rendersParagraphsAndMergedTable() throws Exception {
        try (XWPFDocument document = render(TABLE_WITH_SPANS)) {
            assertEquals("Заголовок", document.getParagraphs().get(0).getText());
            assertEquals(1, document.getTables().size());

            XWPFTable table = document.getTables().get(0);
            assertEquals(3, table.getNumberOfRows());
            assertEquals(3, table.getCTTbl().getTblGrid().sizeOfGridColArray());
            assertEquals(BigInteger.valueOf(2268), table.getCTTbl().getTblGrid().getGridColArray(0).getW());

            XWPFTableRow header = table.getRow(0);
            assertEquals(1, header.getTableCells().size());
            assertEquals(BigInteger.valueOf(3), gridSpan(header.getCell(0)));
            assertEquals("DDEEFF", header.getCell(0).getCTTc().getTcPr().getShd().xgetFill().getStringValue());
            assertEquals("Общий заголовок", header.getCell(0).getText());
            assertEquals(BigInteger.valueOf(6804),header.getCell(0).getCTTc().getTcPr().getTcW().getW());

            assertEquals(STMerge.RESTART, vMerge(table.getRow(1).getCell(0)));
            assertEquals(STMerge.CONTINUE, vMerge(table.getRow(2).getCell(0)));
            assertEquals("Общая категория", table.getRow(1).getCell(0).getText());
            assertEquals("Вариант Б", table.getRow(2).getCell(1).getText());
            assertEquals("200", table.getRow(2).getCell(2).getText());
        }
    }

    @Test
    void tableAlignmentKeepsPhysicalColumnWidths() throws Exception {
        try (XWPFDocument document=render("""
                 {"type":"table","columnWidthsMm":[40,60],"format":{"align":"center"},
                  "rows":[{"cells":[{},{}]}]}
                 """)) {
            XWPFTable table=document.getTables().get(0);
            assertEquals(STJcTable.CENTER, table.getCTTbl().getTblPr().getJc().getVal());
            assertEquals(BigInteger.valueOf(2268),table.getCTTbl().getTblGrid().getGridColArray(0).getW());
        }
    }

    @Test
    void writesEveryParagraphBlockOfACell() throws Exception {
        try (XWPFDocument document = render("""
                {"type":"table","rows":[{"cells":[{"children":[
                  {"type":"paragraph","runs":[{"value":"Первый"}]},
                  {"type":"paragraph","runs":[{"value":"Второй"}]}]}]}]}
                """)) {
            XWPFTableCell cell = document.getTables().get(0).getRow(0).getCell(0);

            assertEquals(2, cell.getParagraphs().size());
            assertEquals("Первый", cell.getParagraphs().get(0).getText());
            assertEquals("Второй", cell.getParagraphs().get(1).getText());
        }
    }

    @Test
    void keepsParagraphWithNextOnAFreshDocument() throws Exception {
        try (XWPFDocument document = render("""
                {"type":"paragraph","format":{"keepWithNext":true},"runs":[{"value":"Заголовок"}]}
                """)) {
            assertTrue(document.getParagraphs().get(0).isKeepNext());
        }
    }

    @Test
    void horizontalContainerRendersMixedChildrenInIndependentCells() throws Exception {
        try (XWPFDocument document = render("""
            {"type":"container","format":{"direction":"horizontal","gapMm":3},"children":[
              {"type":"paragraph","runs":[{"value":"Left"}]},
              {"type":"container","children":[
                {"type":"paragraph","runs":[{"value":"Middle one"}]},
                {"type":"paragraph","runs":[{"value":"Middle two"}]}]},
              {"type":"table","rows":[{"cells":[{"children":[{"type":"paragraph","runs":[{"value":"Right"}]}]}]}]}
            ]}
            """)) {
            XWPFTable layout = document.getTables().get(0);
            assertEquals(5, layout.getRow(0).getTableCells().size());
            assertEquals("Left", layout.getRow(0).getCell(0).getText());
            assertEquals(2, layout.getRow(0).getCell(2).getParagraphs().size());
            assertEquals("Middle one", layout.getRow(0).getCell(2).getParagraphs().get(0).getText());
            assertEquals("Middle two", layout.getRow(0).getCell(2).getParagraphs().get(1).getText());
            assertEquals("Right", layout.getRow(0).getCell(4).getTables().get(0).getRow(0).getCell(0).getText());
        }
    }

    @Test
    void horizontalContainerSerializesTwoFiveColumnTablesInOneRenderingGrid() throws Exception {
        String table = "{\"type\":\"table\",\"columnWidthsMm\":[10,18,26,18,23],\"rows\":[{\"cells\":[{},{},{},{},{}]}]}";
        String json = "{\"type\":\"container\",\"format\":{\"direction\":\"horizontal\"},\"children\":[" + table + "," + table + "]}";
        try (XWPFDocument document = render(json)) {
            XWPFTable outer = document.getTables().get(0);
            // ContainerRenderer already serializes homogeneous simple tables
            // into one rendering grid, retaining both sets of five columns.
            assertEquals(10, outer.getRow(0).getTableCells().size());
            assertEquals(10, outer.getCTTbl().getTblGrid().sizeOfGridColArray());
        }
    }

    @Test
    void keepsInlineImageInline() throws Exception {
        try (XWPFDocument document = render(image("inline", "square"))) {
            CTDrawing drawing = onlyDrawing(document);
            assertEquals(1, drawing.sizeOfInlineArray());
            assertEquals(0, drawing.sizeOfAnchorArray());
        }
    }

    @Test
    void anchorsFloatingImageInSchemaOrder() throws Exception {
        try (XWPFDocument document = render(image("floating", "square"))) {
            CTDrawing drawing = onlyDrawing(document);
            assertEquals(0, drawing.sizeOfInlineArray());
            assertEquals(List.of("simplePos", "positionH", "positionV", "extent",
                    "wrapSquare", "docPr", "graphic"), childNames(drawing.getAnchorArray(0)));
        }
    }

    @Test
    void anchorsOverlayImageWithoutWrap() throws Exception {
        try (XWPFDocument document = render(image("overlay", "square"))) {
            assertEquals(List.of("simplePos", "positionH", "positionV", "extent",
                    "wrapNone", "docPr", "graphic"), childNames(onlyDrawing(document).getAnchorArray(0)));
        }
    }

    @Test
    void anchorsImageWithTopBottomWrap() throws Exception {
        try (XWPFDocument document = render(image("floating", "topBottom"))) {
            assertEquals(List.of("simplePos", "positionH", "positionV", "extent",
                    "wrapTopAndBottom", "docPr", "graphic"), childNames(onlyDrawing(document).getAnchorArray(0)));
        }
    }

    @Test
    void rejectsUnknownBlockType() throws Exception {
        var root = Json.M.readTree("{\"type\":\"video\"}");

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> new DocxRenderer().render(documentModel(root)));

        assertEquals("UNKNOWN_COMPONENT_TYPE: video", error.getMessage());
    }

    @Test
    void nestedTableEndsWithParagraphAndHasNoLeadingBlank() throws Exception {
        try (var document=render("""
          {"type":"table","rows":[{"cells":[{"children":[
            {"type":"table","rows":[{"cells":[{}]}]}
          ]}]}]}
          """)) {
            var cell=document.getTables().get(0).getRow(0).getCell(0);
            assertEquals("p",cell.getCTTc().getDomNode().getLastChild().getLocalName());
            assertEquals("tbl",cell.getCTTc().getDomNode().getFirstChild().getNextSibling().getLocalName());
            assertEquals(1,cell.getParagraphs().size());
        }
    }

    @Test
    void zeroBorderTablesDoNotInheritPoiDefaultBorders() throws Exception {
        try (var document=render("""
          {"type":"table","format":{"borderWidthPt":0},"rows":[{"cells":[{}]}]}
          """)) {
            var table=document.getTables().get(0);
            assertTrue(!table.getCTTbl().getTblPr().isSetTblBorders());
            assertTrue(!table.getRow(0).getCell(0).getCTTc().getTcPr().isSetTcBorders());
        }
    }

    @Test
    void separatesAdjacentIndependentTables() throws Exception {
        try (var document=render("""
          {"type":"section","children":[
            {"type":"table","rows":[{"cells":[{}]}]},
            {"type":"table","rows":[{"cells":[{},{}]}]}
          ]}
          """)) {
            assertEquals(2,document.getTables().size());
            assertEquals("p",document.getTables().get(0).getCTTbl().getDomNode().getNextSibling().getLocalName());
            assertEquals(2,document.getTables().get(1).getRow(0).getTableCells().size());
        }
    }

    @Test
    void overlappingImagesHaveIndependentZOrderAndPageOffsets() throws Exception {
        String top=image("overlay","none").replace("\"mode\":\"overlay\"", "\"mode\":\"overlay\",\"anchor\":\"page\",\"layer\":\"front\",\"zIndex\":3,\"horizontal\":{\"offsetMm\":30},\"vertical\":{\"offsetMm\":190}");
        String below=image("overlay","none").replace("\"mode\":\"overlay\"", "\"mode\":\"overlay\",\"anchor\":\"page\",\"layer\":\"front\",\"zIndex\":2");
        String paragraph = "{\"type\":\"paragraph\",\"runs\":[{\"value\":\"Caption\"}]}";
        try (var document=render("{\"type\":\"section\",\"children\":[" + paragraph + "," + top + "," + below + "]}")) {
            assertEquals(1, document.getParagraphs().size());
            var target = document.getParagraphs().getFirst();
            assertEquals("Caption", target.getText());
            var first = target.getCTP().getRArray(1).getDrawingArray(0).getAnchorArray(0);
            var second = target.getCTP().getRArray(2).getDrawingArray(0).getAnchorArray(0);
            assertTrue(first.getRelativeHeight() > second.getRelativeHeight());
            assertTrue(second.getRelativeHeight() >= 251658240);
            assertTrue(first.getAllowOverlap());
            assertTrue(!first.getBehindDoc());
            assertTrue(!first.getLayoutInCell());
            assertTrue(first.isSetWrapNone());
            assertEquals(1080000,first.getPositionH().getPosOffset());
            assertEquals(6840000,first.getPositionV().getPosOffset());
        }
        for(String invalid:List.of("-1","1.5","4294967296","\"3\"")) {
            String bad=top.replace("\"zIndex\":3","\"zIndex\":"+invalid);
            assertThrows(IllegalArgumentException.class,()->render(bad));
        }
    }

    private static XWPFDocument render(String json) throws Exception {
        byte[] bytes = new DocxRenderer().render(documentModel(Json.M.readTree(json)));
        return new XWPFDocument(new ByteArrayInputStream(bytes));
    }

    private static String image(String mode, String wrap) {
        return """
                {"type":"image",
                 "src":"data:image/png;base64,%s",
                 "format":{"widthMm":10,"heightMm":10,
                           "placement":{"mode":"%s","wrap":"%s"}}}
                """.formatted(PNG, mode, wrap);
    }

    private static CTDrawing onlyDrawing(XWPFDocument document) {
        assertEquals(1, document.getDocument().getBody().sizeOfPArray());
        CTP paragraph = document.getDocument().getBody().getPArray(0);
        assertEquals(1, paragraph.sizeOfRArray());
        return paragraph.getRArray(0).getDrawingArray(0);
    }

    private static List<String> childNames(CTAnchor anchor) {
        List<String> names = new ArrayList<>();
        try (XmlCursor cursor = anchor.newCursor()) {
            if (!cursor.toFirstChild()) return names;
            do {
                names.add(cursor.getName().getLocalPart());
            } while (cursor.toNextSibling());
        }
        return names;
    }

    private static DocumentModel documentModel(com.fasterxml.jackson.databind.JsonNode root) {
        return new DocumentModel("0.3", Json.object(), root, Json.object());
    }

    private static BigInteger gridSpan(XWPFTableCell cell) {
        CTTcPr properties = cell.getCTTc().getTcPr();
        return properties == null || !properties.isSetGridSpan() ? null : properties.getGridSpan().getVal();
    }

    private static STMerge.Enum vMerge(XWPFTableCell cell) {
        CTTcPr properties = cell.getCTTc().getTcPr();
        return properties == null || !properties.isSetVMerge() ? null : properties.getVMerge().getVal();
    }
}
