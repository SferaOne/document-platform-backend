package io.mioasis.document.docx;

import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TableGridPlannerTest {
    @Test
    void resolvesSimpleGrid() throws Exception {
        TablePlan plan = TableGridPlanner.plan(Json.M.readTree("""
                {"rows":[{"cells":[{},{}]},{"cells":[{},{}]}]}
                """));

        assertEquals(2, plan.rows());
        assertEquals(2, plan.columns());
        assertEquals(List.of("0:0", "0:1", "1:0", "1:1"), positions(plan));
    }

    @Test
    void resolvesColumnSpan() throws Exception {
        TablePlan plan = TableGridPlanner.plan(Json.M.readTree("""
                {"columnWidthsMm":[40,40,40],"rows":[{"cells":[{"colSpan":3}]}]}
                """));

        assertEquals(3, plan.columns());
        assertEquals(1, plan.placements().size());
        assertEquals(3, plan.placements().get(0).columnSpan());
    }

    @Test
    void skipsColumnsOccupiedByRowSpan() throws Exception {
        TablePlan plan = TableGridPlanner.plan(Json.M.readTree("""
                {"rows":[{"cells":[{"rowSpan":2},{},{}]},{"cells":[{},{}]}]}
                """));

        assertEquals(List.of("0:0", "0:1", "0:2", "1:1", "1:2"), positions(plan));
        assertEquals(2, plan.placements().get(0).rowSpan());
    }

    @Test
    void keepsCombinedSpans() throws Exception {
        TablePlan plan = TableGridPlanner.plan(Json.M.readTree("""
                {"columnWidthsMm":[20,20],"rows":[{"cells":[{"colSpan":2,"rowSpan":2}]},{"cells":[]},{"cells":[{},{}]}]}
                """));

        assertEquals(3, plan.rows());
        assertEquals(2, plan.columns());
        assertEquals(List.of("0:0", "2:0", "2:1"), positions(plan));
        assertEquals(2, plan.placements().get(0).columnSpan());
        assertEquals(2, plan.placements().get(0).rowSpan());
    }

    @Test
    void rejectsSpanOutsideGrid() throws Exception {
        var table = Json.M.readTree("""
                {"columnWidthsMm":[20,20],"rows":[{"cells":[{"colSpan":3}]}]}
                """);

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> TableGridPlanner.plan(table));

        assertEquals("TABLE_SPAN_OUT_OF_BOUNDS: row=0 col=0", error.getMessage());
    }

    @Test
    void emptyRowsProduceEmptyPlan() throws Exception {
        TablePlan plan = TableGridPlanner.plan(Json.M.readTree("{\"rows\":[]}"));

        assertTrue(plan.isEmpty());
    }

    private static List<String> positions(TablePlan plan) {
        return plan.placements().stream().map(cell -> cell.row() + ":" + cell.column()).toList();
    }
}
