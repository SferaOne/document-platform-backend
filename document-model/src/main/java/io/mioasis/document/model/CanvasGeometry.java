package io.mioasis.document.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/** Shared, renderer-independent page geometry. All dimensions are millimetres. */
public record CanvasGeometry(double pageWidthMm, double pageHeightMm,
        double topMm, double bottomMm, double leftMm, double rightMm) {
    // Historical Word-style normal layout agreed as platform default.
    private static final double DEFAULT_VERTICAL = 25.4;
    private static final double DEFAULT_HORIZONTAL = 31.75;

    public static CanvasGeometry from(JsonNode canvas) {
        if (canvas == null || canvas.isNull()) canvas = Json.object();
        String size = canvas.path("size").asText("A4").toUpperCase(java.util.Locale.ROOT);
        double w, h;
        switch (size) {
            case "A4" -> { w = 210; h = 297; }
            case "A3" -> { w = 297; h = 420; }
            case "LETTER" -> { w = 215.9; h = 279.4; }
            default -> {
                if (!canvas.has("pageWidthMm") || !canvas.has("pageHeightMm"))
                    throw new IllegalArgumentException("CANVAS_SIZE_UNSUPPORTED: " + size);
                w = 210; h = 297;
            }
        }
        w = number(canvas, "pageWidthMm", w);
        h = number(canvas, "pageHeightMm", h);
        String orientation = canvas.path("orientation").asText("portrait");
        if (!orientation.equalsIgnoreCase("portrait") && !orientation.equalsIgnoreCase("landscape"))
            throw new IllegalArgumentException("CANVAS_ORIENTATION_INVALID: " + orientation);
        if (orientation.equalsIgnoreCase("landscape") && h > w) { double tmp = w; w = h; h = tmp; }
        if (orientation.equalsIgnoreCase("portrait") && w > h) { double tmp = w; w = h; h = tmp; }
        JsonNode margins = canvas.path("margins");
        double legacy = number(canvas, "marginMm", Double.NaN);
        double top = number(margins, "topMm", Double.isNaN(legacy) ? DEFAULT_VERTICAL : legacy);
        double bottom = number(margins, "bottomMm", Double.isNaN(legacy) ? DEFAULT_VERTICAL : legacy);
        double left = number(margins, "leftMm", Double.isNaN(legacy) ? DEFAULT_HORIZONTAL : legacy);
        double right = number(margins, "rightMm", Double.isNaN(legacy) ? DEFAULT_HORIZONTAL : legacy);
        if (!Double.isFinite(w) || !Double.isFinite(h) || w <= 0 || h <= 0 ||
                !Double.isFinite(top) || !Double.isFinite(bottom) || !Double.isFinite(left) || !Double.isFinite(right) ||
                top < 0 || bottom < 0 || left < 0 || right < 0 || left + right >= w || top + bottom >= h)
            throw new IllegalArgumentException("CANVAS_DIMENSIONS_INVALID");
        return new CanvasGeometry(w, h, top, bottom, left, right);
    }

    private static double number(JsonNode node, String name, double fallback) {
        JsonNode value = node.path(name);
        if (value.isMissingNode() || value.isNull()) return fallback;
        if (!value.isNumber()) throw new IllegalArgumentException("CANVAS_DIMENSIONS_INVALID: " + name);
        return value.asDouble();
    }

    public double contentWidthMm() { return pageWidthMm - leftMm - rightMm; }

    public ObjectNode normalized(JsonNode original) {
        ObjectNode out = original != null && original.isObject() ? ((ObjectNode) original).deepCopy() : Json.object();
        out.put("pageWidthMm", pageWidthMm);
        out.put("pageHeightMm", pageHeightMm);
        ObjectNode margins = out.putObject("margins");
        margins.put("topMm", topMm); margins.put("bottomMm", bottomMm);
        margins.put("leftMm", leftMm); margins.put("rightMm", rightMm);
        return out;
    }
}
