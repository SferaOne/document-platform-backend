package io.mioasis.document.pdf;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.ImagePlacement;
import io.mioasis.document.model.InlineImage;

import java.util.ArrayList;
import java.util.List;

/** Shared XSL-FO output buffer plus the block pipeline used for nested blocks. */
public final class FoContext {
    private final StringBuilder out;
    private final FoDispatcher dispatcher;
    private final double availableWidthMm;
    private final List<Overlay> overlays;

    record Overlay(String id, InlineImage.Data image, ImagePlacement placement, long order, double anchorWidthMm) {}

    FoContext(StringBuilder out, FoDispatcher dispatcher) { this(out,dispatcher,190.0); }

    FoContext(StringBuilder out, FoDispatcher dispatcher, double availableWidthMm) {
        this(out, dispatcher, availableWidthMm, new ArrayList<>());
    }

    private FoContext(StringBuilder out, FoDispatcher dispatcher, double availableWidthMm, List<Overlay> overlays) {
        this.out = out;
        this.dispatcher = dispatcher;
        this.availableWidthMm = availableWidthMm;
        this.overlays = overlays;
    }

    public double availableWidthMm() { return availableWidthMm; }
    public FoContext intoWidth(double widthMm) { return new FoContext(out,dispatcher,widthMm,overlays); }

    public FoContext append(String text) {
        out.append(text);
        return this;
    }

    public FoContext append(double value) {
        return append(Double.toString(value));
    }

    List<Overlay> overlays() { return List.copyOf(overlays); }

    void markOverlay(JsonNode block, InlineImage.Data image, ImagePlacement placement) {
        String id = "dp-image-overlay-" + overlays.size();
        overlays.add(new Overlay(id, image, placement, ImagePlacement.zIndex(block), availableWidthMm));
        // A 1-millipoint marker gives the compositor the actual page and origin after pagination.
        append("<fo:block font-size=\"0.001pt\" line-height=\"0.001pt\" id=\"").append(id).append("\">x</fo:block>");
    }

    void renderSequence(JsonNode children) {
        for (JsonNode child : children) if (ImagePlacement.anchorsToScope(child)) render(child);
        for (int i = 0; i < children.size(); i++) {
            JsonNode block = children.get(i);
            if (ImagePlacement.anchorsToScope(block)) continue;
            if (!ImagePlacement.isOverlay(block) && !block.path("format").path("pageBreakBefore").asBoolean()) {
                int next = i + 1;
                // Overlays following a paragraph or inline image share the start of that block.
                while (next < children.size() && ImagePlacement.isOverlay(children.get(next))) {
                    JsonNode overlay = children.get(next++);
                    if (!ImagePlacement.anchorsToScope(overlay)) render(overlay);
                }
                i = next - 1;
            }
            render(block);
        }
    }

    public void render(JsonNode block) {
        dispatcher.render(this, block);
    }
}
