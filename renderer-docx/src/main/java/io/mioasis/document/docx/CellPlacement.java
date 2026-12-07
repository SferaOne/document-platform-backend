package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;

/**
 * Logical position of one DM cell in the table grid.
 *
 * @param row         zero-based row of the top-left corner
 * @param column      zero-based column of the top-left corner
 * @param columnSpan  number of grid columns covered (1 when not merged)
 * @param rowSpan     number of grid rows covered (1 when not merged)
 * @param node        source DM cell
 */
public record CellPlacement(int row, int column, int columnSpan, int rowSpan, JsonNode node) {
}
