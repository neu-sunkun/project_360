package com.workbench.rws;

import com.workbench.configuration.Database;
import com.workbench.security.User;
import com.workbench.shared.*;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Repository;

@Repository
public class RwsRepository {
  final Database db;
  static final String SELECT = Resources.text("sql/rws-select.sql");
  static final String AVAILABLE = Resources.text("sql/rws-available.sql");
  static final String CLIENT_ACKNOWLEDGMENTS = Resources.text("sql/rws-client-acknowledgments.sql");
  static final String CLIENT_AVAILABLE = Resources.text("sql/rws-client-available.sql");
  static final String SNAPSHOT = "select to_jsonb(r) as snapshot, md5(to_jsonb(r)::text) as revision from rws.rws_clients r";
  public RwsRepository(Database db) { this.db = db; }

  static String text(Map<String, ?> body, String field, int max) {
    String value = Json.text(body.get(field)).trim();
    if (value.length() > max) throw ApiException.bad("Invalid " + field);
    return value;
  }
  static String number(String value) {
    if (value == null || !value.matches("[A-Za-z0-9]{1,7}")) throw ApiException.bad("Invalid account number");
    return value;
  }
  static String pattern(String value) {
    return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
  }
  static Map<String,Object> one(List<Map<String,Object>> rows) {
    if (rows.isEmpty()) throw new ApiException(404,"RWS record is no longer available. Search again.");
    if (rows.size()!=1) throw new ApiException(409,"Duplicate RWS records cannot be changed individually. Contact your data administrator.");
    return rows.getFirst();
  }
  public Object channels() { return Json.map("items",db.query("rws","select channel_type as \"channelType\", channel_description as \"channelDescription\" from rws.channel_mapping order by channel_type")); }
  public Object suggestions(String prefix, boolean existing) {
    if (prefix.length() < 3 || prefix.length()>7) return Json.map("items",List.of(),"hasMore",false);
    String sql = existing ? SELECT + " where r.acctno like $1 order by r.acctno,r.channel_type,r.nric,revision limit 11"
      : AVAILABLE + " and a.account_number like $1 order by a.account_number limit 11";
    var rows = db.query("rws",sql,pattern(prefix));
    return Json.map("items",rows.subList(0,Math.min(10,rows.size())),"hasMore",rows.size()>10);
  }
  public Object available(String account) {
    var rows=db.query("rws",AVAILABLE+" and a.account_number=$1 limit 2",number(account));
    if(rows.isEmpty()) throw new ApiException(404,"Account is unavailable or already has an RWS input.");
    return one(rows);
  }
  public Object existing(String account,String revision) {
    if(revision==null || !revision.matches("[a-f0-9]{32}")) throw ApiException.bad("Select an RWS record");
    return one(db.query("rws",SELECT+" where r.acctno=$1 and md5(to_jsonb(r)::text)=$2 limit 2",number(account),revision));
  }
  public Object accounts(Map<String,String> query) {
    int page, size;
    try { page=Integer.parseInt(query.getOrDefault("page","0")); size=Integer.parseInt(query.getOrDefault("size","25")); }
    catch(NumberFormatException e) { throw ApiException.bad("Invalid page"); }
    if(page<0 || page>100000 || size<1 || size>100) throw ApiException.bad("Invalid page");
    String search=text(query,"search",100);
    String filter=" where (r.acctno ilike $1 or r.nric ilike $1 or a.account_name ilike $1)";
    String like="%"+pattern(search).substring(0,pattern(search).length()-1)+"%";
    var rows=db.query("rws",SELECT+filter
      +" order by coalesce(r.updated_date,r.created_date) desc nulls last,r.acctno,r.channel_type,r.nric,revision limit $2 offset $3",
      like,size+1,page*size);
    return Json.map("items",rows.subList(0,Math.min(size,rows.size())),"hasMore",rows.size()>size,"page",page);
  }
  public Object history() {
    return Json.map("items",db.query("rws","select audit_id as id,operation_id as \"operationId\",action,acctno as \"accountNumber\",channel_type as \"channelType\",occurred_at as \"occurredAt\",actor_username as \"updatedBy\",changed_fields as \"changedFields\",before_values as \"beforeValues\",after_values as \"afterValues\" from rws.rws_audit_log order by occurred_at desc,audit_id desc limit 100"));
  }

  public Object clientAcknowledgments(String clientId, int page) {
    if(clientId==null || !clientId.matches("\\d{1,30}") || page<0 || page>100000)
      throw ApiException.bad("Invalid RWS client selection");
    // Gold customer_id is an integer. Out-of-range identifiers cannot have a linked account.
    try { Integer.parseInt(clientId); }
    catch(NumberFormatException e) { return Json.map("items",List.of(),"hasNext",false,"hasPrevious",page>0,"availableAccounts",List.of(),"hasMoreAvailable",false); }
    var rows=db.query("rws",CLIENT_ACKNOWLEDGMENTS,clientId,page*50);
    var available=db.query("rws",CLIENT_AVAILABLE,clientId);
    return Json.map("items",rows.subList(0,Math.min(50,rows.size())),"hasNext",rows.size()>50,"hasPrevious",page>0,
      "availableAccounts",available.subList(0,Math.min(50,available.size())),"hasMoreAvailable",available.size()>50);
  }

