package io.mioasis.document.api.templates;

import io.mioasis.document.model.Json;
import org.junit.jupiter.api.Test;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

/** Contract tests for the DB-backed API without a PostgreSQL instance. */
class TemplateRenderingApiTest {
 private static final UUID TEMPLATE_ID=UUID.randomUUID();
 private static final TemplateStore.Version VERSION_1=version(1,"Alice");
 private static final TemplateStore.Version VERSION_2=version(2,"Bob");

 private static TemplateStore.Version version(long number,String name){
  var payload=Json.object();
  var layout=Json.object();layout.put("type","section");
  var children=layout.putArray("children");
  var paragraph=Json.object();paragraph.put("type","paragraph");
  var run=Json.object();run.put("value","Hello {{ data.name }}");
  paragraph.putArray("content").add(run);children.add(paragraph);
  payload.set("layout",layout);
  var canvas=Json.object();canvas.put("size","A4");canvas.put("orientation",number==1?"portrait":"landscape");
  payload.set("canvas",canvas);
  var defaults=Json.object();defaults.put("name",name);payload.set("data",defaults);
  return new TemplateStore.Version(UUID.randomUUID(),number,payload,"hash",null,"test");
 }
 private static TemplateController controller(){
  var service=new TemplateService(null){
   @Override public TemplateStore.Version active(UUID id){assertEquals(TEMPLATE_ID,id);return VERSION_2;}
   @Override public TemplateStore.Version version(UUID id,long number){assertEquals(TEMPLATE_ID,id);return number==1?VERSION_1:VERSION_2;}
  };
  return new TemplateController(service,null);
 }
 @Test void usesActiveSnapshotByDefaultAndExplicitVersionWhenRequested(){
  var api=controller();
  assertTrue(api.resolve(TEMPLATE_ID,null,Json.object()).toString().contains("Bob"));
  assertTrue(api.resolve(TEMPLATE_ID,1L,Json.object()).toString().contains("Alice"));
  assertFalse(api.resolve(TEMPLATE_ID,1L,Json.object()).toString().contains("Bob"));
 }
 @Test void requestDataOverridesSnapshotDefaultWithoutChangingVersion(){
  var override=Json.object();override.put("name","Charlie");
  var result=controller().resolve(TEMPLATE_ID,1L,override).toString();
  assertTrue(result.contains("Charlie"),result);
 }
 @Test void validationIncludesSnapshotMetadataAndSourceStage(){
  var result=(java.util.Map<?,?>)controller().validate(TEMPLATE_ID,1L,Json.object());
  assertEquals(TEMPLATE_ID,result.get("templateId"));
  assertEquals(1L,result.get("version"));
  assertEquals(VERSION_1.id(),result.get("versionId"));
  assertEquals(true,result.get("valid"));
  assertEquals("source+resolved-layout",result.get("checkedStage"));
 }
 @Test void rejectsUnknownFormatBeforeReadingDatabase(){
  var error=assertThrows(IllegalArgumentException.class,()->controller().render(UUID.randomUUID(),"odt",null,Json.object()));
  assertTrue(error.getMessage().contains("RENDER_FORMAT_UNSUPPORTED"));
 }
 @Test void stillRendersPdfFromAJsonVersion(){
  byte[] pdf=controller().render(TEMPLATE_ID,"pdf",1L,Json.object()).getBody();
  assertNotNull(pdf);
  assertEquals("%PDF-",new String(pdf,0,5,java.nio.charset.StandardCharsets.US_ASCII));
 }
 @Test void exposesStyleInspectionWithSelectedVersion(){
  var result=(java.util.Map<?,?>)controller().inspectStyles(TEMPLATE_ID,1L);
  assertEquals(1L,result.get("version"));
  assertEquals("source-layout",result.get("sourceStage"));
 }
}
