package io.mioasis.document.docx;

import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTDecimalNumber;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTVMerge;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;

import java.math.BigInteger;
import java.util.List;

/**
 * Applies spans to the POI table: horizontal merges become {@code w:gridSpan} and
 * remove redundant cells, vertical merges become {@code w:vMerge} restart/continue.
 * POI 5.4.1 has no public merge helpers, so this is the OOXML-level implementation.
 */
final class TableMerger {
    private TableMerger() {
    }

    static void merge(XWPFTable table, XWPFTableCell[][] grid, TablePlan plan) {
        // Horizontal spans first: they change the physical cell count of a row,
        // while the grid keeps the logical (row, column) addressing used below.
        for (CellPlacement placement : plan.placements()) {
            if (placement.columnSpan() <= 1) continue;
            int lastColumn = placement.column() + placement.columnSpan() - 1;
            for (int row = placement.row(); row < placement.row() + placement.rowSpan(); row++) {
                mergeRow(table, grid, row, placement.column(), lastColumn);
            }
        }
        for (CellPlacement placement : plan.placements()) {
            if (placement.rowSpan() <= 1) continue;
            for (int column = placement.column(); column < placement.column() + placement.columnSpan(); column++) {
                XWPFTableCell top = grid[placement.row()][column];
                if (top != null) setVMerge(top, STMerge.RESTART);
                for (int row = placement.row() + 1; row < placement.row() + placement.rowSpan(); row++) {
                    XWPFTableCell continuation = grid[row][column];
                    if (continuation != null) setVMerge(continuation, STMerge.CONTINUE);
                }
            }
        }
    }

    private static void mergeRow(XWPFTable table, XWPFTableCell[][] grid, int row, int fromColumn, int toColumn) {
        XWPFTableCell first = grid[row][fromColumn];
        if (first == null) return;
        CTTcPr properties = TableCellWriter.properties(first);
        CTDecimalNumber gridSpan = properties.isSetGridSpan() ? properties.getGridSpan() : properties.addNewGridSpan();
        gridSpan.setVal(BigInteger.valueOf(toColumn - fromColumn + 1));
        // The surviving cell spans the sum of the physical grid columns.
        BigInteger width = BigInteger.ZERO;
        for (int c = fromColumn; c <= toColumn; c++)
            width = width.add((BigInteger) table.getCTTbl().getTblGrid().getGridColArray(c).getW());
        properties.getTcW().setW(width);
        XWPFTableRow tableRow = table.getRow(row);
        for (int column = toColumn; column > fromColumn; column--) {
            XWPFTableCell redundant = grid[row][column];
            if (redundant == null) continue;
            removeCell(tableRow, redundant);
            grid[row][column] = null;
        }
    }

    private static void removeCell(XWPFTableRow tableRow, XWPFTableCell cell) {
        List<XWPFTableCell> cells = tableRow.getTableCells();
        for (int position = 0; position < cells.size(); position++) {
            if (cells.get(position) == cell) {
                tableRow.removeCell(position);
                return;
            }
        }
    }

    private static void setVMerge(XWPFTableCell cell, STMerge.Enum value) {
        CTTcPr properties = TableCellWriter.properties(cell);
        CTVMerge vMerge = properties.isSetVMerge() ? properties.getVMerge() : properties.addNewVMerge();
        vMerge.setVal(value);
    }
}
