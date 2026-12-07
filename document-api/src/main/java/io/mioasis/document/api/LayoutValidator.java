package io.mioasis.document.api;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.CanvasGeometry;
import io.mioasis.document.model.TableColumnSizing;
import io.mioasis.document.composition.TableGrid;
import java.util.*;

/** Non-mutating resolved-layout validation. Does not perform pagination or rendering. */
public final class LayoutValidator {
 public record Issue(String code,String path,String message,String severity) {}
 private static final Set<String> TYPES=Set.of("section","container","paragraph","table","list","image");
 private static final Map<String,Set<String>> FORMATS=Map.of(
  "paragraph",Set.of("align","spaceAfterMm","spaceBeforeMm","firstLineIndentMm","pageBreakBefore","keepWithNext"),
  "table",Set.of("align","widthMode","fillStrategy","paddingMm","borderWidthPt","borderColor","backgroundColor"),
  "cell",Set.of("paddingMm","borderWidthPt","borderColor","backgroundColor","verticalAlign"),
  "container",Set.of("direction","gapMm","widthMm","heightMm"),
  "section",Set.of(),"list",Set.of(),"image",Set.of("rotationDeg","heightMm","widthMm","placement"));
 private static final Set<String> RUN_STYLE=Set.of("bold","italic","underline","strikeThrough","fontFamily","fontSizePt","color");
 private final List<Issue> issues=new ArrayList<>();
 public List<Issue> validate(JsonNode layout,JsonNode canvas){
  issues.clear();currentCanvas=canvas;
  try {CanvasGeometry.from(canvas);} catch(RuntimeException ex){issue("CANVAS_INVALID","/canvas",ex.getMessage());}
  walk(layout,"/layout",0);
  return List.copyOf(issues);
 }
 private void issue(String code,String path,String message){issues.add(new Issue(code,path,message,"error"));}
 private void walk(JsonNode n,String path,int depth){
  if(depth>64){issue("DEPTH_LIMIT",path,"Maximum layout depth exceeded");return;}
  if(!n.isObject()){issue("NODE_NOT_OBJECT",path,"Layout component must be an object");return;}
  String type=n.path("type").asText("");
  if(!TYPES.contains(type)){issue("UNKNOWN_COMPONENT_TYPE",path+"/type",type);return;}
  checkFormat(n.path("format"),type,path+"/format");
  if(type.equals("image"))checkImagePlacement(n,path);
  if(type.equals("paragraph")){
   JsonNode content=n.has("content")?n.get("content"):n.path("runs");
   if(!content.isArray())issue("CONTENT_NOT_ARRAY",path+"/content","Paragraph requires content array");
   else for(int i=0;i<content.size();i++){
    JsonNode run=content.get(i);String p=path+"/content/"+i;
    if(!run.isObject()||(!run.has("value")&&!run.has("field")))issue("RUN_INVALID",p,"Run requires value or field");
    if(run.isObject())checkKeys(run.path("style"),RUN_STYLE,p+"/style","run");
   }
  }
  if(type.equals("table")){
   JsonNode cols=n.path("columnWidthsMm"),rows=n.path("rows");
   if(n.has("columnWidthsMm")&&(!cols.isArray()||cols.isEmpty()))issue("TABLE_COLUMNS_INVALID",path+"/columns","If provided, column widths must be a nonempty array");
   if(!rows.isArray())issue("TABLE_ROWS_INVALID",path+"/rows","Rows array required");
   double width=0;
   if(cols.isArray())for(int i=0;i<cols.size();i++){
    JsonNode col=cols.get(i);double w=col.isNumber()?col.asDouble():col.path("widthMm").asDouble(0);
    if(w<=0)issue("COLUMN_WIDTH_INVALID",path+"/columns/"+i,"Column width must be positive");
    width+=w;
   }
   if(rows.isArray()){
    // Composition owns the definitive occupancy algorithm (rowSpan, colSpan,
    // overlap, header crossing and gaps). Reuse it to avoid divergent rules.
    if(rows.size()>0){
     try { TableGrid.validate(n); }
     catch(IllegalArgumentException ex){
      String msg=ex.getMessage()==null?"TABLE_INVALID":ex.getMessage();
      String code=msg.contains(":")?msg.substring(0,msg.indexOf(':')):msg;
      issue(code,path+"/rows",msg);
     }
    }
    for(int r=0;r<rows.size();r++){
     JsonNode cells=rows.get(r).path("cells");
     if(!cells.isArray()){issue("TABLE_CELLS_INVALID",path+"/rows/"+r+"/cells","Cells array required");continue;}
     for(int c=0;c<cells.size();c++){
      JsonNode cell=cells.get(c);String cp=path+"/rows/"+r+"/cells/"+c;
      checkFormat(cell.path("format"),"cell",cp+"/format");
      children(cell.path("children"),cp+"/children",depth);
     }
    }
   }
   // Width may be intentionally less than the available content area; oversize is a defect.
   try{
    var geometry=CanvasGeometry.from(currentCanvas);
    double available=geometry.pageWidthMm()-geometry.leftMm()-geometry.rightMm();
    String mode=TableColumnSizing.mode(n);
    if(mode.equals("fixed") && width>available+0.05)
        issue("TABLE_OVERFLOW",path+"/columns","Table "+width+"mm exceeds content width "+available+"mm");
    if(rows.isArray()&&!rows.isEmpty()){
        try {TableColumnSizing.resolve(n,available,TableColumnSizing.count(n));}
        catch(IllegalArgumentException ex){String code=ex.getMessage().split(":")[0];issue(code,path+"/format",ex.getMessage());}
    }
   }catch(RuntimeException ignored){}
  }
  children(n.path("children"),path+"/children",depth);
  if(type.equals("list")&&n.path("items").isArray())for(int i=0;i<n.path("items").size();i++)
   children(n.path("items").get(i).path("children"),path+"/items/"+i+"/children",depth);
 }
 private void checkImagePlacement(JsonNode image,String path){
  JsonNode p=image.path("format").path("placement");
  if(p.isMissingNode()||p.isNull())return;
  String root=path+"/format/placement";
  if(!p.isObject()){issue("IMAGE_PLACEMENT_INVALID",root,"placement must be object");return;}
  Map<String,Set<String>> values=Map.of(
   "mode",Set.of("inline","overlay","floating"),"anchor",Set.of("cell","paragraph","container","page"),
   "layer",Set.of("front","behind"),"wrap",Set.of("none","square","topBottom"));
  p.properties().forEach(entry->{
   String key=entry.getKey();JsonNode value=entry.getValue();String at=root+"/"+key;
   if(values.containsKey(key)){
    if(!value.isTextual()||!values.get(key).contains(value.asText()))issue("IMAGE_PLACEMENT_INVALID",at,"Unsupported placement value");
   }else if(key.equals("horizontal")||key.equals("vertical")){
    if(!value.isObject()){issue("IMAGE_PLACEMENT_INVALID",at,"Expected object");return;}
    Set<String> align=key.equals("horizontal")?Set.of("left","center","right"):Set.of("top","center","bottom");
    value.properties().forEach(part->{
     if(part.getKey().equals("align")){
      if(!part.getValue().isTextual()||!align.contains(part.getValue().asText()))issue("IMAGE_PLACEMENT_INVALID",at+"/align","Invalid alignment");
     }else if(part.getKey().equals("offsetMm")){
      if(!part.getValue().isNumber()||!Double.isFinite(part.getValue().asDouble()))issue("IMAGE_PLACEMENT_INVALID",at+"/offsetMm","Offset must be finite number");
     }else issue("IMAGE_PLACEMENT_INVALID",at+"/"+part.getKey(),"Unknown property");
    });
   }else if(key.equals("zIndex")){
    if(!value.isIntegralNumber()||!value.canConvertToLong()||value.asLong()<0||value.asLong()>4294967295L)
     issue("IMAGE_PLACEMENT_INVALID",at,"zIndex must be an integer from 0 to 4294967295");
   }else if(key.equals("opacity")){
    if(!value.isNumber()||!Double.isFinite(value.asDouble())||value.asDouble()<0||value.asDouble()>1)
     issue("IMAGE_PLACEMENT_INVALID",at,"Opacity must be from 0 to 1");
   }else issue("IMAGE_PLACEMENT_INVALID",at,"Unknown placement property");
  });
 }
 private JsonNode currentCanvas;
 public List<Issue> inspect(JsonNode layout,JsonNode canvas){currentCanvas=canvas;return validate(layout,canvas);}
 private void children(JsonNode children,String path,int depth){if(children.isArray())for(int i=0;i<children.size();i++)walk(children.get(i),path+"/"+i,depth+1);}
 private void checkFormat(JsonNode format,String type,String path){checkKeys(format,FORMATS.getOrDefault(type,Set.of()),path,type);}
 private void checkKeys(JsonNode node,Set<String> supported,String path,String type){
  if(node.isMissingNode()||node.isNull())return;
  if(!node.isObject()){issue("STYLE_NOT_OBJECT",path,"Style/format must be an object");return;}
  node.properties().forEach(e->{
   String key=e.getKey();JsonNode v=e.getValue();String p=path+"/"+key;
   if(!supported.contains(key)){issue("STYLE_UNSUPPORTED",p,"Unsupported style property for this component");return;}
   if(Set.of("paddingMm","borderWidthPt","spaceAfterMm","spaceBeforeMm","firstLineIndentMm","fontSizePt","gapMm","heightMm","widthMm").contains(key)&&(!v.isNumber()||(!Double.isFinite(v.asDouble())||v.asDouble()<0)))issue("STYLE_NUMBER_INVALID",p,"Expected nonnegative number");
   if(Set.of("bold","italic","underline","strikeThrough","pageBreakBefore","keepWithNext").contains(key)&&!v.isBoolean())issue("STYLE_BOOLEAN_INVALID",p,"Expected boolean");
   if(Set.of("fontFamily","color","backgroundColor","borderColor").contains(key)&&!v.isTextual())issue("STYLE_STRING_INVALID",p,"Expected string");
   if(key.equals("fontSizePt")&&v.isNumber()&&v.asDouble()==0)issue("STYLE_NUMBER_INVALID",p,"Font size must be positive");
   if(key.equals("align")&&(!Set.of("left","center","right","justify").contains(v.asText()) || (type.equals("table") && v.asText().equals("justify"))))issue("STYLE_VALUE_INVALID",p,"Unknown alignment");
   if(key.equals("direction")&&!Set.of("horizontal","vertical").contains(v.asText()))issue("STYLE_VALUE_INVALID",p,"Unknown direction");
   if(key.equals("widthMode")&&!Set.of("fixed","fill").contains(v.asText()))issue("TABLE_WIDTH_MODE_INVALID",p,"Unknown widthMode");
   if(key.equals("fillStrategy")&&!Set.of("proportional","last").contains(v.asText()))issue("TABLE_FILL_STRATEGY_INVALID",p,"Unknown fillStrategy");
  });
 }
}
