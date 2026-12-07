package io.mioasis.document.layout;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LayoutProcessorTest {
    private final LayoutProcessor processor = new LayoutProcessor();

    private JsonNode render(String source, String data) throws Exception {
        var template = Json.object();
        template.put("engine", "jinja");
        template.put("source", source);
        return processor.resolve(template, Json.M.readTree(data), Json.object());
    }

    @Test void resolvesDataPlaceholders() throws Exception {
        JsonNode node = render("""
            type: paragraph
            content:
              - value: "Клиент: {{ data.customer.name }}"
            """, "{\"customer\":{\"name\":\"Иван \\\"Тест\\\"\"}}");
        assertEquals("Клиент: Иван \"Тест\"", node.path("content").get(0).path("value").asText());
    }

    @Test void resolvesLoopLocalVariables() throws Exception {
        JsonNode node = render("""
            type: section
            children:
            {% for item in data.items %}
              - type: paragraph
                content:
                  - value: "{{ item.name }}"
            {% endfor %}
            """, "{\"items\":[{\"name\":\"Первый\"},{\"name\":\"Второй\"}]}");
        assertEquals(2, node.path("children").size());
        assertEquals("Первый", node.path("children").get(0).path("content").get(0).path("value").asText());
        assertEquals("Второй", node.path("children").get(1).path("content").get(0).path("value").asText());
    }

    @Test void includesResourceWithPlaceholders() throws Exception {
        var template = Json.object();
        template.put("engine", "jinja");
        template.put("source", "type: section\nchildren:\n  - {% include 'note.yaml' %}\n");
        var resources = Json.object();
        resources.put("note.yaml", "type: paragraph\ncontent:\n  - value: \"{{ data.name }}\"\n");
        template.set("resources", resources);
        JsonNode result = processor.resolve(template, Json.M.readTree("{\"name\":\"Заметка\"}"), Json.object());
        assertEquals("Заметка", result.path("children").get(0).path("content").get(0).path("value").asText());
    }

    @Test void missingPlaceholderFails() throws Exception {
        assertThrows(RuntimeException.class, () -> render("type: paragraph\ncontent:\n  - value: \"{{ data.absent }}\"\n", "{}"));
    }
}
