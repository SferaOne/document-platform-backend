package io.mioasis.document.layout;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class M4DynamicLayoutTest {
  private JsonNode resolve(String layout, String data, String resources) throws Exception {
    var t = Json.object();
    t.put("engine", "json-ast");
    t.set("source", Json.M.readTree(layout));
    t.set("resources", Json.M.readTree(resources));
    return new LayoutProcessor().resolve(t, Json.M.readTree(data), Json.object());
  }

  @Test void branchesAndElse() throws Exception {
    String layout = """
      {"type":"section","children":[{"type":"if","branches":[
      {"test":"data.a and data.b and data.c","children":[{"type":"paragraph","content":[{"value":"ALL"}]}]},
      {"test":"data.a or data.b","children":[{"type":"paragraph","content":[{"value":"SOME"}]}]}
      ],"else":[{"type":"paragraph","content":[{"value":"NONE"}]}]}]}
      """;
    assertEquals("ALL",resolve(layout,"{\"a\":true,\"b\":true,\"c\":true}","{}").at("/children/0/content/0/value").asText());
    assertEquals("SOME",resolve(layout,"{\"a\":true,\"b\":false,\"c\":false}","{}").at("/children/0/content/0/value").asText());
    assertEquals("NONE",resolve(layout,"{\"a\":false,\"b\":false,\"c\":false}","{}").at("/children/0/content/0/value").asText());
  }

  @Test void dynamicRowsAndNestedLoops() throws Exception {
    String layout = """
      {"type":"table","rows":[{"type":"for","each":"data.items","as":"item","body":[
      {"cells":[{"children":[{"type":"for","each":"item.tags","as":"tag","body":[
      {"type":"paragraph","content":[{"value":"{{ tag }}"}]}]}]}]}]}]}]}
      """;
    var result=resolve(layout,"{\"items\":[{\"tags\":[\"A\",\"B\"]},{\"tags\":[]}]}","{}");
    assertEquals(2,result.path("rows").size());
    assertEquals(2,result.at("/rows/0/cells/0/children").size());
    assertEquals(0,result.at("/rows/1/cells/0/children").size());
  }

  @Test void includeWithParameters() throws Exception {
    var result=resolve("""
      {"type":"section","children":[{"type":"include","ref":"templates/item.json",
      "with":{"name":{"path":"data.name"},"suffix":"ok"}}]}
      ""","{\"name\":\"Policy\"}","""
      {"templates/item.json":[{"type":"paragraph","content":[{"value":"{{ name }} {{ suffix }}"}]}]}
      """);
    assertEquals("Policy ok",result.at("/children/0/content/0/value").asText());
  }

  @Test void missingLoopDataFails() throws Exception {
    assertThrows(IllegalArgumentException.class,()->resolve("""
      {"type":"section","children":[{"type":"for","each":"data.missing","as":"x","body":[]}]}
      ""","{}","{}"));
  }
}
