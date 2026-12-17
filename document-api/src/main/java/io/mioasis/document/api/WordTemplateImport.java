package io.mioasis.document.api;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.mioasis.document.model.CanvasGeometry;
import io.mioasis.document.model.Json;
import org.apache.poi.xwpf.usermodel.IBody;
import org.apache.poi.xwpf.usermodel.XWPFPictureData;
import org.apache.poi.xwpf.usermodel.UnderlinePatterns;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.drawingml.x2006.wordprocessingDrawing.CTAnchor;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STJcTable;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class WordTemplateImport {
    private static final int MAX_BLOCKS = 10_000;

    private final ObjectNode payload = TemplateImportLayout.payload();
    private final ObjectNode assets = payload.putObject("assets");
    private final Map<String, String> imageIds = new HashMap<>();
    private int blocks;
    private int imageBytes;

    static ObjectNode read(byte[] bytes) throws IOException {
        var reader = new WordTemplateImport();
        try (var document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            reader.readPage(document);
            reader.readBody(document, TemplateImportLayout.children(reader.payload), 0);
        }
        return reader.payload;
    }

    private void readPage(XWPFDocument document) {
        var section = document.getDocument().getBody().getSectPr();
        if (section == null) return;
        var canvas = Json.object();
        var size = section.getPgSz();
        if (size != null) {
            double width = millimetres(size.getW(), 210);
            double height = millimetres(size.getH(), 297);
            canvas.put("pageWidthMm", width).put("pageHeightMm", height)
                .put("orientation", width > height ? "landscape" : "portrait");
        }
        var margins = section.getPgMar();
        if (margins != null) {
            canvas.putObject("margins")
                .put("leftMm", Math.max(0, millimetres(margins.getLeft(), 31.75)))
                .put("rightMm", Math.max(0, millimetres(margins.getRight(), 31.75)))
                .put("topMm", Math.max(0, millimetres(margins.getTop(), 25.4)))
                .put("bottomMm", Math.max(0, millimetres(margins.getBottom(), 25.4)));
        }
        CanvasGeometry.from(canvas);
        payload.set("canvas", canvas);
    }

    private void readBody(IBody body, ArrayNode output, int depth) throws IOException {
        if (depth > 24) throw TemplateImportLayout.tooManyBlocks();
        for (var element : body.getBodyElements()) {
            if (++blocks > MAX_BLOCKS) throw TemplateImportLayout.tooManyBlocks();
            if (element instanceof XWPFParagraph paragraph) readParagraph(paragraph, output);
            if (element instanceof XWPFTable table && !table.getRows().isEmpty()) {
                readTable(table, output, depth, body instanceof XWPFTableCell);
            }
        }
    }

    private void readParagraph(XWPFParagraph paragraph, ArrayNode output) throws IOException {
        var block = Json.object().put("type", "paragraph");
        var format = block.putObject("format");
        format.put("align", switch (paragraph.getAlignment()) {
            case CENTER -> "center";
            case RIGHT -> "right";
            case BOTH, DISTRIBUTE -> "justify";
            default -> "left";
        });
        if (paragraph.getSpacingBefore() >= 0) format.put("spaceBeforeMm", millimetres(paragraph.getSpacingBefore(), 0));
        if (paragraph.getSpacingAfter() >= 0) format.put("spaceAfterMm", millimetres(paragraph.getSpacingAfter(), 0));
        if (paragraph.getIndentationFirstLine() > 0) {
            format.put("firstLineIndentMm", millimetres(paragraph.getIndentationFirstLine(), 0));
        }
        if (paragraph.isPageBreak()) format.put("pageBreakBefore", true);

        var content = block.putArray("content");
        var images = Json.M.createArrayNode();
        for (var run : paragraph.getRuns()) {
            String value = run.text();
            if (!value.isEmpty()) readRun(run, value, content);
            readImages(run, images, paragraph.getBody() instanceof XWPFTableCell);
        }
        // Keep the original text anchor for overlays. Inline images are separate editable blocks.
        if (!content.isEmpty() || images.isEmpty() || paragraph.isPageBreak()) output.add(block);
        output.addAll(images);
    }

    private static void readRun(XWPFRun run, String value, ArrayNode content) {
        var style = content.addObject().put("value", value).putObject("style");
        if (run.isBold()) style.put("bold", true);
        if (run.isItalic()) style.put("italic", true);
        if (run.isStrikeThrough()) style.put("strikeThrough", true);
        if (run.getUnderline() != UnderlinePatterns.NONE) style.put("underline", true);
        if (run.getFontSizeAsDouble() != null && run.getFontSizeAsDouble() > 0) {
            style.put("fontSizePt", run.getFontSizeAsDouble());
        }
        if (run.getFontFamily() != null) style.put("fontFamily", run.getFontFamily());
        if (run.getColor() != null && run.getColor().matches("[0-9A-Fa-f]{6}")) style.put("color", "#" + run.getColor());
    }

    private void readImages(XWPFRun run, ArrayNode images, boolean inCell) throws IOException {
        var anchors = run.getCTR().getDrawingList().stream()
            .flatMap(drawing -> drawing.getAnchorList().stream()).toList();
        var pictures = run.getEmbeddedPictures();
        boolean onlyAnchored = !anchors.isEmpty() && anchors.size() == pictures.size();
        for (int i = 0; i < pictures.size(); i++) {
            var picture = pictures.get(i);
            var data = picture.getPictureData();
            if (data == null) continue;
            String mime = switch (data.suggestFileExtension().toLowerCase(Locale.ROOT)) {
                case "png" -> "image/png";
                case "jpg", "jpeg" -> "image/jpeg";
                default -> null;
            };
            if (mime == null) continue;
            String id = registerImage(data, mime);
            var image = images.addObject().put("type", "image").put("src", id);
            var format = image.putObject("format");
            var transform = picture.getCTPicture().getSpPr().getXfrm();
            if (transform != null && transform.getExt() != null) {
                format.put("widthMm", transform.getExt().getCx() / 36000.0)
                    .put("heightMm", transform.getExt().getCy() / 36000.0);
            }
            if (onlyAnchored) readAnchor(anchors.get(i), format, inCell);
        }
    }

    private String registerImage(XWPFPictureData picture, String mime) throws IOException {
        var part = picture.getPackagePart();
        String key = part.getPartName().getName();
        String id = imageIds.get(key);
        if (id != null) return id;
        byte[] bytes;
        try (var stream = part.getInputStream()) {
            bytes = stream.readNBytes(TemplateExchange.MAX_UPLOAD_BYTES - imageBytes + 1);
        }
        imageBytes += bytes.length;
        if (imageBytes > TemplateExchange.MAX_UPLOAD_BYTES) {
            throw new IllegalArgumentException("IMPORT_IMAGES_TOO_LARGE: Суммарный размер изображений превышает 10 МБ.");
        }
        id = "import-image-" + (assets.size() + 1);
        imageIds.put(key, id);
        assets.put(id, "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(bytes));
        return id;
    }

    private static void readAnchor(CTAnchor anchor, ObjectNode format, boolean inCell) {
        var h = anchor.getPositionH();
        var v = anchor.getPositionV();
        if (h == null || v == null) return;
        var placement = format.putObject("placement");
        boolean page = "page".equals(String.valueOf(v.getRelativeFrom()));
        placement.put("mode", "overlay").put("anchor", page ? "page" : inCell ? "cell" : "paragraph")
            .put("layer", anchor.getBehindDoc() ? "behind" : "front").put("wrap", "none");
        var horizontal = placement.putObject("horizontal").put("offsetMm", h.getPosOffset() / 36000.0);
        var vertical = placement.putObject("vertical").put("offsetMm", v.getPosOffset() / 36000.0);
        readAlignment(h, horizontal, java.util.Set.of("left", "center", "right"));
        readAlignment(v, vertical, java.util.Set.of("top", "center", "bottom"));
    }

    private static void readAlignment(org.apache.xmlbeans.XmlObject position, ObjectNode axis, java.util.Set<String> allowed) {
        var align = position.selectChildren(
            "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing", "align");
        if (align.length == 0) return;
        try (var cursor = align[0].newCursor()) {
            String value = cursor.getTextValue();
            if (allowed.contains(value)) axis.put("align", value);
        }
    }

    private void readTable(XWPFTable word, ArrayNode output, int depth, boolean nested) throws IOException {
        var grid = word.getCTTbl().getTblGrid();
        int columns = grid == null ? 0 : grid.sizeOfGridColArray();
        for (var row : word.getRows()) {
            columns = Math.max(columns, row.getTableCells().stream().mapToInt(WordTemplateImport::span).sum());
        }
        if (columns == 0) return;
        if (columns > 256 || (long) word.getNumberOfRows() * columns > MAX_BLOCKS) {
            throw TemplateImportLayout.tooManyBlocks();
        }

        var table = TemplateImportLayout.table(output);
        var format = (ObjectNode) table.get("format");
        var widths = table.putArray("columnWidthsMm");
        double totalWidth = 0;
        for (int c = 0; c < columns; c++) {
            double width = grid != null && c < grid.sizeOfGridColArray()
                ? millimetres(grid.getGridColArray(c).getW(), 20) : 20;
            width = Math.max(0.1, width);
            widths.add(width);
            totalWidth += width;
        }
        if (!nested && grid != null && totalWidth <= CanvasGeometry.from(payload.path("canvas")).contentWidthMm() + 0.05) {
            format.put("widthMode", "fixed");
        }
        var properties = word.getCTTbl().getTblPr();
        var justification = properties == null ? null : properties.getJc();
        if (justification != null) {
            var align = justification.getVal();
            if (STJcTable.CENTER.equals(align)) format.put("align", "center");
            if (STJcTable.RIGHT.equals(align) || STJcTable.END.equals(align)) format.put("align", "right");
        }
        if (word.getInsideHBorderSize() >= 0) format.put("borderWidthPt", word.getInsideHBorderSize() / 8.0);
        var rows = table.putArray("rows");
        Map<Integer, ObjectNode> merges = Map.of();
        for (var row : word.getRows()) merges = readRow(row, rows, columns, merges, depth);
    }

    private Map<Integer, ObjectNode> readRow(XWPFTableRow word, ArrayNode rows, int columns,
                                             Map<Integer, ObjectNode> merges, int depth) throws IOException {
        var next = new HashMap<Integer, ObjectNode>();
        var row = rows.addObject();
        if (word.getHeight() > 0) row.put("heightMm", millimetres(word.getHeight(), 0));
        var cells = row.putArray("cells");
        int column = 0;
        for (var cell : word.getTableCells()) {
            int span = span(cell);
            var properties = cell.getCTTc().getTcPr();
            var merge = properties == null ? null : properties.getVMerge();
            boolean restart = merge != null && STMerge.RESTART.equals(merge.getVal());
            var master = merges.get(column);
            if (merge != null && !restart && master != null && master.path("colSpan").asInt(1) == span) {
                master.put("rowSpan", master.path("rowSpan").asInt(1) + 1);
                next.put(column, master);
            } else {
                var out = cells.addObject();
                if (span > 1) out.put("colSpan", span);
                if (restart) next.put(column, out);
                var children = out.putArray("children");
                readBody(cell, children, depth + 1);
                var color = cell.getColor();
                if (color != null && color.matches("[0-9A-Fa-f]{6}")) {
                    out.putObject("format").put("backgroundColor", "#" + color);
                }
            }
            column += span;
        }
        while (column++ < columns) cells.addObject().putArray("children");
        return next;
    }

    private static int span(XWPFTableCell cell) {
        var properties = cell.getCTTc().getTcPr();
        var span = properties == null ? null : properties.getGridSpan();
        if (span == null || span.getVal() == null) return 1;
        if (span.getVal().signum() <= 0 || span.getVal().bitLength() > 8) throw TemplateImportLayout.tooManyBlocks();
        return span.getVal().intValue();
    }

    private static double millimetres(Object twips, double fallback) {
        return twips instanceof Number n ? n.doubleValue() * 25.4 / 1440 : fallback;
    }
}