  public Object write(String action, Map<String,Object> body, User user) {
    String account=number(text(body,"accountNumber",7));
    boolean create=action.equals("CREATE"), delete=action.equals("DELETE");
    String revision=text(body,"revision",32);
    if(!create && !revision.matches("[a-f0-9]{32}")) throw ApiException.bad("Reload the selected RWS record before saving");
    String channel=text(body,"channelType",50), remarks=text(body,"remarks",20000), blockRemarks=text(body,"blockRemarks",20000);
    if(!delete && !(body.get("blocked") instanceof Boolean)) throw ApiException.bad("Invalid block indicator");
    boolean blocked=Boolean.TRUE.equals(body.get("blocked"));
    if(!delete && blocked && blockRemarks.isBlank()) throw ApiException.bad("Block remarks are required when Block account is checked");
    String operation=UUID.randomUUID().toString();
    return db.transaction("rws",false,tx -> {
      tx.query("select pg_advisory_xact_lock(hashtextextended($1,0))", "rws:"+account);
      Map<String,Object> before=null, after=null;
      String savedChannel=channel;
      String nric;
      if(create) {
        if(!tx.query("select 1 from rws.rws_clients where acctno=$1 limit 1",account).isEmpty()) throw new ApiException(409,"This account already has an RWS input. Use Edit Input.");
        var gold=one(tx.query(AVAILABLE+" and a.account_number=$1 limit 2",account));
        nric=text(gold,"nric",50);
        if(nric.isEmpty()) throw ApiException.bad("Gold has no usable NRIC/Passport number for this account");
        if(java.util.regex.Pattern.compile("[*•]|[Xx]{2,}").matcher(nric).find())
          throw ApiException.bad("Gold has no unmasked NRIC/Passport number for this account. Correct the source ID before creating an RWS input.");
      } else {
        var record=one(tx.query(SNAPSHOT+" where r.acctno=$1 and md5(to_jsonb(r)::text)=$2 for update",account,revision));
        before=Json.object(record.get("snapshot"));
        nric=Json.text(before.get("nric"));
      }
      if(!delete && tx.query("select 1 from rws.channel_mapping where channel_type=$1",channel).isEmpty()) throw ApiException.bad("Select a valid channel");
      String by=user.actionName();
      if(delete) {
        if(!Boolean.TRUE.equals(body.get("confirmed"))) throw ApiException.bad("Confirm deletion of the selected RWS input");
        if(tx.update("delete from rws.rws_clients r where acctno=$1 and md5(to_jsonb(r)::text)=$2",account,revision)!=1) throw new ApiException(409,"The RWS record changed. Reload before retrying.");
        savedChannel=Json.text(before.get("channel_type"));
      } else {
        // Keep an existing blocked date; stamp Singapore today when transitioning to blocked.
        Object date=blocked ? (before!=null && Boolean.TRUE.equals(before.get("block_ind")) && before.get("block_date")!=null ? before.get("block_date") : LocalDate.now(ZoneId.of("Asia/Singapore")).toString()) : null;
        if(create) {
          after=Json.object(one(tx.query("insert into rws.rws_clients as r(acctno,nric,rws_date,channel_type,block_ind,block_date,block_remarks,remarks,created_by) values($1,$2,(now() at time zone 'Asia/Singapore')::date,$3,$4,$5::date,$6,$7,$8) returning to_jsonb(r) as snapshot",account,nric,channel,blocked,date,blocked?blockRemarks:null,remarks,by)).get("snapshot"));
        } else {
          after=Json.object(one(tx.query("update rws.rws_clients r set channel_type=$3,block_ind=$4,block_date=$5::date,block_remarks=$6,remarks=$7,updated_by=$8,updated_date=clock_timestamp() where acctno=$1 and md5(to_jsonb(r)::text)=$2 returning to_jsonb(r) as snapshot",account,revision,channel,blocked,date,blocked?blockRemarks:null,remarks,by)).get("snapshot"));
        }
      }
      var changed=new ArrayList<String>();
      for(String key:List.of("acctno","nric","rws_date","channel_type","block_ind","block_date","block_remarks","remarks","created_by","created_date","updated_by","updated_date"))
        if(before==null || after==null || !Objects.equals(before.get(key),after.get(key))) changed.add(key);
      tx.update("insert into rws.rws_audit_log(audit_id,operation_id,action,acctno,nric,channel_type,actor_subject,actor_provider,actor_username,snapshot_version,before_values,after_values,changed_fields,operation_size) values($1,$2,$3,$4,$5,$6,$7,$8,$9,1,$10::jsonb,$11::jsonb,$12,1)", UUID.randomUUID().toString(),operation,action,account,nric,savedChannel,user.oid(),user.provider(),by,before==null?null:Json.encode(before),after==null?null:Json.encode(after),Json.encode(changed));
      return Json.map("operationId",operation,"accountNumber",account,"action",action);
    });
  }
}
