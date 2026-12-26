package com.uobkh.workflowplatform.delegation;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import java.sql.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker=true)
class DelegationTimeMigrationTest {
    @Container static final PostgreSQLContainer postgres=new PostgreSQLContainer("postgres:18.6-alpine3.23")
            .withDatabaseName("timing_migration").withUsername("workflow").withPassword("workflow_test");
    Flyway migration(String target){return Flyway.configure().dataSource(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword())
            .schemas("application").defaultSchema("application").locations("classpath:db/migration","classpath:db/vendor/postgresql").target(target).load();}
    @Test void upgradePreservesInclusiveDaysAndImmutableAuditEvidence()throws Exception{
        migration("18").migrate();
        try(var connection=DriverManager.getConnection(postgres.getJdbcUrl(),postgres.getUsername(),postgres.getPassword());var sql=connection.createStatement()){
            sql.execute("INSERT INTO application.unavailable_period(id,owner_id,owner_name,from_date,to_date,next_scan_at,created_at,updated_at) VALUES('10000000-0000-0000-0000-000000000019','fixture-owner','Fixture owner','2026-10-19','2026-10-21',CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP)");
            sql.execute("INSERT INTO application.delegation_audit_event(event_id,occurred_at,actor_id,actor_name,owner_id,owner_name,action,outcome,summary,before_values,after_values) VALUES('10000000-0000-0000-0000-000000000020',CURRENT_TIMESTAMP,'fixture-owner','Fixture owner','fixture-owner','Fixture owner','PERIOD_CREATED','SUCCEEDED','Fixture historical period','{}','{\"fromDate\":\"2026-10-19\",\"toDate\":\"2026-10-21\"}')");
            String before=fingerprint(sql);
            migration("20").migrate();
            assertThat(fingerprint(sql)).isEqualTo(before);
            sql.execute("SET TIME ZONE 'Asia/Singapore'");
            try(var rows=sql.executeQuery("SELECT starts_at::text,ends_at::text,all_day,extract(epoch FROM ends_at-starts_at) FROM application.unavailable_period")){
                rows.next();assertThat(rows.getString(1)).isEqualTo("2026-10-19 00:00:00+08");
                assertThat(rows.getString(2)).isEqualTo("2026-10-22 00:00:00+08");assertThat(rows.getBoolean(3)).isTrue();assertThat(rows.getLong(4)).isEqualTo(3*86400);
            }
            sql.execute("UPDATE application.unavailable_period SET to_date='2026-10-22'");
            try(var rows=sql.executeQuery("SELECT ends_at::text FROM application.unavailable_period")){rows.next();assertThat(rows.getString(1)).isEqualTo("2026-10-23 00:00:00+08");}
            sql.execute("UPDATE application.unavailable_period SET from_date='2026-10-19',to_date='2026-10-19',starts_at='2026-10-19T09:00:00+08:00',ends_at='2026-10-19T10:00:00+08:00',all_day=FALSE");
            assertThatThrownBy(()->sql.execute("UPDATE application.unavailable_period SET to_date='2026-10-22'")).hasMessageContaining("must be edited with timestamps");
        }
    }
    String fingerprint(Statement sql)throws SQLException{
        try(var rows=sql.executeQuery("SELECT md5(row_to_json(e)::text) FROM application.delegation_audit_event e")){rows.next();return rows.getString(1);}
    }
}
