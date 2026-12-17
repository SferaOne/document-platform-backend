package io.mioasis.document.api;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;

final class WorkbookTemplateImport {
    private static final int MAX_CELLS = 10_000;

    private WorkbookTemplateImport() {}

    static ObjectNode read(byte[] bytes) throws IOException {
        var result = TemplateImportLayout.payload();
        var blocks = TemplateImportLayout.children(result);
        var formatter = new DataFormatter(Locale.ROOT);
        formatter.setUseCachedValuesForFormulaCells(true);
        long totalCells = 0;
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            for (Sheet sheet : workbook) {
                int columns = 0;
                for (var row : sheet) columns = Math.max(columns, row.getLastCellNum());
                var merges = sheet.getMergedRegions();
                for (var merge : merges) columns = Math.max(columns, merge.getLastColumn() + 1);
                if (columns == 0) continue;
                int first = sheet.getFirstRowNum();
                int last = sheet.getLastRowNum();
                for (var merge : merges) {
                    first = Math.min(first, merge.getFirstRow());
                    last = Math.max(last, merge.getLastRow());
                }
                totalCells += (long) (last - first + 1) * columns;
                if (totalCells > MAX_CELLS || columns > 256) throw TemplateImportLayout.tooManyBlocks();

                var title = TemplateImportLayout.paragraph(sheet.getSheetName());
                ((ObjectNode) title.path("content").get(0)).putObject("style").put("bold", true).put("fontSizePt", 14);
                blocks.add(title);
                var table = TemplateImportLayout.table(blocks);
                var widths = table.putArray("columnWidthsMm");
                for (int c = 0; c < columns; c++) widths.add(sheet.getColumnWidth(c) / 256.0 + 1);
                var rows = table.putArray("rows");
                var occupied = new HashMap<Integer, CellRangeAddress>();
                for (var merge : merges) {
                    for (int r = merge.getFirstRow(); r <= merge.getLastRow(); r++) {
                        for (int c = merge.getFirstColumn(); c <= merge.getLastColumn(); c++) {
                            if (occupied.put((r - first) * columns + c, merge) != null) {
                                throw new IllegalArgumentException("IMPORT_XLSX_MERGE_INVALID: В книге есть пересекающиеся объединения.");
                            }
                        }
                    }
                }
                for (int r = first; r <= last; r++) {
                    var sheetRow = sheet.getRow(r);
                    ArrayNode cells = rows.addObject().putArray("cells");
                    for (int c = 0; c < columns; c++) {
                        var merge = occupied.get((r - first) * columns + c);
                        if (merge != null && (r != merge.getFirstRow() || c != merge.getFirstColumn())) continue;
                        var cell = cells.addObject();
                        if (merge != null) {
                            cell.put("colSpan", merge.getLastColumn() - c + 1);
                            cell.put("rowSpan", merge.getLastRow() - r + 1);
                        }
                        var value = sheetRow == null ? null : sheetRow.getCell(c);
                        cell.putArray("children").add(TemplateImportLayout.paragraph(formatter.formatCellValue(value)));
                    }
                }
            }
        }
        if (blocks.isEmpty()) throw new IllegalArgumentException("IMPORT_XLSX_EMPTY: В книге нет таблиц для импорта.");
        return result;
    }
}
