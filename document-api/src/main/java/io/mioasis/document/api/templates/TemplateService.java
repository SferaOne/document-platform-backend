package io.mioasis.document.api.templates;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.mioasis.document.api.SourceLayoutValidator;
import io.mioasis.document.api.ScenarioRepository;
import io.mioasis.document.model.Json;
import io.mioasis.document.layout.TextTemplateProcessor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Service
public class TemplateService {
 private final TemplateStore store;
 public TemplateService(TemplateStore store){this.store=store;}
 public TemplateStore.Template get(UUID id){return store.get(id);}
 public List<TemplateStore.Template> list(){return store.list();}
 @Transactional
 public TemplateStore.Template create(String code,String name,String description,JsonNode payload){
  if(code==null||!code.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,119}"))throw new IllegalArgumentException("TEMPLATE_CODE_INVALID");
  if(name==null||name.isBlank()||name.length()>255)throw new IllegalArgumentException("TEMPLATE_NAME_INVALID");
  validatePayload(payload);
  UUID id=UUID.randomUUID();store.create(id,code,name,description,payload);return store.get(id);
 }
 public TemplateStore.Draft draft(UUID id){return store.draft(id);}
 @Transactional
 public TemplateStore.Draft saveDraft(UUID id,long expectedRevision,JsonNode payload){
  store.get(id);validatePayload(payload);
  if(!store.updateDraft(id,expectedRevision,payload))throw new IllegalStateException("DRAFT_REVISION_CONFLICT");
  return store.draft(id);
 }
 @Transactional
 public TemplateStore.Template updateMeta(UUID id,long revision,String name,String description){
  if(name==null||name.isBlank()||name.length()>255)throw new IllegalArgumentException("TEMPLATE_NAME_INVALID");
  if(!store.updateMeta(id,revision,name,description))throw new IllegalStateException("TEMPLATE_REVISION_CONFLICT");
  return store.get(id);
 }
 @Transactional
 public TemplateStore.Version publish(UUID id,String comment,String actor,long expectedDraftRevision){
  store.lock(id);var draft=store.draft(id);
  if(draft.revision()!=expectedDraftRevision)throw new IllegalStateException("DRAFT_REVISION_CONFLICT");
  validatePayload(draft.payload());
  long number=store.nextNumber(id);UUID versionId=UUID.randomUUID();String sha=digest(draft.payload());
  store.insertVersion(id,versionId,number,draft.payload(),sha,comment,actor);
  store.activate(id,versionId);
  return store.version(id,number);
 }
 @Transactional
 public TemplateStore.Template activate(UUID id,long version){
  store.lock(id);TemplateStore.Version snapshot=store.version(id,version);
  store.activate(id,snapshot.id());return store.get(id);
 }
 public TemplateStore.Version version(UUID id,long number){return store.version(id,number);}
 public Optional<JsonNode> canonicalReference(UUID id) {
  JsonNode draft = store.draft(id).payload();
  if (TemplateFormat.from(draft) == TemplateFormat.JSON || draft.has(TemplateJsonOrigin.FIELD)) {
   return Optional.of(draft);
  }
  return store.latestCanonicalVersion(id);
 }
 public List<Map<String,Object>> versions(UUID id){return store.versions(id);}
 public TemplateStore.Version active(UUID id){var template=store.get(id);if(template.activeVersionId()==null)throw new IllegalArgumentException("TEMPLATE_NOT_PUBLISHED");
  return store.versions(id).stream().filter(m->template.activeVersionId().equals(m.get("id"))).findFirst().map(m->store.version(id,((Number)m.get("number")).longValue())).orElseThrow(()->new IllegalStateException("ACTIVE_VERSION_MISSING"));}
 @Transactional public void delete(UUID id,long revision){if(!store.delete(id,revision))throw new IllegalStateException("TEMPLATE_REVISION_CONFLICT");}
 public ScenarioRepository.Scenario asScenario(UUID id,TemplateStore.Version snapshot){
  JsonNode p=snapshot.payload();
  if(TemplateFormat.from(p)!=TemplateFormat.JSON)throw new IllegalArgumentException("OPERATION_REQUIRES_JSON_LAYOUT");
  ObjectNode template=Json.object();template.put("engine","json-ast");template.set("source",p.get("layout"));template.set("resources",p.path("resources"));
  return new ScenarioRepository.Scenario(id.toString()+"-v"+snapshot.number(),template,p.path("data"),p.path("meta"),p.path("style"),p.path("canvas"),p.path("assets"));
 }
 public static void validatePayload(JsonNode p){
  if(p==null||!p.isObject())throw new IllegalArgumentException("TEMPLATE_PAYLOAD_INVALID: object required");
  for(String key:List.of("resources","style","canvas","meta","assets","data"))if(p.has(key)&&!p.get(key).isObject())throw new IllegalArgumentException("TEMPLATE_PAYLOAD_INVALID: "+key+" must be object");
  var format=TemplateFormat.from(p);
  if(format!=TemplateFormat.JSON){
   if(p.has("layout")||!p.path("source").isTextual()||p.path("source").asText().isBlank())
    throw new IllegalArgumentException("TEMPLATE_PAYLOAD_INVALID: text source required for "+format.id());
   if(p.path("source").asText().indexOf(0)>=0)
    throw new IllegalArgumentException("TEMPLATE_PAYLOAD_INVALID: text source contains NUL");
   TextTemplateProcessor.validateResources(p.path("resources"));
   TemplateJsonOrigin.validate(p);
   return;
  }
  if(p.has(TemplateJsonOrigin.FIELD))throw new IllegalArgumentException("TEMPLATE_JSON_ORIGIN_INVALID: expected a text template");
  if(p.has("source")||!p.path("layout").isObject())throw new IllegalArgumentException("TEMPLATE_PAYLOAD_INVALID: layout object required");
  var issues=new SourceLayoutValidator().inspect(p.path("layout"));
  if(!issues.isEmpty())throw new IllegalArgumentException("TEMPLATE_SOURCE_INVALID: "+issues.get(0).code()+" at "+issues.get(0).path());
  // Ensure includes refer to resources in this immutable publication snapshot.
  inspectIncludes(p.path("layout"),p.path("resources"),new HashSet<>(),0);
 }
 private static void inspectIncludes(JsonNode node,JsonNode resources,Set<String> parents,int depth){
  if(depth>64)throw new IllegalArgumentException("TEMPLATE_INCLUDE_DEPTH_EXCEEDED");
  if(node.isArray()){for(JsonNode c:node)inspectIncludes(c,resources,parents,depth+1);return;}
  if(!node.isObject())return;
  if("include".equals(node.path("type").asText())){
   String ref=node.path("ref").asText();if(!ref.matches("[a-zA-Z0-9_./-]+\\.json")||ref.contains(".."))throw new IllegalArgumentException("INVALID_INCLUDE: "+ref);
   JsonNode fragment=resources.path(ref);if(fragment.isMissingNode())throw new IllegalArgumentException("INCLUDE_NOT_FOUND: "+ref);
   if(!parents.add(ref))throw new IllegalArgumentException("INCLUDE_CYCLE: "+ref);
   inspectIncludes(fragment,resources,parents,depth+1);parents.remove(ref);
  }
  for(var field:node.properties())inspectIncludes(field.getValue(),resources,parents,depth+1);
 }
 private static String canonical(JsonNode n){
  if(n.isObject()){
   List<String> names=new ArrayList<>();n.fieldNames().forEachRemaining(names::add);Collections.sort(names);
   List<String> entries=new ArrayList<>();for(String name:names){
    try{entries.add(Json.M.writeValueAsString(name)+":"+canonical(n.get(name)));}catch(Exception e){throw new IllegalStateException(e);}
   }
   return "{"+String.join(",",entries)+"}";
  }
  if(n.isArray()){List<String> items=new ArrayList<>();n.forEach(x->items.add(canonical(x)));return "["+String.join(",",items)+"]";}
  return n.toString();
 }
 private static String digest(JsonNode p){try{byte[] bytes=MessageDigest.getInstance("SHA-256").digest(canonical(p).getBytes(StandardCharsets.UTF_8));return HexFormat.of().formatHex(bytes);}catch(Exception e){throw new IllegalStateException(e);}}
}
