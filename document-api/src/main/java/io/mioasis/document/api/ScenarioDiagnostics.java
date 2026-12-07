package io.mioasis.document.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import io.mioasis.document.model.Json;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import org.apache.poi.xwpf.usermodel.*;

/** Read-only scenario diagnostics. Never mutates Layout, Data, DM or rendered bytes. */
public final class ScenarioDiagnostics {
 private ScenarioDiagnostics() {}
 public static ObjectNode inspect(JsonNode dm,byte[] pdf,byte[] docx,JsonNode expected){
  ObjectNode report=Json.object();ObjectNode counts=Json.object();
  for(String type:List.of("section","container","paragraph","table","list","image"))counts.put(type,count(dm,type));
  counts.put("tableRows",countRows(dm));counts.put("tableCells",countCells(dm));
  counts.put("mergedCells",countMerged(dm));report.set("documentModel",counts);
  ObjectNode outputs=Json.object();outputs.put("pdfBytes",pdf.length);outputs.put("docxBytes",docx.length);
  ArrayNode warnings=Json.M.createArrayNode(),checks=Json.M.createArrayNode();
  try(XWPFDocument word=new XWPFDocument(new ByteArrayInputStream(docx))){
   outputs.put("docxTables",word.getTables().size());outputs.put("docxParagraphs",word.getParagraphs().size());
   outputs.put("docxPictures",word.getAllPictures().size());
   if(count(dm,"image")>0&&word.getAllPictures().isEmpty())warnings.add("DM_HAS_IMAGES_BUT_DOCX_HAS_NONE");
  }catch(Exception ex){warnings.add("DOCX_INSPECTION_ERROR: "+ex.getMessage());}
  if(pdf.length==0)warnings.add("EMPTY_PDF");
  if(expected!=null&&expected.isObject()){
   JsonNode structural=expected.path("structure");
   if(structural.isObject())for(var field:structural.properties()){
    String key=field.getKey();if(!counts.has(key))continue;
    int actual=counts.path(key).asInt(),wanted=field.getValue().asInt();
    ObjectNode check=Json.object();check.put("key",key);check.put("expected",wanted);check.put("actual",actual);check.put("pass",actual==wanted);checks.add(check);
   }
  }
  report.set("renderers",outputs);report.set("checks",checks);report.set("warnings",warnings);
  boolean pass=true;for(JsonNode check:checks)if(!check.path("pass").asBoolean())pass=false;
  report.put("status",pass?"PASS":"GAP");return report;
 }
 private static int count(JsonNode n,String type){int result=type.equals(n.path("type").asText())?1:0;
  if(n.isContainerNode())for(JsonNode child:n)result+=count(child,type);return result;}
 private static int countRows(JsonNode n){int total="table".equals(n.path("type").asText())?n.path("rows").size():0;
  if(n.isContainerNode())for(JsonNode child:n)total+=countRows(child);return total;}
 private static int countCells(JsonNode n){int total=0;if("table".equals(n.path("type").asText()))for(JsonNode row:n.path("rows"))total+=row.path("cells").size();
  if(n.isContainerNode())for(JsonNode child:n)total+=countCells(child);return total;}
 private static int countMerged(JsonNode n){int total=n.isObject()&&(n.path("colSpan").asInt(1)>1||n.path("rowSpan").asInt(1)>1)?1:0;
  if(n.isContainerNode())for(JsonNode child:n)total+=countMerged(child);return total;}
}
