package io.mioasis.document.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.mioasis.document.model.Json;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Base64;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Resolves user-supplied image references to self-contained PNG/JPEG data URIs.
 * No network access happens in Composition or PDF/DOCX renderers.
 * Host and bucket allowlists are required, and HTTP redirects are never followed.
 */
public final class ImageSourceResolver {
    private static final int MAX_BYTES = 10_000_000;
    private final Set<String> allowedHosts;
    private final Set<String> allowedBuckets;
    private final boolean allowPrivate;
    private final HttpClient client;
    private final String s3Region;
    private final URI s3Endpoint;

    public ImageSourceResolver() {
        this(System.getenv("DOCUMENT_IMAGE_ALLOWED_HOSTS"),
             System.getenv("DOCUMENT_IMAGE_S3_ALLOWED_BUCKETS"),
             Boolean.parseBoolean(System.getenv().getOrDefault("DOCUMENT_IMAGE_ALLOW_PRIVATE_NETWORK", "false")),
             System.getenv().getOrDefault("DOCUMENT_IMAGE_S3_REGION", "us-east-1"),
             System.getenv("DOCUMENT_IMAGE_S3_ENDPOINT"));
    }

    /** Explicit configuration overload is useful for deterministic tests. */
    public ImageSourceResolver(String hosts, String buckets, boolean allowPrivate, String region, String endpoint) {
        this.allowedHosts = split(hosts);
        this.allowedBuckets = split(buckets);
        this.allowPrivate = allowPrivate;
        this.s3Region = region == null || region.isBlank() ? "us-east-1" : region;
        this.s3Endpoint = endpoint == null || endpoint.isBlank() ? null : URI.create(endpoint);
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    private static Set<String> split(String raw) {
        Set<String> result = new HashSet<>();
        if (raw != null) for (String part : raw.split(",")) {
            String value = part.trim().toLowerCase(Locale.ROOT);
            if (!value.isEmpty()) result.add(value);
        }
        return Set.copyOf(result);
    }

    public JsonNode resolveTree(JsonNode node, JsonNode assets) {
        if (node == null) return null;
        if (node.isArray()) {
            var out = Json.M.createArrayNode();
            for (JsonNode child : node) out.add(resolveTree(child, assets));
            return out;
        }
        if (!node.isObject()) return node;
        ObjectNode out = ((ObjectNode) node).deepCopy();
        if ("image".equals(out.path("type").asText())) {
            String src = out.path("src").asText("");
            out.put("src", resolve(src, assets));
        }
        // Avoid recursing into src a second time; all other children are traversed normally.
        for (var field : node.properties()) {
            if ("type".equals(field.getKey()) || "src".equals(field.getKey())) continue;
            out.set(field.getKey(), resolveTree(field.getValue(), assets));
        }
        return out;
    }

    public String resolve(String source, JsonNode assets) {
        if (source == null || source.isBlank()) throw new IllegalArgumentException("IMAGE_SOURCE_EMPTY");
        String value = source;
        if (!value.startsWith("data:image/") && !isRemote(value)) {
            JsonNode mapped = assets == null ? null : assets.path(value);
            if (mapped == null || !mapped.isTextual())
                throw new IllegalArgumentException("IMAGE_SOURCE_NOT_FOUND: " + value);
            value = mapped.asText();
        }
        if (value.startsWith("data:image/")) return value;
        if (value.startsWith("http://") || value.startsWith("https://")) return fetchHttp(value);
        if (value.startsWith("s3://")) return fetchS3(value);
        throw new IllegalArgumentException("IMAGE_SOURCE_UNSUPPORTED: " + source);
    }

    private static boolean isRemote(String value) {
        return value.startsWith("http://") || value.startsWith("https://") || value.startsWith("s3://");
    }

    private String fetchHttp(String raw) {
        URI uri;
        try { uri = URI.create(raw); }
        catch (IllegalArgumentException ex) { throw new IllegalArgumentException("IMAGE_URL_INVALID", ex); }
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!("http".equals(uri.getScheme()) || "https".equals(uri.getScheme())) ||
            host.isBlank() || uri.getRawUserInfo() != null || uri.getRawFragment() != null)
            throw new IllegalArgumentException("IMAGE_URL_INVALID");
        if (!allowedHosts.contains(host)) throw new IllegalArgumentException("IMAGE_HOST_NOT_ALLOWED: " + host);
        checkIpAddresses(host);
        try {
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(15))
                    .header("Accept", "image/png, image/jpeg")
                    .GET().build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream stream = response.body()) {
                if (response.statusCode() != 200)
                    throw new IllegalArgumentException("IMAGE_HTTP_STATUS: " + response.statusCode());
                long size = response.headers().firstValueAsLong("content-length").orElse(-1L);
                if (size > MAX_BYTES) throw new IllegalArgumentException("IMAGE_SIZE_INVALID");
                return asDataUri(readLimited(stream));
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("IMAGE_HTTP_FETCH_FAILED: " + host, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalArgumentException("IMAGE_HTTP_FETCH_INTERRUPTED", e);
        }
    }

