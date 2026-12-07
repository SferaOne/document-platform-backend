package io.mioasis.document.docx;

import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTbl;

/** Appends mixed blocks in document order within a cell, including nested tables. */
final class CellTarget implements BlockTarget {
    private final XWPFTableCell cell;
    private boolean firstBlock = true;

    CellTarget(XWPFTableCell cell) { this.cell = cell; }

    @Override public XWPFParagraph addParagraph() {
        if (firstBlock) {
            firstBlock = false;
            if (!cell.getParagraphs().isEmpty()) return cell.getParagraphs().get(0);
        }
        return cell.addParagraph();
    }

    @Override public XWPFTable addTable(int rows, int columns) {
        if (rows < 1 || columns < 1) throw new IllegalArgumentException("TABLE_DIMENSIONS_INVALID");
        if (firstBlock && !cell.getParagraphs().isEmpty()) cell.removeParagraph(0);
        firstBlock = false;
        // Build the nested table directly under w:tc. POI's insertNewTbl(cursor)
        // can return null for a cursor position that is not accepted by the cell;
        // it also led to orphaned CT rows in the previous implementation.
        // A CTTbl owned by CTTc remains attached to the document XML tree.
        CTTbl ctTbl = cell.getCTTc().addNewTbl();
        XWPFTable table = new XWPFTable(ctTbl, cell);
        // XWPFTable may create an initial row/cell in its constructor.
        while (table.getNumberOfRows() < rows) table.createRow();
        while (table.getNumberOfRows() > rows) table.removeRow(table.getNumberOfRows() - 1);
        for (int r = 0; r < rows; r++) {
            XWPFTableRow row = table.getRow(r);
            while (row.getTableCells().size() < columns) row.addNewTableCell();
        }
        return table;
    }
}
