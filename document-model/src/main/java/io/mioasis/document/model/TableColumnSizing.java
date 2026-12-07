package io.mioasis.document.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;

/** Shared, renderer-independent column-width policy (millimetres).
 * Missing widths => equal columns filling available width.
 * Explicit widths without widthMode => fixed, preserving existing documents.
 */
public final class TableColumnSizing {
    private TableColumnSizing() { }

    public static String mode(JsonNode table) {
        String explicit = table.path("format").path("widthMode").asText("");
        return explicit.isBlank() ? (hasWidths(table) ? "fixed" : "fill") : explicit;
    }

    public static int count(JsonNode table) {
        JsonNode widths = table.path("columnWidthsMm");
        if (widths.isArray() && widths.size() > 0) return widths.size();
        int columns = 0;
        for (JsonNode row : table.path("rows")) {
            int rowColumns = 0;
            for (JsonNode cell : row.path("cells")) rowColumns += Math.max(1, cell.path("colSpan").asInt(1));
            columns = Math.max(columns, rowColumns);
        }
        return columns;
    }

    private static boolean hasWidths(JsonNode table) {
        JsonNode widths = table.path("columnWidthsMm");
        return widths.isArray() && widths.size() > 0;
    }

    public static ArrayNode resolve(JsonNode table, double availableMm, int columns) {
        if (columns < 1) throw new IllegalArgumentException("TABLE_COLUMNS_INVALID: no columns");
        String mode = mode(table);
        if (!mode.equals("fixed") && !mode.equals("fill"))
            throw new IllegalArgumentException("TABLE_WIDTH_MODE_INVALID: " + mode);
        String strategy = table.path("format").path("fillStrategy").asText("proportional");
        if (!strategy.equals("proportional") && !strategy.equals("last"))
            throw new IllegalArgumentException("TABLE_FILL_STRATEGY_INVALID: " + strategy);
        JsonNode widths = table.path("columnWidthsMm");
        boolean hasWidths = hasWidths(table);
        if (hasWidths && widths.size() != columns)
            throw new IllegalArgumentException("TABLE_COLUMN_COUNT_MISMATCH");
        if (!Double.isFinite(availableMm) || availableMm <= 0)
            throw new IllegalArgumentException("TABLE_AVAILABLE_WIDTH_INVALID");

        double[] values = new double[columns];
        double total = 0;
        for (int i=0; i<columns; i++) {
            values[i] = hasWidths ? widths.get(i).asDouble(Double.NaN) : 1.0;
            if (!Double.isFinite(values[i]) || values[i] <= 0)
                throw new IllegalArgumentException("COLUMN_WIDTH_INVALID: " + i);
            total += values[i];
        }
        if (mode.equals("fill") || !hasWidths) {
            if (strategy.equals("last") && hasWidths) {
                values[columns-1] = round(availableMm - (total - values[columns-1]));
                if (values[columns-1] <= 0)
                    throw new IllegalArgumentException("TABLE_LAST_COLUMN_OVERFLOW");
            } else {
                for (int i=0; i<columns; i++) values[i] = round(values[i] / total * availableMm);
                double previous = 0;
                for (int i=0; i<columns-1; i++) previous += values[i];
                values[columns-1] = round(availableMm-previous);
            }
        }
        ArrayNode out = Json.M.createArrayNode();
        for (double value : values) {
            if (!Double.isFinite(value) || value <= 0)
                throw new IllegalArgumentException("TABLE_COLUMN_WIDTH_INVALID");
            out.add(value);
        }
        return out;
    }

    private static double round(double value) { return Math.round(value * 100.0) / 100.0; }
}
