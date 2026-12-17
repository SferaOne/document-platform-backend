package io.mioasis.document.api.text;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.api.templates.TemplateFormat;
import io.mioasis.document.docx.DocxRenderer;
import io.mioasis.document.docx.DocxOverlays;
import io.mioasis.document.docx.DocxTableGeometry;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import io.mioasis.document.model.DocumentFonts;
import io.mioasis.document.model.CanvasGeometry;
import io.mioasis.document.model.Json;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.Comparator;
import java.util.HashMap;
import java.util.concurrent.TimeUnit;

@Component
public final class TextDocumentTools {
    private static final String TYPST_DEFAULT_FONT_MARKER = "// Document Platform: default font\n";
    private static final String TYPST_LEGACY_FONT = "#set text(font: (\"Liberation Sans\", \"Arial\"), size: 11pt, top-edge: 9.5pt, bottom-edge: -3.7pt)";
    private static final long MAX_FILE_BYTES = 32 * 1024 * 1024;
    private static final Pattern EMBEDDED_IMAGE = Pattern.compile(
        "data:image/(?:png|jpeg|gif|webp);base64,[A-Za-z0-9+/=]+");
    private static final Pattern TYPST_IMAGE_BINDING = Pattern.compile(
        "(?m)^#let (dp-image-[0-9]+) = \"([A-Za-z0-9+/=]+)\"\n");
    private static final Pattern TYPST_IMAGE_CALL = Pattern.compile(
        "#dp-image\\((dp-image-[0-9]+|\"([A-Za-z0-9+/=]+)\")(?=[,)])");
    private static final String DOCX_OVERLAY_ALT = "dp-overlay:";
    private static final Pattern TYPST_OVERLAY_CALL = Pattern.compile(
        "#dp-overlay\\(\\[(.*?)\\], \"[^\"]+\", \"[^\"]+\", [^\\n]*, \"([a-zA-Z0-9.,-]+)\"\\) <dp-overlay-marker>");
    private static final Pattern PROJECTED_IMAGE = Pattern.compile("#image\\([^\\n)]*\\)");
    private static final String MM = "([0-9]+(?:\\.[0-9]+)?)mm";
    private static final Pattern PMD_PAGE = Pattern.compile("@page \\{ size: " + MM + " " + MM + "; margin: "
        + MM + " " + MM + " " + MM + " " + MM + "; \\}");
    private static final Pattern TYPST_PAGE = Pattern.compile("#set page\\(width: " + MM + ", height: " + MM
        + ", margin: \\(top: " + MM + ", right: " + MM + ", bottom: " + MM + ", left: " + MM + "\\)\\)");
    private final String pmd;
    private final String typst;
    private final String pandoc;
    private final String pdftotext;

    public TextDocumentTools(@Value("${DOCUMENT_PMD_COMMAND:pmd}") String pmd,
                             @Value("${DOCUMENT_TYPST_COMMAND:typst}") String typst,
                             @Value("${DOCUMENT_PANDOC_COMMAND:pandoc}") String pandoc,
                             @Value("${DOCUMENT_PDFTOTEXT_COMMAND:pdftotext}") String pdftotext) {
        this.pmd = pmd;
        this.typst = typst;
        this.pandoc = pandoc;
        this.pdftotext = pdftotext;
    }

    public static String prepareSource(TemplateFormat format, String source) {
        if (format == TemplateFormat.PMD) return PmdFonts.embedDefaults(source);
        String convertedMarker = DocumentLayoutTextConverter.TYPST_CONVERTED_MARKER;
        String trimmed = source.stripLeading();
        if (trimmed.startsWith(convertedMarker)) source = trimmed;
        int offset = source.startsWith(convertedMarker) ? convertedMarker.length() : 0;
        String body = source.substring(offset);
        if (body.startsWith(TYPST_DEFAULT_FONT_MARKER + "#set text(font: ")) {
            int afterRule = body.indexOf('\n', TYPST_DEFAULT_FONT_MARKER.length());
            if (afterRule >= 0) body = body.substring(afterRule + 1);
        }
        if (offset > 0) {
            body = body.replace(TYPST_LEGACY_FONT, "#set text(size: 11pt, top-edge: 9.5pt, bottom-edge: -3.7pt)");
        }
        return source.substring(0, offset) + TYPST_DEFAULT_FONT_MARKER
            + "#set text(font: \"" + DocumentFonts.defaultFamily().name() + "\")\n" + body;
    }

