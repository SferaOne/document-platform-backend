package io.mioasis.document.docx;

import io.mioasis.document.model.Json;
import org.apache.poi.xwpf.usermodel.IBody;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.TableRowHeightRule;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STTblWidth;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

/** Restores physical dimensions and cell presentation on editable projected Word tables. */
public final class DocxTableGeometry {
    public record Table(List<Double> widths, List<Row> rows) {
        public static final Table EMPTY = new Table(List.of(), List.of());
    }
    public record Row(double height, List<Cell> cells) {}
    public record Cell(int span, double padding, double border, String color, String fill, String align,
                       double fontSize, boolean bold) {}

    private DocxTableGeometry() {}

    public static void apply(IBody body, List<Table> geometry) {
        var tables = new ArrayList<XWPFTable>();
        collect(body, tables);
        if (tables.size() != geometry.size()) return;
        for (int i = 0; i < tables.size(); i++) apply(tables.get(i), geometry.get(i));
    }

    private static void collect(IBody body, List<XWPFTable> tables) {
        for (var table : body.getTables()) {
            tables.add(table);
            for (var row : table.getRows()) {
                for (var cell : row.getTableCells()) collect(cell, tables);
            }
        }
    }

    private static void apply(XWPFTable table, Table geometry) {
        if (geometry == Table.EMPTY || table.getRows().size() != geometry.rows().size()) return;
        var grid = table.getCTTbl().getTblGrid();
        if (!geometry.widths().isEmpty() && (grid == null || grid.sizeOfGridColArray() != geometry.widths().size())) return;
        for (int r = 0; r < table.getRows().size(); r++) {
            var cells = table.getRow(r).getTableCells();
            var specs = geometry.rows().get(r).cells();
            if (cells.size() != specs.size()) return;
            for (int c = 0; c < cells.size(); c++) {
                var sp = TableCellWriter.properties(cells.get(c)).getGridSpan();
                if (specs.get(c).span() != (sp == null ? 1 : sp.getVal().intValue())) return;
            }
        }
        var widths = Json.M.createArrayNode();
        geometry.widths().forEach(widths::add);
        if (!widths.isEmpty()) TableWidths.apply(table, widths, widths.size());
        for (int r = 0; r < table.getRows().size(); r++) {
            var row = table.getRow(r);
            var rowSpec = geometry.rows().get(r);
            if (rowSpec.height() > 0) {
                row.setHeight(DocxUnits.twips(rowSpec.height()));
                row.setHeightRule(TableRowHeightRule.AT_LEAST);
            }
            int column = 0;
            for (int c = 0; c < row.getTableCells().size(); c++) {
                var cell = row.getCell(c);
                var spec = rowSpec.cells().get(c);
                if (!widths.isEmpty() && column + spec.span() <= widths.size()) {
                    int width = 0;
                    for (int k = 0; k < spec.span(); k++) width += DocxUnits.twips(widths.get(column + k).asDouble());
                    var props = TableCellWriter.properties(cell);
                    var cellWidth = props.isSetTcW() ? props.getTcW() : props.addNewTcW();
                    cellWidth.setType(STTblWidth.DXA);
                    cellWidth.setW(BigInteger.valueOf(width));
                }
                column += spec.span();
                var style = Json.object().put("paddingMm", spec.padding()).put("borderWidthPt", spec.border())
                    .put("borderColor", spec.color()).put("backgroundColor", spec.fill());
                TableCellWriter.format(cell, style, Json.object());
                for (var paragraph : cell.getParagraphs()) {
                    paragraph.setSpacingBefore(0);
                    paragraph.setSpacingAfter(0);
                    paragraph.setSpacingBetween(1);
                    paragraph.setAlignment(switch (spec.align()) {
                        case "center" -> ParagraphAlignment.CENTER;
                        case "right", "end" -> ParagraphAlignment.RIGHT;
                        case "justify" -> ParagraphAlignment.BOTH;
                        default -> ParagraphAlignment.LEFT;
                    });
                    for (var run : paragraph.getRuns()) {
                        if (run.text().isBlank()) continue;
                        if (spec.fontSize() > 0) run.setFontSize(spec.fontSize());
                        if (spec.bold()) run.setBold(true);
                    }
                }
            }
        }
    }
}
