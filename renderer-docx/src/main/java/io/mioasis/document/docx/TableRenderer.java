package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import io.mioasis.document.model.TableColumnSizing;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTJcTable;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STJcTable;

import java.util.Set;

/**
 * {@code table}: plans the grid, writes cells through the block pipeline and
 * applies the spans afterwards.
 */
final class TableRenderer implements BlockRenderer {
    @Override
    public Set<String> types() {
        return Set.of("table");
    }

    @Override
    public void render(BlockContext context, JsonNode tableNode) {
        TablePlan plan = TableGridPlanner.plan(tableNode);
        if (plan.isEmpty()) return;
        XWPFTable table = context.addTable(plan.rows(), plan.columns());
        ArrayNode widths = TableColumnSizing.resolve(tableNode, context.availableWidthMm(), plan.columns());
        TableWidths.apply(table, widths, plan.columns());
        // POI supplies visible default table borders. Cell formatting owns all
        // visible edges, including borderWidthPt=0.
        var borders = table.getCTTbl().getTblPr().getTblBorders();
        if (borders != null) table.getCTTbl().getTblPr().unsetTblBorders();
        // Physical width comes from columnWidthsMm; alignment applies to that
        // fixed-width table, not to the text inside its cells.
        String alignment = tableNode.path("format").path("align").asText("left");
        CTTblPr tablePr = table.getCTTbl().getTblPr() != null ? table.getCTTbl().getTblPr() : table.getCTTbl().addNewTblPr();
        CTJcTable jc = tablePr.isSetJc() ? tablePr.getJc() : tablePr.addNewJc();
        jc.setVal(switch (alignment) {
            case "left" -> STJcTable.LEFT;
            case "center" -> STJcTable.CENTER;
            case "right" -> STJcTable.RIGHT;
            default -> throw new IllegalArgumentException("TABLE_ALIGN_INVALID: " + alignment);
        });

        XWPFTableCell[][] grid = new XWPFTableCell[plan.rows()][plan.columns()];
        for (CellPlacement placement : plan.placements()) {
            for (int row = placement.row(); row < placement.row() + placement.rowSpan(); row++) {
                for (int column = placement.column(); column < placement.column() + placement.columnSpan(); column++) {
                    grid[row][column] = table.getRow(row).getCell(column);
                }
            }
            XWPFTableCell cell = grid[placement.row()][placement.column()];
            double cellWidth = 0;
            for (int column = placement.column(); column < placement.column() + placement.columnSpan(); column++)
                cellWidth += widths.get(column).asDouble();
            double padding = placement.node().path("format").path("paddingMm").asDouble(tableNode.path("format").path("paddingMm").asDouble(1.5));
            TableCellWriter.write(cell, placement.node(), tableNode.path("format"),
                    context.into(new CellTarget(cell), Math.max(1,cellWidth - 2*padding)));
        }
        TableMerger.merge(table, grid, plan);
        int headers = tableNode.path("headerRows").asInt(0);
        for (int r = 0; r < headers && r < table.getNumberOfRows(); r++) {
            var trPr = table.getRow(r).getCtRow().isSetTrPr() ? table.getRow(r).getCtRow().getTrPr() : table.getRow(r).getCtRow().addNewTrPr();
            trPr.addNewTblHeader();
        }
        for (int r = 0; r < plan.rows(); r++) {
            double heightMm = tableNode.path("rows").path(r).path("heightMm").asDouble(0);
            if (heightMm > 0) {
                int twips = (int) Math.round(heightMm * 1440.0 / 25.4);
                table.getRow(r).setHeight(twips);
            }
            if (tableNode.path("rows").path(r).path("keepTogether").asBoolean(false)) {
                var trPr = table.getRow(r).getCtRow().isSetTrPr() ? table.getRow(r).getCtRow().getTrPr() : table.getRow(r).getCtRow().addNewTrPr();
                trPr.addNewCantSplit();
            }
        }
    }
}
