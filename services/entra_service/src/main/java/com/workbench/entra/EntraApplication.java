package com.workbench.entra;

import java.nio.file.*;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class EntraApplication {
  public static void main(String[] args) throws Exception {
    if(java.util.Arrays.asList(args).contains("--bootstrap-database")) {
      try {DatabaseBootstrap.run(System.getenv());}
      catch(Exception failure){System.err.println(DatabaseBootstrap.diagnostic(failure));System.exit(1);}
      return;
    }
    String password=System.getenv("ENTRA_SYNC_DB_PASSWORD_FILE");
    if (!"iam".equals(System.getenv("DATABASE_AUTH")) && password != null) System.setProperty("spring.datasource.password",Files.readString(Path.of(password)).trim());
    SpringApplication.run(EntraApplication.class,args);
  }
}
