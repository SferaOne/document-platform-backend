package io.mioasis.document.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.mioasis.document.api.templates.TemplateFormat;
import io.mioasis.document.api.templates.TemplateJsonOrigin;
import io.mioasis.document.api.templates.TemplateService;
import io.mioasis.document.api.text.DocumentLayoutTextConverter;
import io.mioasis.document.api.text.DocumentLayoutTextConverter.Conversion;
import io.mioasis.document.api.text.ExportFormat;
import io.mioasis.document.api.text.TextDocumentTools;
import io.mioasis.document.model.Json;
import org.apache.poi.ooxml.POIXMLException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

@Service
final class TemplateExchange {
    static final int MAX_UPLOAD_BYTES = 10 * 1024 * 1024;

    private final TextDocumentPipeline text;
    private final TextDocumentTools tools;

    TemplateExchange(TextDocumentPipeline text, TextDocumentTools tools) {
        this.text = text;
        this.tools = tools;
    }

    Conversion convert(JsonNode input, TemplateFormat target) {
        return convert(input, target, Optional::empty);
    }

    Conversion convert(JsonNode input, TemplateFormat target, Supplier<Optional<JsonNode>> savedReference) {
        TemplateService.validatePayload(input);
        TemplateFormat source = TemplateFormat.from(input);
        if (source == target) return new Conversion(input.deepCopy(), List.of());
        if (source == TemplateFormat.JSON) return convertLayout(input, target, List.of());
        if (input.has(TemplateJsonOrigin.FIELD)) {
            var warnings = TemplateJsonOrigin.hasTextEdits(input)
                ? List.of(warning("TEXT_SOURCE_DIFFERS_FROM_JSON", "/source",
                    "Формат построен из эталонного JSON Layout. Ручные правки текстового исходника и его фрагментов "
                        + "сохраняются в исходном шаблоне до применения результата."))
                : List.<LayoutValidator.Issue>of();
            return convertLayout(TemplateJsonOrigin.restore(input), target, warnings);
        }

        var reference = savedReference.get();
        if (reference.isPresent()) {
            return convertLayout(restoreSavedModel(reference.get(), input), target, List.of(
                warning("JSON_ORIGIN_FROM_HISTORY", "/layout", "Использован сохранённый JSON Layout этого шаблона.")));
        }

        // Import a text-only template into the canonical model once.
        byte[] docx = text.render(input, null, ExportFormat.DOCX);
        ObjectNode layout = importOffice("docx", docx);
        for (String key : List.of("data", "meta")) {
            if (input.has(key)) layout.set(key, input.get(key));
        }
        var warning = warning("TEXT_SOURCE_EXPANDED", "/source",
            "Перенесён документ на текущих данных. Теги Jinja и код исходного формата в новом шаблоне нужно настроить заново. "
                + "Проверьте сложную вёрстку, колонтитулы и изображения.");
        return convertLayout(layout, target, List.of(warning));
    }

    private static ObjectNode restoreSavedModel(JsonNode reference, JsonNode current) {
        TemplateService.validatePayload(reference);
        ObjectNode model = TemplateFormat.from(reference) == TemplateFormat.JSON
            ? reference.deepCopy() : TemplateJsonOrigin.restore(reference);
        for (String key : List.of("data", "meta")) {
            if (current.has(key)) model.set(key, current.get(key).deepCopy());
        }
        if (current.has("assets")) {
            model.withObjectProperty("assets").setAll((ObjectNode) current.get("assets").deepCopy());
        }
        return model.put("format", TemplateFormat.JSON.id());
    }

    Conversion importFile(String filename, byte[] bytes, TemplateFormat target) {
        if (bytes.length == 0) throw new IllegalArgumentException("IMPORT_FILE_EMPTY: Файл пуст.");
        if (bytes.length > MAX_UPLOAD_BYTES) {
            throw new IllegalArgumentException("IMPORT_FILE_TOO_LARGE: Максимальный размер файла — 10 МБ.");
        }
        String name = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        String extension = name.substring(name.lastIndexOf('.') + 1);
        return switch (extension) {
            case "json" -> convert(readJson(bytes), target);
            case "pmd" -> convert(source(TemplateFormat.PMD, bytes), target);
            case "typ", "typst" -> convert(source(TemplateFormat.TYPST, bytes), target);
            case "docx" -> convertLayout(importOffice(extension, bytes), target, List.of(warning(
                "IMPORT_DOCX_LAYOUT", "/layout", "Проверьте сложную вёрстку Word, колонтитулы и нумерацию списков.")));
            case "xlsx" -> convertLayout(importOffice(extension, bytes), target, List.of(warning(
                "IMPORT_XLSX_VALUES", "/layout", "Листы импортированы как таблицы. Для формул взяты сохранённые значения. "
                    + "Диаграммы, оформление и параметры печати Excel не перенесены.")));
            case "pdf" -> convertLayout(importPdf(bytes), target, List.of(warning(
                "IMPORT_PDF_TEXT", "/layout", "Из PDF перенесены текст и разрывы страниц. Таблицы, шрифты и изображения "
                    + "из печатной вёрстки не восстанавливаются.")));
            default -> throw new IllegalArgumentException(
                "IMPORT_FORMAT_UNSUPPORTED: Выберите DOCX, XLSX, PDF, JSON, PMD или Typst.");
        };
    }