    public String extractPdfText(byte[] pdf) {
        return inWorkspace(TemplateFormat.JSON, "", (directory, input) -> {
            Files.write(directory.resolve("input.pdf"), pdf);
            Path output = execute(directory, pdftotext, "-layout", "-enc", "UTF-8", "input.pdf", "-");
            return new String(read(output), StandardCharsets.UTF_8);
        });
    }

    public void validate(TemplateFormat format, String source) {
        inWorkspace(format, prepareSource(format, source), (directory, input) -> {
            if (format == TemplateFormat.PMD) {
                execute(directory, pmd, "check", input);
            } else {
                executeTypst(directory, "compile", "--root", ".", input, "check.pdf");
            }
            return null;
        });
    }

    public byte[] render(TemplateFormat format, String source, ExportFormat output) {
        String renderSource = prepareSource(format, source);
        return inWorkspace(format, renderSource, (directory, input) -> {
            String result = "document." + output.extension();
            List<DocxTableGeometry.Table> tables = List.of();
            if (format == TemplateFormat.PMD) {
                if (output == ExportFormat.PDF) {
                    execute(directory, pmd, "check", input);
                    var projection = PmdOverlayLayers.project(renderSource);
                    if (projection.overlays().isEmpty()) {
                        execute(directory, pmd, "pdf", input, result);
                    } else {
                        String annotated = "overlay-anchors.pmd";
                        Files.writeString(directory.resolve(annotated), projection.source());
                        String layout = new String(read(execute(directory, pmd, "layout", annotated)), StandardCharsets.UTF_8);
                        String recorded = "overlay-paint.pmd";
                        Files.writeString(directory.resolve(recorded), projection.recorded(layout));
                        execute(directory, pmd, "pdf", recorded, result);
                    }
                } else {
                    execute(directory, pmd, "check", input);
                    var document = new PmdDocument(readJson(execute(directory, pmd, "json", input)), source, output == ExportFormat.DOCX);
                    if (output == ExportFormat.XLSX) return WorkbookExport.write(document.sheets());
                    if (output == ExportFormat.HTML) return htmlWithDefaultFont(document.html());
                    Files.writeString(directory.resolve("document.html"), document.html());
                    tables = document.wordTables();
                    writeDocx(directory, "document.html", "html", result);
                }
            } else {
                switch (output) {
                    case PDF -> executeTypst(directory, "compile", "--root", ".", input, result);
                    case HTML -> {
                        if (renderSource.startsWith(DocumentLayoutTextConverter.TYPST_CONVERTED_MARKER)) {
                            executeTypst(directory, "compile", "--root", ".", input, "check.pdf");
                            var projected = typstForPandoc(directory, input, renderSource, false);
                            execute(directory, pandoc, "--sandbox", "--from=typst", "--to=html5", projected, "-o", result);
                        } else {
                            executeTypst(directory, "compile", "--root", ".", "--features", "html", input, result);
                        }
                    }
                    case DOCX -> {
                        executeTypst(directory, "compile", "--root", ".", input, "check.pdf");
                        if (renderSource.startsWith(DocumentLayoutTextConverter.TYPST_CONVERTED_MARKER)) {
                            tables = TextWordGeometry.typst(renderSource);
                        }
                        writeDocx(directory, typstForPandoc(directory, input, renderSource, true), "typst", result);
                    }
                    case XLSX -> {
                        Path metadata = executeTypst(directory, "eval", "--root", ".", "--in", input,
                            "query(<xlsx>).map(it => it.value)");
                        return WorkbookExport.write(WorkbookExport.fromMetadata(readJson(metadata)));
                    }
                }
            }
            byte[] bytes = read(directory.resolve(result));
            if (output == ExportFormat.DOCX) {
                try (var docx = new XWPFDocument(new ByteArrayInputStream(bytes));
                     var styled = new ByteArrayOutputStream()) {
                    DocxRenderer.applyDefaultFont(docx);
                    configureWordPage(docx, format, renderSource);
                    DocxTableGeometry.apply(docx, tables);
                    DocxOverlays.apply(docx, alt -> {
                        if (alt == null || !alt.startsWith(DOCX_OVERLAY_ALT)) return null;
                        var overlay = PmdOverlayLayers.read("", alt.substring(DOCX_OVERLAY_ALT.length()));
                        return new DocxOverlays.Spec(overlay.placement(), overlay.order(), overlay.width(), overlay.height());
                    });
                    docx.write(styled);
                    return styled.toByteArray();
                }
            }
            return output == ExportFormat.HTML ? htmlWithDefaultFont(new String(bytes, StandardCharsets.UTF_8)) : bytes;
        });
    }

