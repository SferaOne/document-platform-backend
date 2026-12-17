package io.mioasis.document.api.templates;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
public class TemplateStore {
 private final JdbcTemplate db;
 public TemplateStore(JdbcTemplate db){this.db=db;}
 public record Template(UUID id,String code,String name,String description,UUID activeVersionId,long lockRevision){}
 public record Draft(JsonNode payload,long revision){}
 public record Version(UUID id,long number,JsonNode payload,String sha256,String comment,String createdBy){}
 private JsonNode json(String data){try{return Json.M.readTree(data);}catch(Exception e){throw new IllegalStateException("STORED_TEMPLATE_INVALID_JSON",e);}}
 private record StoredSource(String json, String format, String text) {
  static StoredSource from(JsonNode payload) {
   var format=TemplateFormat.from(payload);
   ObjectNode fields=payload.deepCopy();
   fields.remove("format");
   String source=format==TemplateFormat.JSON?null:fields.remove("source").asText();
   return new StoredSource(fields.toString(),format.id(),source);
  }
 }
 private JsonNode readPayload(ResultSet row) throws SQLException {
  JsonNode payload=json(row.getString("payload"));
  String format=row.getString("source_format");
  if(!"json".equals(format)) {
   ((ObjectNode)payload).put("format",format).put("source",row.getString("source_text"));
  }
  return payload;
 }
 public Template get(UUID id){
  return db.query("select id,code,name,description,active_version_id,lock_revision from document_template where id=? and deleted_at is null",rs->{if(!rs.next())throw new IllegalArgumentException("TEMPLATE_NOT_FOUND: "+id);return new Template((UUID)rs.getObject(1),rs.getString(2),rs.getString(3),rs.getString(4),(UUID)rs.getObject(5),rs.getLong(6));},id);
 }
 public List<Template> list(){return db.query("select id,code,name,description,active_version_id,lock_revision from document_template where deleted_at is null order by code",(rs,n)->new Template((UUID)rs.getObject(1),rs.getString(2),rs.getString(3),rs.getString(4),(UUID)rs.getObject(5),rs.getLong(6)));}
 public void create(UUID id,String code,String name,String description,JsonNode payload){
  db.update("insert into document_template(id,code,name,description) values(?,?,?,?)",id,code,name,description);
  var source=StoredSource.from(payload);
  db.update("insert into document_template_draft(template_id,payload,source_format,source_text) values(?,?::jsonb,?,?)",
    id,source.json(),source.format(),source.text());
 }
 public Draft draft(UUID id){get(id);return db.query("select payload::text as payload,revision,source_format,source_text from document_template_draft where template_id=?",rs->{if(!rs.next())throw new IllegalStateException("TEMPLATE_DRAFT_NOT_FOUND");return new Draft(readPayload(rs),rs.getLong(2));},id);}
 public boolean updateDraft(UUID id,long expectedRevision,JsonNode payload){
  var source=StoredSource.from(payload);
  return db.update("update document_template_draft set payload=?::jsonb, source_format=?, source_text=?, revision=revision+1,updated_at=now() where template_id=? and revision=?",
    source.json(),source.format(),source.text(),id,expectedRevision)==1;
 }
 public boolean updateMeta(UUID id,long revision,String name,String description){return db.update("update document_template set name=?,description=?,lock_revision=lock_revision+1,updated_at=now() where id=? and lock_revision=? and deleted_at is null",name,description,id,revision)==1;}
 public long nextNumber(UUID id){Long n=db.queryForObject("select coalesce(max(version_number),0)+1 from document_template_version where template_id=?",Long.class,id);return n==null?1:n;}
 public void insertVersion(UUID id,UUID versionId,long number,JsonNode payload,String digest,String comment,String actor){
  var source=StoredSource.from(payload);
  db.update("insert into document_template_version(id,template_id,version_number,payload,content_sha256,comment,created_by,source_format,source_text) values(?,?,?,?::jsonb,?,?,?,?,?)",
    versionId,id,number,source.json(),digest,comment,actor,source.format(),source.text());
 }
 public Version version(UUID templateId,long number){get(templateId);return db.query("select id,version_number,payload::text as payload,content_sha256,comment,created_by,source_format,source_text from document_template_version where template_id=? and version_number=?",rs->{if(!rs.next())throw new IllegalArgumentException("TEMPLATE_VERSION_NOT_FOUND: "+number);return new Version((UUID)rs.getObject(1),rs.getLong(2),readPayload(rs),rs.getString(4),rs.getString(5),rs.getString(6));},templateId,number);}
 public Optional<JsonNode> latestCanonicalVersion(UUID templateId) {
  return db.query("""
   select payload::text as payload,source_format,source_text
   from document_template_version
   where template_id=? and (source_format='json' or jsonb_exists(payload,'jsonOrigin'))
   order by version_number desc limit 1
   """, rs -> rs.next() ? Optional.of(readPayload(rs)) : Optional.<JsonNode>empty(), templateId);
 }
 public List<Map<String,Object>> versions(UUID templateId){get(templateId);return db.query("select id,version_number,content_sha256,comment,created_by,created_at,source_format from document_template_version where template_id=? order by version_number desc",(rs,n)->{Map<String,Object> m=new LinkedHashMap<>();m.put("id",rs.getObject(1));m.put("number",rs.getLong(2));m.put("sha256",rs.getString(3));m.put("comment",rs.getString(4));m.put("createdBy",rs.getString(5));m.put("createdAt",rs.getTimestamp(6).toInstant());m.put("format",rs.getString(7));return m;},templateId);}
 public void activate(UUID templateId,UUID versionId){db.update("update document_template set active_version_id=?,lock_revision=lock_revision+1,updated_at=now() where id=? and deleted_at is null",versionId,templateId);}
 public boolean delete(UUID id,long revision){return db.update("update document_template set deleted_at=now(),lock_revision=lock_revision+1,updated_at=now() where id=? and lock_revision=? and deleted_at is null",id,revision)==1;}
 public void lock(UUID id){db.query("select id from document_template where id=? and deleted_at is null for update",rs->{if(!rs.next())throw new IllegalArgumentException("TEMPLATE_NOT_FOUND: "+id);return 1;},id);}
}
