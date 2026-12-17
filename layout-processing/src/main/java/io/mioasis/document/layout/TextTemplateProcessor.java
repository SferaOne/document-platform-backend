package io.mioasis.document.layout;

import com.fasterxml.jackson.databind.JsonNode;
import com.hubspot.jinjava.Jinjava;
import com.hubspot.jinjava.JinjavaConfig;
import com.hubspot.jinjava.interpret.JinjavaInterpreter;
import com.hubspot.jinjava.lib.filter.Filter;
import io.mioasis.document.model.Json;
import ru.mioasis.yaml.engine.tag.jinjava.DocumentFilters;

import java.io.FileNotFoundException;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Executes the same Jinja dialect with a text result. JSON values remain typed in the context. */
public final class TextTemplateProcessor {
    private static final Pattern RESOURCE_NAME = Pattern.compile(
        "[A-Za-z0-9_-][A-Za-z0-9._-]*(/[A-Za-z0-9_-][A-Za-z0-9._-]*)*");

    public static void validateResources(JsonNode resources) {
        for (var entry : resources.properties()) {
            if (!RESOURCE_NAME.matcher(entry.getKey()).matches() || !entry.getValue().isTextual()
                || entry.getValue().asText().indexOf(0) >= 0) {
                throw new IllegalArgumentException("TEXT_TEMPLATE_RESOURCE_INVALID: " + entry.getKey());
            }
        }
    }

    private static final Pattern EMBEDDED_IMAGE = Pattern.compile("data:(image/(?:png|jpeg));base64,([A-Za-z0-9+/=]+)");

    public static Matcher embeddedImage(String uri) { return EMBEDDED_IMAGE.matcher(uri); }

    public static String pmdAssetId(String key) {
        return "dp-asset-" + HexFormat.of().formatHex(key.getBytes(StandardCharsets.UTF_8));
    }

    public String resolve(String source, JsonNode data, JsonNode meta, JsonNode resources, JsonNode assets) {
        var config = JinjavaConfig.newBuilder()
            .withTrimBlocks(true)
            .withLstripBlocks(true)
            .withFailOnUnknownTokens(true)
            .withMaxOutputSize(4 * 1024 * 1024)
            .build();
        var engine = new Jinjava(config);
        engine.setResourceLocator((name, charset, interpreter) -> {
            var resource = resources.path(name);
            if (!RESOURCE_NAME.matcher(name).matches() || !resource.isTextual()) {
                throw new FileNotFoundException("Unknown template fragment: " + name);
            }
            return resource.asText();
        });
        DocumentFilters.register(engine);
        engine.getGlobalContext().registerFilter(new LiteralFilter("pmd_text"));
        engine.getGlobalContext().registerFilter(new LiteralFilter("typst_string"));
        engine.getGlobalContext().registerFilter(new LiteralFilter("typst_layout_string"));
        engine.getGlobalContext().registerFilter(new LiteralFilter("typst_value"));
        engine.getGlobalContext().registerFilter(new ImageFilter("pmd_asset_id", assets));
        engine.getGlobalContext().registerFilter(new ImageFilter("typst_image_data", assets));

        var result = engine.renderForResult(source, Map.of(
            "data", Json.M.convertValue(data, Object.class),
            "meta", meta.isObject() ? Json.M.convertValue(meta, Object.class) : Map.of()));
        if (result.hasErrors()) {
            var error = result.getErrors().getFirst();
            throw new IllegalArgumentException("TEXT_TEMPLATE_INVALID: line " + error.getLineno()
                + " " + error.getMessage());
        }
        if (result.getOutput().isBlank()) {
            throw new IllegalArgumentException("TEXT_TEMPLATE_EMPTY");
        }
        return result.getOutput();
    }

    private record ImageFilter(String name, JsonNode assets) implements Filter {
        @Override public String getName() { return name; }

        @Override public Object filter(Object value, JinjavaInterpreter interpreter, String... args) {
            String key = value == null ? "" : value.toString();
            if (key.startsWith("asset:")) key = key.substring(6);
            String data = assets.path(key).asText(key);
            var image = embeddedImage(data);
            if (!image.matches()) throw new IllegalArgumentException("TEXT_IMAGE_ASSET_REQUIRED");
            if ("typst_image_data".equals(name)) return '"' + image.group(2) + '"';
            if (!assets.has(key)) {
                for (var entry : assets.properties()) {
                    if (entry.getValue().asText().equals(data)) return pmdAssetId(entry.getKey());
                }
                throw new IllegalArgumentException("TEXT_IMAGE_ASSET_REQUIRED: add the image to assets");
            }
            return pmdAssetId(key);
        }
    }

    private record LiteralFilter(String name) implements Filter {
        @Override public String getName() { return name; }

        @Override public Object filter(Object value, JinjavaInterpreter interpreter, String... args) {
            String text = value == null ? "" : value.toString();
            if ("typst_value".equals(name)) {
                if (value == null) return "none";
                if (value instanceof Number || value instanceof Boolean) return text;
            }
            if ("typst_layout_string".equals(name)) text = text.replaceAll("\\R", " ");
            if (name.startsWith("typst_")) {
                if (text.indexOf(0) >= 0) throw new IllegalArgumentException("TEXT_LITERAL_INVALID");
                return '"' + text.replace("\\", "\\\\").replace("\"", "\\\"")
                    .replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t") + '"';
            }
            return text.replaceAll("\\R", " ").replaceAll("([\\p{Punct}])", "\\\\$1");
        }
    }
}
