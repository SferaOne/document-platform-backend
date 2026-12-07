package io.mioasis.document.api.templates;

import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class TemplateSnapshotTest {
 @Test void storedCanvasAndDefaultDataReachExistingPipeline() {
  var payload=Json.object();
  var layout=Json.object();layout.put("type","section");layout.putArray("children");
  payload.set("layout",layout);
  var canvas=Json.object();canvas.put("size","A4");canvas.put("orientation","landscape");
  var margins=Json.object();margins.put("leftMm",10);margins.put("rightMm",10);canvas.set("margins",margins);
  payload.set("canvas",canvas);
  var fixtureData=Json.object();fixtureData.put("sample","preserved");payload.set("data",fixtureData);
  var snapshot=new TemplateStore.Version(UUID.randomUUID(),1,payload,"sha",null,"test");
  var scenario=new TemplateService(null).asScenario(UUID.randomUUID(),snapshot);
  assertEquals("landscape",scenario.canvas().path("orientation").asText());
  assertEquals(10,scenario.canvas().path("margins").path("leftMm").asInt());
  assertEquals("preserved",scenario.data().path("sample").asText());
 }
 @Test void nonObjectCanvasIsRejected() {
  var payload=Json.object();var layout=Json.object();layout.put("type","section");layout.putArray("children");payload.set("layout",layout);
  payload.put("canvas","A4");
  assertTrue(assertThrows(IllegalArgumentException.class,()->TemplateService.validatePayload(payload)).getMessage().contains("canvas"));
 }
}
