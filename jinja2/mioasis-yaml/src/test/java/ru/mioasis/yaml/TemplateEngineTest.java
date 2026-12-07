package ru.mioasis.yaml;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import ru.mioasis.yaml.engine.TemplateEngine;
import ru.mioasis.yaml.engine.YamlRenderResult;
import ru.mioasis.yaml.engine.YamlTemplateException;

/**
 * Проверки модели обработки YAML: подстановка, циклы/условия, include/import,
 * экранирование, модификаторы и диагностика.
 */
class TemplateEngineTest {

    private static Map<String, Object> data() {
        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("number", "АБ-42");
        policy.put("amount", 1234.5);

        Map<String, Object> customer = new LinkedHashMap<>();
        customer.put("name", "Пётр \"П\" Петров");

        Map<String, Object> itemA = new LinkedHashMap<>();
        itemA.put("name", "Позиция А");
        itemA.put("amount", 1200);
        Map<String, Object> itemB = new LinkedHashMap<>();
        itemB.put("name", "Позиция Б");
        itemB.put("amount", 350);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("customer", customer);
        data.put("policy", policy);
        data.put("items", List.of(itemA, itemB));
        data.put("paid", true);
        return data;
    }

    @Test
    void substitutesValuesRespectingScalarStyle() {
        String template = """
            type: section
            children:
              - type: paragraph
                content:
                  - value: "Клиент: {{ data.customer.name }}"
            """;

        YamlRenderResult result = TemplateEngine.render(template, data());

        assertTrue(result.isValid(), () -> String.valueOf(result.errors()));
        assertTrue(result.text().contains("Клиент: Пётр \\\"П\\\" Петров"),
            "кавычки внутри double-quoted scalar должны быть экранированы: " + result.text());
        assertNotNull(result.tree());
    }

    @Test
    void rendersLoopsAndConditions() {
        String template = """
            type: section
            children:
            {% if data.paid %}
            {% for item in data.items %}
              - type: paragraph
                content:
                  - value: "{{ item.name }} — {{ item.amount }}"
            {% endfor %}
            {% else %}
              - type: paragraph
                content:
                  - value: "не оплачено"
            {% endif %}
            """;

        YamlRenderResult result = TemplateEngine.render(template, data());

        assertTrue(result.isValid(), () -> String.valueOf(result.errors()));
        assertTrue(result.text().contains("Позиция А — 1200"));
        assertTrue(result.text().contains("Позиция Б — 350"));
        assertFalse(result.text().contains("не оплачено"));

        Map<?, ?> root = (Map<?, ?>) result.tree();
        assertEquals(2, ((List<?>) root.get("children")).size());
    }

    @Test
    void expandsIncludeKeepingIndentAndListMarker() {
        Map<String, String> resources = Map.of(
            "note.yaml", """
                type: paragraph
                content:
                  - value: "Примечание: {{ data.policy.number }}"
                """);

        String template = """
            type: section
            children:
              - {% include 'note.yaml' %}
            """;

        YamlRenderResult result = new TemplateEngine(null, data())
            .withResources(resources)
            .render(template);

        assertTrue(result.isValid(), () -> String.valueOf(result.errors()));
        Map<?, ?> root = (Map<?, ?>) result.tree();
        Map<?, ?> paragraph = (Map<?, ?>) ((List<?>) root.get("children")).get(0);
        assertEquals("paragraph", paragraph.get("type"));
        assertTrue(result.text().contains("Примечание: АБ-42"));
    }

    @Test
    void importsNamedBlock() {
        Map<String, String> resources = Map.of(
            "components.yaml", """
                block_2:
                  type: paragraph
                  content:
                    - value: "Клиент: {{ data.customer.name }}"
                block_3:
                  type: paragraph
                  content:
                    - value: "не должен появиться"
                """);

        String template = """
            type: section
            children:
              - {% from 'components.yaml' import block_2 %}
            """;

        YamlRenderResult result = new TemplateEngine(null, data())
            .withResources(resources)
            .render(template);

        assertTrue(result.isValid(), () -> String.valueOf(result.errors()));
        assertTrue(result.text().contains("Клиент:"));
        assertFalse(result.text().contains("не должен появиться"));
    }

    @Test
    void reportsUndefinedVariableInStrictMode() {
        String template = """
            type: section
            children:
              - type: paragraph
                content:
                  - value: "ИНН: {{ data.customer.inn }}"
            """;

        YamlTemplateException error = assertThrows(YamlTemplateException.class, () ->
            new TemplateEngine(null, data()).withStrict(true).render(template));

        assertEquals("TEMPLATE_UNDEFINED_VARIABLE", error.code());
        assertTrue(error.getMessage().contains("data.customer.inn"));
    }

    @Test
    void appliesJinjaFiltersAndEscapesResult() {
        String template = """
            type: section
            value: "{{ data.customer.name | upper }}"
            amount: {{ data.policy.amount | round(1) }}
            """;

        YamlRenderResult result = TemplateEngine.render(template, data());

        assertTrue(result.isValid(), () -> String.valueOf(result.errors()));
        Map<?, ?> root = (Map<?, ?>) result.tree();
        assertEquals("ПЁТР \"П\" ПЕТРОВ", root.get("value"));
        assertEquals(1234.5, root.get("amount"));
    }

    @Test
    void reportsInvalidYamlWithLineNumber() {
        String template = """
            type: section
            children: [
            """;

        YamlRenderResult result = TemplateEngine.render(template, data());

        assertFalse(result.isValid());
        assertTrue(result.errors().stream().anyMatch(e -> e.code().equals("YAML_SYNTAX_ERROR")));
        assertTrue(result.errors().get(0).line() > 0);
    }
    @Test
    void formatsMoneyAndDateUsingJinjaFilters() {
        String template = """
            amount: "{{ data.policy.amount | format_money(2) }}"
            date: "{{ data.issueDate | format_date('dd.MM.yyyy') }}"
            """;
        Map<String, Object> input = new LinkedHashMap<>(data());
        input.put("issueDate", "2026-10-29");
        YamlRenderResult result = TemplateEngine.render(template, input);
        assertTrue(result.isValid(), () -> String.valueOf(result.errors()));
        Map<?, ?> root = (Map<?, ?>) result.tree();
        assertEquals("1234.50", root.get("amount"));
        assertEquals("29.10.2026", root.get("date"));
    }

    @Test
    void keepsNumericIdentifiersAsStrings() {
        YamlRenderResult result = TemplateEngine.render("id: {{ data.id }}", Map.of("id", "00123"));
        assertTrue(result.isValid(), () -> String.valueOf(result.errors()));
        assertEquals("00123", ((Map<?, ?>) result.tree()).get("id"));
    }

    @Test
    void rejectsLegacyFnSyntax() {
        YamlRenderResult result = TemplateEngine.render("value: \"{%fn upper('x') %}\"", data());
        assertFalse(result.isValid());
    }
}
