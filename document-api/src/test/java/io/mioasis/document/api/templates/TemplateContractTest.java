package io.mioasis.document.api.templates;

import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TemplateContractTest {
 @Test void acceptsMinimalSection(){
  var p=Json.object();var layout=Json.M.createObjectNode();layout.put("type","section");layout.putArray("children");p.set("layout",layout);
  assertDoesNotThrow(()->TemplateService.validatePayload(p));
 }
 @Test void catchesMissingInclude(){
  var include=Json.M.createObjectNode().put("type","include").put("ref","templates/missing.json");
  var p=Json.object();var layout=Json.M.createObjectNode().put("type","section");layout.putArray("children").add(include);p.set("layout",layout);
  assertTrue(assertThrows(IllegalArgumentException.class,()->TemplateService.validatePayload(p)).getMessage().contains("INCLUDE_NOT_FOUND"));
 }
 @Test void detectsCycles(){
  var p=Json.object();var layout=Json.M.createObjectNode().put("type","section");layout.putArray("children").addObject().put("type","include").put("ref","a.json");p.set("layout",layout);
  var resources=Json.object();resources.putObject("a.json").put("type","include").put("ref","a.json");p.set("resources",resources);
  assertTrue(assertThrows(IllegalArgumentException.class,()->TemplateService.validatePayload(p)).getMessage().contains("INCLUDE_CYCLE"));
 }
 @Test void catchesInvalidComponent(){
  var p=Json.object();p.set("layout",Json.M.createObjectNode().put("type","nonexistent"));
  assertTrue(assertThrows(IllegalArgumentException.class,()->TemplateService.validatePayload(p)).getMessage().contains("UNKNOWN_COMPONENT_TYPE"));
 }
}
