package io.mioasis.document.pdf;

import com.fasterxml.jackson.databind.JsonNode;

/** Shared XSL-FO output buffer plus the block pipeline used for nested blocks. */
public final class FoContext {
    private final StringBuilder out;
    private final FoDispatcher dispatcher;
    private final double availableWidthMm;

    FoContext(StringBuilder out, FoDispatcher dispatcher) { this(out,dispatcher,190.0); }

    FoContext(StringBuilder out, FoDispatcher dispatcher, double availableWidthMm) {
        this.out = out;
        this.dispatcher = dispatcher;
        this.availableWidthMm = availableWidthMm;
    }

    public double availableWidthMm() { return availableWidthMm; }
    public FoContext intoWidth(double widthMm) { return new FoContext(out,dispatcher,widthMm); }

    public FoContext append(String text) {
        out.append(text);
        return this;
    }

    public FoContext append(double value) {
        return append(Double.toString(value));
    }

    public void render(JsonNode block) {
        dispatcher.render(this, block);
    }
}
