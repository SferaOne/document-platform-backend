package io.mioasis.document.composition;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.*;

/**
 * Validates table occupancy without altering the document's logical cell structure.
 */
public final class TableGrid {
    private TableGrid() {
    }

    public static int validate(JsonNode table) {
        JsonNode rows = table.path("rows");
        if (!rows.isArray() || rows.isEmpty()) throw new IllegalArgumentException("TABLE_INVALID: rows required");
        int headerRows = table.path("headerRows").asInt(0);
        if (headerRows < 0 || headerRows > rows.size()) throw new IllegalArgumentException("TABLE_INVALID: headerRows");
        int columns = 0;
        JsonNode widths = table.path("columnWidthsMm");
        if (widths.isArray()) columns = widths.size();
        if (columns == 0) for (JsonNode row : rows) {
            int sum = 0;
            for (JsonNode cell : row.path("cells")) sum += positive(cell, "colSpan", 1);
            columns = Math.max(columns, sum);
        }
        if (columns == 0) throw new IllegalArgumentException("TABLE_INVALID: no columns");
        boolean[][] used = new boolean[rows.size()][columns];
        for (int r = 0; r < rows.size(); r++) {
            JsonNode cells = rows.get(r).path("cells");
            if (!cells.isArray()) throw new IllegalArgumentException("TABLE_INVALID: row " + r + " cells");
            int col = 0;
            for (JsonNode cell : cells) {
                while (col < columns && used[r][col]) col++;
                int cs = positive(cell, "colSpan", 1), rs = positive(cell, "rowSpan", 1);
                if (r < headerRows && r + rs > headerRows)
                    throw new IllegalArgumentException("TABLE_HEADER_SPAN_CROSSES_BODY: row=" + r);
                if (col + cs > columns || r + rs > rows.size())
                    throw new IllegalArgumentException("TABLE_SPAN_OUT_OF_BOUNDS: row=" + r + " col=" + col);
                for (int y = r; y < r + rs; y++)
                    for (int x = col; x < col + cs; x++) {
                        if (used[y][x])
                            throw new IllegalArgumentException("TABLE_SPAN_OVERLAP: row=" + y + " col=" + x);
                        used[y][x] = true;
                    }
                col += cs;
            }
        }
        for (int r = 0; r < rows.size(); r++)
            for (int c = 0; c < columns; c++)
                if (!used[r][c]) throw new IllegalArgumentException("TABLE_GRID_GAP: row=" + r + " col=" + c);
        if (widths.isArray()) for (JsonNode w : widths)
            if (!w.isNumber() || w.asDouble() <= 0) throw new IllegalArgumentException("TABLE_INVALID: columnWidthsMm");
        return columns;
    }

    private static int positive(JsonNode n, String key, int fallback) {
        JsonNode v = n.path(key);
        int value = v.isMissingNode() ? fallback : v.asInt(-1);
        if (value < 1) throw new IllegalArgumentException("TABLE_INVALID: " + key);
        return value;
    }
}
