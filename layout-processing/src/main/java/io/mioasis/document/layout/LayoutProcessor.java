package io.mioasis.document.layout;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;
import ru.mioasis.yaml.engine.TemplateEngine;
import ru.mioasis.yaml.engine.YamlRenderResult;

import java.util.LinkedHashMap;
import com.hubspot.jinjava.Jinjava;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Adapter from the platform template contract to the shared YAML/Jinjava pipeline.
 */
public final class LayoutProcessor {
    public JsonNode resolve(JsonNode template, JsonNode data, JsonNode meta) {
        if ("json-ast".equals(Json.str(template, "engine", "jinja"))) {
            Map<String, Object> bindings = new LinkedHashMap<>();
            bindings.put("data", Json.M.convertValue(normalize(data), Object.class));
            bindings.put("meta", Json.M.convertValue(normalize(meta), Object.class));
            return expand(template.path("source"), bindings, template.path("resources"), 0, new int[]{0});
        }
        if (!"jinja".equals(Json.str(template, "engine", "jinja"))) {
            throw new IllegalArgumentException("UNSUPPORTED_TEMPLATE_ENGINE");
        }
        String source = Json.str(template, "source", "");
        Map<String, String> resources = new LinkedHashMap<>();
        JsonNode resourceNode = template.path("resources");
        if (resourceNode.isObject()) {
            resourceNode.properties().forEach(e -> resources.put(e.getKey(), e.getValue().asText()));
        }
        Map<String, Object> bindings = new LinkedHashMap<>();
        bindings.put("data", Json.M.convertValue(normalize(data), Object.class));
        bindings.put("meta", Json.M.convertValue(normalize(meta), Object.class));
        // The shared engine already provides `data` as a named binding. Keep
        // `meta` as a peer binding rather than embedding it into the payload.
        YamlRenderResult result = new TemplateEngine(null, bindings)
                .withResources(resources)
                .withStrict(true)
                .withErrorsInOutput(false)
                .render(source);
        if (result.json() == null) throw new IllegalArgumentException("TEMPLATE_EMPTY_RESULT");
        return result.json();
    }

    /** Expands control nodes before composition. Control nodes never reach the document model. */
    private JsonNode expand(JsonNode node, Map<String,Object> ctx, JsonNode resources, int depth, int[] count) {
        if (depth > 64 || ++count[0] > 100000) throw new IllegalArgumentException("LAYOUT_EXPANSION_LIMIT");
        if (node.isArray()) {
            ArrayNode result = Json.M.createArrayNode();
            for (JsonNode child : node) {
                JsonNode expanded = expand(child, ctx, resources, depth + 1, count);
                if (expanded.isArray() && isControl(child)) expanded.forEach(result::add);
                else if (!expanded.isNull()) result.add(expanded);
            }
            return result;
        }
        if (node.isTextual()) return Json.M.getNodeFactory().textNode(new Jinjava().render(node.asText(), ctx));
        if (!node.isObject()) return node;
        String type = node.path("type").asText("");
        if ("if".equals(type)) {
            JsonNode branches = node.path("branches");
            if (branches.isArray()) {
                for (JsonNode branch : branches) {
                    if (test(branch.path("test").asText(), ctx))
                        return expand(branch.path("children"), ctx, resources, depth + 1, count);
                }
            } else if (test(node.path("test").asText(), ctx)) {
                return expand(node.path("then"), ctx, resources, depth + 1, count);
            }
            return expand(node.has("else") ? node.get("else") : Json.M.createArrayNode(), ctx, resources, depth + 1, count);
        }
        if ("for".equals(type)) {
            String each = node.path("each").asText();
            String alias = node.path("as").asText();
            if (!alias.matches("[a-zA-Z_][a-zA-Z0-9_]*") || "data".equals(alias) || "meta".equals(alias))
                throw new IllegalArgumentException("INVALID_LOOP_ALIAS: " + alias);
            Object value = lookup(ctx, each);
            if (!(value instanceof List<?> items)) throw new IllegalArgumentException("LOOP_NOT_ARRAY: " + each);
            ArrayNode result = Json.M.createArrayNode();
            for (int i = 0; i < items.size(); i++) {
                Map<String,Object> nested = new LinkedHashMap<>(ctx);
                nested.put(alias, items.get(i));
                nested.put("loop", Map.of("index", i + 1, "index0", i, "first", i == 0, "last", i == items.size() - 1));
                JsonNode expanded = expand(node.path("body"), nested, resources, depth + 1, count);
                if (expanded.isArray()) expanded.forEach(result::add);
                else if (!expanded.isNull()) result.add(expanded);
            }
            return result;
        }
        if ("include".equals(type)) {
            String ref = node.path("ref").asText();
            if (!ref.matches("[a-zA-Z0-9_./-]+\\.json") || ref.contains(".."))
                throw new IllegalArgumentException("INVALID_INCLUDE: " + ref);
            JsonNode fragment = resources.path(ref);
            if (fragment.isMissingNode()) throw new IllegalArgumentException("INCLUDE_NOT_FOUND: " + ref);
            Map<String,Object> nested = new LinkedHashMap<>(ctx);
            JsonNode args = node.path("with");
            if (args.isObject()) {
                args.properties().forEach(e -> {
                    JsonNode value = e.getValue();
                    Object resolved;
                    if (value.isObject() && value.has("path")) resolved = lookup(ctx, value.path("path").asText());
                    else resolved = Json.M.convertValue(value, Object.class);
                    nested.put(e.getKey(), resolved);
                });
            }
            return expand(fragment, nested, resources, depth + 1, count);
        }
        ObjectNode result = Json.object();
        node.properties().forEach(e -> result.set(e.getKey(), expand(e.getValue(), ctx, resources, depth + 1, count)));
        return result;
    }

    private boolean isControl(JsonNode node) {
        String type = node.path("type").asText();
        return "if".equals(type) || "for".equals(type) || "include".equals(type);
    }

    private boolean test(String expression, Map<String,Object> ctx) {
        if (expression.isBlank()) throw new IllegalArgumentException("EMPTY_CONDITION");
        String rendered = new Jinjava().render("{% if " + expression + " %}TRUE{% else %}FALSE{% endif %}", ctx);
        if (!"TRUE".equals(rendered) && !"FALSE".equals(rendered))
            throw new IllegalArgumentException("INVALID_CONDITION: " + expression);
        return "TRUE".equals(rendered);
    }

    /** Loop collections are resolved as typed data paths; expressions are used for conditions. */
    private Object lookup(Map<String,Object> ctx, String path) {
        if (!path.matches("[a-zA-Z_][a-zA-Z0-9_]*(\\.[a-zA-Z_][a-zA-Z0-9_]*)*"))
            throw new IllegalArgumentException("INVALID_LOOP_PATH: " + path);
        String[] parts = path.split("\\.");
        Object current = ctx.get(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            if (!(current instanceof Map<?,?> map)) throw new IllegalArgumentException("LOOP_PATH_NOT_FOUND: " + path);
            current = map.get(parts[i]);
        }
        if (current == null) throw new IllegalArgumentException("LOOP_PATH_NOT_FOUND: " + path);
        return current;
    }

    private static JsonNode normalize(JsonNode node) {
        return node == null || node.isNull() ? Json.object() : node;
    }
}
