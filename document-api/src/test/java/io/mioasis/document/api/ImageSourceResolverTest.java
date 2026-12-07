package io.mioasis.document.api;

import com.sun.net.httpserver.HttpServer;
import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

class ImageSourceResolverTest {
    // Valid 1x1 PNG fixture.
    private static final byte[] PNG = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/bZcAAAAASUVORK5CYII=");

    @Test void resolvesEmbeddedAndAssetsWithoutNetwork() {
        var resolver = new ImageSourceResolver("", "", false, "us-east-1", null);
        String embedded = "data:image/png;base64," + Base64.getEncoder().encodeToString(PNG);
        var assets = Json.object();
        assets.put("stamp", embedded);
        assertEquals(embedded, resolver.resolve("stamp", assets));
        assertEquals(embedded, resolver.resolve(embedded, assets));
        assertThrows(IllegalArgumentException.class, () -> resolver.resolve("absent", assets));
    }

    @Test void rejectsUnapprovedHostAndPrivateAddress() {
        var blocked = new ImageSourceResolver("", "", false, "us-east-1", null);
        assertTrue(assertThrows(IllegalArgumentException.class,
            () -> blocked.resolve("http://127.0.0.1:5085/stamp.png", Json.object()))
            .getMessage().startsWith("IMAGE_HOST_NOT_ALLOWED"));
        var publicOnly = new ImageSourceResolver("127.0.0.1", "", false, "us-east-1", null);
        assertTrue(assertThrows(IllegalArgumentException.class,
            () -> publicOnly.resolve("http://127.0.0.1:5085/stamp.png", Json.object()))
            .getMessage().startsWith("IMAGE_PRIVATE_ADDRESS_BLOCKED"));
        var s3Blocked = new ImageSourceResolver("", "", false, "us-east-1", null);
        assertTrue(assertThrows(IllegalArgumentException.class,
            () -> s3Blocked.resolve("s3://private-bucket/stamp.png", Json.object()))
            .getMessage().startsWith("IMAGE_S3_BUCKET_NOT_ALLOWED"));
    }

    @Test void fetchesHttpAndGeneratedImageAndRejectsHtml() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/stamp.png", request -> {
            request.getResponseHeaders().add("Content-Type", "image/png");
            request.sendResponseHeaders(200, PNG.length);
            try (var out = request.getResponseBody()) { out.write(PNG); }
        });
        server.createContext("/qr", request -> {
            if (!"GET".equals(request.getRequestMethod()) || !"code=ABC".equals(request.getRequestURI().getQuery())) {
                request.sendResponseHeaders(400, -1); return;
            }
            request.getResponseHeaders().add("Content-Type", "image/png");
            request.sendResponseHeaders(200, PNG.length);
            try (var out = request.getResponseBody()) { out.write(PNG); }
        });
        server.createContext("/html", request -> {
            byte[] html = "<html>no image</html>".getBytes(StandardCharsets.UTF_8);
            request.sendResponseHeaders(200, html.length);
            try (var out = request.getResponseBody()) { out.write(html); }
        });
        server.createContext("/redirect", request -> {
            request.getResponseHeaders().add("Location", "http://example.com/");
            request.sendResponseHeaders(302, -1);
        });
        server.start();
        try {
            var resolver = new ImageSourceResolver("127.0.0.1", "", true, "us-east-1", null);
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            assertTrue(resolver.resolve(base + "/stamp.png", Json.object()).startsWith("data:image/png;base64,"));
            assertTrue(resolver.resolve(base + "/qr?code=ABC", Json.object()).startsWith("data:image/png;base64,"));
            assertTrue(assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve(base + "/html", Json.object())).getMessage().startsWith("IMAGE_FORMAT_UNSUPPORTED"));
            assertTrue(assertThrows(IllegalArgumentException.class,
                () -> resolver.resolve(base + "/redirect", Json.object())).getMessage().startsWith("IMAGE_HTTP_STATUS"));
        } finally { server.stop(0); }
    }

    @Test void resolvesImageUnitWithoutMutatingInput() {
        String embedded = "data:image/png;base64," + Base64.getEncoder().encodeToString(PNG);
        var resolver = new ImageSourceResolver("", "", false, "us-east-1", null);
        var tree = Json.object();
        tree.put("type", "section");
        var children = tree.putArray("children");
        var picture = children.addObject();
        picture.put("type", "image");
        picture.put("src", "stamp");
        picture.putObject("format").put("widthMm", 12);
        var assets = Json.object(); assets.put("stamp", embedded);
        var resolved = resolver.resolveTree(tree, assets);
        assertEquals(embedded, resolved.path("children").get(0).path("src").asText());
        assertEquals("stamp", tree.path("children").get(0).path("src").asText());
    }
}
