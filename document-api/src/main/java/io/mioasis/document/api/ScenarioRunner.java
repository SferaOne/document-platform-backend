package io.mioasis.document.api;
import io.mioasis.document.model.Json;
import java.nio.file.*;
import java.util.*;
/** Run all fixtures in name order; preserve intermediate JSON and independent renders. */
public final class ScenarioRunner {
 private static int countType(com.fasterxml.jackson.databind.JsonNode node,String type){
  int count=type.equals(node.path("type").asText())?1:0;
  if(node.isObject())for(var child:node)count+=countType(child,type);
  else if(node.isArray())for(var child:node)count+=countType(child,type);
  return count;
 }
 /** Collects text of the resolved layout so expectations are checked against values, not raw JSON. */
 private static void collectText(com.fasterxml.jackson.databind.JsonNode node,StringBuilder text){
  if(node.isObject()){
   var value=node.get("value");
   if(value!=null&&value.isValueNode())text.append(value.asText()).append('\n');
   for(var child:node)collectText(child,text);
  }else if(node.isArray())for(var child:node)collectText(child,text);
 }
 public static void main(String[] args)throws Exception{
  Path root=Path.of(args.length>0?args[0]:"scenarios");Path output=Path.of(args.length>1?args[1]:"build/scenario-results");
  ScenarioRepository repository=new ScenarioRepository(root);ScenarioPipeline pipeline=new ScenarioPipeline();Files.createDirectories(output);
  var report=Json.M.createArrayNode();int failures=0;
  for(String name:repository.names()){
   var result=Json.object();result.put("scenario",name);Path dest=output.resolve(name);Files.createDirectories(dest);
   try{
    var scenario=repository.load(name);
    var resolved=pipeline.resolve(scenario,null);Files.writeString(dest.resolve("resolved-layout.json"),Json.M.writerWithDefaultPrettyPrinter().writeValueAsString(resolved));
    // Check semantics in resolved layout before either renderer is invoked.
    Path expectedPath=root.resolve(name).resolve("expect.json");
    if(Files.isRegularFile(expectedPath)){
     var expected=Json.M.readTree(Files.readString(expectedPath));
     StringBuilder text=new StringBuilder();collectText(resolved,text);
     for(var value:expected.path("contains"))if(text.indexOf(value.asText())<0)throw new IllegalStateException("EXPECT_CONTAINS_MISSING: "+value.asText());
     for(var value:expected.path("excludes"))if(text.indexOf(value.asText())>=0)throw new IllegalStateException("EXPECT_EXCLUDES_FOUND: "+value.asText());
     if(expected.has("paragraphs")){int count=countType(resolved,"paragraph");if(count!=expected.path("paragraphs").asInt())throw new IllegalStateException("EXPECT_PARAGRAPHS: "+count);}
    }
    var dm=pipeline.compose(scenario,resolved);Files.writeString(dest.resolve("document-model.json"),Json.M.writerWithDefaultPrettyPrinter().writeValueAsString(dm));
    // Round-trip: render the same DM after JSON serialization and deserialization.
    var restored=Json.M.readValue(Files.readString(dest.resolve("document-model.json")),io.mioasis.document.model.DocumentModel.class);
    byte[] pdf=pipeline.pdf(restored),docx=pipeline.docx(restored);
    Files.write(dest.resolve("result.pdf"),pdf);Files.write(dest.resolve("result.docx"),docx);
    var expectedForDiagnostics=Files.isRegularFile(expectedPath)?Json.M.readTree(Files.readString(expectedPath)):Json.object();
    var diagnostics=ScenarioDiagnostics.inspect(Json.M.valueToTree(restored.root()),pdf,docx,expectedForDiagnostics);
    Files.writeString(dest.resolve("diagnostics.json"),Json.M.writerWithDefaultPrettyPrinter().writeValueAsString(diagnostics));
    result.set("diagnostics",diagnostics);
    if("GAP".equals(diagnostics.path("status").asText()))result.put("diagnosticStatus","GAP");
    result.put("status","PASS");System.out.println("PASS "+name);
   }catch(Exception ex){failures++;result.put("status","FAIL");result.put("error",ex.toString());Files.writeString(dest.resolve("error.txt"),ex.toString());System.err.println("FAIL "+name+" "+ex);}
   report.add(result);
  }
  Files.writeString(output.resolve("summary.json"),Json.M.writerWithDefaultPrettyPrinter().writeValueAsString(report));
  if(failures>0)throw new IllegalStateException("SCENARIO_FAILURES: "+failures);
 }
}
