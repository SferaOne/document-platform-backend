package io.mioasis.document.model;

import com.fasterxml.jackson.databind.JsonNode;

/** Presentation options for images. Defaults preserve existing inline behavior. */
public record ImagePlacement(String mode, String anchor, String layer, String wrap,
                             String horizontalAlign, String verticalAlign,
                             double xOffsetMm, double yOffsetMm, double rotationDeg, double opacity) {
    public static boolean isOverlay(JsonNode node) {
        return "image".equals(node.path("type").asText())
            && "overlay".equals(node.path("format").path("placement").path("mode").asText());
    }

    public static boolean anchorsToScope(JsonNode node) {
        if (!isOverlay(node)) return false;
        String anchor = node.path("format").path("placement").path("anchor").asText("cell");
        return "cell".equals(anchor) || "container".equals(anchor);
    }

    public double leftMm(double areaWidthMm, double imageWidthMm) {
        return xOffsetMm + alignedOffset(horizontalAlign, areaWidthMm - imageWidthMm);
    }

    public double topMm(double areaHeightMm, double imageHeightMm) {
        return yOffsetMm + alignedOffset(verticalAlign, areaHeightMm - imageHeightMm);
    }

    private static double alignedOffset(String align, double availableMm) {
        return switch (align) {
            case "center" -> availableMm / 2;
            case "right", "bottom" -> availableMm;
            default -> 0;
        };
    }

    /** Larger values draw above smaller ones within the same layer. */
    public static long zIndex(JsonNode image) {
        JsonNode value=image.path("format").path("placement").path("zIndex");
        if(value.isMissingNode())return 251658240L;
        if(!value.isIntegralNumber()||!value.canConvertToLong()||value.asLong()<0||value.asLong()>4294967295L)
            throw new IllegalArgumentException("IMAGE_PLACEMENT_INVALID: zIndex must be an integer from 0 to 4294967295");
        return value.asLong();
    }

    public static ImagePlacement read(JsonNode image) {
        JsonNode f = image.path("format"), p = f.path("placement");
        String mode = p.path("mode").asText("inline");
        String anchor = p.path("anchor").asText("cell");
        String layer = p.path("layer").asText("front");
        String wrap = p.path("wrap").asText("square");
        String h = p.path("horizontal").path("align").asText("left");
        String v = p.path("vertical").path("align").asText("top");
        double x = p.path("horizontal").path("offsetMm").asDouble(0);
        double y = p.path("vertical").path("offsetMm").asDouble(0);
        double rotation = f.path("rotationDeg").asDouble(0);
        double opacity = p.path("opacity").asDouble(1);
        if (!java.util.Set.of("inline","overlay","floating").contains(mode)
            || !java.util.Set.of("cell","paragraph","container","page").contains(anchor)
            || !java.util.Set.of("front","behind").contains(layer)
            || !java.util.Set.of("square","topBottom","none").contains(wrap)
            || !java.util.Set.of("left","center","right").contains(h)
            || !java.util.Set.of("top","center","bottom").contains(v)
            || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(rotation)
            || !Double.isFinite(opacity) || opacity < 0 || opacity > 1)
            throw new IllegalArgumentException("IMAGE_PLACEMENT_INVALID");
        zIndex(image);
        return new ImagePlacement(mode,anchor,layer,wrap,h,v,x,y,rotation,opacity);
    }
}