    private void checkIpAddresses(String host) {
        try {
            for (InetAddress address : InetAddress.getAllByName(host)) {
                if (!allowPrivate && (address.isAnyLocalAddress() || address.isLoopbackAddress() ||
                    address.isSiteLocalAddress() || address.isLinkLocalAddress() ||
                    address.isMulticastAddress() || isCarrierGradeNat(address)))
                    throw new IllegalArgumentException("IMAGE_PRIVATE_ADDRESS_BLOCKED: " + host);
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("IMAGE_HOST_RESOLUTION_FAILED: " + host, e);
        }
    }

    private static boolean isCarrierGradeNat(InetAddress address) {
        byte[] bytes = address.getAddress();
        return bytes.length == 4 && (bytes[0] & 255) == 100 && ((bytes[1] & 255) >= 64 && (bytes[1] & 255) <= 127);
    }

    private String fetchS3(String raw) {
        URI uri;
        try { uri = URI.create(raw); }
        catch (IllegalArgumentException ex) { throw new IllegalArgumentException("IMAGE_S3_URI_INVALID", ex); }
        String bucket = uri.getHost();
        String key = uri.getPath() == null ? "" : uri.getPath().replaceFirst("^/", "");
        if (bucket == null || bucket.isBlank() || key.isBlank() || uri.getRawQuery() != null ||
            uri.getRawFragment() != null || uri.getRawUserInfo() != null)
            throw new IllegalArgumentException("IMAGE_S3_URI_INVALID");
        if (!allowedBuckets.contains(bucket.toLowerCase(Locale.ROOT)))
            throw new IllegalArgumentException("IMAGE_S3_BUCKET_NOT_ALLOWED: " + bucket);
        var builder = S3Client.builder().credentialsProvider(DefaultCredentialsProvider.create())
                .region(Region.of(s3Region));
        if (s3Endpoint != null) builder.endpointOverride(s3Endpoint).forcePathStyle(true);
        try (S3Client s3 = builder.build();
             ResponseInputStream<GetObjectResponse> stream = s3.getObject(GetObjectRequest.builder().bucket(bucket).key(key).build())) {
            if (stream.response().contentLength() != null && stream.response().contentLength() > MAX_BYTES)
                throw new IllegalArgumentException("IMAGE_SIZE_INVALID");
            return asDataUri(readLimited(stream));
        } catch (IOException e) {
            throw new IllegalArgumentException("IMAGE_S3_FETCH_FAILED: " + bucket, e);
        } catch (software.amazon.awssdk.core.exception.SdkException e) {
            throw new IllegalArgumentException("IMAGE_S3_FETCH_FAILED: " + bucket, e);
        }
    }

    private static byte[] readLimited(InputStream stream) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int count;
        while ((count = stream.read(buffer)) != -1) {
            if (out.size() + count > MAX_BYTES) throw new IllegalArgumentException("IMAGE_SIZE_INVALID");
            out.write(buffer, 0, count);
        }
        return out.toByteArray();
    }

    private static String asDataUri(byte[] bytes) {
        if (bytes.length == 0) throw new IllegalArgumentException("IMAGE_SIZE_INVALID");
        String mime;
        if (bytes.length >= 8 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 0x50 && bytes[2] == 0x4e && bytes[3] == 0x47 &&
                bytes[4] == 0x0d && bytes[5] == 0x0a && bytes[6] == 0x1a && bytes[7] == 0x0a) mime = "image/png";
        else if (bytes.length >= 3 && (bytes[0] & 0xff) == 0xff && (bytes[1] & 0xff) == 0xd8 && (bytes[2] & 0xff) == 0xff) mime = "image/jpeg";
        else throw new IllegalArgumentException("IMAGE_FORMAT_UNSUPPORTED: expected PNG or JPEG");
        return "data:" + mime + ";base64," + Base64.getEncoder().encodeToString(bytes);
    }
}
