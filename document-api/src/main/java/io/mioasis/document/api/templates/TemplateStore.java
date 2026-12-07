package io.mioasis.document.api.templates;

import com.fasterxml.jackson.databind.JsonNode;
import io.mioasis.document.model.Json;
import org.springframework.dao.EmptyResultDataAccessException;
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
 public Template get(UUID id){
  return db.query("select id,code,name,description,active_version_id,lock_revision from document_template where id=? and deleted_at is null",rs->{if(!rs.next())throw new IllegalArgumentException("TEMPLATE_NOT_FOUND: "+id);return new Template((UUID)rs.getObject(1),rs.getString(2),rs.getString(3),rs.getString(4),(UUID)rs.getObject(5),rs.getLong(6));},id);
 }
 public List<Template> list(){return db.query("select id,code,name,description,active_version_id,lock_revision from document_template where deleted_at is null order by code",(rs,n)->new Template((UUID)rs.getObject(1),rs.getString(2),rs.getString(3),rs.getString(4),(UUID)rs.getObject(5),rs.getLong(6)));}
 public void create(UUID id,String code,String name,String description,JsonNode payload){
  db.update("insert into document_template(id,code,name,description) values(?,?,?,?)",id,code,name,description);
  db.update("insert into document_template_draft(template_id,payload) values(?,?::jsonb)",id,payload.toString());
 }
 public Draft draft(UUID id){get(id);return db.query("select payload::text,revision from document_template_draft where template_id=?",rs->{if(!rs.next())throw new IllegalStateException("TEMPLATE_DRAFT_NOT_FOUND");return new Draft(json(rs.getString(1)),rs.getLong(2));},id);}
 public boolean updateDraft(UUID id,long expectedRevision,JsonNode payload){return db.update("update document_template_draft set payload=?::jsonb, revision=revision+1,updated_at=now() where template_id=? and revision=?",payload.toString(),id,expectedRevision)==1;}
 public boolean updateMeta(UUID id,long revision,String name,String description){return db.update("update document_template set name=?,description=?,lock_revision=lock_revision+1,updated_at=now() where id=? and lock_revision=? and deleted_at is null",name,description,id,revision)==1;}
 public long nextNumber(UUID id){Long n=db.queryForObject("select coalesce(max(version_number),0)+1 from document_template_version where template_id=?",Long.class,id);return n==null?1:n;}
 public void insertVersion(UUID id,UUID versionId,long number,JsonNode payload,String digest,String comment,String actor){db.update("insert into document_template_version(id,template_id,version_number,payload,content_sha256,comment,created_by) values(?,?,?,?::jsonb,?,?,?)",versionId,id,number,payload.toString(),digest,comment,actor);}
 public Version version(UUID templateId,long number){get(templateId);return db.query("select id,version_number,payload::text,content_sha256,comment,created_by from document_template_version where template_id=? and version_number=?",rs->{if(!rs.next())throw new IllegalArgumentException("TEMPLATE_VERSION_NOT_FOUND: "+number);return new Version((UUID)rs.getObject(1),rs.getLong(2),json(rs.getString(3)),rs.getString(4),rs.getString(5),rs.getString(6));},templateId,number);}
 public List<Map<String,Object>> versions(UUID templateId){get(templateId);return db.query("select id,version_number,content_sha256,comment,created_by,created_at from document_template_version where template_id=? order by version_number desc",(rs,n)->{Map<String,Object> m=new LinkedHashMap<>();m.put("id",rs.getObject(1));m.put("number",rs.getLong(2));m.put("sha256",rs.getString(3));m.put("comment",rs.getString(4));m.put("createdBy",rs.getString(5));m.put("createdAt",rs.getTimestamp(6).toInstant());return m;},templateId);}
 public void activate(UUID templateId,UUID versionId){db.update("update document_template set active_version_id=?,lock_revision=lock_revision+1,updated_at=now() where id=? and deleted_at is null",versionId,templateId);}
 public boolean delete(UUID id,long revision){return db.update("update document_template set deleted_at=now(),lock_revision=lock_revision+1,updated_at=now() where id=? and lock_revision=? and deleted_at is null",id,revision)==1;}
 public void lock(UUID id){db.query("select id from document_template where id=? and deleted_at is null for update",rs->{if(!rs.next())throw new IllegalArgumentException("TEMPLATE_NOT_FOUND: "+id);return 1;},id);}
}
