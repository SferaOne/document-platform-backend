package io.mioasis.document.layout;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class JsonLayoutTest {
  @Test void branchesLoopsAndInclude() throws Exception {
    JsonNode source = Json.M.readTree("""
      {"type":"section","children":[
        {"type":"if","branches":[
          {"test":"data.kind == 'A' and data.active","children":[{"type":"paragraph","content":[{"value":"A"}]}]},
          {"test":"data.kind == 'B'","children":[{"type":"paragraph","content":[{"value":"B"}]}]}
        ],"else":[{"type":"paragraph","content":[{"value":"other"}]}]},
        {"type":"for","each":"data.items","as":"item","body":[{"type":"paragraph","content":[{"value":"{{ loop.index }} {{ item.name }}"}]}]},
        {"type":"include","ref":"templates/footer.json"}
      ]}
      """);
    var template = Json.object();
    template.put("engine", "json-ast");
    template.set("source", source);
    var resources = Json.object();
    resources.set("templates/footer.json", Json.M.readTree("[{\"type\":\"paragraph\",\"content\":[{\"value\":\"footer\"}]}]"));
    template.set("resources", resources);
    JsonNode data = Json.M.readTree("{\"kind\":\"A\",\"active\":true,\"items\":[{\"name\":\"first\"},{\"name\":\"second\"}]}");
    JsonNode result = new LayoutProcessor().resolve(template, data, Json.object());
    assertEquals(4, result.path("children").size());
    assertEquals("A", result.at("/children/0/content/0/value").asText());
    assertEquals("1 first", result.at("/children/1/content/0/value").asText());
    assertEquals("2 second", result.at("/children/2/content/0/value").asText());
    assertEquals("footer", result.at("/children/3/content/0/value").asText());
  }
}
