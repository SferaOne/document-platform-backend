package io.mioasis.document.model;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Base64;

/** Image bytes are supplied by the caller (including the result of GET/POST to an image service).
 * Rendering is deterministic and performs no network requests. */
public final class InlineImage {
    private InlineImage() { }
    public record Data(byte[] bytes, String mime, double widthMm, double heightMm) { }
    public static Data read(JsonNode node) {
        String uri = node.path("src").asText("");
        if (!uri.startsWith("data:image/")) throw new IllegalArgumentException("IMAGE_SOURCE_NOT_RESOLVED: expected data:image/...;base64,...");
        int comma = uri.indexOf(',');
        if (comma < 0 || !uri.substring(0, comma).endsWith(";base64")) throw new IllegalArgumentException("IMAGE_DATA_URI_INVALID");
        String mime = uri.substring(5, comma - 7);
        if (!mime.equals("image/png") && !mime.equals("image/jpeg")) throw new IllegalArgumentException("IMAGE_FORMAT_UNSUPPORTED: " + mime);
        byte[] bytes;
        try { bytes = Base64.getDecoder().decode(uri.substring(comma + 1)); }
        catch (IllegalArgumentException e) { throw new IllegalArgumentException("IMAGE_BASE64_INVALID", e); }
        if (bytes.length == 0 || bytes.length > 10_000_000) throw new IllegalArgumentException("IMAGE_SIZE_INVALID");
        JsonNode fmt = node.path("format");
        double width = fmt.path("widthMm").asDouble(0);
        double height = fmt.path("heightMm").asDouble(0);
        if (!Double.isFinite(width) || !Double.isFinite(height) || width <= 0 || height <= 0)
            throw new IllegalArgumentException("IMAGE_DIMENSIONS_REQUIRED");
        return new Data(bytes, mime, width, height);
    }
}
