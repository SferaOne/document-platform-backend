package io.mioasis.document.api;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;
import io.mioasis.document.api.templates.TemplateService;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.annotation.ExceptionHandler;
import java.util.*;

/** Stateless editor operations. Never creates or modifies a published template. */
@RestController
@RequestMapping("/api/v1/editor")
public class EditorPreviewController {
 private final ScenarioPipeline pipeline = new ScenarioPipeline();
 @ExceptionHandler(IllegalArgumentException.class)
 public ResponseEntity<?> invalid(IllegalArgumentException error) {
  String text = error.getMessage() == null ? "INVALID_INPUT" : error.getMessage();
  int cut=text.indexOf(':');
  String code=cut>0?text.substring(0,cut):text;
  return ResponseEntity.unprocessableEntity().body(Map.of("code",code,"message",text));
 }
 public record Input(JsonNode payload, JsonNode data) {}
 private ScenarioRepository.Scenario scenario(JsonNode payload) {
  TemplateService.validatePayload(payload);
  var t = Json.object();
  t.put("engine", "json-ast");
  t.set("source", payload.get("layout"));
  t.set("resources", payload.path("resources"));
  return new ScenarioRepository.Scenario("editor-draft", t, payload.path("data"), payload.path("meta"),
    payload.path("style"), payload.path("canvas"), payload.path("assets"));
 }
 @PostMapping("/validate")
 public Object validate(@RequestBody Input input) {
  JsonNode payload = input.payload();
  if(payload == null || !payload.isObject() || !payload.path("layout").isObject())
   throw new IllegalArgumentException("TEMPLATE_PAYLOAD_INVALID: layout object required");
  var issues = new ArrayList<LayoutValidator.Issue>();
  issues.addAll(new SourceLayoutValidator().inspect(payload.path("layout")));
  if(!issues.isEmpty())return Map.of("valid",false,"checkedStage","source-layout","issues",issues);
  var selected = scenario(payload);
  var resolved = pipeline.resolve(selected,input.data());
  issues.addAll(new LayoutValidator().inspect(resolved,selected.canvas()));
  return Map.of("valid",issues.isEmpty(),"checkedStage","source+resolved-layout","issues",issues);
 }
 @PostMapping("/resolve")
 public JsonNode resolve(@RequestBody Input input) {
  var selected = scenario(input.payload());
  return pipeline.resolve(selected,input.data());
 }
 @PostMapping(value="/render/{format}",produces={"application/pdf","application/vnd.openxmlformats-officedocument.wordprocessingml.document"})
 public ResponseEntity<byte[]> render(@PathVariable String format,@RequestBody Input input) {
  if(!"pdf".equals(format) && !"docx".equals(format))throw new IllegalArgumentException("RENDER_FORMAT_UNSUPPORTED: "+format);
  var selected = scenario(input.payload());
  var resolved = pipeline.resolve(selected,input.data());
  var model = pipeline.compose(selected,resolved);
  byte[] output = "pdf".equals(format) ? pipeline.pdf(model) : pipeline.docx(model);
  MediaType type = "pdf".equals(format) ? MediaType.APPLICATION_PDF :
   MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
  return ResponseEntity.ok().contentType(type).body(output);
 }
}
