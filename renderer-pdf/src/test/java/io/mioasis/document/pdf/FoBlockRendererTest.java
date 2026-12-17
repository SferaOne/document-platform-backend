package io.mioasis.document.pdf;

import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoBlockRendererTest {
    @Test
    void rendersParagraphRunsAndEscapesText() throws Exception {
        String fo = render("""
                {"type":"paragraph","format":{"align":"center","spaceAfterMm":2},
                 "runs":[{"value":"A & B <C>","style":{"bold":true,"fontSizePt":14}}]}
                """);

        assertTrue(fo.contains("<fo:block text-align=\"center\" space-after=\"2.0mm\">"), fo);
        assertTrue(fo.contains("<fo:inline font-weight=\"bold\" font-size=\"14.0pt\">A &amp; B &lt;C&gt;</fo:inline>"), fo);
    }

    @Test
    void tableAlignmentShiftsFixedWidthGridWithinContentArea() throws Exception {
        String centered = render("""
                {"type":"table","columnWidthsMm":[40,60],"format":{"align":"center"},
                 "rows":[{"cells":[{},{}]}]}
                """);
        assertTrue(centered.contains("start-indent=\"45.0mm\""), centered);
        String right = render("""
                {"type":"table","columnWidthsMm":[40,60],"format":{"align":"right"},
                 "rows":[{"cells":[{},{}]}]}
                """);
        assertTrue(right.contains("start-indent=\"90.0mm\""), right);
        String left = render("""
                {"type":"table","columnWidthsMm":[40,60],"rows":[{"cells":[{},{}]}]}
                """);
        assertFalse(left.contains("start-indent="), left);
    }

    @Test
    void rendersListLabels() throws Exception {
        String fo = render("""
                {"type":"list","ordered":true,"start":3,
                 "items":[{"children":[{"type":"paragraph","runs":[{"value":"Первый"}]}]},
                          {"children":[{"type":"paragraph","runs":[{"value":"Второй"}]}]}]}
                """);

        assertTrue(fo.contains("<fo:list-item-label end-indent=\"label-end()\"><fo:block>3.</fo:block>"), fo);
        assertTrue(fo.contains("<fo:list-item-label end-indent=\"label-end()\"><fo:block>4.</fo:block>"), fo);
        assertTrue(fo.contains("Первый"), fo);
    }

    @Test
    void rendersTableSpansAndFormatting() throws Exception {
        var root = Json.M.readTree("""
                {"type":"table","columnWidthsMm":[40,60],
                 "rows":[{"cells":[{"colSpan":2,"rowSpan":2,"format":{"backgroundColor":"#DDEEFF","verticalAlign":"center"},
                                    "children":[{"type":"paragraph","runs":[{"value":"Общее"}]}]}]},
                         {"cells":[]},
                         {"cells":[{"children":[]},{}]}]}
                """);
        var document = new io.mioasis.document.model.DocumentModel("0.3", Json.object(), root, Json.object());
        var renderer = new PdfRenderer();
        String fo = renderer.toFo(document);
        byte[] pdf = renderer.render(document);
        assertEquals("%PDF-", new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII));

        assertTrue(fo.contains("<fo:table-column column-width=\"40.0mm\"/>"), fo);
        assertTrue(fo.contains("number-columns-spanned=\"2\""), fo);
        assertTrue(fo.contains("number-rows-spanned=\"2\""), fo);
        assertTrue(fo.contains("background-color=\"#DDEEFF\""), fo);
        assertTrue(fo.contains("display-align=\"center\""), fo);
    }

    @Test
    void horizontalContainerDispatchesMixedNestedBlocksAndGap() throws Exception {
        String fo = render("""
            {"type":"container","format":{"direction":"horizontal","gapMm":3},"children":[
              {"type":"paragraph","runs":[{"value":"Left"}]},
              {"type":"container","children":[{"type":"paragraph","runs":[{"value":"Middle"}]}]},
              {"type":"table","rows":[{"cells":[{"children":[{"type":"paragraph","runs":[{"value":"Right"}]}]}]}]}
            ]}
            """);
        assertEquals(3, fo.split("proportional-column-width\\(1\\)", -1).length - 1);
        assertEquals(2, fo.split("column-width=\"3.0mm\"", -1).length - 1);
        assertTrue(fo.contains("Left"));
        assertTrue(fo.contains("Middle"));
        assertTrue(fo.contains("Right"));
    }

    @Test
    void rejectsUnknownBlockType() throws Exception {
        var block = Json.M.readTree("{\"type\":\"video\"}");
        var context = new FoContext(new StringBuilder(), FoDispatcher.defaults());

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> context.render(block));

        assertEquals("UNKNOWN_COMPONENT_TYPE: video", error.getMessage());
    }

    @Test
    void rejectsImageExplicitly() throws Exception {
        var block = Json.M.readTree("{\"type\":\"image\"}");
        var context = new FoContext(new StringBuilder(), FoDispatcher.defaults());

        assertThrows(IllegalArgumentException.class, () -> context.render(block));
    }

    @Test
    void containerIsTransparent() throws Exception {
        String fo = render("""
                {"type":"section","children":[{"type":"paragraph","runs":[{"value":"Текст"}]}]}
                """);

        assertTrue(fo.startsWith("<fo:block><fo:block"), fo);
        assertFalse(fo.contains("fo:table"), fo);
    }

    @Test
    void rendersHeaderOnlyNestedTablesAsNonemptyBodies() throws Exception {
        var root = Json.M.readTree("""
          {"type":"table","headerRows":1,"format":{"widthMode":"fill"},"rows":[{"cells":[
            {"children":[{"type":"paragraph","runs":[{"value":"Bank"}]}]},
            {"children":[{"type":"table","headerRows":1,"format":{"widthMode":"fill"},
              "rows":[{"cells":[{"children":[{"type":"paragraph","runs":[{"value":"BIK"}]}]},{}]}]}]}
          ]}]}
          """);
        var dm = new io.mioasis.document.model.DocumentModel("0.3", Json.object(), root, Json.object());
        var renderer = new PdfRenderer();
        String fo = renderer.toFo(dm);
        assertFalse(fo.contains("<fo:table-header>"), fo);
        assertFalse(fo.contains("<fo:table-body></fo:table-body>"), fo);
        byte[] pdf = renderer.render(dm);
        assertEquals("%PDF-", new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII));
    }

    @Test
    void retainsRepeatingHeadersWhenBodyRowsExist() throws Exception {
        String fo = render("""
          {"type":"table","headerRows":1,"rows":[{"cells":[{}]},{"cells":[{}]}]}
          """);
        assertTrue(fo.contains("<fo:table-header><fo:table-row>"), fo);
        assertTrue(fo.contains("<fo:table-body><fo:table-row>"), fo);
    }

    @Test
    void rendersPageBoundOverlaysWithExplicitLayerOrder() throws Exception {
        var root = Json.M.readTree("""
            {"type":"section","children":[
              {"type":"paragraph","runs":[{"value":"Text underneath"}]},
              {"type":"image","src":"data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
               "format":{"widthMm":20,"heightMm":20,"placement":{"mode":"overlay","anchor":"page","zIndex":3}}}
            ]}
            """);
        var dm = new io.mioasis.document.model.DocumentModel("0.3", Json.object(), root, Json.object());
        var renderer = new PdfRenderer();
        assertTrue(renderer.toFo(dm).indexOf("dp-image-overlay-0") < renderer.toFo(dm).indexOf("Text underneath"));
        byte[] pdf = renderer.render(dm);
        assertEquals("%PDF-", new String(pdf, 0, 5, java.nio.charset.StandardCharsets.US_ASCII));
        assertTrue(new String(pdf, java.nio.charset.StandardCharsets.ISO_8859_1).contains("/Subtype /Image"));
    }

    private static String render(String json) throws Exception {
        StringBuilder out = new StringBuilder();
        new FoContext(out, FoDispatcher.defaults()).render(Json.M.readTree(json));
        return out.toString();
    }
}
