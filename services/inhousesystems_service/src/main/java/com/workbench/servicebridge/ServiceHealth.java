package com.workbench.servicebridge;
import com.workbench.shared.*;import com.workbench.configuration.Database;import org.springframework.web.bind.annotation.*;
@RestController public class ServiceHealth {
 final Database db;final Env env;final ServiceChannel channel;
 public ServiceHealth(Database db,Env env,ServiceChannel channel){this.db=db;this.env=env;this.channel=channel;}
 @GetMapping("/health")public Object health(){return Json.map("status","up","service","inhousesystems");}
 @GetMapping("/ready")public Object ready(){channel.ready();for(String pool:env.list("SERVICE_DATABASES","pdpa,rws"))db.query(pool,"select 1");return health();}
}
