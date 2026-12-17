package io.mioasis.document.api;

import io.mioasis.document.api.templates.TemplateService;
import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TextTemplateFormatTest {
    private final TextDocumentPipeline pipeline = new TextDocumentPipeline(null);

    @Test
    void typstTemplateExpandsMacrosAndControlFlowUsingMergedJson() {
        var input = Json.object();
        input.put("format", "typst");
        input.put("source", """
            {% macro heading(value) %}= #text({{ value | typst_string }}){% endmacro %}
            {{ heading(data.customer.name) }}
            {% if data.show %}
            {% for row in data.rows %}
            - {{ row | format_money }}
            {% endfor %}
            {% endif %}
            """);
        var data = input.putObject("data");
        data.putObject("customer").put("name", "Default");
        data.put("show", true);
        data.putArray("rows").add(12.5);

        var override = Json.object();
        override.putObject("customer").put("name", "Клиент \"А\"");
        var resolved = pipeline.expand(input, override);

        assertEquals("typst", resolved.format());
        assertTrue(resolved.source().contains("#text(\"Клиент \\\"А\\\"\")"));
        assertTrue(resolved.source().contains("- 12.50"));
        assertFalse(resolved.source().contains("{%"));
    }

    @Test
    void plainPmdResolvesToSelfContainedSourceAndEscapesLiteralText() {
        var input = Json.object();
        input.put("format", "pmd");
        input.put("source", """
            %PMD-0.1
            %PMD:meta
            lang: ru
            %PMD:body
            # {{ data.title | pmd_text }}
            %PMD:end
            """);
        input.putObject("data").put("title", "Бумага | Печать");

        String source = pipeline.expand(input, null).source();
        assertTrue(source.contains("Бумага \\| Печать"));
        assertTrue(source.contains("%PMD:style\n"));
        assertTrue(source.contains("%PMD:asset dp-default-regular font/ttf base64"));
        assertTrue(source.endsWith("%PMD:end\n"));
    }

    @Test
    void includesAndImportsUseOnlyNamedTextFragmentsInTheSnapshot() {
        var input = Json.object();
        input.put("format", "typst");
        input.put("source", """
            {% import 'parts/head.j2' as parts %}
            {{ parts.heading(data.title) }}
            {% include 'parts/body.j2' %}
            """);
        input.putObject("data").put("title", "Отчёт");
        var resources = input.putObject("resources");
        resources.put("parts/head.j2", "{% macro heading(value) %}= {{ value }}{% endmacro %}");
        resources.put("parts/body.j2", "Содержимое {{ data.title }}");

        var resolved = pipeline.expand(input, null);
        assertTrue(resolved.source().contains("= Отчёт"));
        assertTrue(resolved.source().contains("Содержимое Отчёт"));

        resources.remove("parts/body.j2");
        assertThrows(IllegalArgumentException.class, () -> pipeline.expand(input, null));

        resources.put("../fixture.j2", "outside");
        assertThrows(IllegalArgumentException.class, () -> TemplateService.validatePayload(input));
    }

    @Test
    void cannotSaveBothTextAndJsonAsOneDraft() {
        var input = Json.object();
        input.put("format", "pmd");
        input.put("source", "%PMD-0.1");
        input.putObject("layout").put("type", "section");
        assertThrows(IllegalArgumentException.class, () -> TemplateService.validatePayload(input));
    }
}
