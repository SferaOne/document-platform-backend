package io.mioasis.document.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

/** Static audit of explicit style usage; visits inactive branches without executing expressions. */
public final class StyleInspector {
 public record Usage(String path, String component, String property, String pdf, String docx) {}
 private static final Map<String,Set<String>> SUPPORT=Map.of(
  "paragraph",Set.of("align","spaceAfterMm","spaceBeforeMm","firstLineIndentMm","pageBreakBefore","keepWithNext"),
  "run",Set.of("bold","italic","underline","strikeThrough","fontFamily","fontSizePt","color"),
  "table",Set.of("align","widthMode","fillStrategy","paddingMm","borderWidthPt","borderColor","backgroundColor"),
  "cell",Set.of("paddingMm","borderWidthPt","borderColor","backgroundColor","verticalAlign"),
  "container",Set.of("direction","gapMm","widthMm","heightMm"),
  "section",Set.of(),"image",Set.of("rotationDeg","heightMm","widthMm"),"list",Set.of());
 public List<Usage> inspect(JsonNode ast){var usage=new ArrayList<Usage>();walk(ast,"/layout",usage,0);return List.copyOf(usage);}
 private void props(JsonNode format,String path,String type,List<Usage> out){
  if(!format.isObject())return;
  format.properties().forEach(e->{
   var supported=SUPPORT.getOrDefault(type,Set.of()).contains(e.getKey());
   // Code-path support is not a visual fidelity guarantee.
   String status = type.equals("container")&&e.getKey().equals("heightMm") ? "partial" : supported?"implemented":"unsupported";
   out.add(new Usage(path+"/"+e.getKey(),type,e.getKey(),status,status));
  });
 }
 private void walkArray(JsonNode node,String path,List<Usage> out,int depth){if(node.isArray())for(int i=0;i<node.size();i++)walk(node.get(i),path+"/"+i,out,depth+1);}
 private void walk(JsonNode node,String path,List<Usage> out,int depth){
  if(depth>64||!node.isObject())return;
  String type=node.path("type").asText("");
  if(type.equals("paragraph")){
   props(node.path("format"),path+"/format",type,out);
   JsonNode runs=node.has("content")?node.path("content"):node.path("runs");
   if(runs.isArray())for(int i=0;i<runs.size();i++)props(runs.get(i).path("style"),path+"/content/"+i+"/style","run",out);
  }else props(node.path("format"),path+"/format",type,out);
  walkArray(node.path("children"),path+"/children",out,depth);
  if(type.equals("if")){
   JsonNode branches=node.path("branches");
   if(branches.isArray())for(int i=0;i<branches.size();i++)walkArray(branches.get(i).path("children"),path+"/branches/"+i+"/children",out,depth);
   walkArray(node.path("then"),path+"/then",out,depth);
   walkArray(node.path("else"),path+"/else",out,depth);
  }
  if(type.equals("for"))walkArray(node.path("body"),path+"/body",out,depth);
  if(type.equals("table")){
   JsonNode rows=node.path("rows");
   if(rows.isArray())for(int i=0;i<rows.size();i++){
    JsonNode row=rows.get(i);
    if(row.path("type").isTextual()){walk(row,path+"/rows/"+i,out,depth+1);continue;}
    JsonNode cells=row.path("cells");
    if(cells.isArray())for(int j=0;j<cells.size();j++){
     JsonNode cell=cells.get(j);String cp=path+"/rows/"+i+"/cells/"+j;
     props(cell.path("format"),cp+"/format","cell",out);
     walkArray(cell.path("children"),cp+"/children",out,depth);
    }
   }
  }
  if(type.equals("list")&&node.path("items").isArray())for(int i=0;i<node.path("items").size();i++)
   walkArray(node.path("items").get(i).path("children"),path+"/items/"+i+"/children",out,depth);
 }
}
