package com.workbench.cdb;

import com.workbench.shared.ApiException;
import java.time.*;
import java.util.*;

/** Whitelisted selectors; only bound parameters may contain caller values. */
public final class CdbQuery {
  public static final Map<String,String> SCHEMAS=Map.of("individual","individual","joint","joint","corporate","corporate","third-party","third_party","estate-trustee","estate_trustee","da-sub","da_sub");
  public static String type(String value){if(!SCHEMAS.containsKey(value))throw ApiException.bad("Unknown account type");return value;}
  public static UUID id(String value){try{if(value==null||!value.matches("[0-9a-fA-F-]{36}"))throw new IllegalArgumentException();return UUID.fromString(value);}catch(Exception invalid){throw ApiException.bad("Invalid CDB record reference");}}
  public static int limit(int value){if(value<1||value>100)throw ApiException.bad("Page size must be between 1 and 100");return value;}
  public static int offset(int value){if(value<0||value>1000000)throw ApiException.bad("Invalid result page");return value;}
  public static String identity(Object value){String id=value instanceof String text?text.strip().toUpperCase(Locale.ROOT):"";return id.isBlank()||Set.of("0","NIL","NA","N/A","UNKNOWN","NOT AVAILABLE","NOT APPLICABLE","NULL","NONE").contains(id)||id.matches(".*[*#•].*")||id.contains("MASKED")||id.contains("REDACT")?"":id;}
  public static String search(String value){if(value==null)return "";if(value.length()>160)throw ApiException.bad("Search is limited to 160 characters");return value.strip();}
  public static String contains(String value){return "%"+value.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";}
  public static String startsWith(String value){return value.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%";}
  public static String root(String type){
    type(type);
    if(type.equals("da-sub"))return "SELECT a.da_id id,a.account_number,a.record_status,NULL::integer gold_account_id,to_jsonb(a) profile,coalesce((SELECT array_agg(p.id_number ORDER BY p.applicant_sequence) FROM da_sub.individual_applicant p WHERE p.da_id=a.da_id),(SELECT ARRAY[p.id_number] FROM da_sub.corporate_profile p WHERE p.da_id=a.da_id),ARRAY[]::text[]) id_numbers,coalesce((SELECT p.full_name FROM da_sub.corporate_profile p WHERE p.da_id=a.da_id),(SELECT p.full_name FROM da_sub.individual_applicant p WHERE p.da_id=a.da_id ORDER BY p.applicant_sequence LIMIT 1),'') search_name,coalesce(a.updated_at,a.created_at) last_updated_at FROM da_sub.account a";
    String schema=SCHEMAS.get(type);
    String table=type.equals("estate-trustee")?"estate_profile":"account_profile";
    if(type.equals("third-party"))return """
        SELECT s.account_id id,s.account_number,s.record_status,s.gold_account_id,
          to_jsonb(p) profile,ARRAY[s.id_number] id_numbers,''::text search_name,
          coalesce(p.updated_at,p.created_at) last_updated_at
        FROM shared.account s
        JOIN LATERAL (
          SELECT p.* FROM third_party.authorisation p WHERE p.account_id=s.account_id
          ORDER BY coalesce(p.updated_at,p.created_at) DESC NULLS LAST,p.authorisation_id
          LIMIT 1
        ) p ON true
        """;
    String identities=type.equals("joint")?"ARRAY(SELECT h.id_number FROM joint.holder h WHERE h.account_id=s.account_id ORDER BY h.holder_sequence)":"ARRAY[p.id_number]";
    return "SELECT s.account_id id,coalesce(p.account_number,s.account_number) account_number,s.record_status,s.gold_account_id,to_jsonb(p) profile,"+identities+" id_numbers,''::text search_name,coalesce(p.updated_at,p.created_at) last_updated_at FROM "+schema+"."+table+" p JOIN shared.account s USING(account_id)";
  }
  public static void classification(String value,String field,StringBuilder where,List<Object> values){
    switch(value){case "all"->{} case "high"->where.append(" AND (profile->>'"+field+"')::boolean IS TRUE");case "standard"->where.append(" AND (profile->>'"+field+"')::boolean IS FALSE");case "unknown"->where.append(" AND (profile->>'"+field+"')::boolean IS NULL");default->throw ApiException.bad("Unknown risk filter");}
  }
  public static Instant date(String value,boolean end){try{var date=LocalDate.parse(value);return (end?date.plusDays(1):date).atStartOfDay(ZoneId.of("Asia/Singapore")).toInstant();}catch(Exception invalid){throw ApiException.bad("Invalid report date");}}
}
