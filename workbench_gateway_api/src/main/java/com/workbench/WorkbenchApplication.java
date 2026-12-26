package com.workbench;

import com.workbench.shared.Env;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication(
    exclude = {
      DataSourceAutoConfiguration.class,
      SecurityAutoConfiguration.class,
      // Boot 4 splits the default servlet chain out; existing verified-user filters own request authorization.
      ServletWebSecurityAutoConfiguration.class,
      DataRedisAutoConfiguration.class
    })
@EnableScheduling
public class WorkbenchApplication {
  public static void main(String[] args) {
    var flags = java.util.Arrays.asList(args);
    boolean requestTypes = flags.contains("--migrate-request-type-access");
    if(requestTypes || flags.contains("--migrate-module-access")) {
      try{
        if(requestTypes) com.workbench.tools.MigrateModuleAccess.runRequestTypeAccess(System.getenv());
        else com.workbench.tools.MigrateModuleAccess.run(System.getenv());
      }
      catch(Exception failure){
        String state=failure instanceof java.sql.SQLException sql && sql.getSQLState()!=null&&sql.getSQLState().matches("[0-9A-Z]{5}")?sql.getSQLState():"NONE";
        System.err.println((requestTypes ? "Request type" : "Module")+" access migration failed; sqlstate="+state+". Check existing RBAC audit/cache schema, owner privileges and mounted owner credentials. No credentials were rotated.");
        System.exit(1);
      }
      return;
    }
    Env.loadLocalFile();
    SpringApplication.run(WorkbenchApplication.class, args);
  }
}
