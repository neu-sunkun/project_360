package com.workbench.cdb;

import com.workbench.shared.*;
import java.util.*;
import org.springframework.stereotype.Component;

/** Client 360 projection. Membership comes from native GOLD keys, never fuzzy identity searches. */
@Component public class CdbCompliance {
  final ReadDatabase db;
  public CdbCompliance(ReadDatabase db){this.db=db;}
  static final List<String> TYPES=List.of("individual","joint","corporate","third-party","estate-trustee");
  static String roots(){return String.join(" UNION ALL ",TYPES.stream().map(type->"SELECT '"+type+"'::text type,r.* FROM ("+CdbQuery.root(type)+") r WHERE r.gold_account_id IN (SELECT account_id FROM client_accounts)").toList());}
  static String cte(){return "WITH client_accounts AS MATERIALIZED (SELECT a.account_id,a.account_number,a.account_name,"+CdbOperations.GOLD_CATEGORY+" AS gold_category FROM gold.dim_account a WHERE a.customer_id=?), roots AS ("+roots()+") ";}
  static final String KIND="CASE s.account_type_code WHEN 'INDIVIDUAL' THEN 'individual' WHEN 'JOINT' THEN 'joint' WHEN 'CORPORATE' THEN 'corporate' WHEN 'ESTATE' THEN 'estate-trustee' ELSE CASE g.gold_category WHEN 'INDIVIDUAL' THEN 'individual' WHEN 'JOINT' THEN 'joint' WHEN 'CORPORATION' THEN 'corporate' END END";
  public Object accounts(String clientId,int page){
    int customer;try{if(clientId==null||!clientId.matches("[0-9]{1,10}"))throw new IllegalArgumentException();customer=Integer.parseInt(clientId);if(customer<1)throw new IllegalArgumentException();}catch(Exception bad){throw ApiException.bad("Invalid CDB client selection");}
    if(page<0||page>40000)throw ApiException.bad("Invalid CDB page");
    return db.read(s->{
      var rows=s.rows(cte()+"SELECT json_build_object('id',r.id,'type',r.type,'goldAccountId',g.account_id,'number',g.account_number,'name',g.account_name,'status',r.record_status,'amlHigh',(r.profile->>'is_high_aml_risk')::boolean,'taxHigh',(r.profile->>'is_high_tax_aml_risk')::boolean,'updatedAt',r.profile->>'updated_at','updatedBy',r.profile->>'updated_by')::text FROM roots r JOIN client_accounts g ON g.account_id=r.gold_account_id ORDER BY g.account_number,g.account_id,r.type,r.id LIMIT 26 OFFSET ?",List.of(customer,page*25));
      var items=new ArrayList<>(rows.subList(0,Math.min(25,rows.size())));
      for(var item:items)item.put("risks",CdbRepository.risks(s,Json.text(item.get("type")),CdbQuery.id(Json.text(item.get("id")))));
      // A third-party authorisation does not substitute for the primary account profile.
      // Existing shared classification wins, including estates classified as individuals in GOLD.
      var available=s.rows(cte()+", candidates AS (SELECT g.*,"+KIND+" type FROM client_accounts g LEFT JOIN shared.account s ON s.gold_account_id=g.account_id) SELECT json_build_object('goldAccountId',g.account_id,'number',g.account_number,'name',g.account_name,'type',g.type)::text FROM candidates g WHERE NOT EXISTS(SELECT 1 FROM roots r WHERE r.gold_account_id=g.account_id AND r.type=g.type) ORDER BY g.account_number,g.account_id LIMIT 51",List.of(customer));
      return Json.map("items",items,"page",page,"hasNext",rows.size()>25,"hasPrevious",page>0,"availableAccounts",available.subList(0,Math.min(50,available.size())),"hasMoreAvailable",available.size()>50);
    });
  }
}
