package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;

/**
 * Resolves the DM table rows/cells into a rectangular grid, honouring {@code colSpan}
 * and {@code rowSpan} exactly like Composition's {@code TableGrid} validator does.
 * Pure function: no POI, no I/O, easy to test.
 */
public final class TableGridPlanner {
    private TableGridPlanner() {
    }

    public static TablePlan plan(JsonNode table) {
        JsonNode rows = table.path("rows");
        if (!rows.isArray() || rows.isEmpty()) return new TablePlan(0, 0, List.of());
        int columns = columnCount(table, rows);
        if (columns == 0) return new TablePlan(rows.size(), 0, List.of());

        boolean[][] occupied = new boolean[rows.size()][columns];
        List<CellPlacement> placements = new ArrayList<>();
        for (int row = 0; row < rows.size(); row++) {
            int column = 0;
            for (JsonNode cell : rows.get(row).path("cells")) {
                while (column < columns && occupied[row][column]) column++;
                if (column >= columns) break;
                int columnSpan = Math.max(1, cell.path("colSpan").asInt(1));
                int rowSpan = Math.max(1, cell.path("rowSpan").asInt(1));
                if (column + columnSpan > columns || row + rowSpan > rows.size()) {
                    throw new IllegalArgumentException("TABLE_SPAN_OUT_OF_BOUNDS: row=" + row + " col=" + column);
                }
                placements.add(new CellPlacement(row, column, columnSpan, rowSpan, cell));
                for (int y = row; y < row + rowSpan; y++) {
                    for (int x = column; x < column + columnSpan; x++) occupied[y][x] = true;
                }
                column += columnSpan;
            }
        }
        return new TablePlan(rows.size(), columns, placements);
    }

    private static int columnCount(JsonNode table, JsonNode rows) {
        JsonNode widths = table.path("columnWidthsMm");
        if (widths.isArray()) return widths.size();
        int columns = 0;
        for (JsonNode row : rows) {
            int count = 0;
            for (JsonNode cell : row.path("cells")) count += Math.max(1, cell.path("colSpan").asInt(1));
            columns = Math.max(columns, count);
        }
        return columns;
    }
}