    private static void configureWordPage(XWPFDocument docx, TemplateFormat format, String source) {
        boolean pmd = format == TemplateFormat.PMD;
        var page = (pmd ? PMD_PAGE : TYPST_PAGE).matcher(source);
        if (!page.find()) return;
        DocxRenderer.configurePage(docx, new CanvasGeometry(Double.parseDouble(page.group(1)), Double.parseDouble(page.group(2)),
            Double.parseDouble(page.group(3)), Double.parseDouble(page.group(5)), Double.parseDouble(page.group(6)),
            Double.parseDouble(page.group(4))));
    }

    private static byte[] htmlWithDefaultFont(String html) {
        String css = "<style>body { font-family: \"" + DocumentFonts.defaultFamily().name() + "\"; }</style>";
        int offset = html.indexOf("<head>");
        if (offset >= 0) offset += "<head>".length();
        else offset = 0;
        return (html.substring(0, offset) + css + html.substring(offset)).getBytes(StandardCharsets.UTF_8);
    }

    /**
     * Native Typst evaluates the embedded byte decoder. Pandoc's reader expects
     * an image URI, so give its copy of generated source the same embedded data.
     */
    private static String typstForPandoc(Path directory, String input, String source, boolean docx) throws IOException {
        if (!source.startsWith(DocumentLayoutTextConverter.TYPST_CONVERTED_MARKER)) return input;
        var images = new HashMap<String, String>();
        var declarations = TYPST_IMAGE_BINDING.matcher(source);
        while (declarations.find()) images.put(declarations.group(1), declarations.group(2));
        String adapted = TYPST_IMAGE_CALL.matcher(source).replaceAll(match -> {
            String image = match.group(2) == null ? images.get(match.group(1)) : match.group(2);
            if (image == null) throw new IllegalArgumentException("TEXT_IMAGE_ASSET_REQUIRED");
            String mime = image.startsWith("/9j/") ? "image/jpeg" : "image/png";
            return "#image(\"data:" + mime + ";base64," + image + "\"";
        });
        String projected = "pandoc.typ";
        adapted = TYPST_OVERLAY_CALL.matcher(adapted.replace(DocumentLayoutTextConverter.TYPST_OVERLAY_DECLARATIONS, "")
            .replace(DocumentLayoutTextConverter.TYPST_OVERLAY_SETUP, "")).replaceAll(match -> {
                String image = match.group(1);
                if (docx) {
                    var embedded = PROJECTED_IMAGE.matcher(image);
                    if (embedded.find()) {
                        image = image.substring(0, embedded.end() - 1) + ", alt: \"" + DOCX_OVERLAY_ALT
                            + match.group(2) + "\"" + image.substring(embedded.end() - 1);
                    }
                }
                return java.util.regex.Matcher.quoteReplacement(image);
            });
        adapted = typstFlowForPandoc(adapted);
        if (docx) adapted = adapted.replace("#pagebreak(weak: true)", "\n\n" + DocxOverlays.PAGE_BREAK_MARKER + "\n\n");
        Files.writeString(directory.resolve(projected), adapted.replace(DocumentLayoutTextConverter.TYPST_IMAGE_DECODER, ""));
        return projected;
    }

    static String typstFlowForPandoc(String source) {
        return source.replace(DocumentLayoutTextConverter.TYPST_ROW_MINIMUM, "")
            .replaceAll("(?ms)^#metadata\\(\\(name: [^\\n]+, rows: \\(\\n.*?^\\)\\)\\) <xlsx>[ \\t]*\\r?\\n", "")
            .replaceAll("(?m)^#dp-row-min\\([^\\n]*?\\)\\[", "#[")
            .replaceAll("(?m)^#par\\(first-line-indent: \\(amount: [^,\\n]+, all: true\\), justify: (?:true|false)\\)\\[", "#[");
    }

    private void writeDocx(Path directory, String input, String reader, String result) throws IOException {
        // Read source under Pandoc's IO sandbox. The DOCX writer needs access to its bundled styles.
        var ast = readJson(execute(directory, pandoc, "--sandbox", "--from=" + reader, "--to=json", input));
        checkDocxNodes(ast);
        Files.writeString(directory.resolve("document.json"), ast.toString());
        execute(directory, pandoc, "--from=json", "--to=docx", "document.json", "-o", result);
    }

