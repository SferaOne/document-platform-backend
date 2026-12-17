package io.mioasis.document.api;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.mioasis.document.layout.LayoutProcessor;
import io.mioasis.document.composition.Composer;
import io.mioasis.document.model.DocumentModel;
import io.mioasis.document.model.Json;
import io.mioasis.document.docx.DocxRenderer;
import io.mioasis.document.pdf.PdfRenderer;
public final class ScenarioPipeline {
 private final LayoutProcessor layout=new LayoutProcessor();
 private final Composer composer=new Composer();
 private final PdfRenderer pdf=new PdfRenderer();
 private final DocxRenderer docx=new DocxRenderer();
 public JsonNode resolve(ScenarioRepository.Scenario scenario,JsonNode payload){return layout.resolve(scenario.template(),merge(scenario.data(),payload),scenario.meta());}
 public DocumentModel compose(ScenarioRepository.Scenario scenario,JsonNode resolved){return composer.compose(images.resolveTree(resolved,scenario.assets()),scenario.style(),scenario.canvas(),scenario.assets());}
 /** External resources are resolved before Composition; renderers never make network calls. */
 private final ImageSourceResolver images;
 public ScenarioPipeline(){this(new ImageSourceResolver());}
 public ScenarioPipeline(ImageSourceResolver images){this.images=images;}
 public byte[] pdf(DocumentModel dm){return pdf.render(dm);}
 public byte[] docx(DocumentModel dm){return docx.render(dm);}
  /**
   * Request body extends the fixture data instead of replacing it: an absent body, null or {}
   * keeps data.json, nested objects are merged key by key. A single {"data": {...}} envelope
   * (as in examples/) is unwrapped, so Swagger UI's default body cannot blank the document.
   */
  static JsonNode merge(JsonNode fixture,JsonNode payload){
   JsonNode override=unwrapBody(payload);
   if(override!=null&&override.isObject()&&override.size()==1&&override.path("data").isObject())override=override.get("data");
   return mergeObjects(fixture,override);
  }
  /**
   * Accepts the body as a JSON object and tolerates double encoding: a JSON string that itself
   * contains the data object (a common client mistake, e.g. sending a pre-serialized payload)
   * is parsed, so the request works instead of failing deep inside the template engine.
   */
  private static JsonNode unwrapBody(JsonNode payload){
   if(payload==null||payload.isNull()||payload.isObject())return payload;
   if(payload.isTextual()){
    String text=payload.asText().trim();
    if(text.isEmpty())return null;
    try{
     JsonNode parsed=Json.M.readTree(text);
     if(parsed!=null&&parsed.isObject())return parsed;
    }catch(Exception ignored){/* not JSON — reported below */}
   }
   throw new IllegalArgumentException("INVALID_DATA: request body must be a JSON object, got "
     +payload.getNodeType().name().toLowerCase()+preview(payload)
     +"; send the data itself, e.g. {\"customer\":{\"name\":\"Иван Иванов\"}}, or {} to use data.json");
  }
  /** Short readable echo of the rejected body, so the client sees what actually arrived. */
  private static String preview(JsonNode payload){
   String text=payload.isTextual()?payload.asText():payload.toString();
   if(text.length()>120)text=text.substring(0,120)+"…";
   return " \""+text.replace('\n',' ').replace('\r',' ')+"\"";
  }
 private static JsonNode mergeObjects(JsonNode base,JsonNode override){
  if(override==null||override.isNull()||(override.isObject()&&override.isEmpty()))return base==null||base.isNull()||base.isMissingNode()?Json.object():base;
  if(base==null||!base.isObject()||!override.isObject())return override;
  ObjectNode result=base.deepCopy();
  for(var entry:override.properties()){
   JsonNode current=result.get(entry.getKey());
   result.set(entry.getKey(),current!=null&&current.isObject()&&entry.getValue().isObject()?mergeObjects(current,entry.getValue()):entry.getValue());
  }
  return result;
 }
}
