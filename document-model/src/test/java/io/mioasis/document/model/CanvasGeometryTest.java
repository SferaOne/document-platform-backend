package io.mioasis.document.model;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CanvasGeometryTest {
    @Test void defaultsAreSharedAndWordStyle() {
        var g = CanvasGeometry.from(Json.object());
        assertEquals(210, g.pageWidthMm());
        assertEquals(297, g.pageHeightMm());
        assertEquals(25.4, g.topMm());
        assertEquals(31.75, g.leftMm());
    }

    @Test void readsIndependentMarginsAndNormalizes() throws Exception {
        var canvas = Json.M.readTree("""
            {"size":"A4","margins":{"topMm":8,"bottomMm":9,"leftMm":10,"rightMm":11}}
            """);
        var g = CanvasGeometry.from(canvas);
        assertEquals(189, g.contentWidthMm());
        assertEquals(9, g.normalized(canvas).path("margins").path("bottomMm").asDouble());
    }

    @Test void supportsLegacyMarginAndLandscape() throws Exception {
        var canvas = Json.M.readTree("""
            {"size":"A4","orientation":"landscape","marginMm":12}
            """);
        var g = CanvasGeometry.from(canvas);
        assertEquals(297, g.pageWidthMm());
        assertEquals(210, g.pageHeightMm());
        assertEquals(12, g.rightMm());
    }

    @Test void rejectsNonPrintableArea() throws Exception {
        var canvas = Json.M.readTree("""
            {"size":"A4","margins":{"leftMm":110,"rightMm":110}}
            """);
        assertThrows(IllegalArgumentException.class, () -> CanvasGeometry.from(canvas));
    }
}