    private static void checkDocxNodes(JsonNode node) {
        if (node.isContainerNode()) {
            switch (node.path("t").asText()) {
                case "Image" -> {
                    String target = node.path("c").path(2).path(0).asText();
                    if (!EMBEDDED_IMAGE.matcher(target).matches()) {
                        throw new IllegalArgumentException("DOCX_IMAGE_UNSUPPORTED: use an embedded PNG, JPEG, GIF or WebP");
                    }
                }
                case "RawBlock", "RawInline" -> throw new IllegalArgumentException("DOCX_RAW_CONTENT_UNSUPPORTED");
                default -> { }
            }
            node.forEach(TextDocumentTools::checkDocxNodes);
        }
    }

    private Path executeTypst(Path directory, String action, String... arguments) throws IOException {
        var family = DocumentFonts.defaultFamily();
        var paths = java.util.stream.Stream.of(family.regular(), family.bold(), family.italic(), family.boldItalic())
            .filter(java.util.Objects::nonNull).map(path -> path.toAbsolutePath().getParent()).distinct().toList();
        var command = new ArrayList<String>();
        command.add(action);
        for (Path path : paths) {
            command.add("--font-path");
            command.add(path.toString());
        }
        command.addAll(List.of(arguments));
        return execute(directory, typst, command.toArray(String[]::new));
    }

    private Path execute(Path directory, String executable, String... arguments) throws IOException {
        var command = new ArrayList<String>();
        command.add(executable);
        command.addAll(List.of(arguments));
        Path standard = directory.resolve("tool.stdout");
        Path diagnostic = directory.resolve("tool.stderr");
        Process process;
        try {
            var builder = new ProcessBuilder(command).directory(directory.toFile())
                .redirectOutput(standard.toFile()).redirectError(diagnostic.toFile());
            var environment = builder.environment();
            environment.keySet().removeIf(key -> !key.equals("PATH") && !key.equals("LANG") && !key.startsWith("LC_"));
            environment.put("HOME", directory.toString());
            environment.put("TMPDIR", directory.toString());
            process = builder.start();
            process.getOutputStream().close();
        } catch (IOException error) {
            throw new TextToolException("TEXT_TOOL_UNAVAILABLE", "Не удалось запустить " + Path.of(executable).getFileName());
        }
        try {
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                throw new TextToolException("TEXT_TOOL_TIMEOUT", "Превышено время обработки документа");
            }
            if (process.exitValue() != 0) {
                try (var stream = Files.newInputStream(diagnostic)) {
                    String detail = new String(stream.readNBytes(4096), java.nio.charset.StandardCharsets.UTF_8)
                        .replace(directory.toString() + "/", "").strip();
                    throw new IllegalArgumentException("TEXT_DOCUMENT_INVALID: " + detail);
                }
            }
            return standard;
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new TextToolException("TEXT_TOOL_INTERRUPTED", "Обработка документа прервана");
        } finally {
            if (process.isAlive()) {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
                process.destroyForcibly();
            }
        }
    }

    private static byte[] read(Path path) throws IOException {
        if (Files.size(path) > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("TEXT_EXPORT_TOO_LARGE");
        }
        return Files.readAllBytes(path);
    }

    private static JsonNode readJson(Path path) throws IOException {
        return Json.M.readTree(read(path));
    }

    private static <T> T inWorkspace(TemplateFormat format, String source, WorkspaceOperation<T> operation) {
        Path directory = null;
        try {
            directory = Files.createTempDirectory("document-platform-");
            String input = "source." + format.extension();
            Files.writeString(directory.resolve(input), source);
            return operation.apply(directory, input);
        } catch (IOException error) {
            throw new TextToolException("TEXT_TOOL_IO_ERROR", "Не удалось прочитать или записать временный файл документа");
        } finally {
            if (directory != null) {
                try (var paths = Files.walk(directory)) {
                    for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
                } catch (IOException error) {
                    org.slf4j.LoggerFactory.getLogger(TextDocumentTools.class).warn("Failed to clean a text export workspace", error);
                }
            }
        }
    }

    private interface WorkspaceOperation<T> {
        T apply(Path directory, String input) throws IOException;
    }
}
