package io.mioasis.document.api;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;
import io.mioasis.document.api.templates.TemplateService;
import io.mioasis.document.api.templates.TemplateFormat;
import io.mioasis.document.api.text.ExportFormat;
import io.mioasis.document.api.text.DocumentLayoutTextConverter;
import io.mioasis.document.api.text.TextToolException;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.util.*;

/** Read-only editor operations. */
@RestController
@RequestMapping("/api/v1/editor")
public class EditorPreviewController {
 private final ScenarioPipeline pipeline = new ScenarioPipeline();
 private final TextDocumentPipeline text;
 private final TemplateExchange exchange;
 private final TemplateService templates;

 public EditorPreviewController(TextDocumentPipeline text, TemplateExchange exchange, TemplateService templates) {
  this.text = text;
  this.exchange = exchange;
  this.templates = templates;
 }

 @ExceptionHandler(TextToolException.class)
 public ResponseEntity<?> toolUnavailable(TextToolException error) {
  return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
   .body(Map.of("code",error.code(),"message",error.getMessage()));
 }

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
 @PostMapping("/convert/{format}")
 public DocumentLayoutTextConverter.Conversion convert(@PathVariable String format,
   @RequestParam(required=false) UUID templateId,@RequestBody JsonNode payload) {
  return exchange.convert(payload,TemplateFormat.parse(format),
   () -> templateId == null ? Optional.empty() : templates.canonicalReference(templateId));
 }

 @PostMapping(path="/import/{format}",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
 public DocumentLayoutTextConverter.Conversion importTemplate(@PathVariable String format,@RequestParam("file") MultipartFile file) throws IOException {
  if(file.getSize()>TemplateExchange.MAX_UPLOAD_BYTES) throw new MaxUploadSizeExceededException(TemplateExchange.MAX_UPLOAD_BYTES);
  return exchange.importFile(file.getOriginalFilename(),file.getBytes(),TemplateFormat.parse(format));
 }

 @ExceptionHandler(MaxUploadSizeExceededException.class)
 public ResponseEntity<?> uploadTooLarge() {
  return ResponseEntity.status(HttpStatus.PAYLOAD_TOO_LARGE).body(Map.of(
   "code","IMPORT_FILE_TOO_LARGE","message","Максимальный размер файла — 10 МБ."));
 }

 @PostMapping("/validate")
 public Object validate(@RequestBody Input input) {
  JsonNode payload = input.payload();
  if(TemplateFormat.from(payload)!=TemplateFormat.JSON){
   return textDiagnostics(text.validate(payload,input.data()));
  }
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
 public Object resolve(@RequestBody Input input) {
  if(TemplateFormat.from(input.payload())!=TemplateFormat.JSON)return text.resolve(input.payload(),input.data());
  var selected = scenario(input.payload());
  return pipeline.resolve(selected,input.data());
 }
 @PostMapping("/render/{format}")
 public ResponseEntity<byte[]> render(@PathVariable String format,@RequestBody Input input) {
  var output=ExportFormat.parse(format);
  if(TemplateFormat.from(input.payload())!=TemplateFormat.JSON){
   return attachment(output,text.render(input.payload(),input.data(),output));
  }
  output.requireJsonSupport();
  var selected = scenario(input.payload());
  var resolved = pipeline.resolve(selected,input.data());
  var model = pipeline.compose(selected,resolved);
  byte[] bytes = output==ExportFormat.PDF ? pipeline.pdf(model) : pipeline.docx(model);
  return ResponseEntity.ok().contentType(output.mediaType()).body(bytes);
 }

 @PostMapping("/validate-source")
 public Object validateSource(@RequestBody TextDocumentPipeline.Resolved resolved) {
  return textDiagnostics(text.validate(resolved));
 }

 private Map<String,Object> textDiagnostics(List<LayoutValidator.Issue> issues) {
  return Map.of("valid",issues.isEmpty(),"checkedStage","resolved-text","issues",issues);
 }

 @PostMapping("/export/{format}")
 public ResponseEntity<byte[]> export(@PathVariable String format,@RequestBody TextDocumentPipeline.Resolved resolved) {
  var output=ExportFormat.parse(format);
  return attachment(output,text.export(resolved,output));
 }

 private ResponseEntity<byte[]> attachment(ExportFormat format,byte[] bytes) {
  return ResponseEntity.ok().contentType(format.mediaType())
   .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"document."+format.extension()+"\"")
   .header("Content-Security-Policy","sandbox")
   .body(bytes);
 }
}
