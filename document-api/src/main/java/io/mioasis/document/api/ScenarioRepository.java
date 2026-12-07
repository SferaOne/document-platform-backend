package io.mioasis.document.api;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.stream.Stream;

/** Local fixture adapter. No arbitrary client-supplied filesystem paths. */
public final class ScenarioRepository {
 private final Path root;
 public ScenarioRepository(Path root) { this.root=root.toAbsolutePath().normalize(); }
 public List<String> names() {
  // Fixtures are optional for editor/template API deployments. Do not create
  // directories or hide an unreadable/misconfigured existing path.
  if(Files.notExists(root)) return List.of();
  if(!Files.isDirectory(root)) throw new IllegalStateException("SCENARIOS_NOT_FOUND: "+root);
  try(Stream<Path> dirs=Files.list(root)) {
   return dirs.filter(Files::isDirectory).filter(p->(Files.isRegularFile(p.resolve("layout.json")) || Files.isRegularFile(p.resolve("layout.yaml"))))
    .map(p->p.getFileName().toString()).sorted().toList();
  }catch(IOException e){throw new IllegalStateException("SCENARIOS_READ_ERROR",e);}
 }
 public Scenario load(String name) {
  if(name==null||!name.matches("[a-zA-Z0-9][a-zA-Z0-9_-]{0,79}"))throw new IllegalArgumentException("INVALID_SCENARIO_NAME");
  Path dir=root.resolve(name).normalize();
  if(!dir.getParent().equals(root)||!Files.isDirectory(dir)||!(Files.isRegularFile(dir.resolve("layout.json")) || Files.isRegularFile(dir.resolve("layout.yaml"))))throw new IllegalArgumentException("SCENARIO_NOT_FOUND: "+name);
  try {
   boolean jsonLayout=Files.isRegularFile(dir.resolve("layout.json"));
   String source=jsonLayout?null:Files.readString(dir.resolve("layout.yaml"));
   var resources=Json.object();
   try(Stream<Path> files=Files.walk(dir)){
    for(Path file:files.filter(Files::isRegularFile).toList()){
     if(Files.isSymbolicLink(file))throw new IllegalArgumentException("SCENARIO_SYMLINK_FORBIDDEN");
     String relative=dir.relativize(file).toString().replace('\\','/');
     if(relative.endsWith(".yaml")&&!relative.equals("layout.yaml"))resources.put(relative,Files.readString(file));
    }
   }
   var template=Json.object();
   if(jsonLayout){
    template.put("engine","json-ast");
    template.set("source",Json.M.readTree(Files.readString(dir.resolve("layout.json"))));
    var jsonResources=Json.object();
    try(Stream<Path> files=Files.walk(dir)){
     for(Path file:files.filter(Files::isRegularFile).toList()){
      String relative=dir.relativize(file).toString().replace('\\','/');
      if(relative.endsWith(".json") && relative.startsWith("templates/") && !relative.equals("layout.json"))
       jsonResources.set(relative,Json.M.readTree(Files.readString(file)));
     }
    }
    template.set("resources",jsonResources);
   } else {template.put("engine","jinja");template.put("source",source);template.set("resources",resources);}
   var assets=(com.fasterxml.jackson.databind.node.ObjectNode)readJson(dir,"assets.json").deepCopy();
   // Fixture-only image files. Renderers receive deterministic data URIs, never filesystem paths.
   try(Stream<Path> files=Files.walk(dir.resolve("templates/pictures"), 4)) {
    for(Path file:files.filter(Files::isRegularFile).toList()) {
     if(Files.isSymbolicLink(file)) throw new IllegalArgumentException("SCENARIO_SYMLINK_FORBIDDEN");
     String relative=dir.relativize(file).toString().replace('\\','/');
     String mime=relative.toLowerCase().endsWith(".png")?"image/png":relative.toLowerCase().endsWith(".jpg")||relative.toLowerCase().endsWith(".jpeg")?"image/jpeg":null;
     if(mime==null) continue;
     byte[] bytes=Files.readAllBytes(file);
     if(bytes.length==0||bytes.length>10_000_000) throw new IllegalArgumentException("IMAGE_SIZE_INVALID: "+relative);
     assets.put(relative,"data:"+mime+";base64,"+Base64.getEncoder().encodeToString(bytes));
    }
   } catch(NoSuchFileException ignored) { /* scenarios without local pictures */ }
   return new Scenario(name,template,readJson(dir,"data.json"),readJson(dir,"meta.json"),readJson(dir,"style.json"),readJson(dir,"canvas.json"),assets);
  }catch(IOException e){throw new IllegalStateException("SCENARIO_READ_ERROR: "+name,e);}
 }
 private JsonNode readJson(Path dir,String filename)throws IOException {
  Path path=dir.resolve(filename);return Files.isRegularFile(path)?Json.M.readTree(Files.readString(path)):Json.object();
 }
 public record Scenario(String name,JsonNode template,JsonNode data,JsonNode meta,JsonNode style,JsonNode canvas,JsonNode assets) {}
}
