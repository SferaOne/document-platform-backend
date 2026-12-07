package io.mioasis.document.docx;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Type-driven dispatch of DM blocks to {@link BlockRenderer} strategies.
 * Unknown types fail loudly instead of being silently skipped.
 */
public final class BlockDispatcher {
    private final Map<String, BlockRenderer> renderers;

    public BlockDispatcher(List<BlockRenderer> renderers) {
        Map<String, BlockRenderer> byType = new LinkedHashMap<>();
        for (BlockRenderer renderer : renderers) {
            for (String type : renderer.types()) {
                BlockRenderer previous = byType.putIfAbsent(type, renderer);
                if (previous != null) throw new IllegalArgumentException("DUPLICATE_BLOCK_RENDERER: " + type);
            }
        }
        this.renderers = Map.copyOf(byType);
    }

    public static BlockDispatcher defaults() {
        return new BlockDispatcher(List.of(
                new ParagraphRenderer(),
                new ContainerRenderer(),
                new ListRenderer(),
                new TableRenderer(),
                new ImageRenderer()));
    }

    public void render(BlockContext context, JsonNode block) {
        String type = Json.str(block, "type", "");
        BlockRenderer renderer = renderers.get(type);
        if (renderer == null) throw new IllegalArgumentException("UNKNOWN_COMPONENT_TYPE: " + type);
        renderer.render(context, block);
    }
}
