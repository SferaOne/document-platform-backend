package io.mioasis.document.pdf;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Set;

/** Direction controls placement; children are dispatched by their own block renderers. */
final class FoContainerRenderer implements FoBlockRenderer {
    @Override public Set<String> types() { return Set.of("container", "section"); }

    @Override public void render(FoContext context, JsonNode block) {
        JsonNode children = block.path("children");
        double explicitWidth=block.path("format").path("widthMm").asDouble(0);
        if(explicitWidth>0)context=context.intoWidth(Math.min(explicitWidth,context.availableWidthMm()));
        String direction = block.path("format").path("direction").asText("vertical");
        if (direction.equals("vertical")) {
            context.append("<fo:block>");
            for (JsonNode child : children) context.render(child);
            context.append("</fo:block>");
            return;
        }
        if (!direction.equals("horizontal")) throw new IllegalArgumentException("CONTAINER_DIRECTION_INVALID: " + direction);
        if (!children.isArray() || children.isEmpty()) return;
        double gap = block.path("format").path("gapMm").asDouble(0);
        if (!Double.isFinite(gap) || gap < 0) throw new IllegalArgumentException("CONTAINER_GAP_INVALID");
        int n = children.size();
        // A single layout-only row: equal columns, with gaps counted between (not inside) slots.
        // Explicit columns are mandatory for reliable fixed-layout FOP tables.
        context.append("<fo:table table-layout=\"fixed\" width=\"100%\" border-collapse=\"separate\">");
        for (int i = 0; i < n; i++) {
            context.append("<fo:table-column column-width=\"proportional-column-width(1)\"/>");
            if (i < n - 1 && gap > 0)
                context.append("<fo:table-column column-width=\"").append(gap).append("mm\"/>");
        }
        context.append("<fo:table-body><fo:table-row>");
        for (int i = 0; i < n; i++) {
            context.append("<fo:table-cell border=\"none\" padding=\"0mm\"><fo:block>");
            context.intoWidth(Math.max(1, (context.availableWidthMm() - Math.max(0, n-1)*gap)/n)).render(children.get(i));
            context.append("</fo:block></fo:table-cell>");
            if (i < n - 1 && gap > 0)
                context.append("<fo:table-cell border=\"none\" padding=\"0mm\"><fo:block/></fo:table-cell>");
        }
        context.append("</fo:table-row></fo:table-body></fo:table>");
    }
}
