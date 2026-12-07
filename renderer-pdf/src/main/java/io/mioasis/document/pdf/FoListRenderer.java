package io.mioasis.document.pdf;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.Set;

/** {@code list}: {@code fo:list-block} with label/body pairs. */
final class FoListRenderer implements FoBlockRenderer {
    @Override
    public Set<String> types() {
        return Set.of("list");
    }

    @Override
    public void render(FoContext context, JsonNode list) {
        boolean ordered = list.path("ordered").asBoolean();
        int index = list.path("start").asInt(1);
        context.append("<fo:list-block provisional-distance-between-starts=\"9mm\" provisional-label-separation=\"3mm\">");
        for (JsonNode item : list.path("items")) {
            String label = ordered ? (index++) + "." : "•";
            context.append("<fo:list-item><fo:list-item-label end-indent=\"label-end()\"><fo:block>")
                    .append(label)
                    .append("</fo:block></fo:list-item-label><fo:list-item-body start-indent=\"body-start()\">");
            for (JsonNode child : item.path("children")) context.render(child);
            context.append("</fo:list-item-body></fo:list-item>");
        }
        context.append("</fo:list-block>");
    }
}
