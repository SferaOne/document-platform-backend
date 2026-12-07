package io.mioasis.document.api;
import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.DocumentModel;
import io.mioasis.document.model.Json;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.UUID;
@RestController @RequestMapping("/api/v1/scenarios")
@Tag(name="Scenarios",description="YAML Layout из каталога сценариев; JSON тело запроса — непосредственно Data")
public class ScenarioController {
 private static final Logger log=LoggerFactory.getLogger(ScenarioController.class);
 private final ScenarioRepository repository;
 private final ScenarioPipeline pipeline=new ScenarioPipeline();
 public ScenarioController(@Value("${document.scenarios-dir:scenarios}") String dir){
  repository=new ScenarioRepository(Path.of(dir));
  // Startup marker: makes a stale process/jar immediately visible in the log.
  Path root=Path.of(dir).toAbsolutePath().normalize();
  // Fixture availability must not prevent the editor/template APIs from starting.
  if(!java.nio.file.Files.isDirectory(root))
   log.warn("Scenarios directory unavailable: dir={}; configure SCENARIOS_DIR to use fixtures",root);
  log.info("Scenarios configured: dir={} build={}",root,buildMarker());
 }
 @GetMapping @Operation(summary="Список доступных сценариев")
 public List<String> list(){return repository.names();}
 @PostMapping("/{name}/validate") @Operation(summary="Проверить JSON Layout, стили и геометрию без рендеринга")
 public Map<String,Object> validate(@PathVariable String name,@RequestBody(required=false) JsonNode data){
  return traced(name,"validate",()->{
   var scenario=repository.load(name);
   var issues=new ArrayList<LayoutValidator.Issue>();
   if("json-ast".equals(scenario.template().path("engine").asText())) {
    issues.addAll(new SourceLayoutValidator().inspect(scenario.template().path("source")));
   }
   if(!issues.isEmpty())return Map.of("valid",false,"issues",issues,"scenario",name,"checkedStage","source-layout");
   var resolved=pipeline.resolve(scenario,data);
   issues.addAll(new LayoutValidator().inspect(resolved,scenario.canvas()));
   return Map.of("valid",issues.isEmpty(),"issues",issues,"scenario",name,"checkedStage","source+resolved-layout");
  });
 }
 @PostMapping("/{name}/inspect-styles") @Operation(summary="Статическая инспекция применимости стилей по всем веткам AST")
 public Map<String,Object> inspectStyles(@PathVariable String name){
  return traced(name,"inspect-styles",()->{
   var scenario=repository.load(name);
   if(!"json-ast".equals(scenario.template().path("engine").asText()))
    throw new IllegalArgumentException("STYLE_INSPECTION_REQUIRES_JSON_AST");
   var usages=new StyleInspector().inspect(scenario.template().path("source"));
   long unsupported=usages.stream().filter(u->u.pdf().equals("unsupported")||u.docx().equals("unsupported")).count();
   return Map.of("scenario",name,"sourceStage","source-layout","count",usages.size(),"unsupportedCount",unsupported,"usages",usages);
  });
 }
 @PostMapping("/{name}/resolve") @Operation(summary="Получить Resolved Layout JSON")
 public JsonNode resolve(@PathVariable String name,@RequestBody(required=false) JsonNode data){return traced(name,"resolve",()->{var s=repository.load(name);return pipeline.resolve(s,data);});}
 @PostMapping("/{name}/compose") @Operation(summary="Получить Document Model JSON")
 public DocumentModel compose(@PathVariable String name,@RequestBody(required=false) JsonNode data){return traced(name,"compose",()->{var s=repository.load(name);return pipeline.compose(s,pipeline.resolve(s,data));});}
 @PostMapping(value="/{name}/render/pdf",produces="application/pdf") @Operation(summary="Сгенерировать PDF")
 public ResponseEntity<byte[]> pdf(@PathVariable String name,@RequestBody(required=false) JsonNode data){return traced(name,"render/pdf",()->{var s=repository.load(name);var dm=pipeline.compose(s,pipeline.resolve(s,data));return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+name+".pdf\"").body(pipeline.pdf(dm));});}
 @PostMapping(value="/{name}/render/docx",produces="application/vnd.openxmlformats-officedocument.wordprocessingml.document") @Operation(summary="Сгенерировать DOCX")
 public ResponseEntity<byte[]> docx(@PathVariable String name,@RequestBody(required=false) JsonNode data){return traced(name,"render/docx",()->{var s=repository.load(name);var dm=pipeline.compose(s,pipeline.resolve(s,data));return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=\""+name+".docx\"").body(pipeline.docx(dm));});}
 private <T> T traced(String name,String operation,Callable<T> action){
  long started=System.nanoTime();
  log.info("Scenario request started scenario={} operation={}",name,operation);
  try{
   T result=action.call();
   log.info("Scenario request completed scenario={} operation={} durationMs={}",name,operation,(System.nanoTime()-started)/1_000_000);
   return result;
  }catch(RuntimeException e){
   log.error("Scenario request failed scenario={} operation={} durationMs={} cause={}: {}",
    name,operation,(System.nanoTime()-started)/1_000_000,e.getClass().getName(),e.getMessage(),e);
   throw e;
  }catch(Exception e){
   log.error("Scenario request failed scenario={} operation={}",name,operation,e);
   throw new IllegalStateException("SCENARIO_OPERATION_FAILED: "+operation,e);
  }
 }
 @ExceptionHandler({IllegalArgumentException.class,IllegalStateException.class})
 public void error(RuntimeException ex,HttpServletResponse response)throws IOException{
  String errorId=UUID.randomUUID().toString();
  Throwable root=ex;
  int depth=0;
  while(root.getCause()!=null&&root.getCause()!=root&&depth++<32)root=root.getCause();
  log.error("HTTP 422 errorId={} exception={} rootCause={}: {}",errorId,
   ex.getClass().getName(),root.getClass().getName(),root.getMessage(),ex);
  String msg=ex.getMessage()==null?"INTERNAL_ERROR":ex.getMessage();
  String code=msg.contains(":")?msg.substring(0,msg.indexOf(':')):msg;
  // Written directly: error responses must stay JSON even when the client sends Accept: text/html,
  // otherwise content negotiation fails and the client gets a Whitelabel 500 instead of the code.
  response.setStatus(HttpStatus.UNPROCESSABLE_ENTITY.value());
  response.setContentType(MediaType.APPLICATION_JSON_VALUE);
  response.setCharacterEncoding("UTF-8");
  Json.M.writeValue(response.getOutputStream(),Map.of("code",code,"message",msg,"errorId",errorId,"rootCause",root.getClass().getSimpleName(),"rootMessage",String.valueOf(root.getMessage())));
 }
 /** Version and build time of the running jar, so an old build is easy to spot. */
 private static String buildMarker(){
  try(var in=ScenarioController.class.getResourceAsStream("/META-INF/MANIFEST.MF")){
   if(in==null)return "classes (no manifest)";
   var manifest=new java.util.jar.Manifest(in);var attributes=manifest.getMainAttributes();
   String version=attributes.getValue("Implementation-Version"),built=attributes.getValue("Build-Time");
   return (version==null?"?":version)+" built "+(built==null?"?":built);
  }catch(Exception e){return "unknown";}
 }
}
