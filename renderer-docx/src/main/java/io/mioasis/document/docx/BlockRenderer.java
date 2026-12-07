package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Set;

/**
 * One rendering strategy for one or more DM block types.
 * Implementations render exactly one block and delegate nested blocks back to the pipeline.
 */
public interface BlockRenderer {
    /** DM block types handled by this strategy, e.g. {@code Set.of("paragraph")}. */
    Set<String> types();

    void render(BlockContext context, JsonNode block);
}
