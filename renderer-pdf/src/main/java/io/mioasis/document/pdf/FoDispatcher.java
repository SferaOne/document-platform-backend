package io.mioasis.document.pdf;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Type-driven dispatch of DM blocks to {@link FoBlockRenderer} strategies.
 * Unknown types fail loudly instead of being silently skipped.
 */
public final class FoDispatcher {
    private final Map<String, FoBlockRenderer> renderers;

    public FoDispatcher(List<FoBlockRenderer> renderers) {
        Map<String, FoBlockRenderer> byType = new LinkedHashMap<>();
        for (FoBlockRenderer renderer : renderers) {
            for (String type : renderer.types()) {
                FoBlockRenderer previous = byType.putIfAbsent(type, renderer);
                if (previous != null) throw new IllegalArgumentException("DUPLICATE_BLOCK_RENDERER: " + type);
            }
        }
        this.renderers = Map.copyOf(byType);
    }

    public static FoDispatcher defaults() {
        return new FoDispatcher(List.of(
                new FoParagraphRenderer(),
                new FoContainerRenderer(),
                new FoListRenderer(),
                new FoTableRenderer(),
                new FoImageRenderer()));
    }

    public void render(FoContext context, JsonNode block) {
        String type = Json.str(block, "type", "");
        FoBlockRenderer renderer = renderers.get(type);
        if (renderer == null) throw new IllegalArgumentException("UNKNOWN_COMPONENT_TYPE: " + type);
        renderer.render(context, block);
    }
}
