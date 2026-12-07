package io.mioasis.document.docx;

import java.util.List;

/**
 * Format-independent table layout: grid size plus logical cell positions.
 * Produced by {@link TableGridPlanner} and consumed by the POI writer.
 */
public record TablePlan(int rows, int columns, List<CellPlacement> placements) {
    public TablePlan {
        placements = List.copyOf(placements);
    }

    public boolean isEmpty() {
        return rows == 0 || columns == 0;
    }
}
