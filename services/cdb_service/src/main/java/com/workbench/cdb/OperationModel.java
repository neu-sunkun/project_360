package com.workbench.cdb;

import com.workbench.shared.*;
import java.util.*;

/** Versioned service-owned allowlist. Client values never become SQL identifiers. */
public final class OperationModel {
  static final Map<String,Object> MODEL;
  static {try(var stream=OperationModel.class.getResourceAsStream("/operations-model.json")){
    MODEL=Json.object(Json.decode(new String(Objects.requireNonNull(stream).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8)));
  }catch(Exception failure){throw new ExceptionInInitializerError(failure);}}
  public record Entity(String key,String table,String label,String primaryKey,String parent,boolean root,boolean person,boolean identity,boolean staticData,boolean deletable,List<Map<String,Object>> fields,List<Object> required,List<Object> staticGroups,boolean manualSource,boolean sourcePublication){
    Map<String,Object> field(String name){return fields.stream().filter(f->name.equals(f.get("name"))).findFirst().orElseThrow(()->ApiException.bad("This field cannot be edited: "+name));}
    Map<String,Object> contract(){return Json.map("key",key,"label",label,"primaryKey",primaryKey,"parent",parent,"root",root,"person",person,"identity",identity,"staticData",staticData,"deletable",deletable,"fields",fields);}
  }
  public static List<Entity> entities(String type){CdbQuery.type(type);return Json.objects(MODEL.get(type)).stream().map(m->new Entity(Json.text(m.get("key")),Json.text(m.get("table")),Json.text(m.get("label")),Json.text(m.get("primaryKey")),Json.text(m.get("parent")),Boolean.TRUE.equals(m.get("root")),Boolean.TRUE.equals(m.get("person")),Boolean.TRUE.equals(m.get("identity")),Boolean.TRUE.equals(m.get("static")),Boolean.TRUE.equals(m.get("deletable")),Json.objects(m.get("fields")),Json.array(m.get("required")),Json.array(m.get("staticGroups")),Boolean.TRUE.equals(m.get("manualSource")),Boolean.TRUE.equals(m.get("sourcePublication")))).toList();}
  public static Entity entity(String type,String key){return entities(type).stream().filter(e->e.key.equals(key)).findFirst().orElseThrow(()->ApiException.bad("Unknown CDB record section"));}
  static String q(String name){if(!name.matches("[a-z][a-z0-9_]*"))throw new IllegalStateException("Invalid fixed identifier");return '"'+name+'"';}
  static String table(String name){var parts=name.split("\\.");if(parts.length!=2)throw new IllegalStateException();return q(parts[0])+"."+q(parts[1]);}
  static String subject(Entity e){return e.key.startsWith("holder_")?"HOLDER":e.key.startsWith("person_")?"CORPORATE_PERSON":e.table.startsWith("third_party.")?"AUTHORISATION":e.table.startsWith("estate_trustee.")?"TRUSTEE":e.table.startsWith("da_sub.")&&e.key.startsWith("individual_")?"INDIVIDUAL_APPLICANT":e.table.startsWith("da_sub.")&&e.key.startsWith("corporate_")?"CORPORATE_PROFILE":"ACCOUNT";}
  static String parentTable(Entity e){return switch(e.parent){case "corporate_person_id"->e.table.split("\\.")[0]+".corporate_person";case "holder_id"->"joint.holder";case "authorisation_id"->"third_party.authorisation";case "trustee_assignment_id"->"estate_trustee.trustee_assignment";default->throw new IllegalStateException("Unknown fixed parent");};}
}

