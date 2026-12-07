package io.mioasis.document.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

/** Validate source JSON AST, including branches that runtime data would not select. */
public final class SourceLayoutValidator {
 private final List<LayoutValidator.Issue> issues=new ArrayList<>();
 private static final Set<String> TYPES=Set.of("section","container","paragraph","table","list","image","if","for","include");
 public List<LayoutValidator.Issue> inspect(JsonNode root){issues.clear();visit(root,"/layout",0);return List.copyOf(issues);}
 private void issue(String code,String path,String message){issues.add(new LayoutValidator.Issue(code,path,message,"error"));}
 private void visitArray(JsonNode a,String path,int depth){if(!a.isArray()){issue("AST_CHILDREN_INVALID",path,"Expected array");return;}for(int i=0;i<a.size();i++)visit(a.get(i),path+"/"+i,depth+1);}
 private void visit(JsonNode n,String path,int depth){
  if(depth>64){issue("AST_DEPTH_LIMIT",path,"Maximum AST depth exceeded");return;}
  if(!n.isObject()){issue("AST_NODE_INVALID",path,"Expected object");return;}
  String type=n.path("type").asText("");
  if(!TYPES.contains(type)){issue("UNKNOWN_COMPONENT_TYPE",path+"/type","Unknown component: "+type);return;}
  if(type.equals("if")){
   if(n.has("branches")){
    JsonNode branches=n.get("branches");
    if(!branches.isArray()||branches.isEmpty())issue("IF_BRANCHES_INVALID",path+"/branches","Nonempty branches array required");
    else for(int i=0;i<branches.size();i++){
     JsonNode branch=branches.get(i);String bp=path+"/branches/"+i;
     if(!branch.path("test").isTextual())issue("IF_TEST_INVALID",bp+"/test","test must be expression string");
     visitArray(branch.path("children"),bp+"/children",depth);
    }
   }else{
    if(!n.path("test").isTextual())issue("IF_TEST_INVALID",path+"/test","test must be expression string");
    visitArray(n.path("then"),path+"/then",depth);
   }
   if(n.has("else"))visitArray(n.get("else"),path+"/else",depth);
   return;
  }
  if(type.equals("for")){
   if(!n.path("each").isTextual())issue("FOR_EACH_INVALID",path+"/each","each must be expression string");
   if(!n.path("as").isTextual())issue("FOR_ALIAS_INVALID",path+"/as","as must be identifier string");
   visitArray(n.path("body"),path+"/body",depth);return;
  }
  if(type.equals("include")){
   if(!n.path("ref").isTextual()&&!n.path("src").isTextual()&&!n.path("path").isTextual())issue("INCLUDE_REFERENCE_INVALID",path,"include requires reference");return;
  }
  // Validate the static component's properties through the existing validator.
  // Strip nested nodes to prevent duplicate diagnostics; they are traversed below.
  com.fasterxml.jackson.databind.node.ObjectNode shallow=((com.fasterxml.jackson.databind.node.ObjectNode)n).deepCopy();
  shallow.remove("children");
  if(type.equals("table"))shallow.remove("rows");
  // Validate literal spans in source, including inactive branches. Dynamic rows
  // are deliberately left to resolved-layout validation.
  if(type.equals("table") && n.path("columnWidthsMm").isArray()){
   int count=n.path("columnWidthsMm").size();
   JsonNode rows=n.path("rows");
   if(rows.isArray())for(int r=0;r<rows.size();r++){
    JsonNode cells=rows.get(r).path("cells");
    if(cells.isArray())for(int c=0;c<cells.size();c++){
     JsonNode cell=cells.get(c);
     for(String field:List.of("colSpan","rowSpan"))if(cell.has(field)){
      JsonNode span=cell.get(field);
      String cp=path+"/rows/"+r+"/cells/"+c+"/"+field;
      if(!span.isIntegralNumber() || span.asInt()<1)issue("TABLE_SPAN_INVALID",cp,"Span must be positive integer");
      else if(field.equals("colSpan") && span.asInt()>count)issue("TABLE_SPAN_OUT_OF_BOUNDS",cp,"colSpan exceeds "+count+" columns");
     }
    }
   }
  }
  // Canvas-free static checks; TABLE_OVERFLOW is validated at resolved stage.
  var defaultCanvas=new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
  for(var problem:new LayoutValidator().inspect(shallow,defaultCanvas)){
   if(!Set.of("TABLE_OVERFLOW","TABLE_ROWS_INVALID").contains(problem.code()))issues.add(new LayoutValidator.Issue(problem.code(),path+problem.path().substring("/layout".length()),problem.message(),problem.severity()));
  }
  if(n.has("children"))visitArray(n.get("children"),path+"/children",depth);
  if(type.equals("table")&&n.path("rows").isArray())for(int r=0;r<n.path("rows").size();r++){
   JsonNode cells=n.path("rows").get(r).path("cells");
   for(int c=0;c<cells.size();c++){
    JsonNode cell=cells.get(c);
    if(cell.has("format")){
     var wrapper=new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode();
     wrapper.put("type","table");wrapper.putArray("columnWidthsMm").add(1);
     var rr=wrapper.putArray("rows").addObject();
     rr.putArray("cells").addObject().set("format",cell.get("format"));
     for(var problem:new LayoutValidator().inspect(wrapper,new com.fasterxml.jackson.databind.ObjectMapper().createObjectNode()))
      if(problem.path().contains("/format"))issues.add(new LayoutValidator.Issue(problem.code(),path+"/rows/"+r+"/cells/"+c+"/format"+problem.path().substring(problem.path().indexOf("/format")+7),problem.message(),problem.severity()));
    }
    if(cell.has("children"))visitArray(cell.get("children"),path+"/rows/"+r+"/cells/"+c+"/children",depth);
   }
  }
 }
}
