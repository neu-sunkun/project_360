package com.uobkh.notification;

import com.zaxxer.hikari.HikariDataSource;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** The IAM plugin signs each new physical connection. Never put tokens in the pool configuration. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "DATABASE_AUTH", havingValue = "iam")
public class IamDatabase {
    @Bean
    HikariDataSource dataSource(Environment env) {
        var pool = new HikariDataSource();
        Binder.get(env).bind("spring.datasource.hikari", Bindable.ofInstance(pool));
        configure(pool, env::getProperty);
        String role = env.getRequiredProperty("DATABASE_SESSION_ROLE");
        if (!role.equals(env.getRequiredProperty("DATABASE_ROLE_PREFIX") + "notification"))
            throw new IllegalStateException("Unexpected database session role");
        String init = pool.getConnectionInitSql();
        pool.setConnectionInitSql("SET ROLE \"" + role + "\"" + (init == null ? "" : "; " + init));
        return pool;
    }

    static void configure(HikariDataSource pool, Function<String, String> env) {
        String prefix = env.apply("DATABASE_ROLE_PREFIX");
        String user = env.apply("DB_USERNAME");
        String url = env.apply("DB_URL");
        String region = env.apply("AWS_REGION");
        if (prefix == null || !prefix.matches("(dev|uat|prod)_") || !(prefix + "notification_email_role").equals(user)
                || region == null || region.isBlank() || url == null
                || !url.matches("jdbc:aws-wrapper:postgresql://[A-Za-z0-9.-]+:[0-9]+/notification_email[?]"
                        + "sslmode=verify-full&sslrootcert=/app/rds-global-bundle[.]pem"))
            throw new IllegalStateException("Invalid IAM database configuration");
        pool.setJdbcUrl(url);
        pool.setUsername(user);
        pool.setDriverClassName("software.amazon.jdbc.Driver");
        pool.addDataSourceProperty("wrapperPlugins", "iam");
        pool.addDataSourceProperty("iamRegion", region);
    }

    /** Migrations run as the owner, without the runtime role or a pre-existing schema. */
    public static HikariDataSource migrationPool() {
        var pool = new HikariDataSource();
        configure(pool, System::getenv);
        pool.setMaximumPoolSize(3);
        return pool;
    }
}