    private static Conversion convertLayout(JsonNode payload, TemplateFormat target, List<LayoutValidator.Issue> warnings) {
        TemplateService.validatePayload(payload);
        if (target == TemplateFormat.JSON) return new Conversion(payload, warnings);
        Conversion result = DocumentLayoutTextConverter.convert(payload, target);
        var textPayload = (ObjectNode) result.payload();
        TemplateJsonOrigin.attach(textPayload, payload);
        var all = new ArrayList<>(warnings);
        all.addAll(result.warnings());
        return new Conversion(textPayload, List.copyOf(all));
    }

    private static ObjectNode importOffice(String extension, byte[] bytes) {
        if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K' || bytes[2] != 3 || bytes[3] != 4) {
            throw invalidOffice(extension);
        }
        try {
            return extension.equals("docx") ? WordTemplateImport.read(bytes) : WorkbookTemplateImport.read(bytes);
        } catch (IOException | POIXMLException | IllegalStateException error) {
            throw invalidOffice(extension);
        }
    }

    private static IllegalArgumentException invalidOffice(String extension) {
        return new IllegalArgumentException("IMPORT_FILE_INVALID: Не удалось прочитать файл "
            + extension.toUpperCase(Locale.ROOT) + ". Проверьте формат и отсутствие пароля.");
    }

    private ObjectNode importPdf(byte[] bytes) {
        if (!new String(bytes, 0, Math.min(5, bytes.length), StandardCharsets.US_ASCII).equals("%PDF-")) {
            throw new IllegalArgumentException("IMPORT_FILE_INVALID: Ожидался файл PDF.");
        }
        ObjectNode result = TemplateImportLayout.payload();
        var children = TemplateImportLayout.children(result);
        var pageBreak = false;
        for (String page : tools.extractPdfText(bytes).split("\\f", -1)) {
            boolean firstLine = true;
            for (String line : page.lines().toList()) {
                if (line.isBlank()) continue;
                if (children.size() >= 10_000) throw TemplateImportLayout.tooManyBlocks();
                var paragraph = TemplateImportLayout.paragraph(line.strip());
                paragraph.putObject("format").put("spaceAfterMm", 0).put("pageBreakBefore", pageBreak && firstLine);
                children.add(paragraph);
                firstLine = false;
            }
            if (!firstLine) pageBreak = true;
        }
        if (children.isEmpty()) {
            throw new IllegalArgumentException("PDF_TEXT_REQUIRED: В PDF нет текстового слоя. "
                + "Выполните OCR и загрузите PDF с распознанным текстом.");
        }
        return result;
    }

    private static ObjectNode source(TemplateFormat format, byte[] bytes) {
        return Json.object().put("format", format.id()).put("source", utf8(bytes));
    }

    private static JsonNode readJson(byte[] bytes) {
        try {
            JsonNode json = Json.M.reader().with(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .readTree(utf8(bytes));
            if (json != null && json.has("type") && !json.has("layout") && !json.has("format")) {
                return Json.object().set("layout", json);
            }
            return json;
        } catch (IOException error) {
            throw new IllegalArgumentException("IMPORT_FILE_INVALID: Некорректный JSON.");
        }
    }

    private static String utf8(byte[] bytes) {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().replaceFirst("^\uFEFF", "");
        } catch (IOException error) {
            throw new IllegalArgumentException("IMPORT_FILE_ENCODING: Ожидается текст в кодировке UTF-8.");
        }
    }

    private static LayoutValidator.Issue warning(String code, String path, String message) {
        return new LayoutValidator.Issue(code, path, message, "warning");
    }
}
