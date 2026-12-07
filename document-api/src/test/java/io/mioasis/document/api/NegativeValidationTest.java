package io.mioasis.document.api;
import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
public class NegativeValidationTest {
 @Test void negativeFixturesHaveSpecificCodes() {
  var repo=new ScenarioRepository(Path.of("../scenarios"));
  Map<String,String> expected=Map.of(
   "43-invalid-style","STYLE_UNSUPPORTED",
   "44-invalid-column","COLUMN_WIDTH_INVALID",
   "45-invalid-colspan","TABLE_SPAN_OUT_OF_BOUNDS",
   "46-invalid-component","UNKNOWN_COMPONENT_TYPE",
   "47-invalid-overflow","TABLE_OVERFLOW",
   "48-invalid-branch","UNKNOWN_COMPONENT_TYPE");
  for(var entry:expected.entrySet()){
   var s=repo.load(entry.getKey());
   var source=new SourceLayoutValidator().inspect(s.template().path("source"));
   var issues=new ArrayList<LayoutValidator.Issue>(source);
   if(source.isEmpty())issues.addAll(new LayoutValidator().inspect(new ScenarioPipeline().resolve(s,Json.object()),s.canvas()));
   assertTrue(issues.stream().anyMatch(i->i.code().equals(entry.getValue())),entry.getKey()+": "+issues);
  }
 }
 @Test void sourceChecksInactiveBranch(){
  var repo=new ScenarioRepository(Path.of("../scenarios"));
  var source=new SourceLayoutValidator().inspect(repo.load("48-invalid-branch").template().path("source"));
  assertTrue(source.stream().anyMatch(i->i.path().contains("/branches/0/children/0/type") && i.code().equals("UNKNOWN_COMPONENT_TYPE")),source.toString());
 }
}
