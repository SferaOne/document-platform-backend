package io.mioasis.document.api.templates;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.api.ScenarioPipeline;
import io.mioasis.document.api.TextDocumentPipeline;
import io.mioasis.document.api.text.ExportFormat;
import org.springframework.beans.factory.annotation.Autowired;
import io.mioasis.document.api.LayoutValidator;
import io.mioasis.document.api.SourceLayoutValidator;
import io.mioasis.document.api.StyleInspector;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.mioasis.document.model.DocumentModel;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @RequestMapping("/api/v1/templates")
@Tag(name="Templates", description="PostgreSQL templates with immutable JSON Layout, PMD or Typst versions")
public class TemplateController {
 private final TemplateService templates;
 private final ScenarioPipeline pipeline=new ScenarioPipeline();
 private final TextDocumentPipeline text;
 @Autowired
 public TemplateController(TemplateService templates,TextDocumentPipeline text){this.templates=templates;this.text=text;}
 public record Create(String code,String name,String description,JsonNode payload){}
 public record Metadata(String name,String description,long expectedRevision){}
 public record Publish(String comment,String actor,long expectedDraftRevision){}
 @PostMapping public ResponseEntity<?> create(@RequestBody Create request){var result=templates.create(request.code(),request.name(),request.description(),request.payload());return ResponseEntity.status(HttpStatus.CREATED).body(result);}
 @GetMapping public Object list(){return templates.list();}
 @GetMapping("/{id}") public Object get(@PathVariable UUID id){return templates.get(id);}
 @PatchMapping("/{id}") public Object update(@PathVariable UUID id,@RequestBody Metadata metadata){return templates.updateMeta(id,metadata.expectedRevision(),metadata.name(),metadata.description());}
 @GetMapping("/{id}/draft") public Object draft(@PathVariable UUID id){return templates.draft(id);}
 @PutMapping("/{id}/draft") public Object saveDraft(@PathVariable UUID id,@RequestParam long expectedRevision,@RequestBody JsonNode payload){return templates.saveDraft(id,expectedRevision,payload);}
 @PostMapping("/{id}/publish") public Object publish(@PathVariable UUID id,@RequestBody Publish request){return templates.publish(id,request.comment(),request.actor(),request.expectedDraftRevision());}
 @GetMapping("/{id}/versions") public Object versions(@PathVariable UUID id){return templates.versions(id);}
 @GetMapping("/{id}/versions/{version}") public Object version(@PathVariable UUID id,@PathVariable long version){return templates.version(id,version);}
 @PostMapping("/{id}/activate/{version}") public Object activate(@PathVariable UUID id,@PathVariable long version){return templates.activate(id,version);}
 @DeleteMapping("/{id}") public ResponseEntity<Void> delete(@PathVariable UUID id,@RequestParam long expectedRevision){templates.delete(id,expectedRevision);return ResponseEntity.noContent().build();}
 /** A null version resolves the active pointer only once, before the pipeline begins. */
 private TemplateStore.Version snapshot(UUID id,Long version){
  return version==null?templates.active(id):templates.version(id,version);
 }
 private Map<String,Object> diagnostics(UUID id,TemplateStore.Version snapshot,String stage,List<LayoutValidator.Issue> issues){
  Map<String,Object> result=new LinkedHashMap<>();
  result.put("templateId",id);result.put("version",snapshot.number());result.put("versionId",snapshot.id());
  result.put("checkedStage",stage);result.put("valid",issues.isEmpty());result.put("issues",issues);
  return result;
 }
 @PostMapping("/{id}/validate")
 @Operation(summary="Validate source AST and resolved layout from a published PostgreSQL template")
 public Object validate(@PathVariable UUID id,@RequestParam(required=false) Long version,@RequestBody(required=false) JsonNode data){
  var selected=snapshot(id,version);
  if(TemplateFormat.from(selected.payload())!=TemplateFormat.JSON)
   return diagnostics(id,selected,"resolved-text",text.validate(selected.payload(),data));
  var scenario=templates.asScenario(id,selected);
  var issues=new ArrayList<LayoutValidator.Issue>();
  issues.addAll(new SourceLayoutValidator().inspect(scenario.template().path("source")));
  if(!issues.isEmpty())return diagnostics(id,selected,"source-layout",issues);
  var resolved=pipeline.resolve(scenario,data);
  issues.addAll(new LayoutValidator().inspect(resolved,scenario.canvas()));
  return diagnostics(id,selected,"source+resolved-layout",issues);
 }
 @PostMapping("/{id}/inspect-styles")
 @Operation(summary="Inspect style support in all source AST branches of a PostgreSQL template")
 public Object inspectStyles(@PathVariable UUID id,@RequestParam(required=false) Long version){
  var selected=snapshot(id,version);
  var scenario=templates.asScenario(id,selected);
  var usages=new StyleInspector().inspect(scenario.template().path("source"));
  long unsupported=usages.stream().filter(u->"unsupported".equals(u.pdf())||"unsupported".equals(u.docx())).count();
  return Map.of("templateId",id,"version",selected.number(),"versionId",selected.id(),"sourceStage","source-layout",
    "count",usages.size(),"unsupportedCount",unsupported,"usages",usages);
 }
 @PostMapping("/{id}/resolve")
 @Operation(summary="Resolve the layout or text source using the selected version and request overrides")
 public Object resolve(@PathVariable UUID id,@RequestParam(required=false) Long version,@RequestBody(required=false) JsonNode data){
  var selected=snapshot(id,version);
  if(TemplateFormat.from(selected.payload())!=TemplateFormat.JSON)return text.resolve(selected.payload(),data);
  return pipeline.resolve(templates.asScenario(id,selected),data);
 }
 @PostMapping("/{id}/compose")
 @Operation(summary="Compose Document Model from a published PostgreSQL template")
 public DocumentModel compose(@PathVariable UUID id,@RequestParam(required=false) Long version,@RequestBody(required=false) JsonNode data){
  var selected=snapshot(id,version);var scenario=templates.asScenario(id,selected);
  return pipeline.compose(scenario,pipeline.resolve(scenario,data));
 }
 @PostMapping("/{id}/render/{format}")
 @Operation(summary="Export a published template version to PDF, DOCX, HTML or XLSX, depending on its source format")
 public ResponseEntity<byte[]> render(@PathVariable UUID id,@PathVariable String format,@RequestParam(required=false) Long version,@RequestBody(required=false) JsonNode data){
  var output=ExportFormat.parse(format);
  var selected=snapshot(id,version);
  byte[] bytes;
  if(TemplateFormat.from(selected.payload())==TemplateFormat.JSON){
   output.requireJsonSupport();
   var scenario=templates.asScenario(id,selected);
   var model=pipeline.compose(scenario,pipeline.resolve(scenario,data));
   bytes=output==ExportFormat.PDF?pipeline.pdf(model):pipeline.docx(model);
  }else{
   bytes=text.render(selected.payload(),data,output);
  }
  return ResponseEntity.ok().contentType(output.mediaType())
   .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\"template-"+id+"-v"+selected.number()+"."+format+"\"")
   .header("Content-Security-Policy","sandbox")
   .header("X-Template-Id",id.toString())
   .header("X-Template-Version",Long.toString(selected.number()))
   .header("X-Template-Version-Id",selected.id().toString())
   .body(bytes);
 }
}
