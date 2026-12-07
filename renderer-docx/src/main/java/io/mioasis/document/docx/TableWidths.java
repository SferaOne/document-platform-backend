package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.*;
import java.math.BigInteger;

/** One fixed table grid for top-level and nested tables; never rely on Word autofit. */
final class TableWidths {
    private TableWidths() { }
    static void apply(XWPFTable table, JsonNode widths, int columns) {
        if (!widths.isArray() || widths.size() != columns) return;
        CTTbl ct = table.getCTTbl();
        CTTblPr pr = ct.getTblPr() != null ? ct.getTblPr() : ct.addNewTblPr();
        CTTblLayoutType layout = pr.isSetTblLayout() ? pr.getTblLayout() : pr.addNewTblLayout();
        layout.setType(STTblLayoutType.FIXED);
        CTTblGrid grid = ct.getTblGrid() != null ? ct.getTblGrid() : ct.addNewTblGrid();
        while (grid.sizeOfGridColArray() > columns) grid.removeGridCol(grid.sizeOfGridColArray() - 1);
        long sum = 0;
        for (int c = 0; c < columns; c++) {
            long twips = DocxUnits.twips(widths.get(c).asDouble());
            if (twips <= 0) throw new IllegalArgumentException("TABLE_COLUMN_WIDTH_INVALID");
            sum += twips;
            CTTblGridCol col = c < grid.sizeOfGridColArray() ? grid.getGridColArray(c) : grid.addNewGridCol();
            col.setW(BigInteger.valueOf(twips));
            for (var row : table.getRows()) {
                var cell = row.getCell(c);
                if (cell == null) continue;
                CTTcPr cp = cell.getCTTc().isSetTcPr() ? cell.getCTTc().getTcPr() : cell.getCTTc().addNewTcPr();
                CTTblWidth cw = cp.isSetTcW() ? cp.getTcW() : cp.addNewTcW();
                cw.setType(STTblWidth.DXA);
                cw.setW(BigInteger.valueOf(twips));
            }
        }
        CTTblWidth tableWidth = pr.isSetTblW() ? pr.getTblW() : pr.addNewTblW();
        tableWidth.setType(STTblWidth.DXA);
        tableWidth.setW(BigInteger.valueOf(sum));
    }
}
