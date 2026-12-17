package io.mioasis.document.api.text;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.DocumentFonts;
import org.apache.poi.ss.usermodel.FontScheme;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.WorkbookUtil;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

final class WorkbookExport {
    private WorkbookExport() {}

    record Sheet(String name, List<List<Object>> rows, List<CellRangeAddress> merges) {}

    static List<Sheet> fromMetadata(JsonNode metadata) {
        if (metadata == null || !metadata.isArray() || metadata.isEmpty()) {
            throw new IllegalArgumentException("XLSX_TABLE_REQUIRED: add Typst metadata with the <xlsx> label");
        }
        List<Sheet> sheets = new ArrayList<>();
        for (JsonNode sheet : metadata) {
            if (!sheet.path("name").isTextual() || !sheet.path("rows").isArray()) {
                throw new IllegalArgumentException("XLSX_METADATA_INVALID: each sheet needs name and rows");
            }
            List<List<Object>> rows = new ArrayList<>();
            for (JsonNode row : sheet.path("rows")) {
                if (!row.isArray()) throw new IllegalArgumentException("XLSX_METADATA_INVALID: each row must be an array");
                List<Object> cells = new ArrayList<>();
                for (JsonNode cell : row) cells.add(value(cell));
                rows.add(cells);
            }
            sheets.add(new Sheet(sheet.path("name").asText(), rows, List.of()));
        }
        return sheets;
    }

    static byte[] write(List<Sheet> sheets) throws IOException {
        if (sheets.isEmpty()) throw new IllegalArgumentException("XLSX_TABLE_REQUIRED: document contains no tables");
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var defaultFont = workbook.getFontAt(0);
            defaultFont.setFontName(DocumentFonts.defaultFamily().name());
            defaultFont.setScheme(FontScheme.NONE);
            var dateStyle = workbook.createCellStyle();
            dateStyle.setDataFormat(workbook.createDataFormat().getFormat("yyyy-mm-dd"));
            for (Sheet data : sheets) {
                String name = WorkbookUtil.createSafeSheetName(data.name());
                if (workbook.getSheet(name) != null) {
                    throw new IllegalArgumentException("XLSX_SHEET_NAME_DUPLICATE: " + name);
                }
                var sheet = workbook.createSheet(name);
                for (int r = 0; r < data.rows().size(); r++) {
                    var row = sheet.createRow(r);
                    List<Object> cells = data.rows().get(r);
                    for (int c = 0; c < cells.size(); c++) {
                        Object value = cells.get(c);
                        if (value == null) continue;
                        Cell cell = row.createCell(c);
                        switch (value) {
                            case LocalDate date -> {
                                cell.setCellValue(date);
                                cell.setCellStyle(dateStyle);
                            }
                            case Number number -> cell.setCellValue(number.doubleValue());
                            case Boolean bool -> cell.setCellValue(bool);
                            default -> cell.setCellValue(value.toString());
                        }
                    }
                }
                data.merges().forEach(sheet::addMergedRegion);
            }
            workbook.write(output);
            return output.toByteArray();
        }
    }

    static LocalDate date(String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException error) {
            throw new IllegalArgumentException("XLSX_DATE_INVALID: " + value);
        }
    }

    private static Object value(JsonNode cell) {
        if (cell.isNull()) return null;
        if (cell.isTextual()) return cell.asText();
        if (cell.isNumber()) return cell.numberValue();
        if (cell.isBoolean()) return cell.booleanValue();
        if (cell.isObject() && cell.size() == 1 && cell.path("date").isTextual()) {
            return date(cell.path("date").asText());
        }
        throw new IllegalArgumentException("XLSX_METADATA_INVALID: invalid cell value");
    }
}
