package io.mioasis.document.api;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class ScenarioRepositoryTest {
 @Test void missingFixturesDoNotPreventControllerConstruction() throws Exception {
  var root=Files.createTempDirectory("scenario-startup-");
  try {
   var missing=root.resolve("missing");
   var controller=new ScenarioController(missing.toString());
   assertEquals(List.of(),controller.list());
   assertFalse(Files.exists(missing));
   assertThrows(IllegalArgumentException.class,()->new ScenarioRepository(missing).load("invoice"));
  } finally {Files.delete(root);}
 }
 @Test void discoversFixturesAddedAfterStartup() throws Exception {
  var root=Files.createTempDirectory("scenario-discovery-");
  var fixture=root.resolve("invoice");
  try {
   var repo=new ScenarioRepository(root);
   assertEquals(List.of(),repo.names());
   Files.createDirectory(fixture);
   Files.writeString(fixture.resolve("layout.json"),"{\"type\":\"section\",\"children\":[]}");
   assertEquals(List.of("invoice"),repo.names());
   assertEquals("json-ast",repo.load("invoice").template().path("engine").asText());
  } finally {Files.deleteIfExists(fixture.resolve("layout.json"));Files.deleteIfExists(fixture);Files.delete(root);}
 }
 @Test void existingFileIsNotSilentlyTreatedAsEmptyDirectory() throws Exception {
  var file=Files.createTempFile("scenario-file-", ".txt");
  try {assertThrows(IllegalStateException.class,()->new ScenarioRepository(file).names());}
  finally {Files.delete(file);}
 }
}
