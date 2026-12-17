package io.mioasis.document.api;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.api.templates.TemplateFormat;
import io.mioasis.document.api.templates.TemplateService;
import io.mioasis.document.api.text.ExportFormat;
import io.mioasis.document.api.text.PmdFonts;
import io.mioasis.document.api.text.TextDocumentTools;
import io.mioasis.document.layout.TextTemplateProcessor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public final class TextDocumentPipeline {
    public record Resolved(String format, String source) {}

    private final TextTemplateProcessor templates = new TextTemplateProcessor();
    private final TextDocumentTools tools;

    public TextDocumentPipeline(TextDocumentTools tools) {
        this.tools = tools;
    }

    public Resolved resolve(JsonNode payload, JsonNode override) {
        var resolved = expand(payload, override);
        check(resolved);
        return resolved;
    }

    Resolved expand(JsonNode payload, JsonNode override) {
        TemplateService.validatePayload(payload);
        var format = TemplateFormat.from(payload);
        var data = ScenarioPipeline.merge(payload.path("data"), override);
        String source = templates.resolve(payload.path("source").asText(), data, payload.path("meta"),
            payload.path("resources"), payload.path("assets"));
        return new Resolved(format.id(), TextDocumentTools.prepareSource(format, source));
    }

    public List<LayoutValidator.Issue> validate(JsonNode payload, JsonNode data) {
        return issues(() -> resolve(payload, data));
    }

    public List<LayoutValidator.Issue> validate(Resolved resolved) {
        return issues(() -> check(resolved));
    }

    public byte[] render(JsonNode payload, JsonNode data, ExportFormat output) {
        return export(expand(payload, data), output);
    }

    public byte[] export(Resolved resolved, ExportFormat output) {
        return tools.render(sourceFormat(resolved), resolved.source(), output);
    }

    private void check(Resolved resolved) {
        tools.validate(sourceFormat(resolved), resolved.source());
    }

    private static List<LayoutValidator.Issue> issues(Runnable check) {
        try {
            check.run();
            return List.of();
        } catch (IllegalArgumentException error) {
            String[] parts = error.getMessage().split(":", 2);
            return List.of(new LayoutValidator.Issue(parts[0], "/source", error.getMessage(), "error"));
        }
    }

    private static TemplateFormat sourceFormat(Resolved resolved) {
        String source = resolved.source();
        if (source == null || source.isBlank() || source.indexOf(0) >= 0) {
            throw new IllegalArgumentException("TEXT_SOURCE_INVALID: expected a nonempty document up to 5 Mi characters");
        }
        var format = switch (resolved.format() == null ? "" : resolved.format()) {
            case "pmd" -> TemplateFormat.PMD;
            case "typst" -> TemplateFormat.TYPST;
            default -> throw new IllegalArgumentException("TEMPLATE_FORMAT_UNSUPPORTED: use pmd or typst");
        };
        int maxSourceLength = 5 * 1024 * 1024;
        if (source.length() > maxSourceLength
            && (format != TemplateFormat.PMD || source.length() - PmdFonts.embeddedDefaultLength(source) > maxSourceLength)) {
            throw new IllegalArgumentException("TEXT_SOURCE_INVALID: expected a nonempty document up to 5 Mi characters");
        }
        return format;
    }
}
