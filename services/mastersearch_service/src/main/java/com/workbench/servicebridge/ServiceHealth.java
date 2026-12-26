package com.workbench.servicebridge;
import com.workbench.shared.*;import com.workbench.configuration.Database;import org.springframework.web.bind.annotation.*;
@RestController public class ServiceHealth {
 final Database db;final Env env;final ServiceChannel channel;
 public ServiceHealth(Database db,Env env,ServiceChannel channel){this.db=db;this.env=env;this.channel=channel;}
 @GetMapping("/health")public Object health(){return Json.map("status","up","service","mastersearch");}
 @GetMapping("/ready")public Object ready(){
   channel.ready();
   db.query("mastersearch","select 1");
   db.query("mastersearch","select 1 from gold.dim_account limit 1");
   return health();
 }
}
