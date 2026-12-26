package com.workbench.servicebridge;
import com.workbench.shared.*;import com.workbench.configuration.Database;import org.springframework.web.bind.annotation.*;
@RestController public class ServiceHealth {
 final Database db;final Env env;final ServiceChannel channel;
 public ServiceHealth(Database db,Env env,ServiceChannel channel){this.db=db;this.env=env;this.channel=channel;}
 @GetMapping("/health")public Object health(){return Json.map("status","up","service","client360");}
 @GetMapping("/ready")
 public Object ready() {
   channel.ready();
   var pools = env.list("SERVICE_DATABASES", "centralised_address");
   for (String pool : pools) {
     String probe = pool.equals("centralised_address") && pools.contains("gold")
         ? "select 1" : "select 1 from ca.dim_account limit 1";
     db.query(pool, probe);
   }
   return health();
 }
}
