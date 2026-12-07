package io.mioasis.document.model;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TableColumnSizingTest {
    @Test void explicitColumnsFillProportionally() throws Exception {
        var table=Json.M.readTree("""
          {"type":"table","columnWidthsMm":[30,30,30],"format":{"widthMode":"fill"}}
        """);
        assertEquals("[60.0,60.0,60.0]",TableColumnSizing.resolve(table,180,3).toString());
    }
    @Test void lastColumnTakesExtraSpaceOnlyWhenSelected() throws Exception {
        var table=Json.M.readTree("""
          {"type":"table","columnWidthsMm":[30,30,30],"format":{"widthMode":"fill","fillStrategy":"last"}}
        """);
        assertEquals("[30.0,30.0,120.0]",TableColumnSizing.resolve(table,180,3).toString());
        assertThrows(IllegalArgumentException.class,()->TableColumnSizing.resolve(table,50,3));
    }
    @Test void missingWidthsAreEqualAndFillTheAvailableWidth() throws Exception {
        var table=Json.M.readTree("""
          {"type":"table","rows":[{"cells":[{},{},{}]}]}
        """);
        assertEquals(3,TableColumnSizing.count(table));
        assertEquals("[60.0,60.0,60.0]",TableColumnSizing.resolve(table,180,3).toString());
    }
    @Test void legacyTableWithoutModeRemainsFixed() throws Exception {
        var table=Json.M.readTree("""
          {"type":"table","columnWidthsMm":[30,30,30]}
        """);
        assertEquals("fixed",TableColumnSizing.mode(table));
        assertEquals("[30.0,30.0,30.0]",TableColumnSizing.resolve(table,180,3).toString());
    }
}
