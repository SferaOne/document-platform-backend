package io.mioasis.document.api;

import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

public class ExtendedStyleValidationTest {
 @Test void newStylesPassBothValidationStages() {
  var s = new ScenarioRepository(Path.of("../scenarios")).load("49-expanded-typography");
  assertTrue(new SourceLayoutValidator().inspect(s.template().path("source")).isEmpty());
  var resolved = new ScenarioPipeline().resolve(s,Json.object());
  assertTrue(new LayoutValidator().inspect(resolved,s.canvas()).isEmpty());
 }
 @Test void unsupportedStyleStillRejected() {
  var s = new ScenarioRepository(Path.of("../scenarios")).load("43-invalid-style");
  assertTrue(new SourceLayoutValidator().inspect(s.template().path("source")).stream()
      .anyMatch(issue -> issue.code().equals("STYLE_UNSUPPORTED")));
 }
 @Test void bothRenderersProduceNonemptyDocuments() {
  var s = new ScenarioRepository(Path.of("../scenarios")).load("49-expanded-typography");
  var pipeline = new ScenarioPipeline();
  var dm = pipeline.compose(s,pipeline.resolve(s,Json.object()));
  assertTrue(pipeline.pdf(dm).length > 100);
  assertTrue(pipeline.docx(dm).length > 100);
 }
}
