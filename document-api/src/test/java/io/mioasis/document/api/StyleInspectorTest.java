package io.mioasis.document.api;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;
public class StyleInspectorTest {
 @Test void auditNewStyles(){
  var repo=new ScenarioRepository(Path.of("../scenarios"));
  var uses=new StyleInspector().inspect(repo.load("49-expanded-typography").template().path("source"));
  assertTrue(uses.stream().anyMatch(u->u.property().equals("underline")&&u.pdf().equals("implemented")));
  assertTrue(uses.stream().anyMatch(u->u.property().equals("strikeThrough")&&u.docx().equals("implemented")));
 }
 @Test void detectsInvalidStyle(){
  var repo=new ScenarioRepository(Path.of("../scenarios"));
  var uses=new StyleInspector().inspect(repo.load("43-invalid-style").template().path("source"));
  assertTrue(uses.stream().anyMatch(u->u.property().equals("unknownStyle")&&u.pdf().equals("unsupported")));
 }
}
