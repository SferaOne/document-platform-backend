package io.mioasis.document.pdf;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Set;

/**
 * One XSL-FO rendering strategy for one or more DM block types.
 * Implementations append exactly one block and delegate nested blocks back to the pipeline.
 */
public interface FoBlockRenderer {
    /** DM block types handled by this strategy, e.g. {@code Set.of("paragraph")}. */
    Set<String> types();

    void render(FoContext context, JsonNode block);
}
