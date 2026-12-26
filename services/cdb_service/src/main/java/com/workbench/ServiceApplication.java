package com.workbench;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;

// Authentication is the existing Workbench signed feature channel, not a second browser login.
@SpringBootApplication(exclude = {SecurityAutoConfiguration.class, ServletWebSecurityAutoConfiguration.class, DataSourceAutoConfiguration.class})
public class ServiceApplication {
  public static void main(String[] args) { SpringApplication.run(ServiceApplication.class, args); }
}
