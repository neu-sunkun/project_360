package com.workbench;
import org.springframework.boot.*;import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.security.autoconfigure.SecurityAutoConfiguration;
import org.springframework.boot.security.autoconfigure.web.servlet.ServletWebSecurityAutoConfiguration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;
// Preserve the existing private-channel filter; Boot 4 splits the default servlet chain into its own auto-configuration.
@SpringBootApplication(exclude={DataSourceAutoConfiguration.class,SecurityAutoConfiguration.class,ServletWebSecurityAutoConfiguration.class,DataRedisAutoConfiguration.class})
@EnableScheduling public class ServiceApplication { public static void main(String[] args){SpringApplication.run(ServiceApplication.class,args);} }
